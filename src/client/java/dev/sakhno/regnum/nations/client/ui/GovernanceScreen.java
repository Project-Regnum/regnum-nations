package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalScreen;
import dev.sakhno.regnum.ui.client.RoyalAction;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.nations.networking.GovernancePage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import java.util.ArrayList;
import java.util.List;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Icon;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Scene;
import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Server-authored pages use the same command handlers as typed ballots. */
public final class GovernanceScreen extends RoyalScreen {
    private final GovernancePage page;
    private final Screen parent;
    private int offset;
    private final Charter charter;
    private final List<Record> records = new ArrayList<>();
    private record Record(GovernancePage.Row row, int x, int y, int width, int height) { }

    private enum Charter {
        MONARCHY(Icon.CROWN, Scene.COURT), REPUBLIC(Icon.BALLOT, Scene.REGISTRY),
        COUNCIL(Icon.COUNCIL, Scene.DIPLOMACY), MUNICIPAL(Icon.CITY, Scene.TOWN), GENERAL(Icon.GOVERNMENT, Scene.COURT);

        final Icon icon;
        final Scene scene;
        Charter(Icon icon, Scene scene) { this.icon=icon; this.scene=scene; }
    }
    private GovernancePage.Row editing;
    private String draft="7";
    private final java.util.Set<String> selectedGrants=new java.util.LinkedHashSet<>();
    private long sentAt;
    private boolean timedOut;

    public GovernanceScreen(GovernancePage page) { this(page,null); }
    public GovernanceScreen(GovernancePage page,Screen previous) {
        super(page.heading());
        this.page=page;
        parent=previous instanceof GovernanceScreen folio ? folio.parent : previous;
        charter=charter(page,previous);
    }

    private static Charter charter(GovernancePage page, Screen previous) {
        for (var row : page.rows()) {
            String key=key(row.label());
            switch (key) {
                case "monarchy", "monarchy_rules" -> { return Charter.MONARCHY; }
                case "republic", "election_phase", "stage" -> { return Charter.REPUBLIC; }
                case "council", "quorum", "seat_holder" -> { return Charter.COUNCIL; }
                case "local_head" -> { return Charter.MUNICIPAL; }
                default -> { }
            }
        }
        return previous instanceof GovernanceScreen screen ? screen.charter : Charter.GENERAL;
    }

    private static String key(Component component) {
        if (component.getContents() instanceof TranslatableContents contents
                && contents.getKey().startsWith("governance.regnum-nations."))
            return contents.getKey().substring("governance.regnum-nations.".length());
        return "";
    }
    @Override protected void init() {
        records.clear();
        var b=folioBounds(width,height,620,380);
        if (editing!=null&&editing.command().endsWith(" define ")) {
            defineOffice(b);
            return;
        }
        if(editing!=null) {
            var hint=Component.translatable("governance.regnum-nations.days_hint");
            addRenderableWidget(paragraph(font,b.left(),b.y()+38,b.contentWidth(),32,hint));
            EditBox field=addRenderableWidget(field(font,b.left(),b.y()+78,b.contentWidth(),hint));
            field.setMaxLength(3); field.setValue(draft);
            var submit=addRenderableWidget(new RoyalButton(b.right()-92,b.footerY(),92,Component.translatable("gui.done"),w ->
                    send(editing.command().substring(1)+field.getValue())));
            field.setResponder(value -> { draft=value; submit.active=validDays(value); });
            submit.active=validDays(draft);
            addRenderableWidget(new RoyalButton(b.left(),b.footerY(),92,Component.translatable("gui.cancel"),w -> onClose()));
            setInitialFocus(field);
            return;
        }
        int top=b.y()+47, rowHeight=30;
        boolean wide=b.contentWidth()>=425;
        int count=Math.max(1,(b.footerY()-top-4)/rowHeight);
        int capacity=count*(wide?2:1);
        offset=Math.clamp(offset,0,Math.max(0,page.rows().size()-capacity));
        int colWidth=wide?(b.contentWidth()-GAP)/2:b.contentWidth();
        for (int i=offset;i<Math.min(page.rows().size(),offset+capacity);i++) {
            var row=page.rows().get(i);
            int local=i-offset;
            int column=wide && charter==Charter.REPUBLIC?local%2:local/count;
            int vertical=wide && charter==Charter.REPUBLIC?local/2:local%count;
            int x=b.left()+column*(colWidth+GAP), y=top+vertical*rowHeight;
            if (row.command().isEmpty()) records.add(new Record(row,x,y,colWidth,rowHeight-3));
            else addRenderableWidget(new RoyalAction(x,y,colWidth,rowHeight-3,row.label(),rowIcon(key(row.label())),
                    RoyalAction.Style.SECONDARY,null,() -> select(row)));
        }
        if (page.rows().size()>capacity) {
            addRenderableWidget(new RoyalAction(b.left(),b.footerY(),25,CONTROL,KingdomUi.text("back"),Icon.BACK,
                    RoyalAction.Style.ICON,null,() -> { offset=Math.max(0,offset-capacity); rebuildWidgets(); })).active=offset>0;
            addRenderableWidget(new RoyalAction(b.left()+30,b.footerY(),25,CONTROL,NationsUiText.royal("next_records"),Icon.NEXT,
                    RoyalAction.Style.ICON,null,() -> { offset+=capacity; rebuildWidgets(); })).active=offset+capacity<page.rows().size();
        }
        addRenderableWidget(new RoyalAction(b.right()-85,b.footerY(),85,CONTROL,Component.translatable("gui.done"),
                Icon.CLOSE,RoyalAction.Style.SECONDARY,null,this::onClose));
    }

