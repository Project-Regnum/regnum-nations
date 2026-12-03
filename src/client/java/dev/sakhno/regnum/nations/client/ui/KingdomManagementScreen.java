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
    private RoyalOverview overview;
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
            for (AbstractWidget widget:atlas.widgets()) {
                if (widget instanceof RoyalButton button) button.royal();
                addRenderableWidget(widget);
            }
            refresh=atlas.refresh; readout=atlas.record;
            setInitialFocus(atlas.initialFocus);
        } else {
            civic=new CityAtlasView(font,width,height,state,section==Section.TERRITORIES,expandedCityRecord,this::request,this::onClose,this::relocate,
                    () -> minecraft.setScreen(new CitizenManagementScreen(this)),this::navigate,
                    () -> { expandedCityRecord=!expandedCityRecord; rebuildWidgets(); if (civic.disclosure!=null) setInitialFocus(civic.disclosure); },requested!=0,failed);
            for (AbstractWidget widget:civic.widgets()) {
                if (widget instanceof RoyalButton button) button.royal();
                addRenderableWidget(widget);
            }
            refresh=civic.refresh; readout=civic.record;
            setInitialFocus(civic.initialFocus);
        }
        if (refreshOnInit || state==null&&requested==0) { refreshOnInit=false; request(); }
    }
    private void overview() {
        overview = new RoyalOverview(font, width, height, state, overviewDetails);
        var city = state == null ? null : state.city();
        var realm = state == null ? null : state.overview();
        boolean ownState = realm != null && realm.id().equals(state.ownKingdom());
        boolean ownCity = city != null && city.id().equals(state.ownSettlement());
        addRenderableWidget(overview.destination(0, text("city_section"), RoyalGraphics.Icon.CITY, RoyalGraphics.Scene.TOWN, () -> navigate(0)));
        addRenderableWidget(overview.destination(1, text("kingdom_section"), RoyalGraphics.Icon.CROWN, RoyalGraphics.Scene.COURT, () -> navigate(1)));
        addRenderableWidget(overview.destination(2, Component.translatable("citizen_ui.regnum-nations.title"), RoyalGraphics.Icon.PEOPLE,
                RoyalGraphics.Scene.REGISTRY, () -> minecraft.setScreen(new CitizenManagementScreen(this))));
        var government = addRenderableWidget(overview.destination(3, text("government"), RoyalGraphics.Icon.GOVERNMENT, RoyalGraphics.Scene.COURT, () -> {
            UUID scope = ownState ? realm.id() : city.id();
            minecraft.getConnection().sendCommand("regnum government " + scope + (ownState ? " overview" : " municipal"));
        }));
        government.active = ownState || ownCity;
        addRenderableWidget(overview.destination(4, text("territories"), RoyalGraphics.Icon.LAND, RoyalGraphics.Scene.ATLAS, () -> navigate(2)));
        boolean hasPolity = state != null && (state.ownKingdom() != null || state.ownSettlement() != null);
        addRenderableWidget(overview.destination(5, text("diplomacy_section"), RoyalGraphics.Icon.TREATY, RoyalGraphics.Scene.DIPLOMACY,
                () -> minecraft.setScreen(new DiplomacyScreen(this)))).active = hasPolity;
        addRenderableWidget(overview.destination(6, text("wars"), RoyalGraphics.Icon.WAR, RoyalGraphics.Scene.WAR,
                () -> minecraft.setScreen(new WarfareScreen(this)))).active = hasPolity;
        var economy = economyTarget();
        addRenderableWidget(overview.destination(7, text("economy_section"), RoyalGraphics.Icon.COINS, RoyalGraphics.Scene.TOWN, () -> navigate(4)))
                .active = economy != null && dev.sakhno.regnum.nations.api.client.v1.EconomyUi.available(economy.scope());
        addRenderableWidget(overview.destination(8, text("map_section"), RoyalGraphics.Icon.MAP, RoyalGraphics.Scene.ATLAS, () -> navigate(3)));

        refresh = addRenderableWidget(new RoyalAction(overview.left, overview.footer + 3, 96, 20, text("refresh"),
                RoyalGraphics.Icon.REFRESH, RoyalAction.Style.SECONDARY, null, this::request));
        refresh.active = requested == 0;
        addRenderableWidget(new RoyalAction(overview.right - 22, overview.y + 9, 22, 21, text("close"),
                RoyalGraphics.Icon.CLOSE, RoyalAction.Style.ICON, null, this::onClose));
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
        if (section==Section.OVERVIEW && overview!=null) overview=new RoyalOverview(font,width,height,state,overviewDetails);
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
        return (atlas!=null?atlas.narration():civic!=null?civic.narration():overview!=null?overview.narration():title).copy().append(". ").append(status());
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        Component message=status();
        if (atlas!=null) atlas.render(g,message,failed,overviewDetails);
        else if (civic!=null) civic.render(g,message,failed);
        else {
            g.fill(0,0,width,height,BACKGROUND);
            overview.render(g, message, failed, requested!=0, mx, my);
        }
        super.render(g,mx,my,delta);
        if (atlas!=null) atlas.renderHover(g,mx,my,message);
        else if (civic!=null) civic.renderHover(g,mx,my,message);
    }
}
