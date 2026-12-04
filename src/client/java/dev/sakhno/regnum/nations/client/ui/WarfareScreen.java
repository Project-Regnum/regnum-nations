package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.UiFormats;
import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalScreen;
import dev.sakhno.regnum.ui.client.RoyalTable;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.nations.kingdom.KingdomPermission;
import dev.sakhno.regnum.nations.kingdom.WarfareData.*;
import dev.sakhno.regnum.nations.networking.WarfarePayloads.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;
import static dev.sakhno.regnum.nations.networking.WarfarePayloads.PAGE_SIZE;

/** Royal folio with paginated, authoritative snapshots. Mutations use the displayed revision. */
public final class WarfareScreen extends RoyalScreen {
    private final net.minecraft.client.gui.screens.Screen parent;
    private final UUID focusedCity;
    private final boolean declaresWar;
    private final Tab focusTab;
    private Snapshot state;
    private Tab tab=Tab.WARS;
    private int page,offset,visible,sequence;
    private Entry selected;
    private boolean initial=true,pendingRead,failed;
    private long sent,received;
    private Component feedback=message("loading");
    private FolioBounds bounds;
    private RoyalTable table;
    private int contentTop, actionsTop;
    private boolean showControl, documentRibbon;
    private final List<Runnable> availability=new ArrayList<>();
    public WarfareScreen(net.minecraft.client.gui.screens.Screen parent) { this(parent,null,Tab.WARS); }
    WarfareScreen(net.minecraft.client.gui.screens.Screen parent,UUID city,Tab tab) {
        super(message("title")); this.parent=parent; this.focusedCity=city; this.tab=tab; this.focusTab=tab; this.declaresWar=tab==Tab.DECLARATION;
    }
    static Component message(String key,Object... args) { return Component.translatable("warfare.regnum-nations."+key,args); }
    private static String key(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT); }
    private boolean busy() { return sent!=0||pendingRead; }
    private void button(int x,int y,int w,Component label,Runnable action,BooleanSupplier enabled,ButtonStyle style) {
        Button button=addRenderableWidget(new RoyalButton(x,y,w,label,b -> action.run(),style));
        availability.add(() -> button.active=enabled.getAsBoolean());
    }
    @Override protected void init() {
        availability.clear(); table=null;
        int limit=selected==null?380:selected.offer()!=null?332:415;
        bounds=folioBounds(width,height,760,limit);
        int w=bounds.contentWidth(),third=(w-2*GAP)/3;
        sections(bounds.left(),bounds.y()+36,w,tab,declaresWar?new Tab[]{Tab.DECLARATION}
                        :Arrays.stream(Tab.values()).filter(value -> value!=Tab.DECLARATION).toArray(Tab[]::new),value -> message("tab."+key(value)),
                value -> { tab=value; page=offset=0; selected=null; read(); },
                control -> { addRenderableWidget(control); availability.add(() -> control.active=!busy()); },() -> !busy());
        contentTop=bounds.y()+78; actionsTop=bounds.footerY()-2*(CONTROL+GAP);
        int top=contentTop, actionsY=actionsTop;
        showControl=selected!=null && (selected.state()==State.PREPARING||selected.state()==State.ACTIVE);
        documentRibbon=selected!=null&&selected.offer()!=null&&actionsY-top>=115;
        if (selected!=null) {
            int detailY=top+33+(showControl||documentRibbon?19:0);
            addRenderableWidget(paragraph(font,bounds.left()+8,detailY,w-16,Math.max(9,actionsY-detailY-3),details(selected)));
            var actions=actions(selected).stream().filter(this::authorized).toList();
            int actionWidth=actions.isEmpty()?0:(w-(actions.size()-1)*GAP)/actions.size();
            for (int i=0;i<actions.size();i++) {
                Action action=actions.get(i); Entry target=selected;
                button(bounds.left()+i*(actionWidth+GAP),actionsY,actionWidth,label(action,target),() -> confirm(action,target),
                        () -> !busy()&&canMutate()&&(
                                action!=Action.OFFER_CESSION&&action!=Action.OFFER_INDEPENDENCE&&action!=Action.CAPITULATE
                                &&action!=Action.DECLARE_RECOVERY&&action!=Action.DECLARE_LIBERATION||target.transferError().isEmpty()),action==Action.WITHDRAW||action==Action.CANCEL_OBJECTIVE?ButtonStyle.DANGER:ButtonStyle.PRIMARY);
            }
            button(bounds.left(),actionsY+CONTROL+GAP,third,message("back"),() -> { selected=null; rebuildWidgets(); },() -> !busy(),ButtonStyle.NORMAL);
        } else {
            table=new RoyalTable(bounds.left(),top,w,List.of(NationsUiText.royal("military_record"),NationsUiText.royal("presence")),
                    23,w*3/5,w);
            visible=Math.clamp((actionsY-table.bodyY()-GAP)/RoyalTable.ROW,1,PAGE_SIZE);
            if (state==null||state.entries().isEmpty()) addRenderableWidget(paragraph(font,bounds.left()+5,table.bodyY()+4,w-10,
                    Math.max(10,actionsY-table.bodyY()-GAP-4),state==null?feedback:message("empty."+key(tab))));
            else for (int i=offset;i<Math.min(state.entries().size(),offset+visible);i++) {
                var entry=state.entries().get(i);
                Component title=tab==Tab.WARS||tab==Tab.PEACE
                        ? message("war_row",entry.attackerName(),entry.defenderName()) : Component.literal(entry.cityName());
                Component status=entry.offer()!=null?NationsUiText.royal("peace_terms")
                        :entry.pendingConquest()?NationsUiText.royal("occupied")
                        :entry.state()==null?message("eligible"):message("state."+key(entry.state()));
                var row=addRenderableWidget(table.row(i-offset,recordIcon(),List.of(new RoyalTable.Cell(title,RoyalGraphics.INK,false),
                        new RoyalTable.Cell(status,entry.state()==State.ACTIVE?RoyalGraphics.RED:RoyalGraphics.GOLD,true)),
                        () -> { selected=entry; rebuildWidgets(); }));
                availability.add(() -> row.active=!busy());
            }
            button(bounds.left(),actionsY+CONTROL+GAP,54,message("previous"),() -> turn(-1),() -> !busy()&&(offset>0||page>0),ButtonStyle.NORMAL);
            button(bounds.right()-54,actionsY+CONTROL+GAP,54,message("next"),() -> turn(1),
                    () -> !busy()&&state!=null&&(offset+visible<state.entries().size()||(page+1)*PAGE_SIZE<state.matches()),ButtonStyle.NORMAL);
        }
        int half=(w-GAP)/2;
        button(bounds.left(),bounds.footerY(),half,text("refresh"),this::read,() -> !busy(),ButtonStyle.NORMAL);
        button(bounds.left()+half+GAP,bounds.footerY(),half,text("back"),this::onClose,() -> true,ButtonStyle.NORMAL);
        availability.forEach(Runnable::run); if (initial) { initial=false; read(); }
    }
    private RoyalGraphics.Icon recordIcon() {
        return switch (tab) {
            case PEACE -> RoyalGraphics.Icon.TREATY;
            case SIEGES -> RoyalGraphics.Icon.SIEGE;
            case OCCUPATIONS -> RoyalGraphics.Icon.STANDARD;
            case CLAIMS -> RoyalGraphics.Icon.LAND;
            case CITIES, DECLARATION, OBJECTIVES -> RoyalGraphics.Icon.CITY;
            default -> RoyalGraphics.Icon.WAR;
        };
    }

    private void renderRecord(GuiGraphics g) {
        int x=bounds.left(), w=bounds.contentWidth(), y=contentTop;
        var entry=selected;
        RoyalGraphics.panel(g,x,y,w,actionsTop-y-2);
        int half=w/2, nameWidth=half-45;
        var emblem=entry.offer()==null?recordIcon():RoyalGraphics.Icon.TREATY;
        drawPolity(g,entry.attacker(),x+8,y+5,entry.attackerName(),x+30,nameWidth);
        drawPolity(g,entry.defender(),x+w-24,y+5,entry.defenderName(),x+half+12,nameWidth);
        RoyalGraphics.icon(g,emblem,x+half-8,y+6,16);
        RoyalGraphics.divider(g,x+6,y+27,w-12);
        if (documentRibbon) RoyalGraphics.ribbon(g,font,NationsUiText.royal("peace_terms"),x+9,y+30,w-18);
        if (showControl) {
            int gauge=(w-35)/2;
            progress(g,x+9,y+31,gauge,NationsUiText.royal("siege_capture",entry.progress(),entry.captureSeconds()),
                    entry.progress(),entry.captureSeconds(),RoyalGraphics.RED);
            progress(g,x+w-9-gauge,y+31,gauge,NationsUiText.royal("siege_defence",entry.defenseProgress(),entry.defenseSeconds()),
                    entry.defenseProgress(),entry.defenseSeconds(),RoyalGraphics.GREEN);
        }
    }

    private void drawPolity(GuiGraphics g, UUID id,int x,int y,String name,int nameX,int available) {
        if (id!=null) dev.sakhno.regnum.nations.api.client.v1.NationsIdentity.drawKingdomArms(g,id,x,y,14,18);
        RoyalGraphics.line(g,font,Component.literal(name),nameX,y+6,available,RoyalGraphics.INK);
    }

    private void progress(GuiGraphics g,int x,int y,int w,Component label,int value,int max,int color) {
        RoyalGraphics.line(g,font,label,x,y,w,RoyalGraphics.INK);
        RoyalGraphics.progress(g,x,y+10,w,value,max,color==RoyalGraphics.GREEN);
    }

    private Component details(Entry e) {
        var result=e.offer()!=null&&!documentRibbon?NationsUiText.royal("peace_terms").copy():e.city()!=null
                ?message("target_city",e.cityName()).copy():message("war_row",e.attackerName(),e.defenderName()).copy();
        if (e.offer()!=null&&!documentRibbon&&e.city()!=null) result.append("\n").append(message("target_city",e.cityName()));
        if (e.objective()!=null) result.append("\n").append(message("objective."+key(e.objective())));
        if (e.startedAt()>0) result.append("\n").append(message("started",date(e.startedAt())));
        if (e.state()!=null) result.append("\n").append(message("state."+key(e.state())));
        if (e.state()==State.PREPARING||e.state()==State.ACTIVE) {
            long age=Math.max(0,(System.currentTimeMillis()-received)/1000);
            result.append("\n\n").append(message("window",date(e.readyAt()),date(e.endsAt())))
                    .append("\n").append(message("timing",UiFormats.duration(e.readySeconds()-age),UiFormats.duration(e.remainingSeconds()-age)))
                    .append("\n").append(message("capture",e.progress(),e.captureSeconds(),e.defenseProgress(),e.defenseSeconds()))
                    .append("\n").append(message("obelisk_status",message("obelisk."+e.obelisk())))
                    .append("\n").append(message("participants",e.attackers(),e.defenders())).append("\n").append(Component.literal(e.participants()));
        }
        if (e.completedAt()>0) result.append("\n").append(message("completed",date(e.completedAt())));
        if (e.pendingConquest()) result.append("\n\n").append(message("pending_conquest"));
        if (!e.transferError().isEmpty()) result.append("\n").append(Component.translatable(e.transferError()));
        if (e.offer()!=null) result.append("\n\n").append(peaceDetails(e));
        else if (e.city()!=null) result.append("\n\n").append(message("rules"));
        return result;
    }
    private static String date(long at) {
        return UiFormats.timestamp(at, java.time.ZoneId.of("UTC"));
    }
    private List<Action> actions(Entry e) {
        if (state==null) return List.of();
        if (tab==Tab.PEACE||tab==Tab.WARS) {
            if (e.offer()==null) return e.cessions()==null?List.of(Action.OFFER_WHITE_PEACE):List.of(Action.OFFER_WHITE_PEACE,Action.OFFER_BATCH_CESSION);
            return e.offer().sender().equals(state.kingdom())?List.of(Action.CANCEL_PEACE):List.of(Action.ACCEPT_PEACE,Action.REJECT_PEACE);
        }
        if (tab==Tab.CLAIMS) return List.of(Action.OFFER_WAIVER);
        if (tab==Tab.DECLARATION) {
            if (e.objective()==Objective.SUBJUGATE_CITY) return List.of(Action.DECLARE_CONQUEST);
            return e.hasClaim()?List.of(Action.DECLARE_CONQUEST,Action.DECLARE_RECOVERY,Action.DECLARE_LIBERATION)
                    :List.of(Action.DECLARE_CONQUEST,Action.DECLARE_LIBERATION);
        }
        if (e.pendingConquest()) {
            if (e.objective()==Objective.LIBERATE_CITY) return List.of(Action.OFFER_INDEPENDENCE);
            var result=new ArrayList<Action>();
            result.add(Action.OFFER_CESSION);
            if (e.objective()!=Objective.SUBJUGATE_CITY) result.add(Action.OFFER_INDEPENDENCE);
            if (e.defender().equals(state.kingdom())) result.add(Action.CAPITULATE);
            return result;
        }
        if (e.city()==null||e.state()!=null&&e.state().completed()) return List.of();
        boolean attack=e.attacker().equals(state.kingdom());
        if (e.id()==null) return attack?List.of(Action.CAPTURE_OBJECTIVE,Action.PEACE_OBJECTIVE):List.of(Action.DEFEND_OBJECTIVE);
        if (e.state()==State.PLANNED) {
            List<Action> result=new ArrayList<>();
            if (attack&&e.objective()!=Objective.NEGOTIATED_PEACE) result.add(Action.DECLARE_SIEGE);
            if ((e.objective()==Objective.DEFEND_CITY)!=attack) result.add(Action.CANCEL_OBJECTIVE);
            return result;
        }
        return attack?List.of(Action.WITHDRAW):List.of();
    }
    private boolean authorized(Action action) {
        if (state==null) return false;
        return switch (action) {
            case DECLARE_CONQUEST, DECLARE_RECOVERY, DECLARE_LIBERATION -> state.permissions().contains(KingdomPermission.DECLARE_WAR);
            case OFFER_CESSION, OFFER_INDEPENDENCE, OFFER_WHITE_PEACE, ACCEPT_PEACE, REJECT_PEACE, CANCEL_PEACE, CAPITULATE, OFFER_WAIVER, OFFER_BATCH_CESSION -> state.permissions().contains(KingdomPermission.NEGOTIATE_PEACE);
            case DECLARE_SIEGE, WITHDRAW -> state.permissions().contains(KingdomPermission.DECLARE_SIEGE);
            case PEACE_OBJECTIVE -> state.permissions().contains(KingdomPermission.MANAGE_WAR_OBJECTIVES)&&state.permissions().contains(KingdomPermission.NEGOTIATE_PEACE);
            default -> state.permissions().contains(KingdomPermission.MANAGE_WAR_OBJECTIVES);
        };
    }
    private Component peaceDetails(Entry entry) {
        PeaceOffer offer=entry.offer();
        var terms=offer.outcome()==PeaceOutcome.BATCH_CESSION?batchDetails(offer.cities())
                :message("term."+key(offer.outcome()),entry.cityName(),offer.sovereign());
        return terms.copy().append("\n").append(message("truce_duration",UiFormats.duration(offer.truceSeconds())))
                .append("\n").append(message("offer_expires",date(offer.expiresAt())))
                .append("\n").append(message("both_approve"));
    }
    private static Component batchDetails(List<CityTransfer> transfers) {
        var result=message("term.batch_cession").copy();
        for (var transfer:transfers) result.append("\n").append(message("term.batch_city",transfer.city(),transfer.sovereign()));
        return result;
    }
    private static Component label(Action action,Entry target) {
        return message(action==Action.DECLARE_CONQUEST&&target.objective()==Objective.SUBJUGATE_CITY
                ?"action.subjugate_city":"action."+key(action));
    }
    private void confirm(Action action,Entry target) {
        Component detail=switch (action) {
            case DECLARE_CONQUEST, DECLARE_RECOVERY, DECLARE_LIBERATION -> message("declare_review",target.cityName(),target.defenderName());
            case OFFER_CESSION, CAPITULATE -> message("term.cession",target.cityName(),target.attackerName());
            case OFFER_INDEPENDENCE -> message("term.independence",target.cityName());
            case OFFER_WHITE_PEACE -> message("term.white_peace");
            case OFFER_BATCH_CESSION -> batchDetails(target.cessions().cities());
            case OFFER_WAIVER -> message("term.claim_waiver",target.cityName(),target.participants());
            case ACCEPT_PEACE -> peaceDetails(target);
            case REJECT_PEACE, CANCEL_PEACE -> message("decline_offer");
            default -> message("confirm",message("action."+key(action)),target.cityName()).copy().append("\n\n").append(message("rules"));
        };
        minecraft.setScreen(new NationsConfirmationScreen(this,label(action,target),
                message("war_row",target.attackerName(),target.defenderName()).copy().append("\n\n").append(detail),
                action!=Action.OFFER_WHITE_PEACE&&action!=Action.OFFER_WAIVER,() -> send(action,target)));
    }
    private void turn(int direction) {
        if (state==null) return;
        if (direction<0&&offset>0) { offset=Math.max(0,offset-visible); rebuildWidgets(); }
        else if (direction>0&&offset+visible<state.entries().size()) { offset+=visible; rebuildWidgets(); }
        else { page=Math.max(0,page+direction); offset=0; selected=null; read(); }
    }
    private void read() {
        if (!canRead()) { pendingRead=true; return; }
        pendingRead=false; readSent(); send(Action.VIEW,null);
    }
    private void send(Action action,Entry target) {
        if (!ClientPlayNetworking.canSend(Request.TYPE)) { feedback=text("unavailable"); failed=true; return; }
        if (action!=Action.VIEW) mutationSent();
        sequence=nextSequence(); sent=System.currentTimeMillis(); failed=false;
        UUID filter=tab==focusTab?focusedCity:null;
        ClientPlayNetworking.send(new Request(sequence,action,tab,page,state==null?null:state.kingdom(),target==null?filter:target.city(),
                target==null?null:target.war(),target==null?null:action==Action.OFFER_BATCH_CESSION?target.cessions().revision():target.id(),target==null?null:target.revision()));
        availability.forEach(Runnable::run);
    }
    public void accept(Snapshot reply) {
        if (sent==0||reply.sequence()!=sequence) return;
        sent=0; received=System.currentTimeMillis(); pendingRead=false; state=reply; tab=reply.tab(); page=reply.page();
        if (reply.success()&&tab==Tab.DECLARATION) {
            minecraft.setScreen(new WarfareScreen(parent,null,Tab.OBJECTIVES)); return;
        }
        if (reply.success()&&selected!=null&&(tab==Tab.OCCUPATIONS||tab==Tab.HISTORY||tab==Tab.WARS||tab==Tab.CLAIMS)&&selected.offer()==null) {
            tab=Tab.PEACE; page=offset=0; selected=null; read();
        }
        if (selected!=null) {
            Entry old=selected;
            selected=reply.entries().stream().filter(e -> e.war().equals(old.war())&&(tab==Tab.PEACE||tab==Tab.WARS||Objects.equals(e.id(),old.id())&&Objects.equals(e.city(),old.city()))).findFirst().orElse(null);
        }
        else if (focusedCity!=null&&tab==focusTab&&!declaresWar) {
            selected=reply.entries().stream().filter(e -> tab==Tab.PEACE
                    ?focusedCity.equals(e.attacker())||focusedCity.equals(e.defender()):focusedCity.equals(e.city())).findFirst().orElse(null);
        }
        offset=Math.clamp(offset,0,Math.max(0,reply.entries().size()-1));
        failed=!reply.result().isEmpty()&&!reply.success(); feedback=reply.result().isEmpty()?Component.empty():Component.translatable(reply.result());
        rebuildWidgets();
    }
    public void invalidate() {
        state=null; selected=null;
        if (parent instanceof DiplomacyScreen diplomacy) diplomacy.invalidate();
        else if (parent instanceof KingdomManagementScreen menu) menu.invalidate();
        else if (parent instanceof PoliticalMapScreen map) map.invalidate();
        if (sent==0) read();
    }
    @Override public void tick() {
        if (minecraft.player==null||minecraft.level==null) { onClose(); return; }
        if (pendingRead&&canRead()) read();
        if (sent!=0&&System.currentTimeMillis()-sent>10000) {
            sent=0; pendingRead=false; state=null; selected=null; failed=true; feedback=text("timeout"); rebuildWidgets();
        }
        // Refresh only while viewing live siege status; all mutation results remain server-owned.
        if (!busy()&&(tab==Tab.SIEGES||selected!=null&&(selected.state()==State.PREPARING||selected.state()==State.ACTIVE))&&System.currentTimeMillis()-received>=2000&&canRead()) read();
        availability.forEach(Runnable::run);
    }
    @Override public void onClose() {
        if (parent instanceof PoliticalMapScreen map) map.invalidate();
        minecraft.setScreen(parent);
    }
    @Override public Component getNarrationMessage() { return title.copy().append(". ").append(feedback)
            .append(selected==null?Component.empty():message("war_row",selected.attackerName(),selected.defenderName()).copy().append(". ").append(details(selected))); }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        g.fill(0,0,width,height,BACKGROUND);
        RoyalGraphics.folio(g,font,bounds,title,recordIcon(),tab==Tab.PEACE?RoyalGraphics.Scene.DIPLOMACY:RoyalGraphics.Scene.WAR,bounds.contentWidth());
        if (table!=null) table.header(g,font);
        else if (selected!=null) renderRecord(g);
        long elapsed=Math.max(0,(System.currentTimeMillis()-received)/1000);
        Component banner=showControl&&!failed?message("timing",UiFormats.duration(selected.readySeconds()-elapsed),
                UiFormats.duration(selected.remainingSeconds()-elapsed)):feedback;
        RoyalGraphics.line(g,font,banner,bounds.left(),bounds.y()+64,bounds.contentWidth(),
                failed?RoyalGraphics.RED:showControl?RoyalGraphics.GOLD:RoyalGraphics.MUTED);
        if (selected==null&&state!=null) g.drawCenteredString(font,message("page",page+1,Math.max(1,(state.matches()+PAGE_SIZE-1)/PAGE_SIZE)),
                bounds.left()+bounds.contentWidth()/2,bounds.footerY()-CONTROL-GAP+6,MUTED);
        super.render(g,mx,my,delta);
    }
}