    private Icon rowIcon(String key) {
        return switch (key) {
            case "ballot", "election_phase", "vote_for", "stage", "results" -> Icon.BALLOT;
            case "seat_holder", "quorum", "motion_progress" -> Icon.COUNCIL;
            case "head", "local_head" -> charter.icon;
            case "citizens" -> Icon.PEOPLE;
            case "approve" -> Icon.CONFIRM;
            case "reject" -> Icon.CLOSE;
            case "offices", "municipal" -> Icon.GOVERNMENT;
            default -> Icon.TREATY;
        };
    }
    private void defineOffice(FolioBounds bounds) {
        int x=bounds.left(),w=bounds.contentWidth(),y=bounds.y()+38;
        Component hint=Component.translatable("governance.regnum-nations.office_name");
        EditBox name=addRenderableWidget(field(font,x,y,w,hint));
        name.setHint(hint);
        name.setMaxLength(24);
        name.setValue(draft);
        var submit=addRenderableWidget(new RoyalButton(bounds.right()-116,bounds.footerY(),116,
                Component.translatable("gui.done"),button -> send(editing.command().substring(1)+draft+" "+String.join(" ",selectedGrants))));
        var permissions=editing.command().contains(" city_office ")
                ?new String[]{"INVITE","EXPAND_TERRITORY","ABANDON_TERRITORY"}
                :new String[]{"MANAGE_HERALDRY","INVITE_CITY","VIEW_TERRITORY","MANAGE_TERRITORIAL_CLAIMS"};
        int half=(w-GAP)/2;
        for (int index=0;index<permissions.length;index++) {
            String permission=permissions[index];
            String key=permission.equals("INVITE")?"citizen.regnum-nations.permission.invite"
                    :"governance.regnum-nations.permission."+permission.toLowerCase(java.util.Locale.ROOT);
            var button=addRenderableWidget(new RoyalButton(x+(index%2)*(half+GAP),y+CONTROL+GAP+(index/2)*(CONTROL+GAP),half,
                    Component.translatable(key),pressed -> {
                        if (!selectedGrants.add(permission)) selectedGrants.remove(permission);
                        ((RoyalButton)pressed).selected(selectedGrants.contains(permission));
                        submit.active=officeReady();
                    }));
            button.selected(selectedGrants.contains(permission));
        }
        name.setResponder(value -> { draft=value; submit.active=officeReady(); });
        submit.active=officeReady();
        addRenderableWidget(new RoyalButton(x,bounds.footerY(),92,Component.translatable("gui.cancel"),b -> onClose()));
        setInitialFocus(name);
    }
    private boolean officeReady() { return draft.matches("[a-z][a-z0-9_]{0,23}")&&!draft.equals("none")&&!selectedGrants.isEmpty(); }

