package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.RoyalTabs;
import dev.sakhno.regnum.nations.api.client.v1.NationsIdentity;
import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.nations.kingdom.PoliticalColors;
import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** A composed, read-only kingdom folio inside the existing management/network lifecycle. */
final class KingdomAtlasView {
    private static final int MAX_WIDTH=620,MAX_HEIGHT=286,NAV_Y=13;
    private static final int COMPACT_HEADER=110,WIDE_HEADER=158;
    private final Font font;
    private final Overview kingdom;
    private final int x,y,width,height,headerBottom,textX,textWidth,bannerX,bannerY,bannerScale,color,bodyY,bodyWidth;
    private final boolean expanded;
    private final FolioBounds bounds;
    private final int pad,feedbackX,feedbackWidth;
    private final int eyebrowY,nameY,rulerY;
    private final Component name,ruler,capital,access,sealHint,status,recordLabel,claimsHint,empty;
    private final String displayName,displayRuler,displayCount,displayAnchor,realmLabel;
    private final List<AbstractWidget> widgets=new ArrayList<>();
    final Button refresh;
    final Button initialFocus;
    final Button disclosure;
    final Readout record;

    KingdomAtlasView(Font font,int screenWidth,int screenHeight,State state,boolean expanded,
                     Runnable refreshAction,Runnable closeAction,Runnable relocateAction,Runnable administrationAction,Runnable diplomacyAction,IntConsumer navigate,Runnable toggle,boolean loading,boolean failed) {
        this.font=font; this.expanded=expanded;
        kingdom=state==null?null:state.overview();
        bounds=folioBounds(screenWidth,screenHeight,MAX_WIDTH,screenWidth-MARGIN*2>=500?MAX_HEIGHT:256);
        width=bounds.width(); height=bounds.height(); x=bounds.x(); y=bounds.y(); pad=bounds.pad();
        boolean wide=width>=500&&bounds.contentBottom()>=y+WIDE_HEADER+PAD+49;
        bannerScale=wide?2:1; bannerX=x+(wide?pad+4:pad); bannerY=y+40;
        headerBottom=y+(wide?WIDE_HEADER:COMPACT_HEADER);
        textX=x+pad+(wide?94:50); textWidth=bounds.right()-textX;
        eyebrowY=y+(wide?50:42); nameY=eyebrowY+14; rulerY=eyebrowY+(wide?42:36);
        bodyY=headerBottom+(wide?PAD:GAP); bodyWidth=bounds.contentWidth();
        color=kingdom==null?AtlasGraphics.ETCH:PoliticalColors.rgb(kingdom.color());
        name=kingdom==null?text("atlas_no_realm"):Component.literal(kingdom.name());
        ruler=kingdom==null||kingdom.founder().isEmpty()?Component.empty():text("atlas_ruled_by",kingdom.founder());
        capital=kingdom==null?Component.empty():text("atlas_capital_in",dimension(kingdom.dimension()));
        access=kingdom==null?text("atlas_independent"):text(kingdom.manager()?"atlas_ruler_access":state.ownKingdom()!=null&&state.ownKingdom().equals(kingdom.id())?"atlas_affiliated_access":"visitor_access");
        status=kingdom==null?Component.empty():Component.translatable("message.regnum-nations.capital."+kingdom.status());
        sealHint=kingdom==null?text("atlas_no_realm"):HeraldryScreen.message("title");
        claimsHint=kingdom==null?Component.empty():text("kingdom_claim_count",kingdom.claims());
        empty=loading?text("loading"):failed?text("view_error"):state==null||state.city()==null?text("no_city"):text(state.city().manager()?"city_state_hint":"city_state_visitor_hint");
        recordLabel=text(expanded?"atlas_record_close":"atlas_record_open");
        displayName=ellipsize(font,name,textWidth/2);
        displayRuler=ellipsize(font,ruler,textWidth);
        displayCount=kingdom==null?"":Long.toString(kingdom.claims());
        Component anchorStatus=kingdom==null?Component.empty():text(switch(kingdom.status()) {
            case "present" -> "atlas_anchor_present"; case "missing" -> "atlas_anchor_missing"; default -> "atlas_anchor_unresolved";
        });
        displayAnchor=anchorStatus.getString();
        realmLabel=ellipsize(font,kingdom==null?text("atlas_volume"):!kingdom.manager()?access:text("atlas_sovereign"),textWidth);

        var tabs=AtlasWidgets.tabs(font,bounds.left(),y+NAV_Y,bodyWidth,1,color,navigate,
                kingdom!=null&&dev.sakhno.regnum.nations.api.client.v1.EconomyUi.available(dev.sakhno.regnum.nations.api.v1.EntityRef.Scope.KINGDOM));
        widgets.addAll(tabs);
        initialFocus=tabs.get(Math.min(1,tabs.size()-1));
        if (kingdom==null) {
            record=null; disclosure=null;
            widgets.add(paragraph(font,bounds.left(),bodyY,bodyWidth-GAP,Math.max(CONTROL,bounds.contentBottom()-bodyY),empty));
        } else {
            disclosure=new RoyalButton(bounds.left(),bounds.disclosureY(),Math.min(bodyWidth/3-GAP,font.width(recordLabel)+PAD*2),recordLabel,b -> toggle.run());
            widgets.add(disclosure);
            var technical=new ArrayList<Component>();
            technical.add(text("atlas_raw_anchor",kingdom.capital().toShortString()));
            technical.add(dimension(kingdom.dimension()));
            technical.add(text("state_anchor",status));
            technical.add(text("sovereign_color",text("color_"+kingdom.color())));
            record=expanded?new Readout(font,bounds.left(),bodyY,bodyWidth-GAP,Math.max(CONTROL,bounds.contentBottom()-bodyY),technical):null;
            if (record!=null) widgets.add(record);
        }
        Component adminLabel=Component.translatable("kingdom_admin.regnum-nations.title");
        int[] actions=RoyalTabs.rowWidths(font,bodyWidth,CONTROL*2,text("refresh"),adminLabel,text("close"));
        int diplomacyWidth=(bodyWidth-2*GAP)/3;
        var diplomacyButton=new RoyalButton(bounds.right()-diplomacyWidth,bounds.disclosureY(),diplomacyWidth,
                Component.translatable("diplomacy.regnum-nations.title"),b -> diplomacyAction.run());
        diplomacyButton.setTooltip(null); widgets.add(diplomacyButton);
        if (kingdom!=null&&kingdom.manager()) {
            int relocationWidth=diplomacyWidth;
            widgets.add(new RoyalButton(bounds.left()+diplomacyWidth+GAP,bounds.disclosureY(),relocationWidth,
                    text("relocate"),b -> relocateAction.run()));
        }
        refresh=new RoyalButton(bounds.left(),bounds.footerY(),actions[0],text("refresh"),b -> refreshAction.run());
        widgets.add(refresh);
        widgets.add(new RoyalButton(bounds.right()-actions[2],bounds.footerY(),actions[2],text("close"),b -> closeAction.run()));
        var administrationButton=new RoyalButton(refresh.getRight()+GAP,bounds.footerY(),actions[1],adminLabel,b -> administrationAction.run());
        administrationButton.setTooltip(null); widgets.add(administrationButton);
        feedbackX=refresh.getRight()+GAP+actions[1]+GAP; feedbackWidth=Math.max(0,bounds.right()-actions[2]-GAP-feedbackX);
    }
    List<AbstractWidget> widgets() { return widgets; }
    Component narration() {
        var result=text("atlas_title").copy().append(". ").append(name).append(". ").append(ruler).append(". ").append(capital)
                .append(". ").append(access).append(". ").append(sealHint).append(". ").append(claimsHint).append(". ").append(status);
        if (kingdom==null) result.append(". ").append(empty);
        return result;
    }
    void render(GuiGraphics g,Component feedback,boolean failed,OverviewDetails details) {
        g.fill(0,0,g.guiWidth(),g.guiHeight(),BACKGROUND);
        // Subtle offsets give the folio thickness without adding another large content panel.
        g.fill(x+7,y+height,x+width-4,y+height+2,AtlasGraphics.SHADOW);
        RoyalGraphics.surface(g,x,y,width,height,RoyalGraphics.Scene.COURT);
        if (kingdom!=null) RoyalGraphics.panel(g,x+pad-5,y+39,width-pad*2+10,headerBottom-y-40);
        g.fill(bounds.left(),y+36,bounds.right(),y+37,AtlasGraphics.ETCH);
        if (kingdom!=null) RoyalGraphics.heraldry(g, (graphics, bx, by, bw, bh) -> NationsIdentity.drawKingdomArms(graphics, kingdom.id(), bx, by, bw, bh),color,RoyalGraphics.Icon.CROWN,bannerX,bannerY,43*bannerScale);
        g.drawString(font,realmLabel,textX,eyebrowY,AtlasGraphics.LIGHT,false);
        g.pose().pushPose(); g.pose().translate(textX,nameY,0); g.pose().scale(2,2,1);
        g.drawString(font,displayName,0,0,INK,false); g.pose().popPose();
        if (!displayRuler.isEmpty()) g.drawString(font,displayRuler,textX,rulerY,INK,false);
        Component seat = details==null || details.capital().isEmpty() ? capital : NationsUiText.royal("seat",details.capital());
        RoyalGraphics.line(g,font,seat,textX,rulerY+14,textWidth,RoyalGraphics.MUTED);
        if (bannerScale==2) RoyalGraphics.line(g,font,
                details==null || details.form().isEmpty() ? access : Component.translatable("governance.regnum-nations."+details.form()),
                textX,rulerY+28,textWidth,RoyalGraphics.GOLD);
        RoyalGraphics.divider(g,bounds.left(),headerBottom,bodyWidth);
        if (kingdom!=null&&record==null) {
            int columns = details==null ? 2 : 3;
            int w=(bodyWidth-(columns-1)*GAP)/columns;
            RoyalGraphics.statCard(g,font,RoyalGraphics.Icon.LAND,text("atlas_claimed_chunks"),
                    Component.literal(displayCount),bounds.left(),bodyY-3,w,46);
            RoyalGraphics.statCard(g,font,RoyalGraphics.Icon.CITY,text("atlas_anchor"),
                    Component.literal(displayAnchor),bounds.left()+w+GAP,bodyY-3,w,46);
            if (details!=null) RoyalGraphics.statCard(g,font,RoyalGraphics.Icon.PEOPLE,NationsUiText.royal("realm_members"),
                    NationsUiText.royal("realm_counts",details.cities(),details.citizens()),bounds.left()+2*(w+GAP),bodyY-3,w,46);
        }
        // Feedback is separate from primary information; full text remains in its hover and narration.
        if (!feedback.getString().isEmpty()) g.drawString(font,ellipsize(font,feedback,feedbackWidth),feedbackX,bounds.footerY()+(CONTROL-LINE)/2,failed?ERROR:MUTED,false);
    }
    void renderHover(GuiGraphics g,int mx,int my,Component feedback) {
        if (record!=null) record.renderTooltip(g,mx,my);
        if (font.width(name)>textWidth/2&&hit(mx,my,textX,nameY-2,textWidth,CONTROL+2)) tooltip(g,font,name,mx,my);
        if (font.width(feedback)>feedbackWidth&&hit(mx,my,feedbackX,bounds.footerY(),feedbackWidth,CONTROL)) tooltip(g,font,feedback,mx,my);
    }
    private static boolean hit(int mx,int my,int x,int y,int w,int h) { return mx>=x&&mx<x+w&&my>=y&&my<y+h; }

}
