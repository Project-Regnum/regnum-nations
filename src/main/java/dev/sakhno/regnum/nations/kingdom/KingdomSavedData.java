package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.RegnumNations;
import dev.sakhno.regnum.nations.api.v1.*;
import static dev.sakhno.regnum.nations.api.v1.NationsEvents.Kind.*;
import java.util.*;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import static dev.sakhno.regnum.nations.kingdom.FoundingException.Reason.*;

/** One versioned registry per save. Claims have exactly one authoritative settlement owner. */
public final class KingdomSavedData extends SavedData {
    // Persistent filename: changing this would hide existing kingdoms, cities and claims.
    public static final String FILE_ID="project-reigns-kingdoms";
    static final Factory<KingdomSavedData> FACTORY=new Factory<>(KingdomSavedData::new,KingdomSavedData::load,null);
    private final Map<UUID,Kingdom> kingdoms=new HashMap<>();
    private final Map<UUID,UUID> founders=new HashMap<>(), obelisks=new HashMap<>();
    private final Map<String,UUID> names=new HashMap<>();
    private final Map<GlobalPos,UUID> capitals=new HashMap<>();
    private final Map<UUID,Settlement> settlements=new HashMap<>();
    private final Map<ClaimPos,UUID> claims=new HashMap<>();
    // Rebuilt after loading; all live claim writes update this derived city index.
    private final Map<UUID,Set<ClaimPos>> claimsByCity=new HashMap<>();
    final PoliticalClaims politicalClaims=new PoliticalClaims(this);
    private final Map<UUID,Long> territoryRevisions=new HashMap<>();
    long territoryRevision(UUID city) { return territoryRevisions.getOrDefault(city,0L); }
    private void indexClaim(ClaimPos pos,UUID city) { claimsByCity.computeIfAbsent(city,key -> new HashSet<>()).add(pos); }
    private void rebuildClaimIndex() { claimsByCity.clear(); claims.forEach(this::indexClaim); }
    // Non-owner citizenship only. Owners remain implicit citizens, never duplicate records.
    private final Map<UUID,Membership> citizens=new HashMap<>();
    private record Membership(UUID city, CityRole role) { }
    // Transient UI concurrency stamp; no schema or gameplay rule change.
    private final Map<UUID,Long> membershipRevisions=new HashMap<>();
    long membershipRevision(UUID city) { return membershipRevisions.getOrDefault(city,0L); }
    private void membershipChanged(UUID city) { membershipRevisions.merge(city,1L,Long::sum); }
    private final Map<UUID,DeletedAnchor> deleted=new HashMap<>();
    private final Map<UUID,DeletedCityAnchor> deletedCities=new HashMap<>();
    private final Map<UUID,Map<UUID,KingdomRole>> governmentRoles=new HashMap<>();
    private final Map<UUID,CityInvitation> cityInvitations=new HashMap<>();
    public record CityInvitation(UUID id, UUID kingdom, UUID city, UUID inviter, long createdAt) { }
    public List<CityInvitation> cityInvitations() { return List.copyOf(cityInvitations.values()); }
    public CityInvitation cityInvitation(UUID id) { return cityInvitations.get(id); }
    public Kingdom playerKingdom(UUID player) throws FoundingException {
        requireAvailable();
        // A retained historical ruler seat must not be hidden by foreign city citizenship.
        Kingdom ruled=kingdoms.values().stream().filter(k -> k.rulerId().equals(player)).sorted(order()).findFirst().orElse(null);
        return ruled!=null?ruled:sovereign(citizenCity(player));
    }
    record Polity(UUID id,KingdomName name,UUID representative,boolean independent) { }

    Polity polity(UUID id) {
        var state=byId(id);
        if (state!=null) return new Polity(state.id(),state.name(),state.rulerId(),false);
        var city=settlement(id);
        return city==null||city.sovereign()!=null?null:new Polity(city.id(),city.name(),city.ownerId(),true);
    }

    Polity playerPolity(UUID player) throws FoundingException {
        var state=playerKingdom(player);
        if (state!=null) return polity(state.id());
        var city=citizenCity(player);
        return city==null?null:polity(city.id());
    }

    List<Polity> polities() {
        return java.util.stream.Stream.concat(kingdoms.values().stream().map(Kingdom::id),
                settlements.values().stream().filter(city -> city.sovereign()==null).map(Settlement::id)).map(this::polity).toList();
    }

    boolean polityAllows(UUID polity,UUID player,KingdomPermission permission) {
        var side=polity(polity);
        if (side==null||player==null) return false;
        if (!side.independent()) return KingdomPermissions.allows(this,polity,player,permission);
        return player.equals(side.representative())||isCitizen(polity,player)&&
                (permission==KingdomPermission.VIEW_WARFARE||permission==KingdomPermission.VIEW_DIPLOMACY);
    }

    List<UUID> polityMembers(UUID id) {
        var side=polity(id);
        return side==null?List.of():side.independent()?citizens(id):kingdomMembers(id);
    }

    private boolean polityAtWar(UUID id,UUID exceptWar) {
        return diplomacy.entries().entrySet().stream().anyMatch(e -> e.getKey().contains(id)&&e.getValue().war()!=null
                &&!e.getValue().war().id().equals(exceptWar));
    }

    private void requirePolityPeace(UUID city) throws FoundingException {
        if (!diplomacy.available()||polityAtWar(city,null)) throw new FoundingException(WARFARE_CONFLICT);
    }

