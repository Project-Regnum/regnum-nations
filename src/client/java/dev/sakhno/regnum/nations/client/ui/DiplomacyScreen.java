package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.UiFormats;
import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalScreen;
import dev.sakhno.regnum.ui.client.RoyalTable;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.nations.kingdom.DiplomacyData.Relation;
import dev.sakhno.regnum.nations.kingdom.DiplomacyData.ProposalType;
import dev.sakhno.regnum.nations.api.client.v1.NationsIdentity;
import dev.sakhno.regnum.nations.kingdom.KingdomPermission;
import dev.sakhno.regnum.nations.networking.InterstatePayloads.*;
import dev.sakhno.regnum.nations.networking.PolityPresentation;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;
import static dev.sakhno.regnum.nations.networking.InterstatePayloads.PAGE_SIZE;

/** On-demand server snapshots. No optimistic relations or client authority. */
public final class DiplomacyScreen extends RoyalScreen {
    private final Screen parent;
    private UUID focus;
    private State state;
    private Profile profile;
    private Map<UUID,PolityPresentation.Record> presentation=Map.of();
    private Tab tab=Tab.KINGDOMS;
    private Filter filter=Filter.ALL;
    private String search="";
    private long searchDue;
    private net.minecraft.client.gui.components.EditBox searchBox;
    private int page,offset,visible,sequence,listTop,actionsY,returnPage,returnOffset;
    private UUID selected;
    private Entry confirming;
    private Action confirmation;
    private Component feedback=message("loading");
    private boolean initial=true,pendingRead,failed,detail,direct;
    private long sent;
    private FolioBounds bounds;
    private RoyalTable table;
    private final List<Runnable> availability=new ArrayList<>();
    public DiplomacyScreen(KingdomManagementScreen parent) { this(parent,null); }
    DiplomacyScreen(Screen parent,UUID focus) {
        super(message("title")); this.parent=parent; this.focus=focus;
    }
    static Component message(String key,Object... args) { return Component.translatable("diplomacy.regnum-nations."+key,args); }
    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private boolean busy() { return sent!=0||pendingRead; }
    private Entry selected() { return state==null?null:state.entries().stream().filter(e -> e.kingdom().equals(selected)).findFirst().orElse(null); }
    private boolean mutable() { return !busy()&&state!=null&&state.manage()&&confirmation==null&&canMutate(); }
    private Button button(int x,int y,int w,Component label,Runnable action,BooleanSupplier enabled,ButtonStyle style) {
        Button b=addRenderableWidget(new RoyalButton(x,y,w,label,ignored -> action.run(),style));
        if (font.width(label)<=w-12) b.setTooltip(null);
        availability.add(() -> b.active=enabled.getAsBoolean());
        if (label.equals(text("cancel"))) setInitialFocus(b);
        return b;
    }
    @Override protected void init() {
        availability.clear(); table=null; bounds=folioBounds(width,height,720,460); int w=bounds.contentWidth(),third=(w-2*GAP)/3;
        for (Tab value:Tab.values()) {
            int index=value.ordinal();
            button(bounds.left()+index*(third+GAP),bounds.y()+43,third,message("tab."+key(value)),() -> { tab=value; page=offset=0; selected=null; detail=direct=false; read(); },
                    () -> !busy()&&confirmation==null&&(value==Tab.KINGDOMS||state!=null&&state.manage()),ButtonStyle.NORMAL);
        }
        button(bounds.right()-104,bounds.y()+12,104,WarfareScreen.message("title"),() -> minecraft.setScreen(new WarfareScreen(this)),
                () -> !busy()&&confirmation==null,ButtonStyle.NORMAL);
        searchBox=null;
        int ySearch=bounds.y()+66;
        if (!detail&&confirmation==null&&height>=210) {
            int filterWidth=Math.min(106,w/2);
            searchBox=addRenderableWidget(field(font,bounds.left(),ySearch,w-filterWidth-GAP,message("search")));
            searchBox.setMaxLength(64);
            searchBox.setHint(message("search"));
            searchBox.setValue(search);
            searchBox.setResponder(value -> { search=value; searchDue=System.currentTimeMillis()+350; });
            button(bounds.right()-filterWidth,ySearch,filterWidth,message("filter."+key(filter)),() -> {
                filter=Filter.values()[(filter.ordinal()+1)%Filter.values().length]; page=offset=0; read();
            },() -> !busy(),ButtonStyle.NORMAL);
        }
        listTop=bounds.y()+(detail&&confirmation==null?74:searchBox==null?95:116); actionsY=bounds.footerY()-(1+(actions().size()+2)/3)*(CONTROL+GAP);
        visible=Math.clamp((actionsY-listTop-GAP-RoyalTable.HEADER)/RoyalTable.ROW,1,PAGE_SIZE);
        if (confirmation!=null) {
            int y=bounds.footerY()-CONTROL-GAP;
            addRenderableWidget(paragraph(font,bounds.left(),listTop,w-GAP,Math.max(CONTROL,y-listTop-GAP),
                    message("confirm."+key(confirmation),confirming.name()).copy().append("\n\n").append(details(confirming))));
            int half=(w-GAP)/2;
            button(bounds.left(),y,half,message("confirm"),() -> send(confirmation,confirming),() -> !busy()&&canMutate(),ButtonStyle.DANGER);
            button(bounds.left()+half+GAP,y,half,text("cancel"),() -> { confirmation=null; confirming=null; rebuildWidgets(); },() -> !busy(),ButtonStyle.NORMAL);
        } else {
            if (detail&&selected()!=null) {
                int start=listTop+23;
                addRenderableWidget(paragraph(font,bounds.left()+9,start,w-18,Math.max(10,actionsY-start-GAP),details(selected())));
            } else {
                boolean charterColumn=w>=370;
                table=charterColumn?new RoyalTable(bounds.left(),listTop-RoyalTable.HEADER,w,
                        List.of(text("kingdom_section"),NationsUiText.royal("charter"),NationsUiText.royal("relation")),23,w*2/5,w*7/10,w)
                        :new RoyalTable(bounds.left(),listTop-RoyalTable.HEADER,w,
                                List.of(text("kingdom_section"),NationsUiText.royal("relation")),23,w*3/5,w);
                visible=Math.clamp((actionsY-listTop-GAP)/RoyalTable.ROW,1,PAGE_SIZE);
                if (state==null||state.entries().isEmpty())
                    addRenderableWidget(paragraph(font,bounds.left()+6,listTop+5,w-12,Math.max(CONTROL,actionsY-listTop-9),message("empty")));
                else {
                    offset=Math.clamp(offset,0,Math.max(0,state.entries().size()-1));
                    for (int i=offset;i<Math.min(state.entries().size(),offset+visible);i++) {
                        Entry entry=state.entries().get(i);
                        Component status=relation(entry);
                        var cells=new ArrayList<RoyalTable.Cell>();
                        cells.add(new RoyalTable.Cell(Component.literal(entry.name()),RoyalGraphics.INK,false));
                        if (charterColumn) cells.add(new RoyalTable.Cell(government(entry.kingdom()),RoyalGraphics.MUTED,false));
                        cells.add(new RoyalTable.Cell(status,relationColor(entry),true));
                        var row=addRenderableWidget(table.row(i-offset,(g,x,y,size) -> emblem(g,entry.kingdom(),x+1,y),cells,
                                () -> openDetail(entry)));
                        row.selected(entry.kingdom().equals(selected));
                        availability.add(() -> row.active=!busy());
                    }
                }
            }
            List<Action> actions=actions();
            for (int i=0;i<actions.size();i++) action(i%3,i/3,actions.get(i));
            int y=bounds.footerY()-CONTROL-GAP;
            if (detail) button(bounds.left(),y,100,message("back"),() -> {
                detail=false; selected=null;
                if (direct) { direct=false; page=returnPage; offset=returnOffset; read(); }
                rebuildWidgets();
            },() -> !busy(),ButtonStyle.NORMAL);
            else {
                int pageWidth=Math.max(font.width(message("previous")),font.width(message("next")))+12;
                button(bounds.left(),y,pageWidth,message("previous"),() -> turn(-1),() -> !busy()&&(offset>0||page>0),ButtonStyle.NORMAL);
                button(bounds.right()-pageWidth,y,pageWidth,message("next"),() -> turn(1),() -> !busy()&&state!=null&&(offset+visible<state.entries().size()||(page+1)*PAGE_SIZE<state.matches()),ButtonStyle.NORMAL);
            }
        }
        int half=(w-GAP)/2;
        button(bounds.left(),bounds.footerY(),half,text("refresh"),this::read,() -> !busy()&&confirmation==null,ButtonStyle.NORMAL);
        button(bounds.left()+half+GAP,bounds.footerY(),half,text("back"),this::onClose,() -> true,ButtonStyle.NORMAL);
        availability.forEach(Runnable::run);
        if (initial) { initial=false; read(); }
    }
    private Component relation(Entry e) {
        Component status=state.kingdom()==null?message("no_relation"):message("relation."+key(e.relation()));
        if (inTruce(e)) status=NationsUiText.royal("truce");
        if (e.invitation()!=null) return status.copy().append(" · ").append(message(e.incoming()?"incoming":"outgoing"));
        return status;
    }

