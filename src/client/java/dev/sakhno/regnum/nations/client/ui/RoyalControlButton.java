package dev.sakhno.regnum.nations.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Map icon/indicator content; all framing and interaction states belong to RoyalButton. */
final class RoyalControlButton extends RoyalButton {
    enum Icon {
        NONE(null), CROWN(RoyalGraphics.Icon.CROWN), REFRESH(RoyalGraphics.Icon.REFRESH),
        LAYERS(RoyalGraphics.Icon.ATLAS_LAYER), MINUS(RoyalGraphics.Icon.REMOVE), PLUS(RoyalGraphics.Icon.ADD),
        CLOSE(RoyalGraphics.Icon.CLOSE);

        final RoyalGraphics.Icon glyph;
        Icon(RoyalGraphics.Icon glyph) { this.glyph=glyph; }
    }

    private final Icon icon;
    private final boolean iconOnly;
    private int layerState=-1;
    private Component layerDescription=Component.empty();
    private static final RoyalGraphics.Icon[] LAYERS={RoyalGraphics.Icon.MAP,RoyalGraphics.Icon.CROWN,
            RoyalGraphics.Icon.LAND,RoyalGraphics.Icon.WAR};

    RoyalControlButton(int x,int y,int width,Component label,Icon icon,boolean iconOnly,OnPress press) {
        super(x,y,width,label,press);
        this.icon=icon; this.iconOnly=iconOnly;
    }
    void layerState(int value,Component description) {
        layerState=value; layerDescription=description; selected(true);
    }
    @Override protected MutableComponent createNarrationMessage() {
        MutableComponent message=super.createNarrationMessage();
        return layerState<0?message:message.append(". ").append(layerDescription);
    }
    @Override protected void renderContent(GuiGraphics g,int color,int offset) {
        RoyalGraphics.Icon glyph=layerState<0?icon.glyph:LAYERS[layerState];
        int size=iconOnly?16:14;
        int left=iconOnly?getX()+(getWidth()-size)/2+offset:renderLabel(g,color,offset,glyph==null?0:size+ICON_GAP);
        if (glyph!=null) RoyalGraphics.icon(g,glyph,left,getY()+(getHeight()-size)/2+offset,size);
    }
    @Override protected void renderIndicator(GuiGraphics g,int accent) {
        if (layerState>=0) {
            int left=getX()+getWidth()/2-9;
            for (int i=0;i<4;i++) g.fill(left+i*5,getBottom()-3,left+i*5+4,getBottom()-1,
                    !active?AtlasGraphics.ETCH:i==layerState?GOLD:AtlasGraphics.ETCH);
        } else super.renderIndicator(g,accent);
    }
}
