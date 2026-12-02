package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.RegnumNations;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;

/** Independently versioned warfare extension. A single record owns objective, siege and terminal result. */
public final class WarfareData {
    public enum Objective { CAPTURE_CITY, DEFEND_CITY, NEGOTIATED_PEACE, RECOVER_TERRITORY, LIBERATE_CITY, SUBJUGATE_CITY }
    public enum State {
        PLANNED, PREPARING, ACTIVE, ATTACKER_VICTORY, DEFENDER_VICTORY, TIMEOUT, WAR_ENDED, PEACE, INVALID, CANCELLED;
        public boolean completed() { return ordinal()>=ATTACKER_VICTORY.ordinal(); }
    }
    public record ObjectiveRecord(UUID id, UUID revision, UUID war, UUID attacker, UUID defender, UUID city,
            UUID owner, UUID obelisk, String dimension, BlockPos pos, Objective objective, State state,
            long startedAt, long readyAt, long endsAt, long completedAt, int progress, int captureSeconds,
            int defenseSeconds, int defenseProgress, boolean breached) {
        public ObjectiveRecord { pos=pos.immutable(); }
        public boolean completed() { return state.completed(); }
        public boolean siege() { return state==State.PREPARING||state==State.ACTIVE; }
        public boolean pendingConquest() { return state==State.ATTACKER_VICTORY; }
        ObjectiveRecord update(State next,long ready,long end,long finished,int value,int defense,boolean touched) {
            return new ObjectiveRecord(id,next==state&&finished==0?revision:UUID.randomUUID(),war,attacker,defender,city,owner,obelisk,dimension,pos,objective,
                    next,startedAt,ready,end,finished,value,captureSeconds,defenseSeconds,defense,touched);
        }
    }
    enum SettlementTerm { CEDE_CITY, INDEPENDENCE, WAIVE_CLAIM }
    record PeaceTerms(UUID objective,SettlementTerm term,int truceSeconds,List<UUID> additional) {
        PeaceTerms(UUID objective,SettlementTerm term,int truceSeconds) { this(objective,term,truceSeconds,List.of()); }
        PeaceTerms {
            additional=List.copyOf(additional);
            if (additional.size()>=WarfareConfig.MAX_ACTIVE||(!additional.isEmpty()&&term!=SettlementTerm.CEDE_CITY)
                    ||additional.contains(objective)||new HashSet<>(additional).size()!=additional.size())
                throw new IllegalArgumentException("Invalid additional peace objectives");
        }
        List<UUID> objectives() {
            var result=new ArrayList<UUID>();
            result.add(objective);
            result.addAll(additional);
            return result;
        }
    }

    private final Map<UUID,ObjectiveRecord> occupations=new HashMap<>();
    private final Map<UUID,ObjectiveRecord> latest=new HashMap<>();
    private final Map<UUID,Long> retryAt=new HashMap<>();
    private final Map<UUID,PeaceTerms> terms=new HashMap<>();
    private final Map<DiplomacyData.Pair,Long> truces=new HashMap<>();
    int unsettledCount() { return activeCities.size()+occupations.size(); }
    ObjectiveRecord occupation(UUID city) { return occupations.get(city); }
    Collection<ObjectiveRecord> occupations() { return List.copyOf(occupations.values()); }
    PeaceTerms terms(UUID proposal) { return terms.get(proposal); }
    void setTerms(UUID proposal,PeaceTerms value) { terms.put(proposal,value); }
    void removeTerms(UUID proposal) { terms.remove(proposal); }
    long retryAt(UUID city) { return retryAt.getOrDefault(city,0L); }
    long truceUntil(DiplomacyData.Pair pair) { return truces.getOrDefault(pair,0L); }
    void truce(DiplomacyData.Pair pair,long until) { truces.put(pair,until); }
    void clearOccupation(UUID city) { occupations.remove(city); }
    void clearOccupations(UUID war) { occupations.values().removeIf(r -> r.war().equals(war)); }
    void recordOutcome(ObjectiveRecord record) {
        put(record);
        if (record.readyAt()>0) retryAt.put(record.city(),Math.max(record.completedAt(),record.endsAt())+WarfareConfig.cooldownSeconds*1000L);
        if (record.pendingConquest()) occupations.put(record.city(),record);
    }

