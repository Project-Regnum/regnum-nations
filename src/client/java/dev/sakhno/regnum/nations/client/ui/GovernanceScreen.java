package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.networking.GovernancePage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Server-authored pages use the same command handlers as typed ballots. */
public final class GovernanceScreen extends RoyalScreen {
    private final GovernancePage page;
    private final Screen parent;
    private int offset;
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
    }
    @Override protected void init() {
        var b=folioBounds(width,height,520,340);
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
        int count=Math.max(1,(b.footerY()-b.y()-40)/(CONTROL+3));
        offset=Math.clamp(offset,0,Math.max(0,page.rows().size()-count));
        for(int i=offset;i<Math.min(page.rows().size(),offset+count);i++) {
            var row=page.rows().get(i);
            int y=b.y()+34+(i-offset)*(CONTROL+3);
            if(row.command().isEmpty()) {
                addRenderableWidget(paragraph(font,b.left(),y,b.contentWidth(),CONTROL,row.label()));
            } else addRenderableWidget(new RoyalButton(b.left(),y,b.contentWidth(),row.label(),w -> select(row)));
        }
        if(page.rows().size()>count) {
            addRenderableWidget(new RoyalButton(b.left(),b.footerY(),48,Component.literal("↑"),w -> { offset-=count; rebuildWidgets(); })).active=offset>0;
            addRenderableWidget(new RoyalButton(b.left()+52,b.footerY(),48,Component.literal("↓"),w -> { offset+=count; rebuildWidgets(); })).active=offset+count<page.rows().size();
        }
        addRenderableWidget(new RoyalButton(b.right()-72,b.footerY(),72,Component.translatable("gui.done"),w -> onClose()));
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
    @Override public void render(GuiGraphics g,int x,int y,float delta) {
        var b=folioBounds(width,height,520,340);
        g.fill(0,0,width,height,0xff1b201e);
        frame(g,font,editing==null?title:editing.label(),b.x(),b.y(),b.width(),b.height());
        if (sentAt!=0||timedOut)
            g.drawString(font,ellipsize(font,text(timedOut?"timeout":"loading"),b.contentWidth()/2),b.left()+100,b.footerY()+6,timedOut?ERROR:MUTED,false);
        super.render(g,x,y,delta);
    }
}
