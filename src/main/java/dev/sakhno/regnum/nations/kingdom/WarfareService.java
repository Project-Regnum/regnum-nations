package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.chat.ChatUi;
import dev.sakhno.regnum.nations.block.CityObeliskBlockEntity;
import dev.sakhno.regnum.nations.block.KingdomObeliskBlockEntity;
import dev.sakhno.regnum.nations.networking.WarfarePayloads.*;
import dev.sakhno.regnum.nations.networking.InterstatePayloads;
import dev.sakhno.regnum.nations.kingdom.WarfareData.*;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static dev.sakhno.regnum.nations.kingdom.KingdomPermission.*;

/** Server-thread authority. Only active objective areas are queried, once per server second. */
public final class WarfareService {
    private final KingdomService kingdoms;
    private final KingdomSavedData data;
    private final Map<UUID,ServerBossEvent> bars=new HashMap<>();
    private final Map<UUID,Presence> presence=new HashMap<>();
    private record Presence(List<ServerPlayer> attackers,List<ServerPlayer> defenders,List<ServerPlayer> viewers) { }
    private long nextStep;
    WarfareService(KingdomService kingdoms) {
        this.kingdoms=kingdoms; data=kingdoms.data();
        nextStep=kingdoms.server().overworld().getGameTime()+20;
        // A restart interrupts a continuous defense hold, but retains all capture progress.
        for (var r:data.warfare.activeRecords()) if (r.defenseProgress()>0)
            store(r.update(r.state(),r.readyAt(),r.endsAt(),0,r.progress(),0,r.breached()));
    }
    private static final class Failure extends Exception {
        final String key;
        Failure(String key) { this(key,false); }
        Failure(String key,boolean translated) { this.key=translated?key:"warfare.regnum-nations."+key; }
    }
    private void requireAvailable() throws FoundingException,Failure {
        data.requireAvailable(); if (!data.diplomacy.available()||!data.warfare.available()) throw new Failure("unavailable");
    }
    private KingdomSavedData.Polity actor(ServerPlayer player,UUID expected,KingdomPermission permission) throws FoundingException,Failure {
        kingdoms.validatePlayer(player); requireAvailable();
        var own=data.playerPolity(player.getUUID());
        if (own==null||!own.id().equals(expected)||!data.polityAllows(own.id(),player.getUUID(),permission)) throw new Failure("permission");
        return own;
    }
    private DiplomacyData.War war(UUID attacker,UUID defender) {
        if (attacker==null||defender==null||attacker.equals(defender)) return null;
        var pair=data.diplomacy.get(new DiplomacyData.Pair(attacker,defender)); return pair==null?null:pair.war();
    }
    public Snapshot handle(ServerPlayer player,Request request) {
        String result=""; boolean success=false;
        try {
            requireAvailable(); reconcile();
            if (request.action()!=Action.VIEW) { act(player,request); result="warfare.regnum-nations.updated"; success=true; }
            return view(player,request,result,success);
        } catch (FoundingException e) { result=e.translationKey(); }
        catch (Failure e) { result=e.key; }
        try { return view(player,request,result,false); }
        catch (FoundingException|Failure e) { return error(request.sequence(),result); }
    }
    public static Snapshot error(int sequence,String key) { return new Snapshot(sequence,null,Tab.WARS,0,0,List.of(),Set.of(),key,false); }
    private void act(ServerPlayer player,Request request) throws FoundingException,Failure {
        KingdomPermission permission=switch (request.action()) {
            case DECLARE_SIEGE, WITHDRAW -> DECLARE_SIEGE;
            case PEACE_OBJECTIVE, OFFER_CESSION, OFFER_INDEPENDENCE, ACCEPT_PEACE, REJECT_PEACE, CANCEL_PEACE, OFFER_WHITE_PEACE, CAPITULATE, OFFER_WAIVER, OFFER_BATCH_CESSION -> NEGOTIATE_PEACE;
            case DECLARE_CONQUEST, DECLARE_RECOVERY, DECLARE_LIBERATION -> DECLARE_WAR;
            default -> MANAGE_WAR_OBJECTIVES;
        };
        var own=actor(player,request.kingdom(),permission); long now=System.currentTimeMillis();
        switch (request.action()) {
            case DECLARE_CONQUEST, DECLARE_RECOVERY, DECLARE_LIBERATION -> {
                declareWithObjective(player,own.id(),request,now);
                return;
            }
            case OFFER_CESSION, OFFER_INDEPENDENCE, ACCEPT_PEACE, REJECT_PEACE, CANCEL_PEACE, OFFER_WHITE_PEACE, CAPITULATE, OFFER_WAIVER, OFFER_BATCH_CESSION -> {
                negotiate(player,own.id(),request);
                return;
            }
            default -> { }
        }
        if (request.action()==Action.CAPTURE_OBJECTIVE||request.action()==Action.DEFEND_OBJECTIVE||request.action()==Action.PEACE_OBJECTIVE) {
            if (!data.polityAllows(own.id(),player.getUUID(),MANAGE_WAR_OBJECTIVES)) throw new Failure("permission");
            Settlement city=data.settlement(request.city());
            if (city==null||(data.warfare.active(city.id())!=null||data.warfare.occupation(city.id())!=null)
                    ||!Objects.equals(data.warfare.cityRevision(city.id()),request.revision())) throw new Failure("stale");
            boolean defense=request.action()==Action.DEFEND_OBJECTIVE;
            UUID attacker=defense?opponent(own.id(),request.war()):own.id(),defender=legalPolity(city);
            if (defense&&!own.id().equals(defender)||!defense&&own.id().equals(defender)) throw new Failure("target");
            var war=war(attacker,defender);
            if (war==null||!war.id().equals(request.war())) throw new Failure("war_required");
            if (data.warfare.unsettledCount()>=WarfareConfig.MAX_ACTIVE) throw new Failure("limit");
            Objective objective=defense?Objective.DEFEND_CITY:request.action()==Action.PEACE_OBJECTIVE?Objective.NEGOTIATED_PEACE:city.sovereign()==null?Objective.SUBJUGATE_CITY:Objective.CAPTURE_CITY;
            var record=new ObjectiveRecord(UUID.randomUUID(),UUID.randomUUID(),war.id(),attacker,defender,city.id(),city.ownerId(),city.obeliskId(),city.dimension().location().toString(),city.obeliskPos(),
                    objective,State.PLANNED,now,0,0,0,0,WarfareConfig.captureSeconds,WarfareConfig.defenseSeconds,0,false);
            if (!cityValid(record)) throw new Failure("target");
            store(record); notify(record,"objective"); KingdomManagementServer.invalidate(kingdoms.server()); return;
        }
        var record=data.warfare.get(request.objective());
        if (record==null||record.completed()||!Objects.equals(record.revision(),request.revision())
                ||!Objects.equals(record.city(),request.city())||!Objects.equals(record.war(),request.war())) throw new Failure("stale");
        switch (request.action()) {
            case DECLARE_SIEGE -> {
                if (!record.attacker().equals(own.id())) throw new Failure("permission");
                if (record.state()!=State.PLANNED||record.objective()==Objective.NEGOTIATED_PEACE) throw new Failure("target");
                if (!valid(record)||!obelisk(record).equals("present")) throw new Failure("obelisk_required");
                if (now<data.warfare.retryAt(record.city())) throw new Failure("cooldown");
                long ready=WarfareConfig.schedule.nextStart(now);
                var scheduled=record.update(State.PREPARING,ready,ready+1000L*WarfareConfig.schedule.durationSeconds(),0,0,0,false);
                store(scheduled);
                notify(scheduled,"declared");
                KingdomManagementServer.invalidate(kingdoms.server());
            }
            case WITHDRAW -> {
                if (!record.attacker().equals(own.id())||!record.siege()) throw new Failure("permission");
                finish(record,State.DEFENDER_VICTORY);
            }
            case CANCEL_OBJECTIVE -> {
                // Governments may withdraw their own plans. Only an administrator cancels a live siege.
                boolean ownPlan=record.objective()==Objective.DEFEND_CITY?record.defender().equals(own.id()):record.attacker().equals(own.id());
                if (!ownPlan||record.state()!=State.PLANNED) throw new Failure("permission");
                finish(record,State.CANCELLED);
            }
            default -> throw new Failure("target");
        }
    }
    private void declareWithObjective(ServerPlayer player,UUID actor,Request request,long now) throws FoundingException,Failure {
        var city=data.settlement(request.city());
        if (city==null||actor.equals(legalPolity(city))||!legalPolity(city).equals(request.war())
                ||data.warfare.active(city.id())!=null||data.warfare.occupation(city.id())!=null) throw new Failure("target");
        if (data.warfare.unsettledCount()>=WarfareConfig.MAX_ACTIVE) throw new Failure("limit");
        if (now<data.warfare.retryAt(city.id())) throw new Failure("cooldown");
        if (!city.id().equals(data.claimOwner(ClaimPos.at(city.dimension(),city.obeliskPos())))) throw new Failure("target");
        if (request.action()==Action.DECLARE_LIBERATION) data.validatePeaceTransfer(city,null);
        if (request.action()==Action.DECLARE_RECOVERY||city.sovereign()==null) data.validatePeaceTransfer(city,actor);
        Objective objective=switch (request.action()) {
            case DECLARE_LIBERATION -> Objective.LIBERATE_CITY;
            case DECLARE_RECOVERY -> Objective.RECOVER_TERRITORY;
            default -> city.sovereign()==null?Objective.SUBJUGATE_CITY:Objective.CAPTURE_CITY;
        };
        if (objective==Objective.RECOVER_TERRITORY&&!data.politicalClaims.targetsCity(actor,city.id(),now)) throw new Failure("claim_required");
        try {
            kingdoms.diplomacy().act(player,new InterstatePayloads.Request(request.sequence(),InterstatePayloads.Action.DECLARE_WAR,
                    InterstatePayloads.Tab.KINGDOMS,0,actor,legalPolity(city),request.revision(),null),null,false,war ->
                    store(new ObjectiveRecord(UUID.randomUUID(),UUID.randomUUID(),war.id(),actor,legalPolity(city),city.id(),city.ownerId(),
                            city.obeliskId(),city.dimension().location().toString(),city.obeliskPos(),objective,State.PLANNED,
                            now,0,0,0,0,WarfareConfig.captureSeconds,WarfareConfig.defenseSeconds,0,false)));
        } catch (DiplomacyService.Failure error) {
            throw new Failure(error.translationKey(),true);
        }
        notify(data.warfare.active(city.id()),"objective");
    }

