package dev.sakhno.regnum.nations.kingdom;

import java.util.*;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.*;

/** Server-thread political decisions. Deadlines use persistent overworld game ticks. */
final class Governance {
    enum Form { MONARCHY, REPUBLIC, COUNCIL }
    enum Stage { SCHEDULED, NOMINATIONS, VOTING, COUNTING, COMPLETED, CANCELLED }
    enum Motion { SEAT, UNSEAT, ELECT_CHAIR, RESTORE_MONARCHY, FOUND_REPUBLIC, FOUND_COUNCIL }
    static final long WINDOW = 24000;
    static final int MAX_SEATS = 32;
    private static final Gson JSON = new Gson();
    private final KingdomSavedData data;
    private final Map<UUID, Charter> states = new TreeMap<>();
    private final Map<UUID, Offices> cities = new TreeMap<>();
    static final Set<String> STATE_GRANTS = Set.of("MANAGE_HERALDRY", "INVITE_CITY", "VIEW_TERRITORY", "MANAGE_TERRITORIAL_CLAIMS");
    static final Set<String> CITY_GRANTS = Set.of("INVITE", "EXPAND_TERRITORY", "ABANDON_TERRITORY");

    static final class Offices {
        final Map<String, Set<String>> definitions = new TreeMap<>();
        final Map<UUID, String> holders = new TreeMap<>();
        void validate(Set<String> allowed) {
            check(definitions.size() <= 32);
            definitions.forEach((name, grants) -> {
                check(name.matches("[a-z][a-z0-9_]{0,23}") && !grants.isEmpty() && !name.equals("none") && allowed.containsAll(grants));
            });
            check(definitions.keySet().containsAll(holders.values()));
        }
    }

    static final class Charter {
        Form form = Form.MONARCHY;
        int interval = 7;
        long deadline;
        Stage stage = Stage.SCHEDULED;
        UUID ballot;
        Set<UUID> departed = new TreeSet<>();
        Set<UUID> electorate = new TreeSet<>(), candidates = new TreeSet<>(), seats = new TreeSet<>();
        Map<UUID,UUID> votes = new TreeMap<>();
        Proposal proposal;
        Result lastResult;
        Offices offices = new Offices();
        List<Event> history = new ArrayList<>();
        void log(String key, Object... details) {
            if (history.size() == 32) history.removeFirst();
            history.add(new Event(key,Arrays.stream(details).map(Object::toString).toList()));
        }
        void schedule(long now) {
            stage = Stage.SCHEDULED;
            ballot = UUID.randomUUID();
            deadline = now + WINDOW * interval;
            departed.clear();
            electorate.clear();
            candidates.clear();
            votes.clear();
        }
        void validate() {
            Objects.requireNonNull(form);
            Objects.requireNonNull(stage);
            check(interval >= 1 && interval <= 365 && deadline >= 0 && seats.size() <= MAX_SEATS && history.size() <= 32);
            check((form==Form.REPUBLIC)==(ballot!=null));
            check(form==Form.COUNCIL || seats.isEmpty());
            check(form==Form.REPUBLIC || electorate.isEmpty() && votes.isEmpty() && candidates.isEmpty());
            check(electorate.containsAll(departed) && electorate.containsAll(candidates) && electorate.containsAll(votes.keySet()) && candidates.containsAll(votes.values()));
            offices.validate(STATE_GRANTS);
            if (lastResult != null) {
                check(lastResult.ballot != null && (lastResult.winner == null || lastResult.totals.containsKey(lastResult.winner)));
                check(lastResult.totals.values().stream().allMatch(v -> v >= 0));
            }
            check(history.stream().allMatch(e -> e.key.matches("[a-z_]{1,24}") && e.details.size() <= 5
                    && e.details.stream().allMatch(d -> d.length() <= 64)));
            if (proposal != null) {
                check(proposal.author!=null && proposal.voters.contains(proposal.author));
                if (form==Form.COUNCIL) check(proposal.voters.equals(seats) && seats.size()>=2);
                else check(form==Form.REPUBLIC && stage==Stage.SCHEDULED && proposal.until<=deadline
                        && (proposal.action==Motion.RESTORE_MONARCHY || proposal.action==Motion.FOUND_COUNCIL));
                check(proposal.until >= 0 && proposal.votes.values().stream().allMatch(v -> v==0 || v==1));
                check(form != Form.MONARCHY && proposal.id != null && proposal.action != null && proposal.target != null
                        && !proposal.voters.isEmpty() && (form != Form.COUNCIL || proposal.voters.size() <= MAX_SEATS) && proposal.voters.containsAll(proposal.votes.keySet()));
            }
        }
    }
    record Event(String key, List<String> details) {}
    record Result(UUID ballot, UUID winner, Map<UUID,Integer> totals) {}
    record Proposal(UUID id, UUID author, Motion action, UUID target, Set<UUID> voters, long until, Map<UUID,Integer> votes) {}

