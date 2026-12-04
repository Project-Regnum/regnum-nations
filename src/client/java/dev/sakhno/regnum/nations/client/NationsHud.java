package dev.sakhno.regnum.nations.client;

import dev.sakhno.regnum.nations.client.ui.KingdomManagementScreen;
import dev.sakhno.regnum.nations.api.client.v1.NationsIdentity;
import dev.sakhno.regnum.nations.client.heraldry.HeraldryClient;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Arms;
import java.util.UUID;
import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Icon;
import dev.sakhno.regnum.ui.client.hud.HudNotices;
import dev.sakhno.regnum.ui.client.hud.InventoryModules;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

final class NationsHud {
    private static final String TERRITORY = "territory.regnum-nations.";
    private static final String DIPLOMACY = "diplomacy.regnum-nations.notification.";
    private static final String WARFARE = "warfare.regnum-nations.notification.";

    private NationsHud() { }

    static void initialize() {
        InventoryModules.register(0, Component.translatable("ui.regnum-nations.nations"), Icon.CROWN,
                () -> ClientPlayNetworking.canSend(KingdomManagementPayloads.Request.TYPE), false,
                (client, parent) -> client.setScreen(new KingdomManagementScreen(null, parent)));
        ClientReceiveMessageEvents.ALLOW_GAME.register(NationsHud::allowVanilla);
    }

    private static boolean allowVanilla(Component message, boolean overlay) {
        if (!HudNotices.canShow() || message.getSiblings().size() < 3
                || !key(message.getSiblings().getFirst()).equals("chat.regnum-nations.prefix")) return true;
        Component body = message.getSiblings().get(2);
        if (body.getContents() instanceof TranslatableContents contents
                && contents.getKey().equals("chat.regnum-nations.warning")
                && contents.getArgs().length == 1 && contents.getArgs()[0] instanceof Component inner) body = inner;
        String key = key(body);
        if (key.equals(TERRITORY + "crossing") && overlay && body.getContents() instanceof TranslatableContents crossing) {
            var args = crossing.getArgs();
            if (args.length < 3) return true;
            Component status = component(args[0]);
            Component city = component(args[1]);
            Component realm = component(args[2]);
            boolean foreign = key(status).equals(TERRITORY + "foreign_territory");
            boolean wilderness = city.getString().isBlank();
            Component name = wilderness ? status : city;
            Component detail = wilderness ? Component.empty() : realm.getString().isBlank() ? status
                    : status.copy().append(" · ").append(realm);
            return !HudNotices.show("territory", foreign ? Icon.STANDARD : wilderness ? Icon.LAND : Icon.CITY,
                    arms(args), name, detail, false);
        }
        if (key.equals(TERRITORY + "border_near") || key.equals(TERRITORY + "disputed_warning")) {
            return !HudNotices.show("border", Icon.ALERT, title("border"), body, key.endsWith("disputed_warning"));
        }
        if (key.startsWith(WARFARE)) {
            return !HudNotices.show("siege", Icon.SIEGE, title("warfare"), body, key.endsWith(".active"));
        }
        if (key.startsWith(DIPLOMACY)) {
            boolean danger = key.endsWith(".war");
            return !HudNotices.show("diplomacy", danger ? Icon.WAR : Icon.TREATY, title("diplomacy"), body, danger);
        }
        if (key.equals("citizen.regnum-nations.invitation") || key.equals("city.regnum-nations.invitation")) {
            HudNotices.show("invitation", Icon.PEOPLE, title("invitation"),
                    key.equals("citizen.regnum-nations.invitation") ? Component.translatable(key,
                            ((TranslatableContents)body.getContents()).getArgs()) : title("invitation_chat"), true);
            // Keep the original clickable accept and decline actions in chat.
        }
        return true;
    }

    private static Arms arms(Object[] args) {
        if (args.length < 4) return null;
        try {
            var id = UUID.fromString(component(args[3]).getString());
            if (HeraldryClient.hasArms(id)) return (g, x, y, width, height) ->
                    NationsIdentity.drawKingdomArms(g, id, x, y, width, height);
        } catch (IllegalArgumentException ignored) {
            // Wilderness and independent towns have no kingdom insignia.
        }
        return null;
    }

    private static Component title(String key) {
        return Component.translatable("hud.regnum-nations." + key);
    }

    private static Component component(Object arg) {
        return arg instanceof Component text ? text : Component.literal(String.valueOf(arg));
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }
}