    private void negotiate(ServerPlayer player,UUID own,Request request) throws FoundingException,Failure {
        UUID other=opponent(own,request.war());
        if (other==null) throw new Failure("war_required");
        var pair=new DiplomacyData.Pair(own,other);
        var current=data.diplomacy.get(pair);
        var invitation=current.invitation();
        if (request.action()==Action.CAPITULATE) {
            var occupation=requireOccupation(request);
            try {
                kingdoms.diplomacy().capitulate(player,pair,request.war(),new PeaceTerms(occupation.id(),SettlementTerm.CEDE_CITY,WarfareConfig.truceSeconds));
            } catch (DiplomacyService.Failure error) { throw new Failure(error.translationKey(),true); }
            return;
        }
        PeaceTerms terms=null;
        var action=switch (request.action()) {
            case ACCEPT_PEACE -> InterstatePayloads.Action.ACCEPT;
            case REJECT_PEACE -> InterstatePayloads.Action.REJECT;
            case CANCEL_PEACE -> InterstatePayloads.Action.CANCEL;
            default -> InterstatePayloads.Action.PROPOSE_PEACE;
        };
        if (action==InterstatePayloads.Action.PROPOSE_PEACE) {
            if (invitation!=null) throw new Failure("peace_pending");
            if (request.action()==Action.OFFER_BATCH_CESSION) {
                var cities=cessions(current.war().id());
                if (cities.size()<2||!current.revision().equals(request.revision())
                        ||!cessionRevision(cities).equals(request.objective())) throw new Failure("stale");
                var ids=cities.stream().map(ObjectiveRecord::id).toList();
                terms=new PeaceTerms(ids.getFirst(),SettlementTerm.CEDE_CITY,WarfareConfig.truceSeconds,ids.subList(1,ids.size()));
            } else if (request.action()==Action.OFFER_WAIVER) {
                var claim=data.politicalClaims.demand(request.objective());
                if (claim==null||!claim.city().equals(request.city())||!claim.id().equals(request.revision())) throw new Failure("stale");
                terms=new PeaceTerms(claim.id(),SettlementTerm.WAIVE_CLAIM,WarfareConfig.truceSeconds);
            } else if (request.action()!=Action.OFFER_WHITE_PEACE) {
                var occupied=requireOccupation(request);
                terms=new PeaceTerms(occupied.id(),request.action()==Action.OFFER_CESSION?SettlementTerm.CEDE_CITY: SettlementTerm.INDEPENDENCE,WarfareConfig.truceSeconds);
            } else if (!Objects.equals(current.revision(),request.revision())) throw new Failure("stale");
        } else if (invitation==null||invitation.type()!=DiplomacyData.ProposalType.PEACE
                ||!invitation.id().equals(request.objective())||!current.revision().equals(request.revision())) throw new Failure("stale");
        try {
            kingdoms.diplomacy().act(player,new InterstatePayloads.Request(request.sequence(),
                    action,InterstatePayloads.Tab.KINGDOMS,0,own,other,current.revision(),
                    invitation==null?null:invitation.id()),terms,true);
        } catch (DiplomacyService.Failure error) {
            throw new Failure(error.translationKey(),true);
        }
    }