    Governance(KingdomSavedData data) { this.data = data; }
    Charter charter(UUID state) { Charter c=states.get(state); return c==null ? new Charter() : c; }
    Form form(UUID state) { var c = states.get(state); return c == null ? Form.MONARCHY : c.form; }
    static void check(boolean condition) { if (!condition) throw new IllegalArgumentException("Invalid governance action or state"); }
    private boolean member(UUID state, UUID player) { return data.kingdomRole(state, player) != null; }
    private void head(UUID state, UUID actor) {
        check(data.available() && data.byId(state) != null && data.byId(state).rulerId().equals(actor));
    }
    void establish(UUID state, UUID actor, Form form, UUID colleague, int interval, long now) {
        head(state, actor);
        check(form(state) == Form.MONARCHY && form != Form.MONARCHY && interval >= 1 && interval <= 365);
        if (form == Form.COUNCIL) check(colleague != null && !actor.equals(colleague) && member(state, colleague));
        Charter c = states.computeIfAbsent(state, key -> new Charter());
        c.form = form;
        c.interval = interval;
        if (form == Form.REPUBLIC) c.schedule(now);
        else c.seats.addAll(List.of(actor, colleague));
        data.recordForm(state,form);
        c.log("established",form,actor);
        data.setDirty();
    }
    void configureTerm(UUID state, UUID actor, int days) {
        head(state,actor);
        Charter c=states.get(state);
        check(c!=null && c.form==Form.REPUBLIC && days>=1 && days<=365);
        c.interval=days;
        c.log("term",actor,days);
        data.setDirty();
    }
    void resign(UUID state, UUID actor, UUID expectedBallot, long now) {
        head(state,actor);
        Charter c=states.get(state);
        check(c!=null && c.form==Form.REPUBLIC && c.stage==Stage.SCHEDULED && expectedBallot.equals(c.ballot)
                && c.proposal==null && now<c.deadline);
        c.deadline=now;
        c.log("resigned",actor);
        data.setDirty();
    }
    void nominate(UUID state, UUID actor, UUID id, long now) {
        Charter c = ballot(state, actor, id, Stage.NOMINATIONS, now);
        check(c.candidates.add(actor));
        data.setDirty();
    }
    void vote(UUID state, UUID actor, UUID id, UUID target, long now) {
        Charter c = ballot(state, actor, id, Stage.VOTING, now);
        check(c.candidates.contains(target) && !c.departed.contains(target) && member(state, target) && c.votes.putIfAbsent(actor, target) == null);
        data.setDirty();
    }
    private Charter ballot(UUID state, UUID actor, UUID id, Stage stage, long now) {
        Charter c = states.get(state);
        check(c != null && c.form == Form.REPUBLIC && c.stage == stage && id.equals(c.ballot)
                && now < c.deadline && c.electorate.contains(actor) && !c.departed.contains(actor) && member(state, actor));
        return c;
    }
    void advance(long now) {
        if (!data.available()) return;
        for (var entry : states.entrySet()) {
            UUID state = entry.getKey();
            Charter c = entry.getValue();
            if (c.proposal != null && now >= c.proposal.until) finish(c, "EXPIRED");
            if (c.form != Form.REPUBLIC || now < c.deadline) continue;
            switch (c.stage) {
                case SCHEDULED -> {
                    c.electorate.addAll(data.kingdomMembers(state));
                    c.stage = Stage.NOMINATIONS;
                    c.deadline = now + WINDOW;
                }
                case NOMINATIONS -> { c.stage = Stage.VOTING; c.deadline = now + WINDOW; }
                case VOTING -> { c.stage = Stage.COUNTING; c.deadline = now; }
                case COUNTING -> {
                    Map<UUID,Integer> totals = new TreeMap<>();
                    c.votes.values().forEach(candidate -> totals.merge(candidate, 1, Integer::sum));
                    totals.keySet().removeIf(candidate -> c.departed.contains(candidate) || !member(state,candidate));
                    for (UUID candidate : c.candidates) if (!c.departed.contains(candidate)) totals.putIfAbsent(candidate,0);
                    UUID winner = totals.keySet().stream().filter(candidate -> totals.get(candidate) > 0)
                            .min(Comparator.<UUID>comparingInt(totals::get).reversed().thenComparing(Comparator.naturalOrder())).orElse(null);
                    c.stage = winner == null ? Stage.CANCELLED : Stage.COMPLETED;
                    if (winner != null && !data.byId(state).rulerId().equals(winner)) install(state, winner);
                    c.lastResult = new Result(c.ballot,winner,totals);
                    if (winner == null) c.log("invalid_ballot",c.ballot);
                    else c.log("elected",winner,totals.get(winner),c.ballot);
                    c.deadline = now + 1200;
                }
                case COMPLETED, CANCELLED -> c.schedule(now);
            }
            data.setDirty();
        }
    }
    private void install(UUID state, UUID target) {
        try { data.transferRuler(state, target); }
        catch (FoundingException e) { throw new IllegalStateException(e); }
    }
    private boolean validMotion(UUID state, Charter c, Motion action, UUID target) {
        if (!member(state,target)) return false;
        return switch (action) {
            case RESTORE_MONARCHY -> data.byId(state).rulerId().equals(target);
            case FOUND_REPUBLIC -> c.form == Form.COUNCIL && data.byId(state).rulerId().equals(target);
            case FOUND_COUNCIL -> c.form == Form.REPUBLIC && !data.byId(state).rulerId().equals(target);
            case SEAT -> !c.seats.contains(target) && c.seats.size() < MAX_SEATS;
            case UNSEAT -> c.seats.contains(target) && c.seats.size() > 2 && !data.byId(state).rulerId().equals(target);
            case ELECT_CHAIR -> c.seats.contains(target) && !data.byId(state).rulerId().equals(target);
        };
    }
    boolean mayPropose(UUID state,UUID actor,Motion action,UUID target,long now) {
        Charter c=states.get(state);
        if (!data.available()||c==null||c.proposal!=null||!member(state,actor)||!validMotion(state,c,action,target)) return false;
        return switch (c.form) {
            case MONARCHY -> false;
            case COUNCIL -> c.seats.contains(actor)&&c.seats.size()>=2;
            case REPUBLIC -> data.byId(state).rulerId().equals(actor)&&c.stage==Stage.SCHEDULED&&now<c.deadline
                    &&(action==Motion.RESTORE_MONARCHY||action==Motion.FOUND_COUNCIL);
        };
    }
    UUID propose(UUID state, UUID actor, Motion action, UUID target, long now) {
        Charter c = states.get(state);
        check(mayPropose(state,actor,action,target,now));
        Set<UUID> voters;
        long until = now + WINDOW;
        if (c.form == Form.REPUBLIC) {
            voters = new TreeSet<>(data.kingdomMembers(state));
            until = Math.min(until,c.deadline);
        } else {
            voters = new TreeSet<>(c.seats);
        }
        c.proposal = new Proposal(UUID.randomUUID(), actor, action, target, voters, until, new TreeMap<>());
        c.log("proposed",actor,action,target,c.proposal.id);
        data.setDirty();
        return c.proposal.id;
    }
    void decide(UUID state, UUID actor, UUID id, boolean yes, long now) {
        Charter c = states.get(state);
        Proposal p = c == null ? null : c.proposal;
        check(p != null && p.id.equals(id) && now < p.until && (c.form != Form.COUNCIL || p.voters.equals(c.seats))
                && p.voters.contains(actor) && member(state,actor) && p.votes.putIfAbsent(actor,yes ? 1 : 0) == null);
        int majority = p.voters.size() / 2 + 1;
        long support = p.votes.values().stream().filter(v -> v == 1).count();
        if (support >= majority) {
            if (!member(state,p.author) || (c.form==Form.REPUBLIC && !data.byId(state).rulerId().equals(p.author))
                    || !validMotion(state,c,p.action,p.target)) finish(c,"INVALID");
            else {
                finish(c,"ADOPTED");
                switch (p.action) {
                    case SEAT -> c.seats.add(p.target);
                    case UNSEAT -> c.seats.remove(p.target);
                    case ELECT_CHAIR -> install(state,p.target);
                    case FOUND_REPUBLIC, RESTORE_MONARCHY, FOUND_COUNCIL -> {
                        c.seats.clear();
                        c.schedule(now);
                        c.form = switch (p.action) {
                            case FOUND_REPUBLIC -> Form.REPUBLIC;
                            case FOUND_COUNCIL -> Form.COUNCIL;
                            default -> Form.MONARCHY;
                        };
                        if (c.form != Form.REPUBLIC) c.ballot = null;
                        if (c.form == Form.COUNCIL) c.seats.addAll(List.of(data.byId(state).rulerId(),p.target));
                        data.recordForm(state,c.form);
                    }
                }
            }
        } else if (p.votes.size() - support > p.voters.size() - majority) finish(c,"REJECTED");
        data.setDirty();
    }
    private void finish(Charter c, String result) {
        c.log(result.toLowerCase(Locale.ROOT),c.proposal.action,c.proposal.target,c.proposal.id,Collections.frequency(c.proposal.votes.values(),1),c.proposal.voters.size());
        c.proposal = null;
        data.setDirty();
    }

