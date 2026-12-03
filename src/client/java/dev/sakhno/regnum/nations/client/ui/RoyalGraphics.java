package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.RegnumNations;
import dev.sakhno.regnum.nations.api.client.v1.NationsIdentity;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Royal UI pixel assets. Texture coordinates are independent of the player's GUI scale. */
final class RoyalGraphics {
    static final int INK = 0xffffeac6, MUTED = 0xffbdc0b3, GOLD = 0xffe7ba76;
    static final int GREEN = 0xffadd7b1, RED = 0xffffa698, RULE = 0xff46514e;
    private static final ResourceLocation ICONS = texture("icons"), FRAMES = texture("frames");
    private static final ResourceLocation BROCADE = texture("brocade"), STANDARD = texture("standard");
    private static final int SLICE = 12;

    enum Icon {
        CROWN, CITY, PEOPLE, GOVERNMENT, TREATY, WAR, COINS, MAP, LAND, STANDARD,
        CITIZEN, SHIELD, SOCKET, REFRESH, BACK, CLOSE, SEARCH, NEXT, PEACE, BALLOT,
        ADD, REMOVE, EDIT, CONFIRM, FILTER, COUNCIL, TREASURY, SIEGE, ALLIANCE, ALERT
    }

    enum Metal { FRAME, NORMAL, HOVER, PRESSED, SELECTED, DISABLED, DANGER, FOCUS }

    enum Scene {
        TOWN("town"), COURT("court"), ATLAS("atlas");

        final ResourceLocation image;
        Scene(String name) { image = texture(name); }
    }

    private RoyalGraphics() { }

    private static ResourceLocation texture(String name) {
        return RegnumNations.id("textures/gui/royal/" + name + ".png");
    }

    static Component text(String key, Object... args) {
        return Component.translatable("royal_ui.regnum-nations." + key, args);
    }

    static void icon(GuiGraphics g, Icon icon, int x, int y, int size) {
        int index = icon.ordinal();
        g.blit(ICONS, x, y, size, size, index % 8 * 16, index / 8 * 16, 16, 16, 128, 64);
    }

    private static void slice(GuiGraphics g, int x, int y, int column, Metal metal, int w, int h, int cut) {
        g.blit(FRAMES, x, y, (float)(column * SLICE), (float)(metal.ordinal() * SLICE + cut), w, h, 96, 96);
    }

    /** Fixed-size corners, tiled edges and an independently rendered center. */
    static void rim(GuiGraphics g, int x, int y, int w, int h, Metal metal) {
        int a = Math.min(SLICE, w / 2), b = Math.min(SLICE, h / 2);
        int cut = SLICE - b;
        slice(g, x, y, 0, metal, a, b, 0);
        slice(g, x + w - a, y, 2, metal, a, b, 0);
        slice(g, x, y + h - b, 5, metal, a, b, cut);
        slice(g, x + w - a, y + h - b, 7, metal, a, b, cut);
        for (int dx = a; dx < w - a; dx += SLICE) {
            int span = Math.min(SLICE, w - a - dx);
            slice(g, x + dx, y, 1, metal, span, b, 0);
            slice(g, x + dx, y + h - b, 6, metal, span, b, cut);
        }
        for (int dy = b; dy < h - b; dy += SLICE) {
            int span = Math.min(SLICE, h - b - dy);
            slice(g, x, y + dy, 3, metal, a, span, 0);
            slice(g, x + w - a, y + dy, 4, metal, a, span, 0);
        }
    }

    static void tapestry(GuiGraphics g, int x, int y, int w, int h) {
        for (int dy = 0; dy < h; dy += 48) for (int dx = 0; dx < w; dx += 48)
            g.blit(BROCADE, x + dx, y + dy, 0f, 0f, Math.min(48, w - dx), Math.min(48, h - dy), 48, 48);
    }