    private ObjectiveRecord requireOccupation(Request request) throws Failure {
        var occupation=data.warfare.occupation(request.city());
        if (occupation==null||!occupation.war().equals(request.war())||!occupation.id().equals(request.objective())
                ||!occupation.revision().equals(request.revision())) throw new Failure("stale");
        return occupation;
    }

    record Transfer(Settlement city,UUID recipient) { }

    List<Transfer> validatePeaceTerms(DiplomacyData.Pair parties,DiplomacyData.War war,UUID sender,PeaceTerms terms) throws FoundingException,DiplomacyService.Failure {
        if (terms.term()==SettlementTerm.WAIVE_CLAIM) {
            var claim=data.politicalClaims.demand(terms.objective());
            if (war==null||claim==null||!claim.claimant().equals(sender)||!parties.contains(claim.owner())
                    ||claim.expiresAt()!=0&&claim.expiresAt()<=System.currentTimeMillis()) throw new DiplomacyService.Failure("stale");
            return List.of();
        }
        if (war==null) throw new DiplomacyService.Failure("stale");
        var transfers=new ArrayList<Transfer>();
        for (UUID id:terms.objectives()) {
            var result=data.warfare.get(id);
            if (result==null||!result.war().equals(war.id())||data.warfare.occupation(result.city())!=result||!cityValid(result))
                throw new DiplomacyService.Failure("stale");
            if (result.objective()==Objective.LIBERATE_CITY&&terms.term()!=SettlementTerm.INDEPENDENCE)
                throw new DiplomacyService.Failure("conflict");
            var city=data.settlement(result.city());
            UUID recipient=terms.term()==SettlementTerm.CEDE_CITY?result.attacker():null;
            data.validatePeaceTransfer(city,recipient,war.id());
            transfers.add(new Transfer(city,recipient));
        }
        return transfers;
    }

