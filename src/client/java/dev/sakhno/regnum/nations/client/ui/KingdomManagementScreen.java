package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads.*;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Compact snapshot inspector; the political map remains the single territory renderer. */
public final class KingdomManagementScreen extends RoyalScreen {
    private enum Section { CITY, KINGDOM, TERRITORIES, OVERVIEW }
    private final net.minecraft.client.gui.screens.Screen parent;
    private FolioBounds overviewBounds;
    private Section section=Section.CITY;
    private State state;
    private OverviewDetails overviewDetails;
    private UUID viewedCity;
    private int sequence;
    private long requested;
    private Component feedback=Component.empty();
    private boolean failed,pendingRead,refreshOnInit;
    private Button refresh;
    private Readout readout;
    private KingdomAtlasView atlas;
    private CityAtlasView civic;
    private boolean expandedAtlasRecord,expandedCityRecord;

    public KingdomManagementScreen(State initial) {
        this(initial,null);
    }
    public KingdomManagementScreen(State initial,net.minecraft.client.gui.screens.Screen parent) {
        super(text("nations")); state=initial; this.parent=parent;
        viewedCity=initial==null||initial.city()==null?null:initial.city().id();
        if (initial==null||initial.intent()==dev.sakhno.regnum.nations.networking.KingdomManagementPayloads.OPEN_MENU) section=Section.OVERVIEW;
        if (initial!=null&&!initial.result().isEmpty()) { feedback=Component.translatable(initial.result()); failed=!initial.success(); }
    }
    void inspectCity(UUID city) { viewedCity=city; section=Section.CITY; refreshOnOpen(); }
    public State state() { return state; }
    public void refreshOnOpen() { requested=0; sequence=0; refreshOnInit=true; }
    @Override protected void init() {
        atlas=null; civic=null; readout=null;
        if (section==Section.OVERVIEW) overview();
        else if (section==Section.KINGDOM) {
            atlas=new KingdomAtlasView(font,width,height,state,expandedAtlasRecord,this::request,this::onClose,this::relocate,() -> minecraft.setScreen(new KingdomAdministrationScreen(this)),() -> minecraft.setScreen(new DiplomacyScreen(this)),this::navigate,
                    () -> { expandedAtlasRecord=!expandedAtlasRecord; rebuildWidgets(); if (atlas.disclosure!=null) setInitialFocus(atlas.disclosure); },requested!=0,failed);
            for (AbstractWidget widget:atlas.widgets()) addRenderableWidget(widget);
            refresh=atlas.refresh; readout=atlas.record;
            setInitialFocus(atlas.initialFocus);
        } else {
            civic=new CityAtlasView(font,width,height,state,section==Section.TERRITORIES,expandedCityRecord,this::request,this::onClose,this::relocate,
                    () -> minecraft.setScreen(new CitizenManagementScreen(this)),this::navigate,
                    () -> { expandedCityRecord=!expandedCityRecord; rebuildWidgets(); if (civic.disclosure!=null) setInitialFocus(civic.disclosure); },requested!=0,failed);
            for (AbstractWidget widget:civic.widgets()) addRenderableWidget(widget);
            refresh=civic.refresh; readout=civic.record;
            setInitialFocus(civic.initialFocus);
        }
        if (refreshOnInit || state==null&&requested==0) { refreshOnInit=false; request(); }
    }
    private void overview() {
        overviewBounds=folioBounds(width,height,600,300);
        int x=overviewBounds.left(), y=overviewBounds.y()+37, w=overviewBounds.contentWidth();
        var info=state==null?text("loading"):state.city()==null?text("overview_no_city")
                :text("overview_city",state.city().name(),state.city().claims(),state.city().owner());
        if (state!=null&&state.overview()!=null)
            info=info.copy().append("\n").append(text("overview_state",state.overview().name(),state.overview().founder(),state.overview().claims()));
        var details=overviewDetails;
        if (details!=null) {
            info=info.copy().append("\n").append(text("overview_population",details.cities(),details.citizens()));
            if (!details.capital().isEmpty()) info=info.copy().append("\n").append(text("overview_capital",details.capital(),
                    Component.translatable("governance.regnum-nations."+details.form())));
            if (details.wars()>0||details.sieges()>0||details.proposals()>0)
                info=info.copy().append("\n\n").append(text("overview_activity",details.wars(),details.sieges(),details.proposals()));
            if (!details.election().isEmpty()) info=info.copy().append("\n").append(text("overview_election",
                    Component.translatable("governance.regnum-nations."+details.election()),details.electionGameDay()));
        }
        int navigationY=overviewBounds.footerY()-3*(CONTROL+GAP);
        int bodyX=state!=null&&state.overview()!=null?x+31:x;
        addRenderableWidget(paragraph(font,bodyX,y,w-(bodyX-x),Math.max(LINE,navigationY-y-GAP),info));
        int column=(w-2*GAP)/3;
        String[] keys={"city_section","kingdom_section","territories","diplomacy_section","wars","economy_section"};
        for (int i=0;i<keys.length;i++) {
            int index=i;
            var button=addRenderableWidget(new RoyalButton(x+(i%3)*(column+GAP),navigationY+(i/3)*(CONTROL+GAP),column,text(keys[i]),b -> {
                switch (index) {
                    case 0,1 -> navigate(index);
                    case 2 -> navigate(2);
                    case 3 -> minecraft.setScreen(new DiplomacyScreen(this));
                    case 4 -> minecraft.setScreen(new WarfareScreen(this));
                    case 5 -> navigate(4);
                    default -> throw new IllegalStateException();
                }
            }));
            if (i==3||i==4) button.active=state!=null&&(state.ownKingdom()!=null||state.ownSettlement()!=null);
            if (i==5) button.active=economyTarget()!=null&&dev.sakhno.regnum.nations.api.client.v1.EconomyUi.available(economyTarget().scope());
        }
        int shortcutY=navigationY+2*(CONTROL+GAP);
        boolean ownState=state!=null&&state.overview()!=null&&state.overview().id().equals(state.ownKingdom());
        boolean ownCity=state!=null&&state.city()!=null&&state.city().id().equals(state.ownSettlement());
        int mapWidth=ownState||ownCity?(w-GAP)/2:w;
        var map=addRenderableWidget(new RoyalButton(x,shortcutY,mapWidth,text(mapWidth==w?"open_map":"map_section"),b -> navigate(3)));
        if (mapWidth!=w) map.setTooltip(net.minecraft.client.gui.components.Tooltip.create(text("open_map")));
        if (ownState||ownCity) {
            UUID scope=ownState?state.overview().id():state.city().id();
            String view=ownState?"overview":"municipal";
            addRenderableWidget(new RoyalButton(x+mapWidth+GAP,shortcutY,w-mapWidth-GAP,text(ownState?"government":"municipal_government"),
                    b -> minecraft.getConnection().sendCommand("regnum government "+scope+" "+view)));
        }
        refresh=addRenderableWidget(new RoyalButton(x,overviewBounds.footerY(),(w-GAP)/2,text("refresh"),b -> request()));
        addRenderableWidget(new RoyalButton(x+(w+GAP)/2,overviewBounds.footerY(),(w-GAP)/2,text("close"),b -> onClose()));
    }

