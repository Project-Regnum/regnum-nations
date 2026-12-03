package dev.sakhno.regnum.nations.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Shared narrated confirmation for companion screens. Confirmation calls the supplied action
 * exactly once; the provider must still authorize its request on the server.
 */
public final class NationsConfirmationScreen extends RoyalScreen {
    private final Screen parent;
    private final Component explanation;
    private final Runnable confirmed;
    private final boolean destructive;
    private FolioBounds bounds;
    private boolean submitted;
    public NationsConfirmationScreen(Screen parent, Component title, Component explanation, boolean destructive, Runnable confirmed) {
        super(title); this.parent = parent; this.explanation = explanation.copy(); this.destructive = destructive;
        this.confirmed = java.util.Objects.requireNonNull(confirmed);
    }
    static FolioBounds measure(net.minecraft.client.gui.Font font,int width,int height,Component body) {
        int w=Math.min(width-2*MARGIN,380), pad=w<300?16:22;
        int lines=font.split(body,w-pad*2-GAP).size();
        int h=Math.clamp(79+lines*(font.lineHeight+2),104,Math.max(104,Math.min(height-2*MARGIN,234)));
        return new FolioBounds((width-w)/2,(height-h)/2,w,h,pad);
    }

    @Override protected void init() {
        bounds = measure(font,width,height,explanation);
        addRenderableWidget(paragraph(font, bounds.left(), bounds.y() + HEADER, bounds.contentWidth() - GAP,
                Math.max(CONTROL, bounds.footerY() - bounds.y() - HEADER - GAP), explanation));
        int w = (bounds.contentWidth() - GAP) / 2;
        var confirm = addRenderableWidget(new RoyalButton(bounds.left(), bounds.footerY(), w,
                Component.translatable("economy.regnum-nations.confirm"), b -> {
                    if (submitted) return;
                    submitted = true; b.active = false; minecraft.setScreen(parent); confirmed.run();
                }, destructive ? ButtonStyle.DANGER : ButtonStyle.PRIMARY).royal());
        confirm.active = !submitted;
        var cancel = addRenderableWidget(new RoyalButton(bounds.left() + w + GAP, bounds.footerY(), w, text("cancel"), b -> onClose()).royal());
        setInitialFocus(cancel);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public Component getNarrationMessage() { return title.copy().append(". ").append(explanation); }
    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, BACKGROUND);
        RoyalGraphics.folio(g,font,bounds,title,destructive?RoyalGraphics.Icon.ALERT:RoyalGraphics.Icon.TREATY,
                RoyalGraphics.Scene.DIPLOMACY,bounds.contentWidth());
        super.render(g, mx, my, delta);
    }
}
