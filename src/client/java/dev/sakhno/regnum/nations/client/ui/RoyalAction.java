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
        if (style == Style.ICON || style != Style.ROW && Minecraft.getInstance().font.width(label) > w - (icon == null ? 14 : 29)) {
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
        int color = control(g, x, y, w, h, active, hover, pressed, isFocused(), selected, style, scene);
        g.enableScissor(x + 3, y + 2, x + w - 3, y + h - 2);
        renderLabel(g, Minecraft.getInstance().font, color, pressed ? 1 : 0);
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
            int iconSize = style == Style.NAVIGATION && w < 110 ? 12 : 16;
            if (icon != null) icon(g, icon, x + 5, middle - iconSize / 2, iconSize);
            int left = icon == null ? 7 : iconSize + 8;
            int available = w - left - 5;
            if (h >= 26 && font.width(getMessage()) > available) {
                var lines=font.split(getMessage(),available);
                if (lines.size()==2) {
                    g.drawString(font,lines.get(0),x+left,middle-9,color,false);
                    g.drawString(font,lines.get(1),x+left,middle+1,color,false);
                } else line(g,font,getMessage(),x+left,middle-4,available,color);
            } else line(g, font, getMessage(), x + left, middle - 4, available, color);
        }
    }

    @Override public void updateWidgetNarration(NarrationElementOutput output) {
        super.updateWidgetNarration(output);
        if (selected) output.add(NarratedElementType.HINT, KingdomUi.text("selected"));
    }
}