    private boolean inTruce(Entry e) {
        var record=presentation.get(e.kingdom());
        return record!=null&&record.truceUntil()>System.currentTimeMillis()&&e.relation()!=Relation.AT_WAR;
    }

    private int relationColor(Entry entry) {
        if (inTruce(entry)) return RoyalGraphics.GOLD;
        return switch (entry.relation()) {
            case ALLIED -> RoyalGraphics.GREEN;
            case HOSTILE, AT_WAR -> RoyalGraphics.RED;
            case NON_AGGRESSION -> RoyalGraphics.GOLD;
            case NEUTRAL -> RoyalGraphics.MUTED;
        };
    }

    private Component government(UUID id) {
        var record=presentation.get(id);
        if (record==null) return NationsUiText.royal("undisclosed");
        return record.form().equals("independent")?message("profile.independent"):Component.translatable("governance.regnum-nations."+record.form());
    }

    private void emblem(GuiGraphics g,UUID polity,int x,int y) {
        var record=presentation.get(polity);
        if (record!=null&&record.form().equals("independent")) {
            g.fill(x,y+2,x+13,y+14,record.color());
            RoyalGraphics.icon(g,RoyalGraphics.Icon.CITY,x,y+1,13);
        } else NationsIdentity.drawKingdomArms(g,polity,x,y,12,16);
    }