    private dev.sakhno.regnum.nations.api.v1.EntityRef economyTarget() {
        if (state==null) return null;
        if (section==Section.KINGDOM) return state.overview()==null?null:dev.sakhno.regnum.nations.api.v1.EntityRef.kingdom(state.overview().id());
        return state.city()==null?null:dev.sakhno.regnum.nations.api.v1.EntityRef.city(state.city().id());
    }

    @Override public void onClose() {
        if (parent instanceof PoliticalMapScreen) minecraft.setScreen(parent);
        else if (section!=Section.OVERVIEW) { section=Section.OVERVIEW; rebuildWidgets(); }
        else minecraft.setScreen(parent);
    }
    private void relocate() {
        if (state==null) return;
        boolean kingdom=section==Section.KINGDOM;
        UUID target=kingdom?(state.overview()==null?null:state.overview().id()):(state.city()==null?null:state.city().id());
        if (target!=null) minecraft.setScreen(new ObeliskRelocationScreen(this,target,kingdom));
    }
    private void navigate(int index) {
        if (index==4) {
            if (state==null) return;
            var target=economyTarget();
            if (target!=null&&dev.sakhno.regnum.nations.api.client.v1.EconomyUi.available(target.scope()))
                minecraft.setScreen(dev.sakhno.regnum.nations.api.client.v1.EconomyUi.screen(this,target));
        } else if (index==2) minecraft.setScreen(new TerritoryScreen(this));
        else if (index==3) minecraft.setScreen(new PoliticalMapScreen(this,false));
        else if (index==5) { section=Section.OVERVIEW; rebuildWidgets(); }
        else { section=Section.values()[index]; rebuildWidgets(); }
    }
    private void request() {
        if (minecraft.player==null||minecraft.level==null) return;
        if (!ClientPlayNetworking.canSend(Request.TYPE)) { failed=true; feedback=text("unavailable"); return; }
        requested=System.currentTimeMillis(); feedback=text("loading"); failed=false;
        if (!canRead()) { pendingRead=true; return; }
        pendingRead=false; readSent(); sequence=nextSequence(); var pos=minecraft.player.chunkPosition();
        ClientPlayNetworking.send(new Request(sequence,Action.VIEW,viewedCity,minecraft.level.dimension().location(),pos.x,pos.z));
    }
    public void invalidate() {
        sequence=nextSequence(); state=null; overviewDetails=null; requested=0; pendingRead=false; refreshOnInit=true;
        if (minecraft!=null&&minecraft.screen==this) { refreshOnInit=false; request(); rebuildWidgets(); }
    }
    public void acceptOverview(OverviewDetails reply) {
        if (state==null||state.city()==null||state.sequence()!=reply.sequence()||!state.city().id().equals(reply.city())) return;
        overviewDetails=reply;
        if (section==Section.OVERVIEW) rebuildWidgets();
    }
    public void accept(State reply) { if (reply.sequence()==sequence) { requested=0; update(reply); } }
    public void update(State reply) {
        if (reply.city()!=null||reply.result().isEmpty()||reply.result().equals("ui.regnum-nations.kingdom_missing")) {
            overviewDetails=null; state=reply; viewedCity=reply.city()==null?null:reply.city().id();
        }
        failed=!reply.result().isEmpty()&&!reply.success();
        feedback=reply.result().isEmpty()?Component.empty():Component.translatable(reply.result());
        if (failed&&state!=null&&state.city()!=null) feedback=text("stale_view",feedback);
        if (minecraft!=null&&minecraft.screen==this) {
            Component focused=getFocused() instanceof AbstractWidget widget?widget.getMessage():null;
            boolean inDetails=readout!=null&&getFocused()==readout;
            double scroll=readout==null?0:readout.scrollPosition();
            rebuildWidgets();
            if (readout!=null) { readout.restoreScroll(scroll); if (inDetails) setFocused(readout); }
            if (!inDetails&&focused!=null) for (var child:children())
                if (child instanceof AbstractWidget widget&&widget.getMessage().equals(focused)) { setFocused(widget); break; }
        }
    }
    @Override public void tick() {
        if (minecraft.player==null||minecraft.level==null) { onClose(); return; }
        if (pendingRead&&canRead()) request();
        if (requested!=0&&System.currentTimeMillis()-requested>10000) { requested=0; pendingRead=false; failed=true; feedback=text("timeout"); }
        refresh.active=requested==0;
    }
    private Component status() {
        if (state!=null&&state.city()!=null&&state.city().repair()) return Component.translatable("message.regnum-nations.founding.domain_repair");
        if (state!=null&&state.overview()!=null&&state.overview().capitalConflict()) return Component.translatable("message.regnum-nations.founding.capital_conflict");
        return feedback;
    }
    @Override public Component getNarrationMessage() {
        return (atlas!=null?atlas.narration():civic!=null?civic.narration():title).copy().append(". ").append(status());
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        Component message=status();
        if (atlas!=null) atlas.render(g,message,failed);
        else if (civic!=null) civic.render(g,message,failed);
        else {
            g.fill(0,0,width,height,BACKGROUND);
            var b=overviewBounds;
            frame(g,font,title,b.x(),b.y(),b.width(),b.height());
            if (state!=null&&state.overview()!=null)
                dev.sakhno.regnum.nations.api.client.v1.NationsIdentity.drawKingdomArms(g,state.overview().id(),b.left(),b.y()+37,24,30);
            if (!message.getString().isEmpty()) g.drawString(font,ellipsize(font,message,b.contentWidth()),b.left(),b.y()+25,failed?ERROR:MUTED,false);
        }
        super.render(g,mx,my,delta);
        if (atlas!=null) atlas.renderHover(g,mx,my,message);
        else if (civic!=null) civic.renderHover(g,mx,my,message);
    }
}