    Offices offices(boolean city, UUID id) {
        if (city) return cities.get(id);
        Charter c = states.get(id);
        return c == null ? null : c.offices;
    }
    boolean grants(boolean city, UUID id, UUID actor, String permission) {
        Offices o = offices(city,id);
        String title = o == null ? null : o.holders.get(actor);
        return title != null && o.definitions.get(title).contains(permission);
    }
    private void officeAuthority(boolean city, UUID id, UUID actor) {
        if (city) check(data.available() && data.role(id,actor) == CityRole.OWNER);
        else head(id,actor);
    }
    void succession(UUID state, UUID predecessor, UUID successor) {
        if (form(state)==Form.MONARCHY)
            states.computeIfAbsent(state,key -> new Charter()).log("succession",predecessor,successor);
    }
    void define(boolean city, UUID id, UUID actor, String office, Set<String> grants) {
        officeAuthority(city,id,actor);
        check(office.matches("[a-z][a-z0-9_]{0,23}") && !office.equals("none") && !grants.isEmpty()
                && (city ? CITY_GRANTS : STATE_GRANTS).containsAll(grants));
        Offices o = city ? cities.computeIfAbsent(id,key -> new Offices()) : states.computeIfAbsent(id,key -> new Charter()).offices;
        check(o.definitions.size() < 32 || o.definitions.containsKey(office));
        o.definitions.put(office,new TreeSet<>(grants));
        if (city) data.setDirty();
        else {
            states.get(id).log("defined",actor,office);
            data.stateOfficesChanged();
        }
    }
    void appoint(boolean city, UUID id, UUID actor, String office, UUID target) {
        officeAuthority(city,id,actor);
        Offices o = offices(city,id);
        check(o != null && (city ? data.isCitizen(id,target) : member(id,target)));
        if (office.equals("none")) o.holders.remove(target);
        else { check(o.definitions.containsKey(office)); o.holders.put(target,office); }
        if (city) data.setDirty();
        else {
            states.get(id).log("appointed",actor,target,office);
            data.stateOfficesChanged();
        }
    }
    void prune() {
        cities.entrySet().removeIf(e -> data.settlement(e.getKey()) == null);
        cities.forEach((id,o) -> o.holders.keySet().removeIf(p -> !data.isCitizen(id,p)));
        states.entrySet().removeIf(e -> data.byId(e.getKey()) == null);
        states.forEach((id,c) -> {
            c.offices.holders.keySet().removeIf(p -> !member(id,p));
            if (c.seats.removeIf(p -> !member(id,p)) && c.proposal != null) finish(c,"INVALID");
            if (c.proposal != null && c.form == Form.REPUBLIC && !new HashSet<>(data.kingdomMembers(id)).containsAll(c.proposal.voters)) finish(c,"INVALID");
            if (c.proposal != null && !validMotion(id,c,c.proposal.action,c.proposal.target)) finish(c,"INVALID");
            if (c.form == Form.REPUBLIC) {
                Set<UUID> members = new HashSet<>(data.kingdomMembers(id));
                for (UUID voter : c.electorate) if (!members.contains(voter)) c.departed.add(voter);
                // A cast ballot remains spent even if its candidate leaves.
            }
        });
    }
    void reconvene(UUID state, UUID colleague) {
        Charter c=states.get(state);
        check(c!=null && c.form==Form.COUNCIL && member(state,colleague));
        UUID chair=data.byId(state).rulerId();
        check(!chair.equals(colleague));
        if (c.proposal!=null) finish(c,"INVALID");
        c.seats.clear();
        c.seats.addAll(List.of(chair,colleague));
        c.log("reconvened",chair,colleague);
        data.setDirty();
    }
    void recover(UUID state, UUID expected, UUID successor, long now) {
        head(state,expected);
        check(!expected.equals(successor) && (member(state,successor) || data.kingdomMembers(state).size()==1));
        Charter c = states.computeIfAbsent(state,key -> new Charter());
        if (c.proposal != null) finish(c,"INVALID");
        if (c.form == Form.REPUBLIC) c.schedule(now);
        if (c.form == Form.COUNCIL) {
            c.seats.remove(expected);
            c.seats.add(successor);
            if (c.seats.size() == 1 && member(state,expected)) c.seats.add(expected);
        }
        c.log("recovered",expected,successor);
        try { data.installRuler(state,successor,true); }
        catch (FoundingException e) { throw new IllegalStateException(e); }
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version",1);
        tag.put("States",encode(states));
        tag.put("Cities",encode(cities));
        return tag;
    }
    private static CompoundTag encode(Map<UUID,?> records) {
        CompoundTag tag = new CompoundTag();
        records.forEach((id,record) -> tag.put(id.toString(),JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE,JSON.toJsonTree(record))));
        return tag;
    }
    void load(CompoundTag tag) {
        check(tag.getAllKeys().equals(Set.of("Version","States","Cities")) && tag.contains("Version",Tag.TAG_INT) && tag.getInt("Version") == 1 && tag.contains("States",Tag.TAG_COMPOUND) && tag.contains("Cities",Tag.TAG_COMPOUND));
        decode(tag.getCompound("States"),Charter.class,states);
        states.forEach((id,c) -> { check(data.byId(id) != null); c.validate(); });
        for (Kingdom state : data.kingdoms()) check(state.government().equals(form(state.id()).name().toLowerCase(Locale.ROOT)));
        decode(tag.getCompound("Cities"),Offices.class,cities);
        cities.forEach((id,o) -> { check(data.settlement(id) != null); o.validate(CITY_GRANTS); });
    }
    private static <T> void decode(CompoundTag tag, Class<T> type, Map<UUID,T> records) {
        for (String key : tag.getAllKeys()) {
            JsonElement json = NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE,tag.getCompound(key));
            T decoded = JSON.fromJson(json,type);
            // Reject malformed or future fields rather than partially accepting policy.
            check(encode(Map.of(UUID.fromString(key),decoded)).get(key).equals(tag.get(key)));
            records.put(UUID.fromString(key),decoded);
        }
    }
}