    private Component details(Entry e) {
        var text=message("row",e.name(),relation(e)).copy();
        if (inTruce(e)) text.append("\n").append(NationsUiText.royal("truce_until",date(presentation.get(e.kingdom()).truceUntil())));
        if (profile!=null&&profile.polity().equals(e.kingdom())) {
            var form=profile.form().equals("independent")?message("profile.independent"):Component.translatable("governance.regnum-nations."+profile.form());
            text.append("\n").append(form);
            if (!profile.leader().isEmpty()) text.append(" · ").append(message("profile.leader",profile.leader()));
            if (!profile.allies().isEmpty()) text.append("\n").append(message("profile.allies",String.join(", ",profile.allies())));
            if (!profile.pacts().isEmpty()) text.append("\n").append(message("profile.pacts",String.join(", ",profile.pacts())));
            if (!profile.enemies().isEmpty()) text.append("\n").append(message("profile.enemies",String.join(", ",profile.enemies())));
            if (profile.ourClaims()>0||profile.theirClaims()>0)
                text.append("\n").append(message("profile.claims",profile.ourClaims(),profile.theirClaims()));
        }
        if (e.relationSince()>0) text.append("\n").append(message("since",date(e.relationSince())));
        if (e.invitation()!=null) {
            Component sender=Component.literal(e.incoming()?e.name():state.name());
            Component recipient=Component.literal(e.incoming()?state.name():e.name());
            text.append("\n\n").append(message("proposal_detail",message("proposal."+key(e.proposalType())),sender,recipient,
                    date(e.createdAt()),date(e.expiresAt())));
        }
        if (e.relation()==Relation.HOSTILE) text.append("\n").append(message("hostile_detail",message(e.ownHostility()?"yes":"no"),message(e.theirHostility()?"yes":"no")));
        if (e.relation()==Relation.AT_WAR) text.append("\n").append(message("war_by",e.kingdom().equals(e.warDeclarer())?e.name():state.name())).append("\n").append(message("war_detail"));
        if (e.relation()==Relation.ALLIED||e.relation()==Relation.NON_AGGRESSION) text.append("\n").append(message("treaty_detail"));
        if (e.invitation()==null&&e.nextProposalAt()>System.currentTimeMillis()) text.append("\n").append(message("next_proposal",date(e.nextProposalAt())));
        if (state!=null&&!state.manage()) text.append("\n").append(message("read_only"));
        return text;
    }
    private static String date(long time) {
        return UiFormats.timestamp(time, java.time.ZoneId.systemDefault());
    }
    private void openDetail(Entry entry) {
        returnPage=page; returnOffset=offset;
        selected=entry.kingdom(); detail=true; profile=null;
        feedback=message(state.manage()?"detail_ready":"read_only");
        if (ClientPlayNetworking.canSend(Browse.TYPE)) { direct=true; read(); }
        rebuildWidgets();
    }
    private List<Action> actions() {
        Entry e=selected();
        if (!detail||e==null||state==null||!state.manage()) return List.of();
        if (e.invitation()!=null) return (e.incoming()?List.of(Action.ACCEPT,Action.REJECT):List.of(Action.CANCEL))
                .stream().filter(this::authorized).toList();
        List<Action> possible=switch (e.relation()) {
            case NEUTRAL -> inTruce(e)?List.of(Action.INVITE,Action.PROPOSE_PACT,Action.HOSTILE)
                    :List.of(Action.INVITE,Action.PROPOSE_PACT,Action.HOSTILE,Action.DECLARE_WAR);
            case HOSTILE -> List.of(Action.PROPOSE_PEACE,Action.DECLARE_WAR,e.ownHostility()?Action.NEUTRAL:Action.HOSTILE);
            case ALLIED -> List.of(Action.TERMINATE);
            case NON_AGGRESSION -> List.of(Action.END_PACT);
            case AT_WAR -> List.of(Action.PROPOSE_PEACE);
        };
        return possible.stream().filter(this::authorized).toList();
    }
    private boolean authorized(Action action) {
        if (state==null) return false;
        KingdomPermission permission=switch (action) {
            case INVITE -> KingdomPermission.PROPOSE_ALLIANCE;
            case PROPOSE_PEACE -> KingdomPermission.NEGOTIATE_PEACE;
            case DECLARE_WAR -> KingdomPermission.DECLARE_WAR;
            case ACCEPT, REJECT, CANCEL -> selected()==null||selected().proposalType()==null?KingdomPermission.MANAGE_TREATIES:selected().proposalType().permission();
            default -> KingdomPermission.MANAGE_TREATIES;
        };
        return state.permissions().contains(permission);
    }
    private void action(int column,int row,Action action) {
        int w=(bounds.contentWidth()-2*GAP)/3;
        Component full=message("action."+key(action));
        Component label=font.width(full)>w-12?message("compact."+key(action)):full;
        var button=button(bounds.left()+column*(w+GAP),actionsY+row*(CONTROL+GAP),w,label,() -> {
            if (action==Action.DECLARE_WAR&&selected()!=null) {
                minecraft.setScreen(new WarfareScreen(this,selected().kingdom(),dev.sakhno.regnum.nations.networking.WarfarePayloads.Tab.DECLARATION));
            } else if (selected()!=null&&selected().relation()==Relation.AT_WAR&&(action==Action.PROPOSE_PEACE
                    ||action==Action.ACCEPT&&selected().proposalType()==ProposalType.PEACE)) {
                minecraft.setScreen(new WarfareScreen(this,selected().kingdom(),dev.sakhno.regnum.nations.networking.WarfarePayloads.Tab.PEACE));
            } else { confirmation=action; confirming=selected(); rebuildWidgets(); }
        },() -> mutable()&&authorized(action),action==Action.HOSTILE||action==Action.DECLARE_WAR||action==Action.TERMINATE||action==Action.END_PACT?ButtonStyle.DANGER:ButtonStyle.NORMAL);
        if (label!=full) button.setTooltip(Tooltip.create(full));
    }
    private void read() {
        if (!canRead()) { pendingRead=true; return; }
        pendingRead=false; readSent(); send(Action.VIEW,null);
    }
    private void send(Action action,Entry target) {
        if (!ClientPlayNetworking.canSend(Request.TYPE)) { feedback=text("unavailable"); failed=true; return; }
        if (action!=Action.VIEW) mutationSent();
        sequence=nextSequence(); sent=System.currentTimeMillis(); failed=false;
        if (action==Action.VIEW&&ClientPlayNetworking.canSend(Browse.TYPE)) {
            UUID targetPolity=direct?selected:focus;
            ClientPlayNetworking.send(new Browse(sequence,tab,page,targetPolity==null?search:"",targetPolity==null?filter:Filter.ALL,targetPolity));
        } else ClientPlayNetworking.send(new Request(sequence,action,tab,page,state==null?null:state.kingdom(),
                target==null?null:target.kingdom(),target==null?null:target.revision(),target==null?null:target.invitation()));
        availability.forEach(Runnable::run);
    }
    public void accept(State reply) {
        if (sent==0||reply.sequence()!=sequence) return;
        boolean focused=searchBox!=null&&getFocused()==searchBox;
        invalidated=false; sent=0; pendingRead=false; state=reply; presentation=Map.of(); tab=reply.tab(); page=reply.page(); confirmation=null; confirming=null;
        if (focus!=null) { selected=focus; detail=direct=true; focus=null; }
        if (selected()==null) { selected=null; detail=direct=false; }
        failed=!reply.result().isEmpty()&&!reply.success();
        feedback=reply.result().isEmpty()?message(reply.manage()?"ready":"read_only"):Component.translatable(reply.result());
        rebuildWidgets();
        if (focused&&searchBox!=null) { setFocused(searchBox); searchBox.moveCursorToEnd(false); }
    }
    public void acceptPresentation(PolityPresentation reply) {
        if (state==null||reply.sequence()!=state.sequence()||reply.sequence()!=sequence) return;
        var records=new HashMap<UUID,PolityPresentation.Record>();
        for (var record:reply.records()) records.put(record.polity(),record);
        presentation=Map.copyOf(records);
        boolean focused=searchBox!=null&&getFocused()==searchBox;
        rebuildWidgets();
        if (focused&&searchBox!=null) { setFocused(searchBox); searchBox.moveCursorToEnd(false); }
    }

