package dev.sakhno.regnum.nations.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import dev.sakhno.regnum.ui.client.RoyalControlButton;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import static dev.sakhno.regnum.ui.client.RegnumUi.GOLD;

/** Map icon/indicator content; all framing and interaction states belong to RoyalButton. */
final class AtlasLayerButton extends RoyalControlButton {
    private int layerState=-1;
    private Component layerDescription=Component.empty();
    private static final RoyalGraphics.Icon[] LAYERS={RoyalGraphics.Icon.MAP,RoyalGraphics.Icon.CROWN,
            RoyalGraphics.Icon.LAND,RoyalGraphics.Icon.WAR};

    AtlasLayerButton(int x,int y,int width,Component label,OnPress press) {
        super(x,y,width,label,RoyalGraphics.Icon.ATLAS_LAYER,false,press);
    }
    void layerState(int value,Component description) {
        layerState=value; layerDescription=description; selected(true);
    }
    @Override protected MutableComponent createNarrationMessage() {
        MutableComponent message=super.createNarrationMessage();
        return layerState<0?message:message.append(". ").append(layerDescription);
    }
    @Override protected RoyalGraphics.Icon glyph() { return layerState < 0 ? super.glyph() : LAYERS[layerState]; }
    @Override protected void renderIndicator(GuiGraphics g,int accent) {
        if (layerState>=0) {
            int left=getX()+getWidth()/2-9;
            for (int i=0;i<4;i++) g.fill(left+i*5,getBottom()-3,left+i*5+4,getBottom()-1,
                    !active?AtlasGraphics.ETCH:i==layerState?GOLD:AtlasGraphics.ETCH);
        } else super.renderIndicator(g,accent);
    }
}
