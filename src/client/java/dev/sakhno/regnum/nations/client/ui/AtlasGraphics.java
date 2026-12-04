package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.RegnumNations;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import com.mojang.math.Axis;
import dev.sakhno.regnum.ui.client.RegnumUi;

/** Pixel markers and fog for the political map. */
final class AtlasGraphics {
    static final int LEATHER=0xff101714, PAPER=RegnumUi.PANEL, BRASS=RegnumUi.BRASS;
    static final int ETCH=RegnumUi.BORDER, RULE=0xff77715a, SHADOW=RegnumUi.RECESS, LIGHT=0xffd3bc89;
    private static final ResourceLocation ORNAMENTS=RegnumNations.id("textures/gui/atlas/ornaments.png");
    private AtlasGraphics() { }

    private static void sprite(GuiGraphics g,int x,int y,int u,int v,int w,int h,int scale) {
        g.blit(ORNAMENTS,x,y,w*scale,h*scale,(float)u,(float)v,w,h,256,128);
    }

    /** Fixed-size map symbols; roof and royal banner carry the disclosed political color. */
    static void mapSettlement(GuiGraphics g,int x,int y,boolean capital,int color) {
        int u=capital?160:128;
        sprite(g,x-7,y-7,u,0,15,15,1);
        g.setColor(((color>>>16)&255)/255f,((color>>>8)&255)/255f,(color&255)/255f,1);
        sprite(g,x-7,y-7,u+16,0,15,15,1);
        g.setColor(1,1,1,1);
    }
    static void mapPlayer(GuiGraphics g,int x,int y,float yaw) {
        g.pose().pushPose();
        g.pose().translate(x+0.5f,y+0.5f,0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(yaw+180));
        sprite(g,-3,-3,192,0,7,7,1);
        g.pose().popPose();
    }
    /** Static parchment hatching beneath transparent unknown terrain, never a terrain sample. */
    static void mapFog(GuiGraphics g,int left,int top,int right,int bottom) {
        g.fill(left,top,right,bottom,0xff303936);
        for (int y=top;y<bottom;y+=32) for (int x=left;x<right;x+=32) {
            g.fill(x+5,y+10,x+11,y+11,0xff35403b);
            g.fill(x+8,y+7,x+9,y+14,0xff35403b);
            g.fill(x+22,y+25,x+26,y+26,0xff2c3532);
        }
    }
}