    public KingdomRole kingdomRole(UUID kingdom,UUID player) {
        Kingdom state=byId(kingdom);
        if (state==null||player==null) return null;
        if (state.rulerId().equals(player)) return KingdomRole.RULER;
        Membership citizenship=citizens.get(player);
        if (citizenship!=null) {
            var city=settlement(citizenship.city());
            return city!=null && kingdom.equals(city.sovereign()) ? governmentRoles.getOrDefault(kingdom,Map.of()).getOrDefault(player,KingdomRole.MEMBER) : null;
        }
        boolean member=settlements.values().stream().anyMatch(city -> kingdom.equals(city.sovereign())&&isCitizen(city.id(),player));
        return member?governmentRoles.getOrDefault(kingdom,Map.of()).getOrDefault(player,KingdomRole.MEMBER):null;
    }
    public List<UUID> kingdomMembers(UUID kingdom) {
        Kingdom state=byId(kingdom);
        if (state==null) return List.of();
        Set<UUID> members=new TreeSet<>(); members.add(state.rulerId());
        settlements.values().stream().filter(city -> kingdom.equals(city.sovereign())).forEach(city -> members.addAll(citizens(city.id())));
        return List.copyOf(members);
    }
    void setKingdomRole(UUID kingdom,UUID player,KingdomRole role) throws FoundingException {
        requireAvailable();
        if (kingdomRole(kingdom,player)==null) throw new FoundingException(KINGDOM_NOT_MEMBER);
        if (kingdomRole(kingdom,player)==KingdomRole.RULER||role==null||role==KingdomRole.RULER) throw new FoundingException(KINGDOM_ROLE_FORBIDDEN);
        var before = kingdomRole(kingdom, player);
        if (before == role) return;
        if (role==KingdomRole.MEMBER) governmentRoles.getOrDefault(kingdom,new HashMap<>()).remove(player);
        else governmentRoles.computeIfAbsent(kingdom,key -> new HashMap<>()).put(player,role);
        pruneInvitations(); setDirty(); politicalChanged();
        roleChanged(EntityRef.kingdom(kingdom), player, before.name(), role.name());
    }
    void recordForm(UUID id, Governance.Form form) {
        kingdoms.put(id,byId(id).withGovernment(form.name().toLowerCase(Locale.ROOT)));
        setDirty();
    }
    void transferRuler(UUID kingdom,UUID target) throws FoundingException {
        installRuler(kingdom,target,false);
    }
    void installRuler(UUID kingdom, UUID target, boolean recovery) throws FoundingException {
        requireAvailable(); Kingdom state=byId(kingdom);
        if (state==null || target==null || (kingdomRole(kingdom,target)==null && !recovery) || state.rulerId().equals(target)) throw new FoundingException(KINGDOM_ROLE_FORBIDDEN);
        var targetRole = kingdomRole(kingdom, target);
        kingdoms.put(kingdom,state.withRuler(target));
        governance.succession(kingdom,state.rulerId(),target);
        Map<UUID,KingdomRole> roles=governmentRoles.computeIfAbsent(kingdom,key -> new HashMap<>());
        roles.remove(target);
        // The previous ruler remains an administrator only while still a city participant.
        if (governance.form(kingdom) == Governance.Form.MONARCHY && kingdomRole(kingdom,state.rulerId())!=null) roles.put(state.rulerId(),KingdomRole.CHANCELLOR);
        governance.prune(); pruneInvitations(); setDirty(); politicalChanged();
        entityChanged(KINGDOM_LEADERSHIP_TRANSFERRED, PoliticalSnapshots.of(state), PoliticalSnapshots.of(byId(kingdom)));
        roleChanged(EntityRef.kingdom(kingdom), target, targetRole==null?null:targetRole.name(), "RULER");
        var previousRole = kingdomRole(kingdom, state.rulerId());
        roleChanged(EntityRef.kingdom(kingdom), state.rulerId(), "RULER", previousRole == null ? null : previousRole.name());
    }
    void addCityInvitation(CityInvitation invitation) throws FoundingException {
        requireAvailable();
        if (cityInvitations.values().stream().anyMatch(i -> i.kingdom().equals(invitation.kingdom())&&i.city().equals(invitation.city()))) throw new FoundingException(KINGDOM_INVITATION_DUPLICATE);
        cityInvitations.put(invitation.id(),invitation); setDirty(); politicalChanged();
    }
    void removeCityInvitation(UUID id) { if (cityInvitations.remove(id)!=null) { setDirty(); politicalChanged(); } }
    void stateOfficesChanged() {
        pruneInvitations();
        setDirty();
        politicalChanged();
    }
    private void pruneInvitations() {
        boolean changed=cityInvitations.values().removeIf(i -> byId(i.kingdom())==null||settlement(i.city())==null
                ||settlement(i.city()).sovereign()!=null||!canInviteCity(i.kingdom(),i.inviter()));
        if (diplomacy.pruneUnauthorized(this)) changed=true;
        if (changed) setDirty();
    }
    boolean canInviteCity(UUID kingdom, UUID inviter) {
        var scope = EntityRef.kingdom(kingdom);
        return KingdomPermissions.allows(this, kingdom, inviter, KingdomPermission.INVITE_CITY)
                && economyPermissions(scope, economyRole(scope, inviter)).containsAll(economyPermissions(scope, KingdomRole.MEMBER.name()));
    }
    private void pruneGovernment() {
        governance.prune();
        governmentRoles.entrySet().removeIf(e -> !kingdoms.containsKey(e.getKey()));
        governmentRoles.forEach((kingdom,roles) -> roles.entrySet().removeIf(entry -> {
            if (kingdomRole(kingdom, entry.getKey()) != null) return false;
            pendingRoleChanges.add(new NationsEvents.RoleChanged(EntityRef.kingdom(kingdom), entry.getKey(), Optional.of(entry.getValue().name()), Optional.empty()));
            return true;
        }));
        pruneInvitations();
    }
    private void protectRuler(Settlement city) throws FoundingException {
        Kingdom state=sovereign(city);
        if (state!=null&&isCitizen(city.id(),state.rulerId())) throw new FoundingException(KINGDOM_RULER_MUST_TRANSFER);
    }
    void detachCity(UUID cityId) throws FoundingException {
        requireAvailable(); Settlement city=settlement(cityId);
        if (city==null) throw new FoundingException(CITY_MISSING);
        Kingdom state=sovereign(city);
        if (state==null) throw new FoundingException(NO_KINGDOM);
        if (state.capitalSettlementId().equals(cityId)) throw new FoundingException(CITY_IS_CAPITAL);
        requireWarfareStable(cityId);
        protectRuler(city);
        var before = PoliticalSnapshots.of(this, city);
        settlements.put(cityId,city.withSovereign(null)); pruneGovernment(); setDirty(); politicalChanged();
        entityChanged(CITY_LEFT_KINGDOM, before, PoliticalSnapshots.of(this, settlement(cityId)));
    }
    private final Map<UUID,Heraldry> heraldry=new HashMap<>();
    private final Map<UUID,CompoundTag> heraldryExtensions=new HashMap<>();
    private final Map<UUID,Tag> retainedHeraldry=new HashMap<>();
    private byte[] bannerSecret;
    public Heraldry heraldry(UUID kingdom) {
        return byId(kingdom)==null?null:heraldry.getOrDefault(kingdom,Heraldry.defaults(kingdom));
    }
    void setHeraldry(UUID kingdom,Heraldry arms) throws FoundingException {
        requireAvailable();
        if (byId(kingdom)==null) throw new FoundingException(NO_KINGDOM);
        // An explicit edit replaces the display fallback; original unknown data stays in the recovery field.
        if (Objects.equals(heraldry(kingdom), arms)) return;
        var before = PoliticalSnapshots.of(byId(kingdom));
        heraldry.put(kingdom,Objects.requireNonNull(arms)); setDirty();
        entityChanged(IDENTITY_CHANGED, before, PoliticalSnapshots.of(byId(kingdom)));
    }
    byte[] bannerSecret() throws FoundingException {
        requireAvailable();
        if (bannerSecret==null) { bannerSecret=new byte[32]; new java.security.SecureRandom().nextBytes(bannerSecret); setDirty(); }
        return bannerSecret.clone();
    }
    private final EconomyRolePolicies economyPolicies = new EconomyRolePolicies();
    private java.util.function.Consumer<NationsEvents.Change> lifecycle = change -> { };
    void onLifecycleChange(java.util.function.Consumer<NationsEvents.Change> listener) { lifecycle = Objects.requireNonNull(listener); }
    private void entityChanged(NationsEvents.Kind kind, EntitySnapshot before, EntitySnapshot after) {
        lifecycle.accept(new NationsEvents.EntityChanged(kind, Optional.ofNullable(before), Optional.ofNullable(after)));
    }
    private void roleChanged(EntityRef entity, UUID player, String before, String after) {
        if (!Objects.equals(before, after)) lifecycle.accept(new NationsEvents.RoleChanged(entity, player,
                Optional.ofNullable(before), Optional.ofNullable(after)));
    }
    String economyRole(EntityRef entity, UUID player) {
        if (entity.scope() == EntityRef.Scope.CITY) { var role = role(entity.id(), player); return role == null ? null : role.name(); }
        var role = kingdomRole(entity.id(), player); return role == null ? null : role.name();
    }
    Set<EconomyPermission> economyPermissions(EntityRef entity, String role) { return available() ? economyPolicies.permissions(entity, role) : Set.of(); }
    boolean economyAllows(EntityRef entity, UUID player, EconomyPermission permission) {
        return available() && economyPermissions(entity, economyRole(entity, player)).contains(permission);
    }
    void setEconomyPermissions(EntityRef entity, String role, Set<EconomyPermission> permissions) {
        var before = economyPolicies.permissions(entity, role);
        if (before.equals(permissions)) return;
        economyPolicies.put(entity, role, permissions); pruneInvitations(); setDirty(); politicalChanged();
        lifecycle.accept(new NationsEvents.PermissionsChanged(entity, role, before, permissions));
    }
    void renameSettlement(UUID id, KingdomName name) throws FoundingException {
        requireAvailable(); var before = settlement(id);
        if (before == null) throw new FoundingException(CITY_MISSING);
        if (before.name().equals(name)) return;
        var old = PoliticalSnapshots.of(this, before);
        var after = new Settlement(before.id(), name, before.founderId(), before.ownerId(), before.dimension(), before.obeliskPos(),
                before.obeliskId(), before.createdAt(), before.status(), before.sovereign(), before.color(), before.legacyAnchor());
        settlements.put(id, after); setDirty(); politicalChanged();
        entityChanged(RENAMED, old, PoliticalSnapshots.of(this, after));
    }
    void transferSettlement(UUID id, UUID recipient) throws FoundingException {
        requireAvailable(); var before = settlement(id);
        if (before == null) throw new FoundingException(CITY_MISSING);
        if (before.ownerId().equals(recipient)) return;
        requireWarfareStable(id);
        if (ownedSettlements(before.ownerId()).size() != 1) throw new FoundingException(DOMAIN_REPAIR);
        if (!isCitizen(id, recipient) || byOwner(recipient) != null) throw new FoundingException(NOT_CITIZEN);
        var old = PoliticalSnapshots.of(this, before); var recipientRole = role(id, recipient).name();
        var after = new Settlement(before.id(), before.name(), before.founderId(), recipient, before.dimension(), before.obeliskPos(),
                before.obeliskId(), before.createdAt(), before.status(), before.sovereign(), before.color(), before.legacyAnchor());
        citizens.remove(recipient); citizens.put(before.ownerId(), new Membership(id, CityRole.CITIZEN));
        settlements.put(id, after); membershipChanged(id); setDirty(); politicalChanged();
        entityChanged(CITY_OWNERSHIP_TRANSFERRED, old, PoliticalSnapshots.of(this, after));
        roleChanged(EntityRef.city(id), before.ownerId(), "OWNER", "CITIZEN");
        roleChanged(EntityRef.city(id), recipient, recipientRole, "OWNER");
    }
    private CompoundTag unreadableData;
    private CompoundTag extensionSource=new CompoundTag();
    private final List<NationsEvents.Change> pendingRoleChanges = new ArrayList<>();
    private Runnable politicalChange=() -> { };
    void onPoliticalChange(Runnable listener) { politicalChange=Objects.requireNonNull(listener); }
    void politicalChanged() {
        politicalClaims.pruneImpossible();
        politicalChange.run();
        var changes = List.copyOf(pendingRoleChanges); pendingRoleChanges.clear();
        changes.forEach(lifecycle);
    }
    final DiplomacyData diplomacy=new DiplomacyData();
    final Governance governance = new Governance(this);
    final WarfareData warfare=new WarfareData();
    /** Freeze destructive administration until the exact objective is explicitly resolved.
     * Unknown warfare formats cannot prove that a city is safe to change. */
    void requireWarfareStable(UUID city) throws FoundingException {
        requireAvailable();
        if (!warfare.available()||warfare.active(city)!=null||warfare.occupation(city)!=null) throw new FoundingException(WARFARE_CONFLICT);
    }
    public record DeletedAnchor(UUID kingdom, ResourceKey<Level> dimension, BlockPos pos, UUID obelisk) { }
    record DeletedCityAnchor(ResourceKey<Level> dimension, BlockPos pos, UUID obelisk) { }
    DeletedCityAnchor deletedCityAnchor(UUID id) { return deletedCities.get(id); }
    boolean entityIdUsed(UUID id) {
        return kingdoms.containsKey(id)||settlements.containsKey(id)||deleted.containsKey(id)||deletedCities.containsKey(id);
    }
    static KingdomSavedData get(MinecraftServer server) { return server.overworld().getDataStorage().computeIfAbsent(FACTORY,FILE_ID); }
    public Collection<Kingdom> kingdoms() { return List.copyOf(kingdoms.values()); }
    public Collection<Settlement> settlements() { return List.copyOf(settlements.values()); }
    public Kingdom byId(UUID id) { return kingdoms.get(id); }
    public Kingdom byFounder(UUID id) { return kingdoms.get(founders.get(id)); }
    public Kingdom atCapital(ResourceKey<Level> dimension,BlockPos pos) { return kingdoms.get(capitals.get(GlobalPos.of(dimension,pos))); }
    public Settlement settlement(UUID id) { return settlements.get(id); }
    public List<Settlement> ownedSettlements(UUID owner) {
        return settlements.values().stream().filter(s -> s.ownerId().equals(owner))
                .sorted(Comparator.comparingLong(Settlement::createdAt).thenComparing(Settlement::id)).toList();
    }
    public Settlement byOwner(UUID owner) { var owned=ownedSettlements(owner); return owned.isEmpty()?null:owned.getFirst(); }
    public Settlement citizenCity(UUID player) throws FoundingException {
        requireAvailable();
        var owned=ownedSettlements(player);
        if (owned.size()>1) throw new FoundingException(DOMAIN_REPAIR);
        Membership member=citizens.get(player);
        return owned.isEmpty()?(member==null?null:settlement(member.city())):owned.getFirst();
    }
    public boolean isCitizen(UUID city,UUID player) {
        return role(city,player)!=null;
    }
    /** A null role means outsider; ownership is always resolved from the current city record. */
    public CityRole role(UUID city,UUID player) {
        Settlement current=settlement(city);
        if (current==null) return null;
        if (current.ownerId().equals(player)) return CityRole.OWNER;
        Membership member=citizens.get(player);
        return member!=null&&city.equals(member.city())?member.role():null;
    }
    void assignRole(UUID city,UUID player,CityRole role) throws FoundingException {
        requireAvailable();
        Settlement current=settlement(city);
        if (current==null) throw new FoundingException(CITY_MISSING);
        if (current.ownerId().equals(player)||role==CityRole.OWNER) throw new FoundingException(OWNER_ROLE_IMMUTABLE);
        if (role==null) throw new FoundingException(INVALID_CITY_ROLE);
        Membership member=citizens.get(player);
        if (member==null||!city.equals(member.city())) throw new FoundingException(NOT_CITIZEN);
        if (member.role()==role) return;
        citizens.put(player,new Membership(city,role)); membershipChanged(city); setDirty(); politicalChanged();
        roleChanged(EntityRef.city(city), player, member.role().name(), role.name());
    }
    public List<UUID> citizens(UUID city) {
        Settlement current=settlement(city);
        if (current==null) return List.of();
        var members=new TreeSet<UUID>(); members.add(current.ownerId());
        citizens.forEach((player,member) -> { if (city.equals(member.city())) members.add(player); });
        return List.copyOf(members);
    }
    void addCitizen(UUID city,UUID player) throws FoundingException {
        requireAvailable();
        if (settlement(city)==null) throw new FoundingException(CITY_MISSING);
        if (citizenCity(player)!=null) throw new FoundingException(ALREADY_CITIZEN);
        var kingdom = sovereign(settlement(city));
        var beforeKingdomRole = kingdom == null ? null : kingdomRole(kingdom.id(), player);
        citizens.put(player,new Membership(city,CityRole.CITIZEN)); membershipChanged(city); setDirty(); politicalChanged();
        roleChanged(EntityRef.city(city), player, null, "CITIZEN");
        if (kingdom != null) roleChanged(EntityRef.kingdom(kingdom.id()), player,
                beforeKingdomRole == null ? null : beforeKingdomRole.name(), kingdomRole(kingdom.id(), player).name());
    }
    void removeCitizen(UUID city,UUID player) throws FoundingException {
        requireAvailable();
        Settlement current=settlement(city);
        if (current==null) throw new FoundingException(CITY_MISSING);
        if (current.ownerId().equals(player)) throw new FoundingException(OWNER_CANNOT_LEAVE);
        if (role(city,player)==null) throw new FoundingException(NOT_CITIZEN);
        Kingdom state=sovereign(current);
        if (state!=null&&state.rulerId().equals(player)) throw new FoundingException(KINGDOM_RULER_MUST_TRANSFER);
        var beforeRole = role(city, player).name();
        var kingdomRole = state == null ? null : kingdomRole(state.id(), player);
        // Explicit kingdom-role revocation is reported here once, rather than again by pruning.
        if (state != null) governmentRoles.getOrDefault(state.id(), new HashMap<>()).remove(player);
        citizens.remove(player); membershipChanged(city); pruneGovernment(); setDirty(); politicalChanged();
        roleChanged(EntityRef.city(city), player, beforeRole, null);
        if (state != null) roleChanged(EntityRef.kingdom(state.id()), player, kingdomRole == null ? null : kingdomRole.name(), null);
    }
    void validateSettlementDeletion(UUID city) throws FoundingException {
        requireAvailable();
        Settlement current=settlement(city);
        if (current==null) throw new FoundingException(CITY_MISSING);
        if (kingdoms.values().stream().anyMatch(k -> k.capitalSettlementId().equals(city))) throw new FoundingException(CITY_IS_CAPITAL);
        requireWarfareStable(city);
        protectRuler(current);
    }
    /** Capital cities must survive until their state is dissolved. */
    void deleteSettlement(UUID city) throws FoundingException {
        requireAvailable();
        Settlement current=settlement(city);
        if (current==null) return;
        validateSettlementDeletion(city);
        if (current.sovereign()==null) requirePolityPeace(city);
        var before = PoliticalSnapshots.of(this,current);
        deletedCities.put(city,new DeletedCityAnchor(current.dimension(),current.obeliskPos(),current.obeliskId()));
        citizens.values().removeIf(member -> city.equals(member.city()));
        for (ClaimPos pos:claimsByCity.getOrDefault(city,Set.of())) claims.remove(pos,city);
        claimsByCity.remove(city); territoryRevisions.remove(city);
        settlements.remove(city);
        if (current.sovereign()==null) diplomacy.delete(city);
        economyPolicies.remove(EntityRef.city(city)); membershipChanged(city); pruneGovernment(); setDirty(); politicalChanged();
        entityChanged(CITY_DISSOLVED, before, null);
    }
    public Settlement cityAt(ResourceKey<Level> dimension,BlockPos pos) {
        return settlements.values().stream().filter(s -> s.dimension().equals(dimension)&&s.obeliskPos().equals(pos)).findFirst().orElse(null);
    }
    /** Identity checks span both kinds of anchors, including migrated shared anchors. */
    public boolean usesObelisk(UUID identity) {
        return obelisks.containsKey(identity)||settlements.values().stream().anyMatch(s -> s.obeliskId().equals(identity));
    }
    boolean stateIdentityOccupied(ResourceKey<Level> dimension,BlockPos pos,UUID identity) {
        if (obelisks.containsKey(identity)) return true;
        return settlements.values().stream().anyMatch(s -> {
            boolean samePosition=s.dimension().equals(dimension)&&s.obeliskPos().equals(pos);
            boolean sameIdentity=s.obeliskId().equals(identity);
            return (samePosition||sameIdentity)&&!(samePosition&&sameIdentity&&s.legacyAnchor()&&s.sovereign()==null);
        });
    }
    static boolean sharesAnchor(Settlement city, Kingdom state) {
        return city!=null&&state!=null&&city.legacyAnchor()&&city.id().equals(state.capitalSettlementId())
                &&city.dimension().equals(state.dimension())&&city.obeliskPos().equals(state.capitalPos())
                &&city.obeliskId().equals(state.capitalObeliskId());
    }
    boolean cityAnchorConflict(Settlement city) {
        Kingdom atPosition=atCapital(city.dimension(),city.obeliskPos());
        Kingdom withIdentity=byId(obelisks.get(city.obeliskId()));
        return atPosition!=null&&!sharesAnchor(city,atPosition)||withIdentity!=null&&!sharesAnchor(city,withIdentity);
    }
    boolean capitalConflict(Settlement city) {
        if (cityAnchorConflict(city)||!city.id().equals(claimOwner(ClaimPos.at(city.dimension(),city.obeliskPos())))) return true;
        Kingdom state=sovereign(city);
        return state!=null&&city.id().equals(state.capitalSettlementId())
                &&(!city.dimension().equals(state.dimension())||!city.id().equals(claimOwner(ClaimPos.at(state.dimension(),state.capitalPos()))));
    }
    public boolean anchorAt(ResourceKey<Level> dimension,BlockPos pos) {
        return cityAt(dimension,pos)!=null||atCapital(dimension,pos)!=null;
    }
    /** Only position/status change; claims, memberships and political references are untouched. */
    void relocate(Settlement city,Kingdom state,BlockPos destination) throws FoundingException {
        requireAvailable();
        if (city!=null&&!city.equals(settlement(city.id()))||state!=null&&!state.equals(byId(state.id()))) throw new FoundingException(OBELISK_UNAVAILABLE);
        if (city!=null) requireWarfareStable(city.id());
        else if (state!=null) requireWarfareStable(state.capitalSettlementId());
        if (city!=null) settlements.put(city.id(),city.withObeliskPos(destination));
        if (state!=null) {
            capitals.remove(GlobalPos.of(state.dimension(),state.capitalPos()),state.id());
            Kingdom moved=state.withCapitalPos(destination);
            kingdoms.put(state.id(),moved); capitals.put(GlobalPos.of(moved.dimension(),destination),moved.id());
        }
        setDirty();
    }
    public UUID claimOwner(ClaimPos pos) { return claims.get(pos); }
    public List<ClaimPos> settlementClaims(UUID id) { return List.copyOf(claimsByCity.getOrDefault(id,Set.of())); }
    public long settlementClaimCount(UUID id) { return claimsByCity.getOrDefault(id,Set.of()).size(); }
    /** Compatibility/public kingdom aggregate; city-specific callers use settlementClaimCount. */
    public long claimCount(UUID id) {
        if (!kingdoms.containsKey(id)) return settlementClaimCount(id);
        return settlements.values().stream().filter(city -> id.equals(city.sovereign())).mapToLong(city -> settlementClaimCount(city.id())).sum();
    }
    public Kingdom sovereign(Settlement s) { return s==null?null:kingdoms.get(s.sovereign()); }
    public int politicalColor(Settlement s) { Kingdom k=sovereign(s); return k==null?s.color():k.color(); }
    public boolean isCapital(ClaimPos pos) {
        return settlements.values().stream().anyMatch(s -> ClaimPos.at(s.dimension(),s.obeliskPos()).equals(pos))
                || kingdoms.values().stream().anyMatch(k -> ClaimPos.at(k.dimension(),k.capitalPos()).equals(pos));
    }
    public DeletedAnchor deletedAnchor(UUID id) { return deleted.get(id); }
    boolean available() { return unreadableData==null; }
    void requireAvailable() throws FoundingException { if (!available()) throw new FoundingException(DATA_UNAVAILABLE); }
    void validate(UUID founder,KingdomName name,ResourceKey<Level> dim,BlockPos pos,UUID obelisk) throws FoundingException {
        requireAvailable();
        if (founders.containsKey(founder)) throw new FoundingException(ALREADY_FOUNDER);
        if (names.containsKey(name.key())) throw new FoundingException(DUPLICATE_NAME);
        if (stateIdentityOccupied(dim,pos,obelisk)||capitals.containsKey(GlobalPos.of(dim,pos))) throw new FoundingException(ALREADY_BOUND);
    }
    /** Historical/command combined founding, still one personal domain. */
    void add(Kingdom kingdom) throws FoundingException { add(kingdom, () -> { }); }
    void add(Kingdom kingdom, Runnable bindAnchor) throws FoundingException {
        validate(kingdom.founderId(),kingdom.name(),kingdom.dimension(),kingdom.capitalPos(),kingdom.capitalObeliskId());
        if (byOwner(kingdom.founderId())!=null) throw new FoundingException(DOMAIN_LIMIT);
        if (citizens.containsKey(kingdom.founderId())) throw new FoundingException(ALREADY_CITIZEN);
        if (entityIdUsed(kingdom.id())||!kingdom.capitalSettlementId().equals(kingdom.id())||kingdom.id().equals(kingdom.capitalObeliskId())) throw new IllegalArgumentException("Duplicate identity");
        ClaimPos capital=ClaimPos.at(kingdom.dimension(),kingdom.capitalPos());
        if (claims.containsKey(capital)||isCapital(capital)) throw new FoundingException(TERRITORY_OCCUPIED);
        Settlement city=legacyCity(kingdom);
        bindAnchor.run();
        index(kingdom); settlements.put(city.id(),city); claims.put(capital,city.id()); indexClaim(capital,city.id()); setDirty(); politicalChanged();
        entityChanged(KINGDOM_CREATED, null, PoliticalSnapshots.of(kingdom));
        entityChanged(CITY_CREATED, null, PoliticalSnapshots.of(this, city));
    }
    void addSettlement(Settlement city) throws FoundingException { addSettlement(city, () -> { }); }
    void addSettlement(Settlement city, Runnable bindAnchor) throws FoundingException {
        requireAvailable();
        if (byOwner(city.ownerId())!=null) throw new FoundingException(DOMAIN_LIMIT);
        if (citizens.containsKey(city.ownerId())) throw new FoundingException(ALREADY_CITIZEN);
        if (entityIdUsed(city.id())||city.id().equals(city.obeliskId())
                || anchorAt(city.dimension(),city.obeliskPos()) || usesObelisk(city.obeliskId())) throw new FoundingException(ALREADY_BOUND);
        if (city.sovereign()!=null||city.legacyAnchor()) throw new IllegalArgumentException("Native city must start independent");
        ClaimPos capital=ClaimPos.at(city.dimension(),city.obeliskPos());
        if (claims.containsKey(capital)||isCapital(capital)) throw new FoundingException(TERRITORY_OCCUPIED);
        bindAnchor.run();
        settlements.put(city.id(),city); claims.put(capital,city.id()); indexClaim(capital,city.id()); setDirty(); politicalChanged();
        entityChanged(CITY_CREATED, null, PoliticalSnapshots.of(this, city));
    }
    void elevate(Kingdom kingdom,Settlement city) throws FoundingException { elevate(kingdom,city, () -> { }); }
    void elevate(Kingdom kingdom,Settlement city,Runnable bindAnchor) throws FoundingException {
        validate(kingdom.founderId(),kingdom.name(),kingdom.dimension(),kingdom.capitalPos(),kingdom.capitalObeliskId());
        if (!city.equals(settlements.get(city.id()))||city.sovereign()!=null||!city.ownerId().equals(kingdom.founderId())) throw new FoundingException(ALREADY_AFFILIATED);
        if (entityIdUsed(kingdom.id())||!kingdom.capitalSettlementId().equals(city.id())) throw new IllegalArgumentException("Invalid elevation identity");
        if (!city.dimension().equals(kingdom.dimension())||cityAnchorConflict(city)
                ||!city.id().equals(claimOwner(ClaimPos.at(kingdom.dimension(),kingdom.capitalPos())))
                ||!city.id().equals(claimOwner(ClaimPos.at(city.dimension(),city.obeliskPos())))) throw new FoundingException(CAPITAL_CONFLICT);
        requireWarfareStable(city.id()); requirePolityPeace(city.id());
        var before = PoliticalSnapshots.of(this, city);
        bindAnchor.run();
        index(kingdom); settlements.put(city.id(),city.withSovereign(kingdom.id())); diplomacy.delete(city.id()); pruneInvitations(); setDirty(); politicalChanged();
        entityChanged(KINGDOM_CREATED, null, PoliticalSnapshots.of(kingdom));
        entityChanged(CITY_JOINED_KINGDOM, before, PoliticalSnapshots.of(this, settlement(city.id())));
    }
    void affiliate(Settlement city,UUID kingdom) throws FoundingException {
        requireAvailable();
        if (!city.equals(settlements.get(city.id()))||city.sovereign()!=null||!kingdoms.containsKey(kingdom)) throw new FoundingException(ALREADY_AFFILIATED);
        requireWarfareStable(city.id()); requirePolityPeace(city.id());
        var before = PoliticalSnapshots.of(this, city);
        settlements.put(city.id(),city.withSovereign(kingdom)); diplomacy.delete(city.id()); pruneInvitations(); setDirty(); politicalChanged();
        entityChanged(CITY_JOINED_KINGDOM, before, PoliticalSnapshots.of(this, settlement(city.id())));
    }
    void validatePeaceTransfer(Settlement city,UUID recipient) throws FoundingException {
        validatePeaceTransfer(city,recipient,null);
    }

