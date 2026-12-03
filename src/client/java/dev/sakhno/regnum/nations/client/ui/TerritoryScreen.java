package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.networking.TerritoryPayloads.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;
import static dev.sakhno.regnum.nations.networking.TerritoryPayloads.PAGE_SIZE;

/** Territory folio: server snapshots, local adjacency preview and explicit destructive confirmation. */
public final class TerritoryScreen extends RoyalScreen {
    private final Screen parent;
    private State state;
    private Tab tab=Tab.LOCAL;
    private int page,sequence,offset,visible=PAGE_SIZE;
    private UUID city,kingdom,demand,confirmation;
    private DemandEntry selectedDemand;
    private ResourceLocation dimension;
    private int x,z,days=7;
    private boolean initial=true,queued,invalidated,failed;
    private long sent;
    private FolioBounds bounds;
    private RoyalTable table;
    private Component feedback=text("loading");
    private final List<Runnable> availability=new ArrayList<>();
    public TerritoryScreen(Screen parent) { super(message("title")); this.parent=parent; }
    public TerritoryScreen(Screen parent,ResourceLocation dimension,int x,int z) { this(parent); this.dimension=dimension; this.x=x; this.z=z; }
    private static Component message(String key,Object... args) { return Component.translatable("territory.regnum-nations."+key,args); }
    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private boolean busy() { return sent!=0||queued; }
    private void button(int x,int y,int w,int h,Component label,Runnable action,BooleanSupplier enabled,ButtonStyle style) {
        Button button=addRenderableWidget(new RoyalButton(x,y,w,label,b -> action.run(),style).royal());
        button.setHeight(h);
        button.setTooltip(null); availability.add(() -> button.active=enabled.getAsBoolean());
        if (label.equals(text("cancel"))) setInitialFocus(button);
    }
    private void button(int x,int y,int w,Component label,Runnable action,BooleanSupplier enabled,ButtonStyle style) { button(x,y,w,CONTROL,label,action,enabled,style); }
    @Override protected void init() {
        availability.clear(); table=null; bounds=folioBounds(width,height,680,380); int w=bounds.contentWidth();
        button(bounds.right()-116,bounds.y()+8,116,message("map"),
                () -> minecraft.setScreen(new PoliticalMapScreen(null,false,this)),() -> !busy()&&confirmation==null,ButtonStyle.PRIMARY);
        sections(bounds.left(),bounds.y()+48,w,tab,Tab.values(),value -> message("tab."+key(value)),value -> {
            tab=value; page=offset=0; selectedDemand=null; demand=null; confirmation=null; read();
        },control -> { addRenderableWidget(control.royal()); availability.add(() -> control.active=!busy()&&confirmation==null&&(control.getMessage().equals(message("tab."+key(Tab.KINGDOM)))?state!=null&&state.kingdom()!=null:true)); },() -> !busy()&&confirmation==null);
        int top=bounds.y()+78,actionsY=bounds.footerY()-CONTROL-GAP,bodyHeight=Math.max(15,actionsY-top-GAP);
        if (confirmation!=null) {
            addRenderableWidget(paragraph(font,bounds.left(),top,w-GAP,bodyHeight,message("confirm_abandon",KingdomUi.dimension(dimension),x,z).copy().append("\n\n").append(details())));
        } else if (selectedDemand!=null) {
            DemandEntry d=selectedDemand;
            var description=message("demand_details",d.claimantName(),d.ownerName(),d.territory().cityName(),KingdomUi.dimension(d.territory().dimension()),d.territory().x(),d.territory().z(),date(d.createdAt()),d.expiresAt()==0?message("never"):Component.literal(date(d.expiresAt()))).copy().append("\n\n").append(message("political_only"));
            addRenderableWidget(paragraph(font,bounds.left(),top,w-GAP,bodyHeight,description));
        } else if (tab==Tab.LOCAL&&state!=null) {
            int size=Math.clamp(bodyHeight/7,8,20),grid=size*7,detailX=bounds.left()+grid+GAP;
            for (int i=0;i<state.cells().size();i++) {
                Cell c=state.cells().get(i); boolean chosen=c.dimension().equals(dimension)&&c.x()==x&&c.z()==z;
                var glyph=c.disputes()>0?RoyalGraphics.Icon.ALERT:c.city()==null
                        ?(c.adjacent()?RoyalGraphics.Icon.ADD:RoyalGraphics.Icon.SOCKET)
                        :Objects.equals(c.city(),state.city())?RoyalGraphics.Icon.CITY
                        :Objects.equals(c.kingdom(),state.kingdom())&&c.kingdom()!=null?RoyalGraphics.Icon.CROWN:RoyalGraphics.Icon.SHIELD;
                if (minecraft.player!=null&&minecraft.level!=null&&c.dimension().equals(minecraft.level.dimension().location())
                        &&c.x()==minecraft.player.chunkPosition().x&&c.z()==minecraft.player.chunkPosition().z) glyph=RoyalGraphics.Icon.CITIZEN;
                Button tile=addRenderableWidget(new TileButton(bounds.left()+i%7*size,top+i/7*size,size,c,glyph,chosen));
                availability.add(() -> tile.active=!busy());
            }
            addRenderableWidget(paragraph(font,detailX,top,w-grid-GAP*2,bodyHeight,details()));
        } else if (state!=null) {
            table=new RoyalTable(bounds.left(),top,w,List.of(RoyalGraphics.text("territorial_record"),
                    RoyalGraphics.text("record_detail")),23,w/2,w);
            visible=Math.clamp((bodyHeight-CONTROL-GAP-RoyalTable.HEADER)/RoyalTable.ROW,1,PAGE_SIZE);
            int total=tab==Tab.CITY?state.cells().size():tab==Tab.KINGDOM?state.cities().size():state.demands().size();
            offset=Math.clamp(offset,0,Math.max(0,total-1));
            for (int i=offset;i<Math.min(total,offset+visible);i++) {
                Component label, detail;
                Runnable open;
                if (tab==Tab.CITY) {
                    Cell c=state.cells().get(i);
                    label=Component.literal(c.x()+", "+c.z());
                    detail=RoyalGraphics.text("border_disputes",c.foreignEdges(),c.disputes());
                    open=() -> { tab=Tab.LOCAL; select(c); };
                } else if (tab==Tab.KINGDOM) {
                    CityEntry c=state.cities().get(i);
                    label=Component.literal(c.name());
                    detail=RoyalGraphics.text("claims_disputes",c.claims(),c.disputes());
                    open=() -> { city=c.id(); tab=Tab.CITY; page=offset=0; read(); };
                } else {
                    DemandEntry d=state.demands().get(i);
                    label=Component.literal(d.claimantName()+" / "+d.ownerName());
                    detail=Component.literal(d.territory().x()+", "+d.territory().z());
                    open=() -> { selectedDemand=d; demand=d.id(); rebuildWidgets(); };
                }
                var row=addRenderableWidget(table.row(i-offset,tab==Tab.KINGDOM?RoyalGraphics.Icon.CITY:RoyalGraphics.Icon.LAND,
                        List.of(new RoyalTable.Cell(label,RoyalGraphics.INK,false),
                                new RoyalTable.Cell(detail,RoyalGraphics.MUTED,false)),open));
                availability.add(() -> row.active=!busy());
            }
            if (total==0) addRenderableWidget(paragraph(font,bounds.left()+4,table.bodyY()+3,w-GAP,Math.max(9,bodyHeight-CONTROL-GAP-RoyalTable.HEADER-3),message("empty")));
            int y=top+bodyHeight-CONTROL;
            var prev=addRenderableWidget(new RoyalAction(bounds.left(),y,24,CONTROL,text("back"),RoyalGraphics.Icon.BACK,
                    RoyalAction.Style.ICON,null,() -> turn(-1,total)));
            var next=addRenderableWidget(new RoyalAction(bounds.right()-24,y,24,CONTROL,RoyalGraphics.text("next_records"),RoyalGraphics.Icon.NEXT,
                    RoyalAction.Style.ICON,null,() -> turn(1,total)));
            availability.add(() -> prev.active=!busy()&&(page>0||offset>0));
            availability.add(() -> next.active=!busy()&&(offset+visible<total||(page+1)*PAGE_SIZE<state.matches()));
        }
        if (state==null&&confirmation==null&&selectedDemand==null) addRenderableWidget(paragraph(font,bounds.left(),top,w-GAP,bodyHeight,feedback));
        int half=(w-GAP)/2;
        if (confirmation!=null) {
            button(bounds.left(),actionsY,half,message("confirm"),() -> send(Action.ABANDON),() -> !busy()&&canMutate(),ButtonStyle.DANGER);
            button(bounds.left()+half+GAP,actionsY,half,text("cancel"),() -> { confirmation=null; read(); },() -> !busy(),ButtonStyle.NORMAL);
        } else if (selectedDemand!=null) {
            button(bounds.left(),actionsY,half,message("withdraw"),() -> send(Action.WITHDRAW),() -> !busy()&&selectedDemand.withdraw()&&canMutate(),ButtonStyle.DANGER);
            button(bounds.left()+half+GAP,actionsY,half,message("back"),() -> { selectedDemand=null; demand=null; rebuildWidgets(); },() -> !busy(),ButtonStyle.NORMAL);
        } else if (tab==Tab.LOCAL&&state!=null&&state.selection()!=null) {
            Cell cell=state.selection();
            if (cell.city()==null) {
                var expand=addRenderableWidget(new RoyalButton(bounds.left(),actionsY,w,message("expand"),b -> send(Action.EXPAND),ButtonStyle.PRIMARY));
                expand.setTooltip(net.minecraft.client.gui.components.Tooltip.create(state.claimReason().isEmpty()?message(standing()?"ready":"stand_here"):Component.translatable(state.claimReason())));
                availability.add(() -> expand.active=!busy()&&state!=null&&state.claimReason().isEmpty()&&standing()&&canMutate());
            } else if (Objects.equals(cell.city(),state.city())) {
                var abandon=addRenderableWidget(new RoyalButton(bounds.left(),actionsY,w,message("abandon"),b -> send(Action.PREPARE_ABANDON),ButtonStyle.DANGER));
                abandon.setTooltip(net.minecraft.client.gui.components.Tooltip.create(state.abandonReason().isEmpty()?message(standing()?"ready":"stand_here"):Component.translatable(state.abandonReason())));
                availability.add(() -> abandon.active=!busy()&&state!=null&&state.abandonReason().isEmpty()&&standing()&&canMutate());
            } else if (state.politicalAllowed()&&cell.kingdom()!=null&&!cell.kingdom().equals(state.kingdom())) {
                button(bounds.left(),actionsY,half,message("demand"),() -> send(Action.DEMAND),() -> !busy()&&!state.existingDemand()&&canMutate(),ButtonStyle.NORMAL);
                button(bounds.left()+half+GAP,actionsY,half,message("duration",days==0?message("never"):message("days",days)),() -> {
                    days=switch(days) { case 7 -> 30; case 30 -> 90; case 90 -> 0; default -> 7; }; rebuildWidgets();
                },() -> !busy(),ButtonStyle.NORMAL);
            }
        }
        if (confirmation==null) button(bounds.left(),bounds.footerY(),64,text("back"),this::onClose,() -> true,ButtonStyle.NORMAL);
        if (confirmation==null) button(bounds.right()-70,bounds.footerY(),70,text("refresh"),this::read,() -> !busy()&&confirmation==null,ButtonStyle.NORMAL);
        if (confirmation==null) button(bounds.left()+70,bounds.footerY(),w-146,message("here"),() -> {
            city=null; current(); tab=Tab.LOCAL; confirmation=null; selectedDemand=null; read();
        },() -> !busy()&&confirmation==null,ButtonStyle.NORMAL);
        availability.forEach(Runnable::run);
        if (initial) { initial=false; if (dimension==null) current(); read(); }
    }
    private final class TileButton extends RoyalButton {
        private final RoyalGraphics.Icon glyph;
        TileButton(int x,int y,int size,Cell c,RoyalGraphics.Icon glyph,boolean chosen) {
            super(x,y,size,message("selection",KingdomUi.dimension(c.dimension()),c.x(),c.z(),message(c.city()==null?"wilderness":"city_territory"),c.cityName(),c.kingdomName(),c.foreignEdges(),c.disputes()),b -> select(c),c.disputes()>0?ButtonStyle.DANGER:chosen?ButtonStyle.PRIMARY:ButtonStyle.NORMAL);
            this.glyph=glyph; setHeight(size); selected(chosen); setTooltip(null);
        }
        @Override protected void renderContent(GuiGraphics g,int color,int offset) {
            int size=Math.min(16,getWidth()-2);
            RoyalGraphics.icon(g,glyph,getX()+(getWidth()-size)/2+offset,getY()+(getHeight()-size)/2+offset,size);
        }
    }
    private boolean standing() { return minecraft.player!=null&&minecraft.level!=null&&minecraft.level.dimension().location().equals(dimension)&&minecraft.player.chunkPosition().x==x&&minecraft.player.chunkPosition().z==z; }
    private void current() { if (minecraft.player!=null&&minecraft.level!=null) { dimension=minecraft.level.dimension().location(); x=minecraft.player.chunkPosition().x; z=minecraft.player.chunkPosition().z; } }
    private void select(Cell c) { dimension=c.dimension(); x=c.x(); z=c.z(); confirmation=null; read(); }
    private Component details() {
        if (state==null) return text("loading"); Cell c=state.selection();
        String type=c.city()==null?"wilderness":Objects.equals(c.city(),state.city())||c.kingdom()!=null&&c.kingdom().equals(state.kingdom())?"city_territory":"foreign_territory";
        var detail=message("selection",KingdomUi.dimension(c.dimension()),c.x(),c.z(),message(type),c.cityName(),c.kingdomName(),c.foreignEdges(),c.disputes()).copy();
        detail.append("\n").append(message("adjacency",message(c.adjacent()?"yes":"no")));
        if (c.city()==null) detail.append("\n\n").append(message("expansion_status",state.claimReason().isEmpty()?message(standing()?"ready":"stand_here"):Component.translatable(state.claimReason())));
        if (Objects.equals(c.city(),state.city())&&c.city()!=null) detail.append("\n").append(message("abandon_status",state.abandonReason().isEmpty()?message(standing()?"ready":"stand_here"):Component.translatable(state.abandonReason())));
        boolean nearDispute=state.cells().stream().anyMatch(n -> n.disputes()>0&&n.dimension().equals(c.dimension())&&Math.abs((long)n.x()-c.x())+Math.abs((long)n.z()-c.z())<=1);
        if (c.foreignEdges()>0||c.disputes()>0||nearDispute) detail.append("\n\n").append(message("disputed_warning"));
        if (state.existingDemand()) detail.append("\n").append(message("already_demanded"));
        return detail;
    }
    private static String date(long millis) { return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(millis)); }
    private void turn(int direction,int total) {
        if (direction<0&&offset>0) { offset=Math.max(0,offset-visible); rebuildWidgets(); }
        else if (direction>0&&offset+visible<total) { offset+=visible; rebuildWidgets(); }
        else { page=Math.max(0,page+direction); offset=0; read(); }
    }
    private void read() { if (!canRead()) { queued=true; return; } queued=false; readSent(); send(Action.VIEW); }
    private void send(Action action) {
        if (dimension==null||!ClientPlayNetworking.canSend(Request.TYPE)) { feedback=text("unavailable"); failed=true; return; }
        if (action!=Action.VIEW) mutationSent(); sequence=nextSequence(); sent=System.currentTimeMillis(); failed=false;
        ClientPlayNetworking.send(new Request(sequence,action,tab,page,city,kingdom,dimension,x,z,demand,confirmation,days));
        availability.forEach(Runnable::run);
    }
    public void accept(State reply) {
        if (sent==0||sequence!=reply.sequence()) return;
        sent=0; queued=false; invalidated=false; failed=!reply.result().isEmpty()&&!reply.success(); confirmation=reply.confirmation();
        if (!failed) { state=reply; city=reply.city(); kingdom=reply.kingdom(); page=reply.page(); dimension=reply.selection().dimension(); x=reply.selection().x(); z=reply.selection().z(); }
        else { state=null; selectedDemand=null; }
        if (reply.success()&&confirmation==null) { demand=null; selectedDemand=null; }
        feedback=reply.result().isEmpty()?message("preview"):Component.translatable(reply.result()); rebuildWidgets();
    }
    public void invalidate() { invalidated=true; confirmation=null; selectedDemand=null; demand=null; state=null; if (minecraft!=null&&minecraft.screen==this) rebuildWidgets(); }
    @Override public void tick() {
        if (minecraft.player==null||minecraft.level==null) { onClose(); return; }
        if (invalidated&&sent==0) { invalidated=false; read(); }
        if (queued&&canRead()) read();
        if (sent!=0&&System.currentTimeMillis()-sent>10000) { sent=0; queued=false; state=null; confirmation=null; failed=true; feedback=text("timeout"); rebuildWidgets(); }
        availability.forEach(Runnable::run);
    }
    @Override public void onClose() {
        if (confirmation!=null) { confirmation=null; read(); return; }
        if (parent instanceof KingdomManagementScreen menu) menu.refreshOnOpen();
        else if (parent instanceof PoliticalMapScreen map) map.invalidate();
        minecraft.setScreen(parent);
    }
    @Override public Component getNarrationMessage() { return title.copy().append(". ").append(feedback); }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        g.fill(0,0,width,height,BACKGROUND);
        RoyalGraphics.folio(g,font,bounds,title,RoyalGraphics.Icon.LAND,RoyalGraphics.Scene.ATLAS,bounds.contentWidth()-124);
        if (table!=null) table.header(g,font);
        else if (state!=null) RoyalGraphics.panel(g,bounds.left()-3,bounds.y()+74,bounds.contentWidth()+6,
                Math.max(17,bounds.footerY()-CONTROL-GAP-bounds.y()-77));
        Component summary=state==null?feedback:message("summary",state.cityName(),state.cityClaims(),state.limit(),Math.max(0,state.limit()-state.cityClaims()),state.kingdomName(),state.kingdomClaims());
        g.drawString(font,ellipsize(font,summary,bounds.contentWidth()),bounds.left(),bounds.y()+28,INK,false);
        g.drawString(font,ellipsize(font,feedback,bounds.contentWidth()),bounds.left(),bounds.y()+39,failed?ERROR:MUTED,false);
        if (state!=null&&tab!=Tab.LOCAL&&selectedDemand==null&&confirmation==null) {
            int top=bounds.y()+78,actionsY=bounds.footerY()-CONTROL-GAP,bodyHeight=Math.max(15,actionsY-top-GAP);
            g.drawCenteredString(font,message("page",page+1,Math.max(1,(state.matches()+PAGE_SIZE-1)/PAGE_SIZE)),bounds.left()+bounds.contentWidth()/2,top+bodyHeight-CONTROL+6,MUTED);
        }
        super.render(g,mx,my,delta);
        for (var child:children()) if (child instanceof TileButton tile&&tile.isMouseOver(mx,my))
            tooltip(g,font,font.split(tile.getMessage(),Math.min(220,width-24)),mx,my,6);
    }
}