    private List<ObjectiveRecord> cessions(UUID war) {
        var result=new ArrayList<ObjectiveRecord>();
        for (var occupation:data.warfare.occupations()) {
            if (!war.equals(occupation.war())||occupation.objective()==Objective.LIBERATE_CITY||!cityValid(occupation)) continue;
            try {
                data.validatePeaceTransfer(data.settlement(occupation.city()),occupation.attacker(),war);
                result.add(occupation);
            } catch (FoundingException ignored) { /* Capital and leadership restrictions remain visible in Occupation. */ }
        }
        result.sort(Comparator.comparing(ObjectiveRecord::id));
        return result;
    }

    private static UUID cessionRevision(List<ObjectiveRecord> occupations) {
        String stamps=occupations.stream().map(r -> r.id()+":"+r.revision()).collect(java.util.stream.Collectors.joining(","));
        return UUID.nameUUIDFromBytes(stamps.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private List<CityTransfer> transferNames(List<ObjectiveRecord> occupations) {
        return occupations.stream().map(r -> new CityTransfer(cityName(r.city()),kingdomName(r.attacker()))).toList();
    }
    private UUID opponent(UUID kingdom,UUID warId) {
        for (var item:data.diplomacy.entries().entrySet()) if (item.getKey().contains(kingdom)&&item.getValue().war()!=null&&item.getValue().war().id().equals(warId))
            return item.getKey().first().equals(kingdom)?item.getKey().second():item.getKey().first();
        return null;
    }
    private static UUID legalPolity(Settlement city) { return city.sovereign()==null?city.id():city.sovereign(); }
    private boolean cityValid(ObjectiveRecord r) {
        Settlement city=data.settlement(r.city());
        return city!=null&&data.polity(r.attacker())!=null&&data.polity(r.defender())!=null&&r.defender().equals(legalPolity(city))
                &&r.owner().equals(city.ownerId())&&r.obelisk().equals(city.obeliskId())&&r.pos().equals(city.obeliskPos())
                &&r.dimension().equals(city.dimension().location().toString())
                &&city.id().equals(data.claimOwner(ClaimPos.at(city.dimension(),city.obeliskPos())));
    }
    private boolean valid(ObjectiveRecord r) {
        var war=war(r.attacker(),r.defender()); return cityValid(r)&&war!=null&&war.id().equals(r.war());
    }
    /** Called on diplomacy transitions, startup, and before requests; terminal results never run twice. */
    public void reconcile() {
        if (!data.available()||!data.warfare.available()||!data.diplomacy.available()) { clearBars(); return; }
        for (var r:data.warfare.occupations()) if (!valid(r)) {
            data.warfare.clearOccupation(r.city());
            data.setDirty();
        }
        for (var r:data.warfare.activeRecords()) {
            if (!cityValid(r)) finish(r,State.INVALID);
            else if (!valid(r)) finish(r,State.WAR_ENDED);
        }
    }
    void peace(UUID war) {
        if (!data.available()||!data.warfare.available()) return;
        data.warfare.clearOccupations(war); data.setDirty();
        for (var r:data.warfare.activeRecords()) if (r.war().equals(war))
            finish(r,r.objective()==Objective.NEGOTIATED_PEACE&&cityValid(r)?State.PEACE:State.WAR_ENDED);
    }
    private void store(ObjectiveRecord record) { data.warfare.put(record); data.setDirty(); }
    private void finish(ObjectiveRecord record,State outcome) {
        var current=data.warfare.get(record.id()); if (current==null||current.completed()) return;
        var done=current.update(outcome,current.readyAt(),current.endsAt(),Math.max(current.startedAt(),System.currentTimeMillis()),current.progress(),current.defenseProgress(),current.breached());
        data.warfare.recordOutcome(done); data.setDirty(); var bar=bars.remove(record.id()); if (bar!=null) bar.removeAllPlayers(); presence.remove(record.id()); notify(done,"resolved");
        KingdomManagementServer.invalidate(kingdoms.server());
    }
    void cancel(UUID id) throws FoundingException {
        data.requireAvailable(); var record=data.warfare.get(id);
        if (record==null||record.completed()) throw new FoundingException(FoundingException.Reason.CITY_MISSING);
        finish(record,State.CANCELLED);
    }
    private void clearBars() { bars.values().forEach(ServerBossEvent::removeAllPlayers); bars.clear(); presence.clear(); }
    void disconnect(ServerPlayer player) { bars.values().forEach(bar -> bar.removePlayer(player)); presence.clear(); }
    public boolean blocksRelocation(UUID city) { var r=data.warfare.active(city); return !data.warfare.available()||r!=null||data.warfare.occupation(city)!=null; }
    private ServerLevel level(ObjectiveRecord r) {
        Settlement city=data.settlement(r.city()); return city==null?null:kingdoms.server().getLevel(city.dimension());
    }
    private String obelisk(ObjectiveRecord r) {
        ServerLevel level=level(r); if (level==null) return "missing";
        var chunk=level.getChunkSource().getChunkNow(r.pos().getX()>>4,r.pos().getZ()>>4); if (chunk==null) return "unloaded";
        if (!(chunk.getBlockEntity(r.pos()) instanceof KingdomObeliskBlockEntity block)||block.isRemoved()||!r.obelisk().equals(block.getObeliskId())) return "missing";
        Settlement city=data.settlement(r.city());
        if (city==null) return "missing";
        kingdoms.cleanDeletedBinding(level,r.pos(),block);
        if (city.legacyAnchor()) {
            var capital=data.atCapital(city.dimension(),city.obeliskPos());
            return !(block instanceof CityObeliskBlockEntity)&&(capital==null?block.getKingdomId()==null:KingdomSavedData.sharesAnchor(city,capital)&&capital.id().equals(block.getKingdomId()))?"present":"missing";
        }
        return block instanceof CityObeliskBlockEntity&&city.id().equals(block.getKingdomId())?"present":"missing";
    }
    /** Only live server-side presence with valid spatial access counts. */
    private Presence sample(ObjectiveRecord r, boolean accessible) {
        ServerLevel level=level(r); if (level==null) return new Presence(List.of(),List.of(),List.of());
        var nearby=level.getEntitiesOfClass(ServerPlayer.class,new AABB(r.pos()).inflate(WarfareConfig.AREA_RADIUS),p -> p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&PoliticalSession.allows(p));
        List<ServerPlayer> attackers=new ArrayList<>(),defenders=new ArrayList<>(),viewers=new ArrayList<>();
        for (var p:nearby) {
            try {
                var own=data.playerPolity(p.getUUID()); if (own==null) continue;
                boolean attack=own.id().equals(r.attacker()),defend=own.id().equals(r.defender()); if (!attack&&!defend) continue;
                viewers.add(p);
                if (p.isCreative()) continue;
                boolean eligible=accessible?SiegeZone.canParticipate(level,r.pos(),p):SiegeZone.canParticipatePerimeter(r.pos(),p);
                if (!eligible) continue;
                (attack?attackers:defenders).add(p);
            } catch (FoundingException ignored) { /* Ambiguous membership never grants participation. */ }
        }
        return new Presence(List.copyOf(attackers),List.copyOf(defenders),List.copyOf(viewers));
    }
    void step() {
        long tick=kingdoms.server().overworld().getGameTime(); if (tick<nextStep) return; nextStep=tick+20;
        reconcile(); if (!data.available()||!data.warfare.available()||!data.diplomacy.available()) return;
        long now=System.currentTimeMillis();
        for (var original:data.warfare.activeRecords()) if (original.siege()) {
            var r=original;
            if (now>=r.endsAt()) { finish(r,State.TIMEOUT); continue; }
            String anchor=obelisk(r);
            if (anchor.equals("missing")) { finish(r,State.INVALID); continue; }
            if (r.state()==State.PREPARING&&now>=r.readyAt()) {
                r=r.update(State.ACTIVE,r.readyAt(),r.endsAt(),0,r.progress(),0,r.breached()); store(r); notify(r,"active"); KingdomManagementServer.invalidate(kingdoms.server());
            }
            ServerLevel level=level(r);
            boolean accessible=!anchor.equals("present")||level==null||SiegeZone.isObeliskAccessible(level,r.pos());
            String status=anchor.equals("present")&&!accessible?"obstructed":anchor;
            Presence current=sample(r,accessible); presence.put(r.id(),current);
            if (anchor.equals("unloaded")&&r.defenseProgress()>0) {
                r=r.update(r.state(),r.readyAt(),r.endsAt(),0,r.progress(),0,r.breached()); store(r);
            }
            if (r.state()==State.ACTIVE&&original.state()==State.ACTIVE&&anchor.equals("present")) {
                int progress=r.progress(),defense=0; boolean breached=r.breached();
                if (!current.attackers().isEmpty()&&current.defenders().isEmpty()) { progress=Math.min(r.captureSeconds(),progress+1); breached=true; }
                else if (current.attackers().isEmpty()&&!current.defenders().isEmpty()&&accessible) {
                    progress=Math.max(0,progress-1); if (breached&&progress==0) defense=Math.min(r.defenseSeconds(),r.defenseProgress()+1);
                }
                if (progress!=r.progress()||defense!=r.defenseProgress()||breached!=r.breached()) {
                    r=r.update(r.state(),r.readyAt(),r.endsAt(),0,progress,defense,breached); store(r);
                }
                if (progress>=r.captureSeconds()) { finish(r,State.ATTACKER_VICTORY); continue; }
                if (defense>=r.defenseSeconds()) { finish(r,State.DEFENDER_VICTORY); continue; }
            }
            updateBar(r,current,now,status);
        }
    }
    private void updateBar(ObjectiveRecord r,Presence p,long now,String anchor) {
        var bar=bars.computeIfAbsent(r.id(),id -> new ServerBossEvent(text("title"),BossEvent.BossBarColor.RED,BossEvent.BossBarOverlay.PROGRESS));
        boolean preparing=r.state()==State.PREPARING;
        Component control=!p.attackers().isEmpty()&&!p.defenders().isEmpty()?text("control_contested")
                :!p.attackers().isEmpty()?text("control_attacker"):!p.defenders().isEmpty()?text("control_defender"):text("control_empty");
        Component status=preparing||(!anchor.equals("present")&&!anchor.equals("obstructed"))?text("obelisk."+anchor)
                :anchor.equals("obstructed")?text("obelisk.obstructed").copy().append(" · ").append(control):control;
        bar.setName(text(preparing?"boss_preparation":"boss_active",cityName(r.city()),preparing?seconds(r.readyAt(),now):r.progress(),
                r.captureSeconds(),status));
        bar.setProgress((float)r.progress()/r.captureSeconds());
        for (var player:List.copyOf(bar.getPlayers())) if (!p.viewers().contains(player)) bar.removePlayer(player);
        for (var player:p.viewers()) bar.addPlayer(player);
    }
    private void notify(ObjectiveRecord r,String event) {
        Component message=ChatUi.text("warfare.regnum-nations.notification."+event,kingdomName(r.attacker()),kingdomName(r.defender()),cityName(r.city()),
                text("state."+r.state().name().toLowerCase(Locale.ROOT)),java.time.Instant.ofEpochMilli(r.readyAt()).toString());
        Set<UUID> members=new HashSet<>(data.polityMembers(r.attacker())); members.addAll(data.polityMembers(r.defender()));
        // Membership UUID lookup only, never a repeating full-server player scan.
        for (UUID id:members) { var player=kingdoms.server().getPlayerList().getPlayer(id); if (player!=null) ChatUi.notify(player, message,false); }
    }
    private String kingdomName(UUID id) { var k=data.polity(id); return k==null?id.toString():k.name().display(); }
    private String cityName(UUID id) { var city=data.settlement(id); return city==null?id.toString():city.name().display(); }
    private static long seconds(long at,long now) { return Math.max(0,(at-now+999)/1000); }
    private static Component text(String key,Object... args) { return Component.translatable("warfare.regnum-nations."+key,args); }
    private Snapshot view(ServerPlayer player,Request request,String result,boolean success) throws FoundingException,Failure {
        kingdoms.validatePlayer(player); requireAvailable();
        var own=data.playerPolity(player.getUUID());
        if (own==null||!data.polityAllows(own.id(),player.getUUID(),VIEW_WARFARE)) throw new Failure("permission");
        Set<KingdomPermission> permissions=EnumSet.noneOf(KingdomPermission.class);
        for (var permission:List.of(VIEW_WARFARE,DECLARE_SIEGE,MANAGE_WAR_OBJECTIVES,NEGOTIATE_PEACE,DECLARE_WAR))
            if (data.polityAllows(own.id(),player.getUUID(),permission)) permissions.add(permission);
        List<Entry> rows=new ArrayList<>(); long now=System.currentTimeMillis();
        if (request.tab()==Tab.CLAIMS) {
            for (var claim:data.politicalClaims.involvingOrAt(own.id(),null)) {
                if (!own.id().equals(claim.claimant())||claim.expiresAt()!=0&&claim.expiresAt()<=now) continue;
                var war=war(own.id(),claim.owner());
                if (war==null) continue;
                rows.add(new Entry(claim.id(),claim.id(),war.id(),claim.city(),own.id(),claim.owner(),cityName(claim.city()),
                        own.name().display(),kingdomName(claim.owner()),null,null,0,0,0,0,0,0,0,0,"",0,0,claimCoordinates(claim),
                        false,0,0,"",null,false,null));
            }
        } else if (request.tab()==Tab.DECLARATION) {
            UUID defender=request.city();
            if (defender!=null&&!defender.equals(own.id())&&data.polity(defender)!=null) {
                var relation=data.diplomacy.get(new DiplomacyData.Pair(own.id(),defender));
                if (relation==null||relation.relation()==DiplomacyData.Relation.NEUTRAL||relation.relation()==DiplomacyData.Relation.HOSTILE)
                    for (var city:data.settlements().stream().filter(c -> defender.equals(legalPolity(c)))
                            .sorted(Comparator.comparing((Settlement c) -> c.name().key()).thenComparing(Settlement::id)).toList()) {
                        if (data.warfare.active(city.id())!=null||data.warfare.occupation(city.id())!=null) continue;
                        String reason="";
                        try { data.validatePeaceTransfer(city,own.id()); }
                        catch (FoundingException error) { reason=error.translationKey(); }
                        rows.add(new Entry(null,relation==null?null:relation.revision(),defender,city.id(),own.id(),defender,city.name().display(),
                                own.name().display(),kingdomName(defender),city.sovereign()==null?Objective.SUBJUGATE_CITY:null,null,0,0,0,0,0,0,0,0,"",0,0,"",false,0,0,reason,null,
                                data.politicalClaims.targetsCity(own.id(),city.id(),now),null));
                    }
            }
        } else if (request.tab()==Tab.WARS||request.tab()==Tab.CITIES||request.tab()==Tab.PEACE) {
            for (var item:data.diplomacy.entries().entrySet()) {
                var war=item.getValue().war(); if (war==null||!item.getKey().contains(own.id())) continue;
                UUID other=item.getKey().first().equals(own.id())?item.getKey().second():item.getKey().first();
                if (request.action()==Action.VIEW&&request.tab()==Tab.PEACE&&request.city()!=null&&!request.city().equals(other)) continue;
                if (request.tab()==Tab.WARS||request.tab()==Tab.PEACE) {
                    UUID attacker=war.declarer(),defender=attacker.equals(own.id())?other:own.id();
                    var invitation=item.getValue().invitation();
                    if (invitation!=null&&invitation.type()!=DiplomacyData.ProposalType.PEACE) invitation=null;
                    var terms=invitation==null?null:data.warfare.terms(invitation.id());
                    var target=terms==null?null:data.warfare.get(terms.objective());
                    var claim=terms!=null&&terms.term()==SettlementTerm.WAIVE_CLAIM?data.politicalClaims.demand(terms.objective()):null;
                    var outcome=terms==null?PeaceOutcome.WHITE_PEACE:switch (terms.term()) {
                        case CEDE_CITY -> terms.additional().isEmpty()?PeaceOutcome.CESSION:PeaceOutcome.BATCH_CESSION;
                        case INDEPENDENCE -> PeaceOutcome.INDEPENDENCE;
                        case WAIVE_CLAIM -> PeaceOutcome.CLAIM_WAIVER;
                    };
                    UUID city=outcome==PeaceOutcome.BATCH_CESSION?null:target!=null?target.city():claim==null?null:claim.city();
                    var candidates=invitation==null?cessions(war.id()):List.<ObjectiveRecord>of();
                    CessionPreview preview=candidates.size()<2?null:new CessionPreview(cessionRevision(candidates),transferNames(candidates));
                    PeaceOffer offer=invitation==null?null:new PeaceOffer(invitation.sender(),outcome,
                            claim!=null?claimCoordinates(claim):terms==null||terms.term()!=SettlementTerm.CEDE_CITY||target==null?"":kingdomName(target.attacker()),
                            invitation.expiresAt(),terms==null?WarfareConfig.truceSeconds:terms.truceSeconds(),
                            outcome==PeaceOutcome.BATCH_CESSION?transferNames(terms.objectives().stream().map(data.warfare::get).toList()):List.of());
                    rows.add(new Entry(invitation==null?null:invitation.id(),item.getValue().revision(),war.id(),
                            city,attacker,defender,city==null?"":cityName(city),
                            kingdomName(attacker),kingdomName(defender),null,null,war.declaredAt(),0,0,0,0,0,0,0,"",0,0,"",false,0,0,"",offer,false,preview));
                } else for (var city:data.settlements()) if (legalPolity(city).equals(own.id())||legalPolity(city).equals(other)) {
                    if (data.warfare.active(city.id())!=null||data.warfare.occupation(city.id())!=null) continue;
                    boolean defense=legalPolity(city).equals(own.id()); UUID attacker=defense?other:own.id(),defender=legalPolity(city);
                    rows.add(new Entry(null,data.warfare.cityRevision(city.id()),war.id(),city.id(),attacker,defender,city.name().display(),kingdomName(attacker),kingdomName(defender),null,null,0,0,0,0,0,0,0,0,"",0,0,"",false,0,0,"",null,false,null));
                }
            }
            rows.sort(Comparator.comparing(Entry::attackerName).thenComparing(Entry::cityName).thenComparing(Entry::war));
        } else {
            var source=switch (request.tab()) {
                case OCCUPATIONS -> data.warfare.occupations();
                case HISTORY -> data.warfare.records();
                default -> data.warfare.activeRecords();
            };
            var records=source.stream().filter(r -> r.attacker().equals(own.id())||r.defender().equals(own.id()))
                    .filter(r -> request.tab()==Tab.HISTORY||request.tab()==Tab.OCCUPATIONS?r.completed():request.tab()==Tab.SIEGES?r.siege():!r.completed())
                    .sorted(Comparator.comparingLong(ObjectiveRecord::startedAt).reversed().thenComparing(ObjectiveRecord::id)).toList();
            for (var r:records) {
                if (request.action()==Action.VIEW&&request.city()!=null&&(request.tab()==Tab.SIEGES||request.tab()==Tab.OCCUPATIONS||request.tab()==Tab.OBJECTIVES)
                        &&!request.city().equals(r.city())) continue;
                rows.add(entry(r,now));
            }
        }
        int page=Math.clamp(request.page(),0,Math.max(0,(rows.size()-1)/6)),start=page*6;
        return new Snapshot(request.sequence(),own.id(),request.tab(),page,rows.size(),rows.subList(start,Math.min(rows.size(),start+6)),permissions,result,success);
    }
    private static String claimCoordinates(PoliticalClaims.Demand claim) {
        return claim.territory().x()+", "+claim.territory().z();
    }

    private Entry entry(ObjectiveRecord r,long now) {
        var p=presence.get(r.id()); int attackers=p==null?0:p.attackers().size(),defenders=p==null?0:p.defenders().size();
        String participants="";
        if (p!=null) participants=java.util.stream.Stream.concat(p.attackers().stream(),p.defenders().stream()).limit(16)
                .map(player -> player.getGameProfile().getName()).sorted().collect(java.util.stream.Collectors.joining(", "));
        boolean occupied=data.warfare.occupation(r.city())==r;
        String transferError="";
        if (occupied) {
            try { data.validatePeaceTransfer(data.settlement(r.city()),r.objective()==Objective.LIBERATE_CITY?null:r.attacker(),r.war()); }
            catch (FoundingException error) { transferError=error.translationKey(); }
        }
        String obeliskStatus=r.completed()?"archived":obelisk(r);
        if (!r.completed()&&r.siege()&&obeliskStatus.equals("present")) {
            ServerLevel level=level(r);
            if (level!=null&&!SiegeZone.isObeliskAccessible(level,r.pos())) obeliskStatus="obstructed";
        }
        return new Entry(r.id(),r.revision(),r.war(),r.city(),r.attacker(),r.defender(),cityName(r.city()),kingdomName(r.attacker()),kingdomName(r.defender()),r.objective(),r.state(),r.startedAt(),
                r.siege()?seconds(r.readyAt(),now):0,r.siege()?seconds(r.endsAt(),now):0,r.completedAt(),r.progress(),r.captureSeconds(),r.defenseProgress(),r.defenseSeconds(),obeliskStatus,attackers,defenders,participants,occupied,r.readyAt(),r.endsAt(),transferError,null,false,null);
    }
}