    private static boolean validDays(String value) {
        return value.matches("[1-9][0-9]{0,2}") && Integer.parseInt(value)<=365;
    }
    private void select(GovernancePage.Row row) {
        String cmd=row.command();
        if (sentAt!=0) return;
        if (cmd.startsWith("/regnum government ")) {
            editing=row; draft=cmd.endsWith(" define ")?"":"7"; selectedGrants.clear(); rebuildWidgets();
        } else send(cmd);
    }
    private void send(String command) {
        if (sentAt==0&&command.startsWith("regnum government ")&&minecraft.getConnection()!=null) {
            sentAt=System.currentTimeMillis();
            timedOut=false;
            minecraft.getConnection().sendCommand(command);
        }
    }
    @Override public void tick() {
        if (sentAt!=0&&System.currentTimeMillis()-sentAt>=6000) { sentAt=0; timedOut=true; }
    }
    @Override public void onClose() {
        if(editing!=null) { editing=null; rebuildWidgets(); }
        else minecraft.setScreen(parent);
    }
    private static int electionPhase(Component label) {
        if (!(label.getContents() instanceof TranslatableContents translated)
                || !(key(label).equals("stage")||key(label).equals("election_phase"))
                || translated.getArgs().length==0 || !(translated.getArgs()[0] instanceof Component phase)) return -1;
        return switch (key(phase)) {
            case "scheduled" -> 0;
            case "nominations" -> 1;
            case "voting" -> 2;
            case "counting", "completed" -> 3;
            default -> -1;
        };
    }

    @Override public Component getNarrationMessage() {
        var narration=title.copy();
        for (var record : records) narration.append(". ").append(record.row().label());
        return narration;
    }

    @Override public void render(GuiGraphics g,int x,int y,float delta) {
        var b=folioBounds(width,height,620,380);
        g.fill(0,0,width,height,0xff1b201e);
        RoyalGraphics.folio(g,font,b,editing==null?title:editing.label(),charter.icon,charter.scene,b.contentWidth());
        for (var record : records) {
            var label=record.row().label();
            String key=key(label);
            boolean emphasis=key.equals("election_phase") || key.equals("quorum") || key.equals("head") || key.equals("stage");
            RoyalGraphics.panel(g,record.x(),record.y(),record.width(),record.height());
            RoyalGraphics.icon(g,rowIcon(key),record.x()+7,record.y()+5,16);
            var lines=font.split(label,record.width()-34);
            int phase=charter==Charter.REPUBLIC?electionPhase(label):-1;
            int rowY=record.y()+(lines.size()==1&&phase<0?9:4);
            for (var line : lines.subList(0,Math.min(2,lines.size()))) {
                g.drawString(font,line,record.x()+27,rowY,emphasis?RoyalGraphics.GOLD:RoyalGraphics.INK,false);
                rowY+=10;
            }
            if (phase>=0) {
                int trackWidth=Math.min(62,record.width()-38);
                int step=trackWidth/4;
                for (int part=0;part<4;part++) g.fill(record.x()+27+part*step,record.y()+23,
                        record.x()+27+(part+1)*step-2,record.y()+25,
                        part<phase?RoyalGraphics.GREEN:part==phase?RoyalGraphics.GOLD:RoyalGraphics.RULE);
            }
        }
        if (sentAt!=0||timedOut)
            g.drawString(font,ellipsize(font,text(timedOut?"timeout":"loading"),b.contentWidth()/2),b.left()+100,b.footerY()+6,timedOut?ERROR:MUTED,false);
        super.render(g,x,y,delta);
        for (var record : records) {
            if (x>=record.x() && x<record.x()+record.width() && y>=record.y() && y<record.y()+record.height()
                    && font.split(record.row().label(),record.width()-34).size()>2)
                tooltip(g,font,record.row().label(),x,y);
        }
    }
}
