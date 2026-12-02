package dev.sakhno.regnum.nations.kingdom;

import java.util.*;
import net.minecraft.network.chat.Component;
import dev.sakhno.regnum.nations.networking.GovernancePage;
import dev.sakhno.regnum.nations.networking.GovernancePage.Row;
import static dev.sakhno.regnum.nations.kingdom.GovernanceCommands.label;

final class GovernanceViews {
    enum Choice { COUNCIL, MAYOR, MOTIONS, CITY_POSTS, STATE_POSTS }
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
    static Object playerName(GovernanceCommands.Session session,UUID id) {
        var online=session.player().server.getPlayerList().getPlayer(id);
        if (online!=null) return online.getGameProfile().getName();
        var profile=session.player().server.getProfileCache();
        return profile==null?label("unknown_player"):profile.get(id)
                .<Object>map(p -> p.getName()).orElseGet(() -> label("unknown_player"));
    }
    private Object name(UUID id) { return playerName(s,id); }
    private Component person(UUID id) {
        Object display=name(id);
        return display instanceof Component component?component:Component.literal(display.toString());
    }
    private Component term(Enum<?> value) { return label(value.name().toLowerCase(Locale.ROOT)); }
    private Object detail(String value) {
        if(value.matches("[0-9a-f-]{36}")) return name(UUID.fromString(value));
        if(value.matches("[A-Z_]+")) return label(value.toLowerCase(Locale.ROOT));
        return value;
    }
    static void choices(GovernanceCommands.Session session,Choice route,int page) {
        var view=new GovernanceViews(session);
        var data=session.data(); UUID id=session.scope(),actor=session.actor();
        String command="choose "+route.name().toLowerCase(Locale.ROOT),back="constitution";
        switch (route) {
            case COUNCIL -> {
                Governance.check(data.kingdomRole(id,actor)==KingdomRole.RULER&&session.gov().form(id)==Governance.Form.MONARCHY);
                for (UUID member:data.kingdomMembers(id)) if (!member.equals(actor)) view.action(view.person(member),"council "+member);
            }
            case MAYOR -> {
                Governance.check(data.role(id,actor)==CityRole.OWNER);
                for (UUID member:data.citizens(id)) if (!member.equals(actor)&&data.byOwner(member)==null)
                    view.action(view.person(member),"mayor "+member);
                back="municipal";
            }
            case MOTIONS -> {
                var members=data.kingdomMembers(id);
                for (var motion:Governance.Motion.values())
                    if (members.stream().anyMatch(t -> session.gov().mayPropose(id,actor,motion,t,session.now())))
                        view.action(view.term(motion),"choose motion "+motion.name().toLowerCase(Locale.ROOT));
                back="ballot";
            }
            case CITY_POSTS,STATE_POSTS -> {
                boolean city=route==Choice.CITY_POSTS;
                view.checkOfficeAuthority(city);
                var offices=session.gov().offices(city,id);
                if (offices!=null) {
                    String routeName=city?"choose city_appointment ":"choose state_appointment ";
                    for (String office:offices.definitions.keySet()) view.action(Component.literal(office),routeName+office);
                    view.action(label("remove_appointment"),routeName+"none");
                }
                back=city?"municipal":"offices";
            }
        }
        view.sendChoices(label("choice."+route.name().toLowerCase(Locale.ROOT)),command,back,page);
    }
    static void motionTargets(GovernanceCommands.Session session,Governance.Motion motion,int page) {
        var view=new GovernanceViews(session);
        String name=motion.name().toLowerCase(Locale.ROOT);
        for (UUID member:session.data().kingdomMembers(session.scope()))
            if (session.gov().mayPropose(session.scope(),session.actor(),motion,member,session.now()))
                view.action(view.person(member),"propose "+name+" "+member);
        view.sendChoices(view.term(motion),"choose motion "+name,"choose motions",page);
    }
    static void appointmentTargets(GovernanceCommands.Session session,boolean city,String office,int page) {
        var view=new GovernanceViews(session);
        view.checkOfficeAuthority(city);
        var offices=session.gov().offices(city,session.scope());
        Governance.check(offices!=null&&(office.equals("none")||offices.definitions.containsKey(office)));
        var members=city?session.data().citizens(session.scope()):session.data().kingdomMembers(session.scope());
        String action=city?"city_office":"state_office";
        for (UUID member:members) {
            if (office.equals("none")&&!offices.holders.containsKey(member)) continue;
            view.action(view.person(member),action+" appoint "+office+" "+member);
        }
        view.sendChoices(office.equals("none")?label("remove_appointment"):Component.literal(office),
                (city?"choose city_appointment ":"choose state_appointment ")+office,city?"choose city_posts":"choose state_posts",page);
    }
    private void checkOfficeAuthority(boolean city) {
        Governance.check(city?s.data().role(s.scope(),s.actor())==CityRole.OWNER:s.data().kingdomRole(s.scope(),s.actor())==KingdomRole.RULER);
    }
    private void sendChoices(Component heading,String command,String back,int page) {
        if (rows.isEmpty()) info(label("empty_choices"));
        int start=Math.min(page*8,(rows.size()-1)/8*8);
        var result=new ArrayList<>(rows.subList(start,Math.min(start+8,rows.size())));
        if (start>0) result.add(new Row(label("previous"),root+command+" "+(start/8-1)));
        if (start+8<rows.size()) result.add(new Row(label("next"),root+command+" "+(start/8+1)));
        result.add(new Row(label("back"),root+back));
        s.send(new GovernancePage(heading,result));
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
                switch (c.form) {
                    case MONARCHY -> info(label("monarchy_rules"));
                    case REPUBLIC -> info(label("election_phase",term(c.stage),Math.ceilDiv(c.deadline,24000)));
                    case COUNCIL -> info(label("quorum",c.seats.size()/2+1,c.seats.size()));
                }
                if (c.form!=Governance.Form.MONARCHY) action(label("ballot"),"ballot");
                action(label("constitution"),"constitution");
                action(label("offices"),"offices");
                action(label("citizens"),"citizens");
                if (c.lastResult!=null) action(label("results"),"results");
                action(label("history"),"history");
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
                    action(label("found_council"),"choose council");
                } else if(c.form==Governance.Form.COUNCIL) info(label("quorum",c.seats.size()/2+1,c.seats.size()));
            }
            case "municipal","offices" -> {
                var offices=g.offices(city,id);
                if(city) info(label("local_head",name(data.settlement(id).ownerId())));
                if (head||city&&data.role(id,actor)==CityRole.OWNER) {
                    input("define",city?"city_office define ":"state_office define ");
                    if (offices!=null&&!offices.definitions.isEmpty()) action(label("appoint"),city?"choose city_posts":"choose state_posts");
                    if (city) action(label("select_mayor"),"choose mayor");
                }
                if(offices!=null) {
                    offices.definitions.forEach((title,grants) -> {
                        var listed=Component.empty();
                        for (var grant:grants) {
                            if (!listed.getSiblings().isEmpty()) listed.append(", ");
                            listed.append(label("permission."+grant.toLowerCase(Locale.ROOT)));
                        }
                        info(label("entry",title,listed));
                    });
                    offices.holders.forEach((holder,title) -> info(label("entry",name(holder),title)));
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
                    info(label("election_phase",term(c.stage),Math.ceilDiv(c.deadline,24000)));
                    boolean eligible=c.electorate.contains(actor)&&!c.departed.contains(actor);
                    if(eligible && c.stage==Governance.Stage.NOMINATIONS && !c.candidates.contains(actor))
                        action(label("nominate"),"nominate "+c.ballot);
                    for(UUID candidate:c.candidates) if(!c.departed.contains(candidate)) {
                        if(eligible && c.stage==Governance.Stage.VOTING && !c.votes.containsKey(actor))
                            action(label("vote_for",name(candidate)),"vote "+c.ballot+" "+candidate);
                        else info(person(candidate));
                    }
                    if (c.proposal != null) {
                        var p=c.proposal;
                        info(label("entry",term(p.action()),name(p.target())));
                        if (p.voters().contains(actor) && !p.votes().containsKey(actor)) {
                            action(label("approve"),"approve "+p.id()); action(label("reject"),"reject "+p.id());
                        }
                    } else if(head && c.stage==Governance.Stage.SCHEDULED) action(label("propose"),"choose motions");
                    if(c.lastResult!=null) action(label("results"),"results");
                } else if(c.form==Governance.Form.COUNCIL) {
                    info(label("quorum",c.seats.size()/2+1,c.seats.size()));
                    var p=c.proposal;
                    if(p!=null) {
                        info(label("entry",term(p.action()),name(p.target())));
                        long approvals=p.votes().values().stream().filter(value -> value==1).count();
                    info(label("motion_progress",approvals,p.votes().size()-approvals,Math.ceilDiv(p.until(),24000)));
                        if(p.voters().contains(actor)&&!p.votes().containsKey(actor)) {
                            action(label("approve"),"approve "+p.id()); action(label("reject"),"reject "+p.id());
                        }
                    } else if(c.seats.contains(actor)) action(label("propose"),"choose motions");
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
