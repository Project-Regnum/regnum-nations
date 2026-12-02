package dev.sakhno.regnum.nations.kingdom;

import dev.sakhno.regnum.nations.networking.DiplomacyPayloads.*;
import net.fabricmc.fabric.api.networking.v1.*;

public final class DiplomacyServer {
    private DiplomacyServer() { }
    public static void initialize() {
        DiplomacyConfig.load();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> KingdomService.get(server).diplomacy().expireDue());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> KingdomService.get(server).diplomacy().expireDue());
        PayloadTypeRegistry.playC2S().register(dev.sakhno.regnum.nations.networking.InterstatePayloads.Request.TYPE,dev.sakhno.regnum.nations.networking.InterstatePayloads.Request.CODEC);
        PayloadTypeRegistry.playS2C().register(dev.sakhno.regnum.nations.networking.InterstatePayloads.State.TYPE,dev.sakhno.regnum.nations.networking.InterstatePayloads.State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(dev.sakhno.regnum.nations.networking.InterstatePayloads.Request.TYPE,(request,context) -> {
            var player=context.player();
            String rejected=KingdomManagementServer.gate(player,request.sequence(),request.action()!=dev.sakhno.regnum.nations.networking.InterstatePayloads.Action.VIEW);
            var reply=rejected==null?KingdomService.get(context.server()).diplomacy().handle(player,request):DiplomacyService.error(request.sequence(),rejected);
            if (ServerPlayNetworking.canSend(player,dev.sakhno.regnum.nations.networking.InterstatePayloads.State.TYPE)) ServerPlayNetworking.send(player,reply);
        });
        var browse=dev.sakhno.regnum.nations.networking.InterstatePayloads.Browse.TYPE;
        var state=dev.sakhno.regnum.nations.networking.InterstatePayloads.State.TYPE;
        var profile=dev.sakhno.regnum.nations.networking.InterstatePayloads.Profile.TYPE;
        PayloadTypeRegistry.playS2C().register(profile,dev.sakhno.regnum.nations.networking.InterstatePayloads.Profile.CODEC);
        PayloadTypeRegistry.playC2S().register(browse,dev.sakhno.regnum.nations.networking.InterstatePayloads.Browse.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(browse,(request,context) -> {
            var player=context.player();
            String rejected=KingdomManagementServer.gate(player,request.sequence(),false);
            var service=KingdomService.get(context.server()).diplomacy();
            var reply=rejected==null?service.browse(player,request):DiplomacyService.error(request.sequence(),rejected);
            if (ServerPlayNetworking.canSend(player,state)) ServerPlayNetworking.send(player,reply);
            if (rejected==null&&request.focus()!=null&&ServerPlayNetworking.canSend(player,profile)) {
                var details=service.profile(player,reply,request.focus());
                if (details!=null) ServerPlayNetworking.send(player,details);
            }
        });
        PayloadTypeRegistry.playC2S().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.playS2C().register(State.TYPE,State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,context) -> {
            var player=context.player();
            String rejected=KingdomManagementServer.gate(player,request.sequence(),request.action()!=Action.VIEW);
            State reply=rejected==null?KingdomService.get(context.server()).diplomacy().handle(player,request):DiplomacyService.legacyError(request.sequence(),rejected);
            if (ServerPlayNetworking.canSend(player,State.TYPE)) ServerPlayNetworking.send(player,reply);
        });
    }
}