    private final Map<UUID,ObjectiveRecord> records=new HashMap<>();
    private final Map<UUID,UUID> activeCities=new HashMap<>();
    private final Map<UUID,CompoundTag> extensions=new HashMap<>();
    private CompoundTag root=new CompoundTag();
    private Tag unreadable;
    boolean available() { return unreadable==null; }
    Collection<ObjectiveRecord> activeRecords() { return activeCities.values().stream().map(records::get).toList(); }
    Collection<ObjectiveRecord> records() { return List.copyOf(records.values()); }
    ObjectiveRecord get(UUID id) { return records.get(id); }
    ObjectiveRecord active(UUID city) { return records.get(activeCities.get(city)); }
    UUID cityRevision(UUID city) {
        var active=active(city); if (active!=null) return active.revision();
        var last=latest.get(city);
        return last==null?new UUID(0,0):last.revision();
    }
    void put(ObjectiveRecord record) {
        ObjectiveRecord before=records.get(record.id());
        if (before!=null&&before.completed()) throw new IllegalStateException("Terminal warfare result is immutable");
        if (!record.completed()) {
            UUID previous=activeCities.putIfAbsent(record.city(),record.id());
            if (previous!=null&&!previous.equals(record.id())) throw new IllegalStateException("Duplicate city objective");
        } else activeCities.remove(record.city(),record.id());
        records.put(record.id(),record);
        if (record.completed()) latest.merge(record.city(),record,(a,b) ->
                Comparator.comparingLong(ObjectiveRecord::completedAt).thenComparingLong(ObjectiveRecord::startedAt)
                        .thenComparing(ObjectiveRecord::id).compare(a,b)>0?a:b);
    }
    Tag save() {
        if (unreadable!=null) return unreadable.copy();
        CompoundTag tag=root.copy(); tag.putInt("Version",2); ListTag list=new ListTag();
        for (var r:records.values().stream().sorted(Comparator.comparing(ObjectiveRecord::id)).toList()) {
            CompoundTag e=extensions.getOrDefault(r.id(),new CompoundTag()).copy();
            e.putUUID("Id",r.id()); e.putUUID("Revision",r.revision()); e.putUUID("War",r.war());
            e.putUUID("Attacker",r.attacker()); e.putUUID("Defender",r.defender()); e.putUUID("City",r.city());
            e.putUUID("Owner",r.owner()); e.putUUID("Obelisk",r.obelisk()); e.putString("Dimension",r.dimension()); e.putLong("Position",r.pos().asLong());
            e.putString("Objective",r.objective().name()); e.putString("State",r.state().name());
            e.putLong("StartedAt",r.startedAt()); e.putLong("ReadyAt",r.readyAt()); e.putLong("EndsAt",r.endsAt()); e.putLong("CompletedAt",r.completedAt());
            e.putInt("Progress",r.progress()); e.putInt("CaptureSeconds",r.captureSeconds()); e.putInt("DefenseSeconds",r.defenseSeconds());
            e.putInt("DefenseProgress",r.defenseProgress()); e.putBoolean("Breached",r.breached()); list.add(e);
        }
        tag.put("Objectives",list);
        ListTag occupied=new ListTag();
        occupations.values().stream().sorted(Comparator.comparing(ObjectiveRecord::id)).forEach(r -> {
            CompoundTag entry=new CompoundTag(); entry.putUUID("Objective",r.id()); occupied.add(entry);
        });
        tag.put("Occupations",occupied);
        ListTag retries=new ListTag();
        retryAt.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            CompoundTag entry=new CompoundTag(); entry.putUUID("City",e.getKey()); entry.putLong("Until",e.getValue()); retries.add(entry);
        });
        tag.put("SiegeCooldowns",retries);
        ListTag offers=new ListTag();
        terms.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            CompoundTag entry=new CompoundTag(); entry.putUUID("Proposal",e.getKey()); entry.putUUID("Objective",e.getValue().objective());
            entry.putString("Term",e.getValue().term().name()); entry.putInt("TruceSeconds",e.getValue().truceSeconds());
            if (!e.getValue().additional().isEmpty()) {
                var extras=new ListTag();
                for (UUID id:e.getValue().additional()) {
                    var extra=new CompoundTag(); extra.putUUID("Id",id); extras.add(extra);
                }
                entry.put("AdditionalObjectives",extras);
            }
            offers.add(entry);
        });
        tag.put("PeaceTerms",offers);
        ListTag ceasefires=new ListTag();
        truces.entrySet().stream().sorted(Comparator.comparing((Map.Entry<DiplomacyData.Pair,Long> e) -> e.getKey().first())
                .thenComparing(e -> e.getKey().second())).forEach(e -> {
            CompoundTag entry=new CompoundTag(); entry.putUUID("First",e.getKey().first()); entry.putUUID("Second",e.getKey().second());
            entry.putLong("Until",e.getValue()); ceasefires.add(entry);
        });
        tag.put("Truces",ceasefires);
        return tag;
    }
    /** Malformed extensions disable warfare only and round-trip the exact original NBT. */
    void load(Tag raw) {
        if (raw==null) return;
        try {
            if (!(raw instanceof CompoundTag tag)||!tag.contains("Version",Tag.TAG_INT)||(tag.getInt("Version")!=1&&tag.getInt("Version")!=2)
                    ||!(tag.get("Objectives") instanceof ListTag list)||!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)
                throw new IllegalArgumentException("Unknown warfare format");
            boolean legacy=tag.getInt("Version")==1;
            root=tag.copy(); Set<UUID> revisions=new HashSet<>();
            for (Tag item:list) {
                CompoundTag e=(CompoundTag)item;
                for (String key:List.of("Position","StartedAt","ReadyAt","EndsAt","CompletedAt"))
                    if (!e.contains(key,Tag.TAG_LONG)) throw new IllegalArgumentException("Missing warfare time/position");
                for (String key:List.of("Progress","CaptureSeconds","DefenseSeconds","DefenseProgress"))
                    if (!e.contains(key,Tag.TAG_INT)) throw new IllegalArgumentException("Missing warfare progress");
                if (!e.contains("Dimension",Tag.TAG_STRING)||e.getString("Dimension").isEmpty())
                    throw new IllegalArgumentException("Missing warfare dimension");
                var r=new ObjectiveRecord(e.getUUID("Id"),e.getUUID("Revision"),e.getUUID("War"),e.getUUID("Attacker"),e.getUUID("Defender"),e.getUUID("City"),
                        e.getUUID("Owner"),e.getUUID("Obelisk"),e.getString("Dimension"),BlockPos.of(e.getLong("Position")),
                        Objective.valueOf(e.getString("Objective")),State.valueOf(e.getString("State")),e.getLong("StartedAt"),e.getLong("ReadyAt"),e.getLong("EndsAt"),e.getLong("CompletedAt"),
                        e.getInt("Progress"),e.getInt("CaptureSeconds"),e.getInt("DefenseSeconds"),e.getInt("DefenseProgress"),e.getBoolean("Breached"));
                if (!e.contains("Breached",Tag.TAG_BYTE)||records.containsKey(r.id())||!revisions.add(r.revision())||r.attacker().equals(r.defender())||r.startedAt()<0
                        ||r.captureSeconds()<1||r.captureSeconds()>86400||r.defenseSeconds()<1||r.defenseSeconds()>86400
                        ||r.progress()<0||r.progress()>r.captureSeconds()||r.defenseProgress()<0||r.defenseProgress()>r.defenseSeconds()
                        ||r.completed()!=(r.completedAt()>0)||r.completed()&&r.completedAt()<r.startedAt()
                        ||r.progress()>0&&!r.breached()||r.defenseProgress()>0&&(!r.breached()||r.progress()!=0)
                        ||r.state()==State.PLANNED&&(r.readyAt()!=0||r.endsAt()!=0||r.progress()!=0||r.breached())
                        ||r.objective()==Objective.NEGOTIATED_PEACE&&(r.siege()||r.pendingConquest()||r.state()==State.DEFENDER_VICTORY)
                        ||r.siege()&&(r.readyAt()<r.startedAt()||r.endsAt()<=r.readyAt())
                        ||r.pendingConquest()&&(r.progress()!=r.captureSeconds()||r.endsAt()<=r.readyAt())) throw new IllegalArgumentException("Invalid/duplicate warfare record");
                net.minecraft.resources.ResourceLocation.parse(r.dimension());
                // Old siege schedules predate UTC windows. Preserve the record and require a new declaration.
                if (legacy&&r.siege()) r=r.update(State.CANCELLED,r.readyAt(),r.endsAt(),Math.max(1,r.startedAt()),r.progress(),0,r.breached());
                put(r); extensions.put(r.id(),e.copy());
                if (activeCities.size()>WarfareConfig.MAX_ACTIVE) throw new IllegalArgumentException("Too many active objectives");
            }
            if (!legacy) {
                for (Tag item:readList(tag,"Occupations")) {
                    var r=records.get(((CompoundTag)item).getUUID("Objective"));
                    if (r==null||!r.pendingConquest()||active(r.city())!=null||occupations.putIfAbsent(r.city(),r)!=null)
                        throw new IllegalArgumentException("Invalid occupation");
                }
                if (unsettledCount()>WarfareConfig.MAX_ACTIVE) throw new IllegalArgumentException("Too many unresolved objectives");
                for (Tag item:readList(tag,"SiegeCooldowns")) {
                    var entry=(CompoundTag)item;
                    if (retryAt.putIfAbsent(entry.getUUID("City"),readDeadline(entry))!=null) throw new IllegalArgumentException("Duplicate siege cooldown");
                }
                for (Tag item:readList(tag,"PeaceTerms")) {
                    var entry=(CompoundTag)item; UUID objective=entry.getUUID("Objective");
                    int truce=entry.getInt("TruceSeconds");
                    var term=SettlementTerm.valueOf(entry.getString("Term"));
                    List<UUID> extras=new ArrayList<>();
                    if (entry.contains("AdditionalObjectives")) for (Tag extra:readList(entry,"AdditionalObjectives")) {
                        UUID id=((CompoundTag)extra).getUUID("Id");
                        if (!records.containsKey(id)||extras.size()+1>=WarfareConfig.MAX_ACTIVE)
                            throw new IllegalArgumentException("Invalid additional peace objective");
                        extras.add(id);
                    }
                    if (!entry.contains("TruceSeconds",Tag.TAG_INT)||truce<0||truce>2592000||term!=SettlementTerm.WAIVE_CLAIM&&!records.containsKey(objective)
                            ||terms.putIfAbsent(entry.getUUID("Proposal"),new PeaceTerms(objective,term,truce,extras))!=null)
                        throw new IllegalArgumentException("Invalid peace terms");
                }
                for (Tag item:readList(tag,"Truces")) {
                    var entry=(CompoundTag)item; var pair=new DiplomacyData.Pair(entry.getUUID("First"),entry.getUUID("Second"));
                    if (truces.putIfAbsent(pair,readDeadline(entry))!=null) throw new IllegalArgumentException("Duplicate truce");
                }
            }
        } catch (RuntimeException failure) {
            records.clear(); activeCities.clear(); extensions.clear(); occupations.clear(); latest.clear();
            terms.clear(); retryAt.clear(); truces.clear(); unreadable=raw.copy();
            RegnumNations.LOGGER.error("Invalid warfare data; warfare disabled, original NBT retained",failure);
        }
    }
    private static ListTag readList(CompoundTag tag,String key) {
        if (!(tag.get(key) instanceof ListTag list)||!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Invalid warfare list " + key);
        return list;
    }

    private static long readDeadline(CompoundTag entry) {
        if (!entry.contains("Until",Tag.TAG_LONG)||entry.getLong("Until")<=0) throw new IllegalArgumentException("Invalid warfare deadline");
        return entry.getLong("Until");
    }
}