    static void scene(GuiGraphics g, Scene scene, int x, int y, int w, int h) {
        // Crop from the center of the original illustration while preserving its aspect ratio.
        float factor = Math.min(384f / w, 128f / h);
        int sw = Math.min(384, Math.round(w * factor)), sh = Math.min(128, Math.round(h * factor));
        g.blit(scene.image, x, y, w, h, (384 - sw) / 2f, (128 - sh) / 2f, sw, sh, 384, 128);
    }

    static void surface(GuiGraphics g, int x, int y, int w, int h, Scene scene) {
        tapestry(g, x, y, w, h);
        scene(g, scene, x + 4, y + 4, w - 8, 36);
        g.fillGradient(x + 4, y + 4, x + w - 4, y + 40, 0x74151a21, 0xf4152125);
        rim(g, x, y, w, h, Metal.FRAME);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xe61a252a);
        rim(g, x, y, w, h, Metal.NORMAL);
    }

    static void ribbon(GuiGraphics g, Font font, Component title, int x, int y, int w) {
        g.fillGradient(x + 2, y + 2, x + w - 2, y + 17, 0xffebc98c, 0xff937051);
        g.fill(x, y + 4, x + 2, y + 15, 0xffb69163);
        g.fill(x + w - 2, y + 4, x + w, y + 15, 0xffb69163);
        String label = KingdomUi.ellipsize(font, title, w - 12);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 5, 0xff28201c, false);
    }

    static void heading(GuiGraphics g, Font font, Component label, int x, int y, int w, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, KingdomUi.ellipsize(font, label, (int)(w / scale)), 0, 0, INK, true);
        g.pose().popPose();
    }

    static void line(GuiGraphics g, Font font, Component label, int x, int y, int w, int color) {
        g.drawString(font, KingdomUi.ellipsize(font, label, Math.max(0, w)), x, y, color, false);
    }

    static void wrapped(GuiGraphics g, Font font, Component label, int x, int y, int w, int color) {
        for (var line : font.split(label, w)) {
            g.drawString(font, line, x, y, color, false);
            y += font.lineHeight + 2;
        }
    }

    static void divider(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, RULE);
        icon(g, Icon.SOCKET, x + w / 2 - 8, y - 9, 16);
    }

    static void heraldry(GuiGraphics g, UUID realm, int color, Icon emblem, int x, int y, int w) {
        int h = w * 80 / 64;
        g.blit(STANDARD, x, y, w, h, 0f, 0f, 64, 80, 64, 80);
        if (realm != null) {
            int arms = w * 3 / 5;
            NationsIdentity.drawKingdomArms(g, realm, x + (w - arms) / 2, y + w / 4, arms, arms * 5 / 4);
        } else {
            int size = w / 2;
            int left = x + (w - size) / 2;
            int top = y + w / 3;
            g.fillGradient(left, top, left + size, top + size, color | 0xff000000, 0xff26363f);
            icon(g, emblem, left, top, size);
        }
    }

    static void badge(GuiGraphics g, Font font, Component label, int right, int y, int width, int color) {
        int w = Math.min(width, font.width(label) + 10);
        g.fill(right - w, y - 2, right, y + 10, 0xff243431);
        g.fill(right - w, y + 9, right, y + 10, 0xff4d6257);
        line(g, font, label, right - w + 5, y, w - 8, color);
    }

    static void loading(GuiGraphics g, int x, int y) {
        int phase = Math.floorMod(System.nanoTime() / 150_000_000L, 6);
        g.fill(x, y, x + 22, y + 3, 0xff131d21);
        g.fill(x + 1 + phase * 3, y + 1, x + 6 + phase * 3, y + 2, GOLD);
    }

    static void scrollbar(GuiGraphics g, int x, int y, int h, int start, int visible, int total) {
        if (total <= visible) return;
        int thumb = Math.min(h, Math.max(8, h * visible / total));
        int top = y + (h - thumb) * Math.clamp(start, 0, total - visible) / (total - visible);
        g.fill(x, y, x + 3, y + h, 0xff111b20);
        g.fill(x, top, x + 3, top + thumb, 0xff846449);
        g.fill(x, top, x + 1, top + thumb, GOLD);
    }
}