    public void acceptProfile(Profile reply) {
        if (reply.sequence()!=sequence||!detail||confirmation!=null||!reply.polity().equals(selected)) return;
        profile=reply;
        rebuildWidgets();
    }
    private void turn(int direction) {
        if (state==null) return;
        if (direction<0&&offset>0) { offset=Math.max(0,offset-visible); rebuildWidgets(); }
        else if (direction>0&&offset+visible<state.entries().size()) { offset+=visible; rebuildWidgets(); }
        else { page=Math.max(0,page+direction); offset=0; selected=null; read(); }
    }
    private boolean invalidated;
    public void invalidate() {
        invalidated=true; state=null; profile=null; presentation=Map.of(); confirmation=null;
        if (direct) { focus=selected; direct=false; }
        selected=null; detail=false;
        if (parent instanceof KingdomManagementScreen menu) menu.invalidate();
        if (parent instanceof PoliticalMapScreen map) map.invalidate();
        rebuildWidgets();
    }
    @Override public void tick() {
        if (invalidated&&sent==0) { invalidated=false; read(); }
        if (minecraft.player==null||minecraft.level==null) { onClose(); return; }
        if (pendingRead&&canRead()) read();
        if (searchDue!=0&&System.currentTimeMillis()>=searchDue&&!busy()) {
            searchDue=0; page=offset=0; selected=null; detail=false; read();
        }
        if (sent!=0&&System.currentTimeMillis()-sent>10000) {
            sent=0; pendingRead=false; sequence=nextSequence(); state=null; confirmation=null; confirming=null;
            failed=true; feedback=text("timeout"); rebuildWidgets();
        }
        availability.forEach(Runnable::run);
    }
    @Override public void onClose() {
        if (confirmation!=null) { confirmation=null; confirming=null; rebuildWidgets(); return; }
        if (parent instanceof KingdomManagementScreen menu) menu.refreshOnOpen();
        minecraft.setScreen(parent);
    }
    @Override public Component getNarrationMessage() { return title.copy().append(". ").append(feedback); }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        g.fill(0,0,width,height,BACKGROUND); RoyalGraphics.folio(g,font,bounds,title,RoyalGraphics.Icon.TREATY,RoyalGraphics.Scene.DIPLOMACY,bounds.contentWidth()-114);
        Component own=state==null||state.kingdom()==null?message("no_kingdom"):message("kingdom",state.name());
        int identityWidth=state!=null&&state.kingdom()!=null?20:0;
        if (identityWidth>0) NationsIdentity.drawKingdomArms(g,state.kingdom(),bounds.left(),bounds.y()+25,12,15);
        g.drawString(font,ellipsize(font,own,bounds.contentWidth()-identityWidth-114),bounds.left()+identityWidth,bounds.y()+27,INK,false);
        if (!detail||failed) g.drawString(font,ellipsize(font,feedback,bounds.contentWidth()),bounds.left(),
                detail?listTop-19:bounds.y()+(searchBox==null?65:89),failed?ERROR:MUTED,false);
        if (state!=null&&confirmation==null&&!detail) g.drawCenteredString(font,message("page",page+1,Math.max(1,(state.matches()+PAGE_SIZE-1)/PAGE_SIZE)),bounds.left()+bounds.contentWidth()/2,bounds.footerY()-CONTROL-GAP+6,MUTED);
        if (table!=null) {
            table.header(g,font);
            if (state!=null) RoyalGraphics.scrollbar(g,bounds.right()+1,listTop,Math.max(8,actionsY-listTop-6),
                    page*PAGE_SIZE+offset,visible,state.matches());
        } else if (detail&&selected()!=null&&confirmation==null) {
            RoyalGraphics.panel(g,bounds.left(),listTop-7,bounds.contentWidth(),Math.max(42,actionsY-listTop+4));
            emblem(g,selected,bounds.left()+9,listTop+3);
            RoyalGraphics.heading(g,font,Component.literal(selected().name()),bounds.left()+30,listTop+3,bounds.contentWidth()*2/3-25,1.25f);
            RoyalGraphics.badge(g,font,relation(selected()),bounds.right()-8,listTop+7,bounds.contentWidth()/3,relationColor(selected()));
        } else if (confirmation!=null) {
            RoyalGraphics.panel(g,bounds.left()-5,listTop-26,bounds.contentWidth()+10,bounds.footerY()-listTop-3);
            RoyalGraphics.ribbon(g,font,NationsUiText.royal("treaty_review"),bounds.left()+3,listTop-22,bounds.contentWidth()-6);
        }
        super.render(g,mx,my,delta);
    }
}
