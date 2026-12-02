package dev.sakhno.regnum.nations.kingdom;

import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.*;
import com.mojang.brigadier.context.CommandContext;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import dev.sakhno.regnum.nations.networking.GovernancePage;
import static net.minecraft.commands.Commands.*;

final class GovernanceCommands {
    private GovernanceCommands() {}
    static Component label(String key,Object... args) { return Component.translatable("governance.regnum-nations."+key,args); }
    static void initialize() {
        PayloadTypeRegistry.playS2C().register(GovernancePage.TYPE,GovernancePage.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long now = server.overworld().getGameTime();
            if (now % 20 == 0) KingdomService.get(server).data().governance.advance(now);
        });
    }
    interface Operation { void apply(Session s) throws FoundingException; }
    private record Confirmation(UUID token, long expires, UUID scope, Kingdom state, Settlement city,
                                UUID ballot, Governance.Stage stage, UUID proposal, Operation operation) {
        boolean current(Session s, UUID supplied) {
            var c=s.gov().charter(scope);
            return scope.equals(s.scope) && token.equals(supplied) && s.now<expires
                    && s.data.byId(scope)==state && s.data.settlement(scope)==city
                    && Objects.equals(ballot,c.ballot) && stage==c.stage
                    && Objects.equals(proposal,c.proposal==null ? null : c.proposal.id());
        }
    }
    private static final Map<ServerPlayer,Confirmation> confirmations = new WeakHashMap<>();
    record Session(CommandContext<CommandSourceStack> ctx, ServerPlayer player, KingdomSavedData data, UUID scope, long now) {
        UUID actor() { return player.getUUID(); }
        UUID id(String name) { return UuidArgument.getUuid(ctx,name); }
        Governance gov() { return data.governance; }
        void prepare(Component description, Operation action) {
            UUID token = UUID.randomUUID();
            var c=gov().charter(scope);
            confirmations.put(player,new Confirmation(token,now+600,scope,data.byId(scope),data.settlement(scope),
                    c.ballot,c.stage,c.proposal==null ? null : c.proposal.id(),action));
            send(new GovernancePage(label("confirm"),List.of(new GovernancePage.Row(description,""),new GovernancePage.Row(label("confirm"),"regnum government "+scope+" confirm "+token))));
        }
        void send(GovernancePage page) {
            if (ServerPlayNetworking.canSend(player,GovernancePage.TYPE)) ServerPlayNetworking.send(player,page);
            else {
                player.sendSystemMessage(page.heading());
                for (var row : page.rows()) player.sendSystemMessage(row.label().copy().append(" "+row.command()));
            }
        }
    }
    private static int run(CommandContext<CommandSourceStack> ctx,Operation op) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var source = ctx.getSource();
        var player = source.getPlayerOrException();
        var service = KingdomService.get(source.getServer());
        try {
            service.validatePlayer(player);
            service.data().requireAvailable();
            var s = new Session(ctx,player,service.data(),UuidArgument.getUuid(ctx,"scope"),source.getServer().overworld().getGameTime());
            op.apply(s);
            return 1;
        } catch (FoundingException e) { source.sendFailure(Component.translatable(e.translationKey())); }
        catch (IllegalArgumentException e) { source.sendFailure(label("denied")); }
        return 0;
    }
    private static RequiredArgumentBuilder<CommandSourceStack,UUID> uuid(String name) { return argument(name,UuidArgument.uuid()); }
    private static RequiredArgumentBuilder<CommandSourceStack,UUID> citizen(String name, boolean city) {
        return uuid(name).suggests((ctx,builder) -> {
            var player=ctx.getSource().getPlayer();
            if(player==null) return builder.buildFuture();
            var data=KingdomService.get(ctx.getSource().getServer()).data();
            UUID id=UuidArgument.getUuid(ctx,"scope");
            if(city ? !data.isCitizen(id,player.getUUID()) : data.kingdomRole(id,player.getUUID())==null) return builder.buildFuture();
            for(UUID member:city ? data.citizens(id) : data.kingdomMembers(id)) {
                if(member.toString().startsWith(builder.getRemainingLowerCase())) {
                    var profile=player.server.getProfileCache();
                    var display=profile==null ? member.toString() : profile.get(member).map(p -> p.getName()).orElse(member.toString());
                    builder.suggest(member.toString(),Component.literal(display));
                }
            }
            return builder.buildFuture();
        });
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands() {
        var scope = uuid("scope").suggests((ctx,builder) -> {
            var player=ctx.getSource().getPlayer();
            if(player==null) return builder.buildFuture();
            var data=KingdomService.get(ctx.getSource().getServer()).data();
            var ids=new LinkedHashSet<String>();
            try {
                var state=data.playerKingdom(player.getUUID());
                var city=data.citizenCity(player.getUUID());
                if(state!=null) ids.add(state.id().toString());
                if(city!=null) ids.add(city.id().toString());
            } catch(FoundingException ignored) { return builder.buildFuture(); }
            return SharedSuggestionProvider.suggest(ids,builder);
        });
        scope.executes(c -> run(c,s -> GovernanceViews.show(s,"overview",0)));
        for (String page : GovernanceViews.SECTIONS) {
            scope.then(literal(page).executes(c -> run(c,s -> GovernanceViews.show(s,page,0)))
                    .then(argument("page",IntegerArgumentType.integer(0,1000000)).executes(c -> run(c,s ->
                            GovernanceViews.show(s,page,IntegerArgumentType.getInteger(c,"page"))))));
        }
        scope.then(literal("republic").then(argument("days",IntegerArgumentType.integer(1,365)).executes(c -> run(c,s -> {
            int days = IntegerArgumentType.getInteger(c,"days");
            requireMonarch(s);
            s.prepare(label("establish",label("republic"),days), fresh -> fresh.gov().establish(fresh.scope,fresh.actor(),Governance.Form.REPUBLIC,null,days,fresh.now));
        }))));
        scope.then(literal("council").then(citizen("member",false).executes(c -> run(c,s -> {
            UUID target = s.id("member");
            requireMonarch(s);
            Governance.check(s.data.kingdomRole(s.scope,target)!=null && !s.actor().equals(target));
            s.prepare(label("establish",label("council"),GovernanceViews.playerName(s,target)),
                    fresh -> fresh.gov().establish(fresh.scope,fresh.actor(),Governance.Form.COUNCIL,target,7,fresh.now));
        }))));
        scope.then(literal("term").then(argument("days",IntegerArgumentType.integer(1,365)).executes(c -> run(c,s -> {
            s.gov().configureTerm(s.scope,s.actor(),IntegerArgumentType.getInteger(c,"days"));
            GovernanceViews.show(s,"constitution",0);
        }))));
        scope.then(literal("resign").then(uuid("ballot").executes(c -> run(c,s -> {
            UUID ballot=s.id("ballot");
            Governance.check(s.data.kingdomRole(s.scope,s.actor())==KingdomRole.RULER);
            s.prepare(label("resign_notice"),fresh -> fresh.gov().resign(fresh.scope,fresh.actor(),ballot,fresh.now));
        }))));
        scope.then(literal("confirm").then(uuid("token").executes(c -> run(c,s -> {
            var pending = confirmations.remove(s.player);
            Governance.check(pending != null && pending.current(s,s.id("token")));
            pending.operation.apply(s);
            s.player.sendSystemMessage(label("done"));
            GovernanceViews.show(s,s.data.byId(s.scope)==null?"municipal":"overview",0);
        }))));
        scope.then(literal("nominate").then(uuid("ballot").executes(c -> run(c,s -> {
            s.gov().nominate(s.scope,s.actor(),s.id("ballot"),s.now); GovernanceViews.show(s,"ballot",0);
        }))));
        scope.then(literal("vote").then(uuid("ballot").then(uuid("candidate").executes(c -> run(c,s -> {
            s.gov().vote(s.scope,s.actor(),s.id("ballot"),s.id("candidate"),s.now); GovernanceViews.show(s,"ballot",0);
        })))));
        var choose=literal("choose");
        for (var route:GovernanceViews.Choice.values()) {
            var name=route.name().toLowerCase(Locale.ROOT);
            choose.then(literal(name).executes(c -> run(c,s -> GovernanceViews.choices(s,route,0)))
                    .then(argument("page",IntegerArgumentType.integer(0,1000000))
                            .executes(c -> run(c,s -> GovernanceViews.choices(s,route,IntegerArgumentType.getInteger(c,"page"))))));
        }
        var targetMotion=literal("motion");
        for (var motion:Governance.Motion.values()) {
            var name=motion.name().toLowerCase(Locale.ROOT);
            targetMotion.then(literal(name).executes(c -> run(c,s -> GovernanceViews.motionTargets(s,motion,0)))
                    .then(argument("page",IntegerArgumentType.integer(0,1000000))
                            .executes(c -> run(c,s -> GovernanceViews.motionTargets(s,motion,IntegerArgumentType.getInteger(c,"page"))))));
        }
        choose.then(targetMotion);
        for (boolean city:List.of(true,false)) {
            choose.then(literal(city?"city_appointment":"state_appointment").then(argument("office",StringArgumentType.word())
                    .executes(c -> run(c,s -> GovernanceViews.appointmentTargets(s,city,StringArgumentType.getString(c,"office"),0)))
                    .then(argument("page",IntegerArgumentType.integer(0,1000000)).executes(c -> run(c,s ->
                            GovernanceViews.appointmentTargets(s,city,StringArgumentType.getString(c,"office"),IntegerArgumentType.getInteger(c,"page")))))));
        }
        scope.then(choose);
        var propose = literal("propose");
        for (var motion : Governance.Motion.values()) propose.then(literal(motion.name().toLowerCase(Locale.ROOT)).then(citizen("target",false).executes(c -> run(c,s -> {
            s.gov().propose(s.scope,s.actor(),motion,s.id("target"),s.now); GovernanceViews.show(s,"ballot",0);
        }))));
        scope.then(propose);
        for (boolean yes : List.of(true,false)) scope.then(literal(yes ? "approve" : "reject").then(uuid("proposal").executes(c -> run(c,s -> {
            s.gov().decide(s.scope,s.actor(),s.id("proposal"),yes,s.now); GovernanceViews.show(s,"ballot",0);
        }))));
        for (boolean city : List.of(true,false)) {
            var office = literal(city ? "city_office" : "state_office");
            scope.then(office.then(literal("define").then(argument("name",StringArgumentType.word()).then(argument("permissions",StringArgumentType.greedyString())
                    .suggests((c,b) -> SharedSuggestionProvider.suggest(city ? Governance.CITY_GRANTS : Governance.STATE_GRANTS,b))
                    .executes(c -> run(c,s -> {
                        var grants = Set.of(StringArgumentType.getString(c,"permissions").split(" +"));
                        s.gov().define(city,s.scope,s.actor(),StringArgumentType.getString(c,"name"),grants);
                        GovernanceViews.show(s,city ? "municipal" : "offices",0);
                    }))))).then(literal("appoint").then(argument("name",StringArgumentType.word()).then(citizen("target",city).executes(c -> run(c,s -> {
                        s.gov().appoint(city,s.scope,s.actor(),StringArgumentType.getString(c,"name"),s.id("target"));
                        GovernanceViews.show(s,city ? "municipal" : "offices",0);
                    }))))));
        }
        scope.then(literal("mayor").then(citizen("target",true).executes(c -> run(c,s -> {
            UUID target = s.id("target");
            Governance.check(s.data.role(s.scope,s.actor()) == CityRole.OWNER && s.data.isCitizen(s.scope,target) && !target.equals(s.actor()));
            s.prepare(label("mayor",GovernanceViews.playerName(s,target)),fresh -> {
                Governance.check(fresh.data.role(fresh.scope,fresh.actor()) == CityRole.OWNER);
                fresh.data.transferSettlement(fresh.scope,target);
            });
        }))));
        scope.then(literal("reconvene").requires(source -> source.hasPermission(3)).then(uuid("member").executes(c -> run(c,s -> {
            UUID colleague=s.id("member");
            s.prepare(label("reconvene",colleague.toString()),fresh -> {
                Governance.check(fresh.ctx.getSource().hasPermission(3));
                fresh.gov().reconvene(fresh.scope,colleague);
            });
        }))));
        scope.then(literal("recover").requires(source -> source.hasPermission(3)).then(uuid("expected").then(uuid("successor").executes(c -> run(c,s -> {
            UUID expected = s.id("expected"), successor = s.id("successor");
            s.prepare(label("recover",successor.toString()),fresh -> {
                Governance.check(fresh.ctx.getSource().hasPermission(3));
                fresh.gov().recover(fresh.scope,expected,successor,fresh.now);
            });
        })))));
        var diagnose=literal("diagnose").requires(source -> source.hasPermission(3)).then(uuid("state").executes(c -> {
            var data=KingdomService.get(c.getSource().getServer()).data();
            UUID id=UuidArgument.getUuid(c,"state");
            if(!data.available() || data.byId(id)==null) { c.getSource().sendFailure(label("denied")); return 0; }
            var charter=data.governance.charter(id);
            c.getSource().sendSuccess(() -> label("diagnostic",id.toString(),charter.form.name(),data.byId(id).rulerId().toString(),
                    charter.stage.name(),String.valueOf(charter.ballot),charter.deadline,charter.electorate.size(),charter.votes.size(),
                    charter.proposal==null?"—":charter.proposal.id().toString()),false);
            return 1;
        }));
        return literal("government").then(diagnose).then(scope).executes(c -> {
            var player = c.getSource().getPlayerOrException();
            var data = KingdomService.get(c.getSource().getServer()).data();
            try {
                var state = data.playerKingdom(player.getUUID());
                var city = data.citizenCity(player.getUUID());
                if (state == null && city == null) { c.getSource().sendFailure(label("no_context")); return 0; }
                var s = new Session(c,player,data,state == null ? city.id() : state.id(),c.getSource().getServer().overworld().getGameTime());
                GovernanceViews.show(s,state == null ? "municipal" : "overview",0);
                return 1;
            } catch (FoundingException e) { c.getSource().sendFailure(Component.translatable(e.translationKey())); return 0; }
        });
    }
    private static void requireMonarch(Session s) {
        Governance.check(s.gov().form(s.scope) == Governance.Form.MONARCHY && s.data.kingdomRole(s.scope,s.actor()) == KingdomRole.RULER);
    }
}