    void validatePeaceTransfer(Settlement city,UUID recipient,UUID war) throws FoundingException {
        requireAvailable();
        if (city==null) throw new FoundingException(CITY_MISSING);
        var state=sovereign(city);
        if (recipient!=null&&byId(recipient)==null||state==null&&recipient==null) throw new FoundingException(NO_KINGDOM);
        if (city.sovereign()==null&&polityAtWar(city.id(),war)) throw new FoundingException(WARFARE_CONFLICT);
        if (state!=null&&state.capitalSettlementId().equals(city.id())) throw new FoundingException(CITY_IS_CAPITAL);
        protectRuler(city);
    }

    Runnable applyPeaceTransfer(Settlement city,UUID recipient) {
        var before=PoliticalSnapshots.of(this,city);
        var after=city.withSovereign(recipient);
        settlements.put(city.id(),after);
        setDirty();
        return () -> {
            if (city.sovereign()==null) diplomacy.delete(city.id());
            pruneGovernment();
            politicalChanged();
            entityChanged(recipient==null?CITY_LEFT_KINGDOM:CITY_JOINED_KINGDOM,before,PoliticalSnapshots.of(this,after));
        };
    }

    Kingdom rename(UUID id,KingdomName name) throws FoundingException {
        requireAvailable(); Kingdom current=kingdoms.get(id);
        if (current==null) throw new IllegalArgumentException("Unknown kingdom");
        UUID existing=names.get(name.key());
        if (existing!=null&&!existing.equals(id)) throw new FoundingException(DUPLICATE_NAME);
        if (current.name().equals(name)) return current;
        Kingdom renamed=current.withName(name); names.remove(current.name().key(),id); names.put(name.key(),id); kingdoms.put(id,renamed); setDirty(); politicalChanged();
        entityChanged(RENAMED, PoliticalSnapshots.of(current), PoliticalSnapshots.of(renamed)); return renamed;
    }
    void deleteKingdom(UUID id) throws FoundingException {
        requireAvailable(); Kingdom current=kingdoms.get(id);
        if (current==null) return;
        if (!warfare.available()||!diplomacy.available()
                ||diplomacy.entries().entrySet().stream().anyMatch(e -> e.getKey().contains(id)&&e.getValue().war()!=null)
                ||warfare.activeRecords().stream().anyMatch(r -> r.attacker().equals(id)||r.defender().equals(id)))
            throw new FoundingException(WARFARE_CONFLICT);
        var detached = settlements.values().stream().filter(city -> id.equals(city.sovereign())).map(city -> PoliticalSnapshots.of(this, city)).toList();
        deleted.put(id,new DeletedAnchor(id,current.dimension(),current.capitalPos(),current.capitalObeliskId()));
        settlements.replaceAll((key,city) -> id.equals(city.sovereign())?city.withSovereign(null):city);
        heraldry.remove(id); retainedHeraldry.remove(id); heraldryExtensions.remove(id);
        kingdoms.remove(id); names.remove(current.name().key(),id); obelisks.remove(current.capitalObeliskId(),id);
        capitals.remove(GlobalPos.of(current.dimension(),current.capitalPos()),id);
        founders.remove(current.founderId(),id);
        diplomacy.delete(id);
        kingdoms.values().stream().filter(k -> k.founderId().equals(current.founderId())).sorted(order()).findFirst().ifPresent(k -> founders.put(k.founderId(),k.id()));
        governance.prune();
        governmentRoles.remove(id); economyPolicies.remove(EntityRef.kingdom(id)); pruneInvitations(); setDirty(); politicalChanged();
        entityChanged(KINGDOM_DISSOLVED, PoliticalSnapshots.of(current), null);
        for (var before : detached) entityChanged(CITY_LEFT_KINGDOM, before, PoliticalSnapshots.of(this, settlement(before.ref().id())));
    }
    void putClaim(ClaimPos pos,UUID city) {
        if (!settlements.containsKey(city)||claims.containsKey(pos)&&!city.equals(claims.get(pos))) throw new IllegalArgumentException("Invalid claim owner or overlap");
        var before = claims.put(pos,city); indexClaim(pos,city); territoryRevisions.merge(city,1L,Long::sum); setDirty();
        politicalChanged();
        if (!city.equals(before)) lifecycle.accept(new NationsEvents.TerritoryChanged(new TerritoryLocation(pos.dimension().location(), pos.x(), pos.z()),
                Optional.ofNullable(before).map(EntityRef::city), Optional.of(EntityRef.city(city))));
    }
    void removeClaim(ClaimPos pos) throws FoundingException {
        var before = claims.get(pos); if (before == null) return;
        requireWarfareStable(before);
        claims.remove(pos);
        territoryRevisions.merge(before,1L,Long::sum);
        var indexed=claimsByCity.get(before); if (indexed!=null) { indexed.remove(pos); if (indexed.isEmpty()) claimsByCity.remove(before); }
        politicalClaims.pruneAt(pos); setDirty(); politicalChanged();
        lifecycle.accept(new NationsEvents.TerritoryChanged(new TerritoryLocation(pos.dimension().location(), pos.x(), pos.z()), Optional.of(EntityRef.city(before)), Optional.empty()));
    }
    void capitalStatus(Kingdom kingdom,Kingdom.CapitalStatus status) {
        Kingdom current=kingdoms.get(kingdom.id());
        if (current!=null&&current.capitalStatus()!=status) { kingdoms.put(current.id(),current.withCapitalStatus(status)); setDirty(); }
        Settlement city=settlements.get(kingdom.capitalSettlementId());
        if (sharesAnchor(city,kingdom)) settlementStatus(city,status);
    }
    void settlementStatus(Settlement city,Kingdom.CapitalStatus status) {
        Settlement current=settlements.get(city.id());
        if (current!=null&&current.status()!=status) { settlements.put(city.id(),current.withStatus(status)); setDirty(); }
    }
    private static Comparator<Kingdom> order() { return Comparator.comparingLong(Kingdom::createdAt).thenComparing(Kingdom::id); }
    private void index(Kingdom kingdom) {
        kingdoms.put(kingdom.id(),kingdom); founders.putIfAbsent(kingdom.founderId(),kingdom.id()); names.put(kingdom.name().key(),kingdom.id());
        obelisks.put(kingdom.capitalObeliskId(),kingdom.id()); capitals.put(GlobalPos.of(kingdom.dimension(),kingdom.capitalPos()),kingdom.id());
    }
    private static Settlement legacyCity(Kingdom k) {
        return new Settlement(k.id(),k.name(),k.founderId(),k.founderId(),k.dimension(),k.capitalPos(),k.capitalObeliskId(),k.createdAt(),k.capitalStatus(),k.id(),k.color(),true);
    }
    private void reconcileCapitals() {
        var cities=settlements.values().stream().sorted(Comparator.comparingLong(Settlement::createdAt).thenComparing(Settlement::id)).toList();
        for (Settlement city:cities) {
            ClaimPos pos=ClaimPos.at(city.dimension(),city.obeliskPos()); UUID owner=claims.putIfAbsent(pos,city.id());
            if (owner==null) setDirty();
            else if (!owner.equals(city.id())) RegnumNations.LOGGER.warn("Capital claim conflict for settlement {} at {}: preserved owner {}",city.id(),pos,owner);
        }
    }
    @Override public void save(File file,HolderLookup.Provider registries) {
        if (!isDirty()) return;
        Path target=file.toPath().toAbsolutePath();
        Path temporary=null;
        try {
            Files.createDirectories(target.getParent());
            temporary=Files.createTempFile(target.getParent(),FILE_ID,".tmp");
            CompoundTag outer=new CompoundTag();
            outer.put("data",save(new CompoundTag(),registries));
            NbtUtils.addCurrentDataVersion(outer);
            NbtIo.writeCompressed(outer,temporary);
            try (var channel=FileChannel.open(temporary,StandardOpenOption.WRITE)) { channel.force(true); }
            Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            setDirty(false);
        } catch (IOException error) {
            RegnumNations.LOGGER.error("Could not save Nations registry to {}; last good save retained",target,error);
        } finally {
            if (temporary!=null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException error) { RegnumNations.LOGGER.warn("Could not remove temporary Nations registry {}",temporary,error); }
            }
        }
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        if (unreadableData!=null) return unreadableData.copy();
        tag.putInt("Version",KingdomSchema.CURRENT);
        ListTag list=new ListTag();
        for (Kingdom k:kingdoms.values().stream().sorted(Comparator.comparing(Kingdom::id)).toList()) {
            CompoundTag e=anchor(k.id(),k.name(),k.founderId(),k.dimension(),k.capitalPos(),k.capitalObeliskId(),k.createdAt(),k.capitalStatus());
            if (retainedHeraldry.containsKey(k.id())) e.put("HeraldryRecovery",retainedHeraldry.get(k.id()).copy());
            var arms=heraldry(k.id()).toTag();
            var extensions=heraldryExtensions.get(k.id());
            if (extensions!=null) {
                for (String key:extensions.getAllKeys()) if (!arms.contains(key)) arms.put(key,extensions.get(key).copy());
                var before=extensions.getList("Charges",Tag.TAG_COMPOUND); var after=arms.getList("Charges",Tag.TAG_COMPOUND);
                for (int i=0;i<Math.min(before.size(),after.size());i++)
                    for (String key:before.getCompound(i).getAllKeys()) if (!after.getCompound(i).contains(key))
                        after.getCompound(i).put(key,before.getCompound(i).get(key).copy());
            }
            e.put("Heraldry",arms);
            e.putUUID("Ruler",k.rulerId()); e.putUUID("CapitalSettlement",k.capitalSettlementId()); e.putInt("Color",k.color()); e.putString("Government",k.government()); list.add(e);
        }
        tag.put("Kingdoms",list); list=new ListTag();
        for (Settlement s:settlements.values().stream().sorted(Comparator.comparing(Settlement::id)).toList()) {
            CompoundTag e=anchor(s.id(),s.name(),s.founderId(),s.dimension(),s.obeliskPos(),s.obeliskId(),s.createdAt(),s.status());
            e.putUUID("Owner",s.ownerId()); if (s.sovereign()!=null) e.putUUID("Sovereign",s.sovereign());
            e.putInt("Color",s.color()); e.putBoolean("LegacyAnchor",s.legacyAnchor()); list.add(e);
        }
        tag.put("Settlements",list); list=new ListTag();
        for (var claim:claims.entrySet().stream().sorted(Comparator
                .comparing((Map.Entry<ClaimPos,UUID> entry) -> entry.getKey().dimension().location().toString())
                .thenComparingInt(entry -> entry.getKey().x()).thenComparingInt(entry -> entry.getKey().z())).toList()) {
            CompoundTag e=new CompoundTag(); e.putString("Dimension",claim.getKey().dimension().location().toString());
            e.putInt("X",claim.getKey().x()); e.putInt("Z",claim.getKey().z()); e.putUUID("Settlement",claim.getValue()); list.add(e);
        }
        tag.put("Claims",list); list=new ListTag();
        for (DeletedAnchor d:deleted.values().stream().sorted(Comparator.comparing(DeletedAnchor::kingdom)).toList()) { CompoundTag e=new CompoundTag(); e.putUUID("Id",d.kingdom()); e.putString("Dimension",d.dimension().location().toString()); e.putLong("Position",d.pos().asLong()); e.putUUID("Obelisk",d.obelisk()); list.add(e); }
        tag.put("DeletedStateAnchors",list);
        if (!deletedCities.isEmpty()) {
            list=new ListTag();
            for (var entry:deletedCities.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                var anchor=entry.getValue(); var e=new CompoundTag();
                e.putUUID("Id",entry.getKey()); e.putString("Dimension",anchor.dimension().location().toString());
                e.putLong("Position",anchor.pos().asLong()); e.putUUID("Obelisk",anchor.obelisk()); list.add(e);
            }
            tag.put("DeletedCityAnchors",list);
        }
        list=new ListTag();
        for (var member:citizens.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            CompoundTag e=new CompoundTag(); e.putUUID("Player",member.getKey()); e.putUUID("Settlement",member.getValue().city());
            e.putString("Role",member.getValue().role().name()); list.add(e);
        }
        tag.put("Citizens",list); list=new ListTag();
        for (var realm:governmentRoles.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList())
            for (var role:realm.getValue().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            CompoundTag e=new CompoundTag(); e.putUUID("Kingdom",realm.getKey()); e.putUUID("Player",role.getKey()); e.putString("Role",role.getValue().name()); list.add(e);
        }
        tag.put("KingdomRoles",list); list=new ListTag();
        for (CityInvitation invitation:cityInvitations.values().stream().sorted(Comparator.comparing(CityInvitation::id)).toList()) {
            CompoundTag e=new CompoundTag(); e.putUUID("Id",invitation.id()); e.putUUID("Kingdom",invitation.kingdom());
            e.putUUID("City",invitation.city()); e.putUUID("Inviter",invitation.inviter()); e.putLong("CreatedAt",invitation.createdAt()); list.add(e);
        }
        tag.put("CityInvitations",list); tag.put("Diplomacy",diplomacy.save()); tag.put("Warfare",warfare.save());
        if (bannerSecret!=null) tag.putByteArray("BannerSecret",bannerSecret);
        tag.put("EconomyPolicies", economyPolicies.save());
        tag.put("PoliticalClaims",politicalClaims.save());
        tag.put("Governance", governance.save());
        KingdomSchema.retainExtensions(extensionSource,tag); return tag;
    }
    private static CompoundTag anchor(UUID id,KingdomName name,UUID founder,ResourceKey<Level> dim,BlockPos pos,UUID obelisk,long time,Kingdom.CapitalStatus status) {
        CompoundTag e=new CompoundTag(); e.putUUID("Id",id); e.putString("Name",name.display()); e.putUUID("Founder",founder);
        e.putString("Dimension",dim.location().toString()); e.putLong("Position",pos.asLong()); e.putUUID("Obelisk",obelisk); e.putLong("CreatedAt",time); e.putString("CapitalStatus",status.name()); return e;
    }
    private static ListTag list(CompoundTag tag,String key) {
        if (!tag.contains(key,Tag.TAG_LIST)) throw new IllegalArgumentException("Missing list "+key);
        ListTag list=tag.getList(key,Tag.TAG_COMPOUND);
        if (list.size()!=((ListTag)tag.get(key)).size()) throw new IllegalArgumentException("Invalid list "+key); return list;
    }
    private static ResourceKey<Level> dimension(CompoundTag e) { return ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(e.getString("Dimension"))); }
    private static Kingdom.CapitalStatus status(CompoundTag e) {
        if (!e.contains("Position",Tag.TAG_LONG)||!e.contains("CreatedAt",Tag.TAG_LONG)) throw new IllegalArgumentException("Missing anchor");
        var status=Kingdom.CapitalStatus.valueOf(e.getString("CapitalStatus")); return status==Kingdom.CapitalStatus.PRESENT?Kingdom.CapitalStatus.UNRESOLVED:status;
    }
    static KingdomSavedData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new KingdomSavedData(); CompoundTag original=tag;
        try {
            int version=tag.getInt("Version");
            tag=KingdomSchema.migrate(tag); data.extensionSource=original.copy();
            List<Kingdom> parsed=new ArrayList<>();
            for (Tag entry:list(tag,"Kingdoms")) {
                CompoundTag e=(CompoundTag)entry; UUID id=e.getUUID("Id");
                if (e.contains("Color")&&!e.contains("Color",Tag.TAG_INT)||e.contains("Government")&&!e.contains("Government",Tag.TAG_STRING)) throw new IllegalArgumentException("Malformed political fields");
                parsed.add(new Kingdom(id,new KingdomName(e.getString("Name")),e.getUUID("Founder"),dimension(e),BlockPos.of(e.getLong("Position")),e.getUUID("Obelisk"),e.getLong("CreatedAt"),status(e),
                        version>=3?e.getUUID("CapitalSettlement"):id,e.contains("Color",Tag.TAG_INT)?e.getInt("Color"):PoliticalColors.fallback(id),e.contains("Government",Tag.TAG_STRING)?e.getString("Government"):"unspecified",e.getUUID("Ruler")));
            }
            for (Kingdom k:parsed.stream().sorted(order()).toList()) {
                if (data.kingdoms.containsKey(k.id())||k.id().equals(k.capitalObeliskId())||data.names.containsKey(k.name().key())
                        ||data.obelisks.containsKey(k.capitalObeliskId())||data.capitals.containsKey(GlobalPos.of(k.dimension(),k.capitalPos()))) throw new IllegalArgumentException("Duplicate kingdom identity/name/anchor");
                data.index(k);
            }
            for (Tag entry:list(tag,"Kingdoms")) {
                var e=(CompoundTag)entry; UUID id=e.getUUID("Id");
                if (e.contains("HeraldryRecovery")) data.retainedHeraldry.put(id,e.get("HeraldryRecovery").copy());
                if (e.contains("Heraldry")) {
                    try {
                        if (!(e.get("Heraldry") instanceof CompoundTag arms)) throw new IllegalArgumentException("Malformed heraldry");
                        data.heraldry.put(id,Heraldry.fromTag(arms)); data.heraldryExtensions.put(id,arms.copy());
                    } catch (RuntimeException invalid) {
                        Tag rejected=e.get("Heraldry").copy();
                        Tag previous=data.retainedHeraldry.get(id);
                        if (previous!=null) {
                            // Recovery is opaque NBT. Keep both originals, even when their types differ.
                            var history=new CompoundTag(); history.put("Previous",previous.copy()); history.put("Rejected",rejected);
                            rejected=history;
                        }
                        data.retainedHeraldry.put(id,rejected); data.setDirty();
                        RegnumNations.LOGGER.warn("Recovered invalid heraldry for kingdom {}; original retained",id);
                    }
                }
            }
            if (tag.contains("BannerSecret")) {
                if (!tag.contains("BannerSecret",Tag.TAG_BYTE_ARRAY)||tag.getByteArray("BannerSecret").length!=32)
                    throw new IllegalArgumentException("Malformed banner signing key");
                data.bannerSecret=tag.getByteArray("BannerSecret").clone();
            }
            if (version<3) {
                for (Kingdom k:parsed) data.settlements.put(k.id(),legacyCity(k));
            } else {
                Set<UUID> anchorIds=new HashSet<>(); Set<GlobalPos> positions=new HashSet<>();
                for (Tag entry:list(tag,"Settlements")) {
                    CompoundTag e=(CompoundTag)entry; UUID id=e.getUUID("Id");
                    if (e.contains("Sovereign")&&!e.hasUUID("Sovereign")||e.contains("Color")&&!e.contains("Color",Tag.TAG_INT)
                            ||!e.contains("LegacyAnchor",Tag.TAG_BYTE)) throw new IllegalArgumentException("Malformed settlement fields");
                    Settlement s=new Settlement(id,new KingdomName(e.getString("Name")),e.getUUID("Founder"),e.getUUID("Owner"),dimension(e),BlockPos.of(e.getLong("Position")),e.getUUID("Obelisk"),e.getLong("CreatedAt"),status(e),e.hasUUID("Sovereign")?e.getUUID("Sovereign"):null,
                            e.contains("Color",Tag.TAG_INT)?e.getInt("Color"):PoliticalColors.fallback(id),e.getBoolean("LegacyAnchor"));
                    if (data.settlements.containsKey(id)||id.equals(s.obeliskId())||!anchorIds.add(s.obeliskId())||!positions.add(GlobalPos.of(s.dimension(),s.obeliskPos()))) throw new IllegalArgumentException("Invalid settlement identity");
                    data.settlements.put(id,s);
                }
                for (Kingdom k:parsed) {
                    Settlement capital=data.settlement(k.capitalSettlementId());
                    if (capital==null||!k.id().equals(capital.sovereign()))
                        throw new IllegalArgumentException("Invalid capital settlement "+k.capitalSettlementId()+" for kingdom "+k.id());
                }
                for (Tag entry:list(tag,"DeletedStateAnchors")) {
                    CompoundTag e=(CompoundTag)entry; UUID id=e.getUUID("Id");
                    if (data.kingdoms.containsKey(id)||data.deleted.containsKey(id)||!e.contains("Position",Tag.TAG_LONG)) throw new IllegalArgumentException("Invalid deletion tombstone");
                    data.deleted.put(id,new DeletedAnchor(id,dimension(e),BlockPos.of(e.getLong("Position")),e.getUUID("Obelisk")));
                }
            }
            if (tag.contains("DeletedCityAnchors")) for (Tag entry:list(tag,"DeletedCityAnchors")) {
                var e=(CompoundTag)entry; UUID id=e.getUUID("Id");
                if (data.settlements.containsKey(id)||!e.contains("Position",Tag.TAG_LONG)
                        ||data.deletedCities.putIfAbsent(id,new DeletedCityAnchor(dimension(e),BlockPos.of(e.getLong("Position")),e.getUUID("Obelisk")))!=null)
                    throw new IllegalArgumentException("Invalid city deletion tombstone for "+id);
            }
            if (version>=2) for (Tag entry:list(tag,"Claims")) {
                CompoundTag e=(CompoundTag)entry;
                if (!e.contains("X",Tag.TAG_INT)||!e.contains("Z",Tag.TAG_INT)) throw new IllegalArgumentException("Missing claim position");
                UUID owner=e.getUUID(version>=3?"Settlement":"Kingdom"); ClaimPos pos=new ClaimPos(dimension(e),e.getInt("X"),e.getInt("Z"));
                if (!data.settlements.containsKey(owner)||data.claims.putIfAbsent(pos,owner)!=null) throw new IllegalArgumentException("Unknown owner "+owner+" or duplicate claim at "+pos);
            }
            if (version>=4||tag.contains("Citizens")) for (Tag entry:list(tag,"Citizens")) {
                CompoundTag e=(CompoundTag)entry; UUID player=e.getUUID("Player"), city=e.getUUID("Settlement");
                CityRole role=CityRole.CITIZEN;
                if (version>=5||e.contains("Role")) {
                    if (!e.contains("Role",Tag.TAG_STRING)) throw new IllegalArgumentException("Missing or malformed citizen role");
                    role=CityRole.valueOf(e.getString("Role"));
                }
                if (role==CityRole.OWNER||!data.settlements.containsKey(city)||data.byOwner(player)!=null
                        ||data.citizens.putIfAbsent(player,new Membership(city,role))!=null)
                    throw new IllegalArgumentException("Conflicting or orphaned citizen "+player+" for settlement "+city);
            }
            data.setDirty(data.isDirty()||version<KingdomSchema.CURRENT||!tag.equals(original)); data.repairAffiliations();
            if (version<3) data.reconcileCapitals();
            data.rebuildClaimIndex();
            {
                for (Tag entry:list(tag,"KingdomRoles")) {
                    CompoundTag e=(CompoundTag)entry; UUID kingdom=e.getUUID("Kingdom"),player=e.getUUID("Player");
                    KingdomRole role=KingdomRole.valueOf(e.getString("Role"));
                    if (role==KingdomRole.RULER||role==KingdomRole.MEMBER||data.byId(kingdom)!=null&&data.byId(kingdom).rulerId().equals(player)
                            ||data.governmentRoles.computeIfAbsent(kingdom,key -> new HashMap<>()).putIfAbsent(player,role)!=null)
                        throw new IllegalArgumentException("Conflicting kingdom role");
                }
                Set<String> pairs=new HashSet<>();
                for (Tag entry:list(tag,"CityInvitations")) {
                    CompoundTag e=(CompoundTag)entry;
                    CityInvitation invitation=new CityInvitation(e.getUUID("Id"),e.getUUID("Kingdom"),e.getUUID("City"),e.getUUID("Inviter"),e.getLong("CreatedAt"));
                    if (!e.contains("CreatedAt",Tag.TAG_LONG)||!pairs.add(invitation.kingdom()+":"+invitation.city())||data.cityInvitations.putIfAbsent(invitation.id(),invitation)!=null)
                        throw new IllegalArgumentException("Malformed/duplicate city invitation");
                }
                if (version >= 11 || tag.contains("Governance")) data.governance.load(tag.getCompound("Governance"));
                else if (parsed.stream().anyMatch(state -> !state.government().equals("monarchy"))) throw new IllegalArgumentException("Missing constitution");
                var before=data.governmentRoles.toString(); data.pruneGovernment();
                if (!before.equals(data.governmentRoles.toString())) data.setDirty();
            }
            if (data.diplomacy.load(tag.get("Diplomacy"),data)) data.setDirty();
            data.warfare.load(tag.get("Warfare"));
            data.economyPolicies.load(tag.get("EconomyPolicies"), data);
            data.politicalClaims.load(tag.get("PoliticalClaims"));
            var owners=data.settlements.values().stream().collect(java.util.stream.Collectors.groupingBy(Settlement::ownerId,java.util.stream.Collectors.counting()));
            owners.forEach((owner,count) -> { if (count>1) RegnumNations.LOGGER.warn("Historical multiple domains for owner {}: {} records retained; claim management requires repair",owner,count); });
        } catch (RuntimeException exception) {
            data=new KingdomSavedData(); data.unreadableData=original.copy();
            RegnumNations.LOGGER.error("Kingdom data is invalid; mutations disabled to preserve original NBT",exception);
        }
        // Loading repairs establish the baseline; they are not live political mutations.
        data.pendingRoleChanges.clear();
        return data;
    }

    /** Missing political affiliation cannot invalidate an otherwise valid private domain. */
    private void repairAffiliations() {
        settlements.replaceAll((id,city) -> {
            UUID sovereign=city.sovereign();
            if (sovereign==null||kingdoms.containsKey(sovereign)) return city;
            // A legacy member may have joined a different state; only the original shared ID proves its anchor.
            if (city.legacyAnchor()&&city.id().equals(sovereign)) deleted.putIfAbsent(sovereign,
                    new DeletedAnchor(sovereign,city.dimension(),city.obeliskPos(),city.obeliskId()));
            RegnumNations.LOGGER.warn("Detached settlement {} from absent kingdom {}; ownership and claims preserved",id,sovereign);
            setDirty();
            return city.withSovereign(null);
        });
    }
}
