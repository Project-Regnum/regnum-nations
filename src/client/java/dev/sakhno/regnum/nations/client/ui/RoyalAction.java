package dev.sakhno.regnum.nations.client.ui;

import java.time.Duration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.RoyalGraphics.*;

/** Native button semantics with royal navigation, action and ledger-row presentations. */
class RoyalAction extends Button {
    enum Style { SECONDARY, PRIMARY, DANGER, NAVIGATION, ROW, ICON }

    private final Icon icon;
    private final Scene scene;
    private final Style style;
    private boolean selected;
    private long pressedUntil;

    RoyalAction(int x, int y, int w, int h, Component label, Icon icon, Style style, Scene scene, Runnable press) {
        super(x, y, w, h, label, b -> press.run(), DEFAULT_NARRATION);
        this.icon = icon;
        this.scene = scene;
        this.style = style;
        if (style == Style.ICON || style != Style.ROW && Minecraft.getInstance().font.width(label) > w - 28) {
            setTooltip(Tooltip.create(label));
            setTooltipDelay(Duration.ofMillis(450));
        }
    }

    void selected(boolean value) { selected = value; }

    @Override public void onPress() {
        pressedUntil = System.nanoTime() + 120_000_000L;
        super.onPress();
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        boolean pressed = active && System.nanoTime() < pressedUntil;
        boolean hover = active && isHovered();
        Metal metal = !active ? Metal.DISABLED : pressed ? Metal.PRESSED : isFocused() ? Metal.FOCUS
                : hover ? Metal.HOVER : selected ? Metal.SELECTED : style == Style.DANGER ? Metal.DANGER
                : style == Style.PRIMARY ? Metal.FRAME : Metal.NORMAL;
        int base = !active ? 0xff252b2d : pressed ? 0xff3e302a : hover ? 0xff364747 : selected ? 0xff2a4440
                : style == Style.DANGER ? 0xff412b32 : style == Style.PRIMARY ? 0xff413629 : 0xff243238;
        if (style == Style.ROW) {
            g.fill(x, y, x + w, y + h - 1, base);
            g.fill(x, y + h - 1, x + w, y + h, RULE);
            if (selected || isFocused() || hover) g.fill(x, y, x + 2, y + h - 1, selected ? GREEN : GOLD);
            if (isFocused()) g.fill(x + w - 1, y, x + w, y + h - 1, GOLD);
        } else {
            g.fillGradient(x + 2, y + 2, x + w - 2, y + h - 2, base, 0xff192226);
            if (scene != null && h >= 32) {
                scene(g, scene, x + 4, y + 4, w - 8, h - 8);
                g.fillGradient(x + 4, y + 4, x + w - 4, y + h - 4,
                        !active ? 0xb0192226 : hover ? 0x23192226 : 0x54192226, 0xf3172024);
            }
            rim(g, x, y, w, h, metal);
        }
        g.enableScissor(x + 3, y + 2, x + w - 3, y + h - 2);
        renderLabel(g, Minecraft.getInstance().font, !active ? MUTED : style == Style.DANGER ? RED : INK, pressed ? 1 : 0);
        g.disableScissor();
    }

    protected void renderLabel(GuiGraphics g, Font font, int color, int offset) {
        int x = getX() + offset, y = getY() + offset, w = getWidth(), h = getHeight();
        int middle = y + h / 2;
        if (style == Style.ICON) {
            icon(g, icon, x + (w - 16) / 2, middle - 8, 16);
        } else if (style == Style.NAVIGATION && h >= 41) {
            icon(g, icon, x + (w - 24) / 2, y + (h - 36) / 2, 24);
            g.drawCenteredString(font, KingdomUi.ellipsize(font, getMessage(), w - 12), x + w / 2, y + h - 16, color);
        } else {
            if (icon != null) icon(g, icon, x + 5, middle - 8, 16);
            int left = icon == null ? 7 : 24;
            line(g, font, getMessage(), x + left, middle - 4, w - left - 6, color);
        }
    }

    @Override public void updateWidgetNarration(NarrationElementOutput output) {
        super.updateWidgetNarration(output);
        if (selected) output.add(NarratedElementType.HINT, KingdomUi.text("selected"));
    }
}
