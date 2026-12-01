package dev.sakhno.regnum.nations.kingdom;

import java.util.*;
import net.minecraft.network.chat.Component;
import dev.sakhno.regnum.nations.networking.GovernancePage;
import dev.sakhno.regnum.nations.networking.GovernancePage.Row;
import static dev.sakhno.regnum.nations.kingdom.GovernanceCommands.label;

final class GovernanceViews {
    static final List<String> SECTIONS = List.of("overview","constitution","offices","citizens","ballot","municipal","results","history");
    private final GovernanceCommands.Session s;
    private final String root;
    private final List<Row> rows = new ArrayList<>();
    private GovernanceViews(GovernanceCommands.Session session) { s=session; root="regnum government "+s.scope()+" "; }
    static void show(GovernanceCommands.Session s,String section,int page) throws FoundingException {
        new GovernanceViews(s).open(section,page);
    }
    private void info(Component text) { rows.add(new Row(text,"")); }
    private void action(Component text,String suffix) { rows.add(new Row(text,root+suffix)); }
    private void input(String key,String suffix) { rows.add(new Row(label(key),"/"+root+suffix)); }
    private String name(UUID id) {
        var profile=s.player().server.getProfileCache();
        return profile == null ? id.toString() : profile.get(id).map(p -> p.getName()).orElse(id.toString());
    }
    private Component term(Enum<?> value) { return label(value.name().toLowerCase(Locale.ROOT)); }
    private Object detail(String value) {
        if(value.matches("[0-9a-f-]{36}")) return name(UUID.fromString(value));
        if(value.matches("[A-Z_]+")) return label(value.toLowerCase(Locale.ROOT));
        return value;
    }
    private Component permission(Enum<?> p) {
        String key=p.name().toLowerCase(Locale.ROOT);
        if(key.startsWith("economy_")) return Component.translatable("economy.regnum-nations.permission."+key);
        if(Set.of("build","interact","manage_claims","invite","manage_members").contains(key))
            return Component.translatable("citizen.regnum-nations.permission."+key);
        return label("permission."+key);
    }
    private void open(String section,int page) throws FoundingException {
        var data=s.data(); UUID id=s.scope(), actor=s.actor();
        var g=s.gov(); var c=g.charter(id);
        boolean city=section.equals("municipal");
        boolean admin=s.ctx().getSource().hasPermission(3);
        if (city) Governance.check(data.settlement(id)!=null && (data.isCitizen(id,actor)||admin));
        else Governance.check(data.byId(id)!=null && (data.kingdomRole(id,actor)!=null||admin));
        var state=data.byId(id);
        boolean head=!city && state.rulerId().equals(actor);
        switch(section) {
            case "overview" -> {
                info(label("head",term(c.form),name(state.rulerId())));
                for (String other:SECTIONS) {
                    if (other.equals("municipal") || other.equals(section) || other.equals("results") && c.lastResult==null) continue;
                    action(label(other),other);
                }
                var local=data.citizenCity(actor);
                if(local!=null) rows.add(new Row(label("municipal"),"regnum government "+local.id()+" municipal"));
            }
            case "constitution" -> {
                info(term(c.form));
                if (c.form==Governance.Form.REPUBLIC) {
                    info(label("term_length",c.interval));
                    if (head) {
                        input("edit_term","term ");
                        if (c.stage==Governance.Stage.SCHEDULED && c.proposal==null) action(label("resign"),"resign "+c.ballot);
                    }
                } else if(c.form==Governance.Form.MONARCHY && head) {
                    input("found_republic","republic ");
                    input("found_council","council ");
                } else if(c.form==Governance.Form.COUNCIL) info(label("quorum",c.seats.size()/2+1,c.seats.size()));
            }
            case "municipal","offices" -> {
                var offices=g.offices(city,id);
                if(city) info(label("local_head",name(data.settlement(id).ownerId())));
                if(offices!=null) {
                    offices.definitions.forEach((title,grants) -> info(label("entry",title,String.join(", ",grants))));
                    offices.holders.forEach((holder,title) -> info(label("entry",name(holder),title)));
                }
                if(city) for (var p:CityPermission.values()) {
                    if (CityPermissions.allows(data,data.settlement(id),actor,p)) info(label("permission",permission(p)));
                } else for(var p:KingdomPermission.values()) {
                    if (KingdomPermissions.allows(data,id,actor,p)) info(label("permission",permission(p)));
                }
                if (head || city && data.role(id,actor)==CityRole.OWNER) {
                    String cmd=city?"city_office ":"state_office ";
                    input("define",cmd+"define "); input("appoint",cmd+"appoint ");
                    if(city) input("select_mayor","mayor ");
                }
            }
            case "citizens" -> {
                for (UUID p:data.kingdomMembers(id)) info(label("entry",name(p),Component.translatable("kingdom_admin.regnum-nations.role."+data.kingdomRole(id,p).name().toLowerCase(Locale.ROOT))));
            }
            case "results" -> {
                if (c.lastResult==null) info(label("empty"));
                else {
                    var result=c.lastResult;
                    info(result.winner()==null ? label("cancelled") : label("winner",name(result.winner())));
                    result.totals().forEach((candidate,count) -> info(label("score",name(candidate),count)));
                }
            }
            case "history" -> {
                for(var event:c.history.reversed()) {
                    var details=event.details().stream().map(this::detail).toArray();
                    info(label("event."+event.key(),details));
                }
                if(c.history.isEmpty()) info(label("empty"));
            }
            case "ballot" -> {
                if(c.form==Governance.Form.REPUBLIC) {
                    info(label("stage",term(c.stage),Math.max(0,c.deadline-s.now())));
                    boolean eligible=c.electorate.contains(actor)&&!c.departed.contains(actor);
                    if(eligible && c.stage==Governance.Stage.NOMINATIONS && !c.candidates.contains(actor))
                        action(label("nominate"),"nominate "+c.ballot);
                    for(UUID candidate:c.candidates) if(!c.departed.contains(candidate)) {
                        if(eligible && c.stage==Governance.Stage.VOTING && !c.votes.containsKey(actor))
                            action(label("vote_for",name(candidate)),"vote "+c.ballot+" "+candidate);
                        else info(Component.literal(name(candidate)));
                    }
                    if (c.proposal != null) {
                        var p=c.proposal;
                        info(label("entry",term(p.action()),name(p.target())));
                        if (p.voters().contains(actor) && !p.votes().containsKey(actor)) {
                            action(label("approve"),"approve "+p.id()); action(label("reject"),"reject "+p.id());
                        }
                    } else if(head && c.stage==Governance.Stage.SCHEDULED) input("propose","propose ");
                    if(c.lastResult!=null) action(label("results"),"results");
                } else if(c.form==Governance.Form.COUNCIL) {
                    info(label("quorum",c.seats.size()/2+1,c.seats.size()));
                    var p=c.proposal;
                    if(p!=null) {
                        info(label("entry",term(p.action()),name(p.target())));
                        info(label("remaining",Math.max(0,p.until()-s.now())));
                        if(p.voters().contains(actor)&&!p.votes().containsKey(actor)) {
                            action(label("approve"),"approve "+p.id()); action(label("reject"),"reject "+p.id());
                        }
                    } else if(c.seats.contains(actor)) input("propose","propose ");
                    for(UUID member:c.seats) info(label("seat_holder",name(member)));
                } else info(label("monarchy_rules"));
            }
            default -> throw new IllegalArgumentException();
        }
        if (!city && !section.equals("overview")) action(label("overview"),"overview");
        if (city) {
            var sovereign=data.sovereign(data.settlement(id));
            if (sovereign!=null) rows.add(new Row(label("overview"),"regnum government "+sovereign.id()+" overview"));
        }
        int start=Math.min(page*8,Math.max(0,(rows.size()-1)/8*8));
        var result=new ArrayList<>(rows.subList(start,Math.min(start+8,rows.size())));
        if(start>0) result.add(new Row(label("previous"),root+section+" "+(start/8-1)));
        if(start+8<rows.size()) result.add(new Row(label("next"),root+section+" "+(start/8+1)));
        String title=city?data.settlement(id).name().display():state.name().display();
        s.send(new GovernancePage(label("entry",title,label(section)),List.copyOf(result)));
    }
}
