package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.PlayerFaces;
import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalScreen;
import dev.sakhno.regnum.ui.client.RoyalTable;
import dev.sakhno.regnum.ui.client.RoyalAction;
import dev.sakhno.regnum.ui.client.RoyalGraphics;
import dev.sakhno.regnum.nations.kingdom.CityRole;
import dev.sakhno.regnum.nations.networking.CitizenManagementPayloads.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;
import static dev.sakhno.regnum.nations.networking.CitizenManagementPayloads.PAGE_SIZE;
import dev.sakhno.regnum.ui.client.RoyalAction.Style;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Icon;
import dev.sakhno.regnum.ui.client.RoyalGraphics.Scene;

/** Server snapshots drive availability; buttons submit UUIDs and never assign local membership or roles. */
public final class CitizenManagementScreen extends RoyalScreen {
    private final KingdomManagementScreen parent;
    private State state;
    private Tab tab=Tab.MEMBERS;
    private String query="";
    private UUID selected;
    private Action confirmation;
    private UUID confirmationTarget,confirmationToken;
    private Component confirmationText;
    private Component feedback=message("loading");
    private boolean failed,initial=true,pendingRead;
    private int sequence,page,offset,visible;
    private long sent,received;
    private FolioBounds bounds;
    private EditBox search;
    private RoyalTable table;
    private boolean wide, showTable;
    private int panelX, panelY, panelWidth, panelBottom, footer;
    private Entry focusedEntry;
    private final List<Runnable> availability=new ArrayList<>();

    public CitizenManagementScreen(KingdomManagementScreen parent) { super(message("title")); this.parent=parent; }
    private static net.minecraft.network.chat.MutableComponent message(String key,Object... args) { return Component.translatable("citizen_ui.regnum-nations."+key,args); }
    private static Component role(CityRole role) { return Component.translatable("citizen.regnum-nations.role."+role.name().toLowerCase(Locale.ROOT)); }
    private static Component name(Entry entry) { return entry.name().isEmpty()?text("unknown_name"):Component.literal(entry.name()); }
    private Entry selected() { return state==null?null:state.entries().stream().filter(e -> e.id().equals(selected)).findFirst().orElse(null); }
    private boolean busy() { return sent!=0||pendingRead; }
    private boolean ready() { return !busy()&&state!=null&&state.token()!=null; }
    private boolean mutable() { return ready()&&confirmation==null&&canMutate(); }
    private RoyalAction control(int x, int y, int width, int height, Component label, Icon icon,
                                Runnable action, BooleanSupplier enabled, Style style) {
        var button = addRenderableWidget(new RoyalAction(x, y, width, height, label, icon, style, null, action));
        availability.add(() -> button.active = enabled.getAsBoolean());
        return button;
    }

    @Override protected void init() {
        availability.clear();
        if (confirmation != null) {
            bounds=NationsConfirmationScreen.measure(font,width,height,confirmationText);
            showTable=false;
            search=null;
            table=null;
            int x=bounds.left(), y=bounds.y()+HEADER, w=bounds.contentWidth();
            footer=bounds.footerY();
            addRenderableWidget(paragraph(font,x,y,w-GAP,Math.max(10,footer-y-GAP),confirmationText));
            int half=(w-GAP)/2;
            var cancel=control(x,footer,half,20,text("cancel"),Icon.BACK,this::cancelConfirmation,() -> true,Style.SECONDARY);
            control(x+half+GAP,footer,w-half-GAP,20,message("confirm"),Icon.CONFIRM,this::confirm,() -> ready()&&canMutate(),Style.DANGER);
            availability.forEach(Runnable::run);
            setInitialFocus(cancel);
            return;
        }
        bounds = folioBounds(width, height, 690, 420);
        int left = bounds.left(), right = bounds.right(), content = bounds.contentWidth();
        Entry chosen = selected();
        wide = content >= 408 && bounds.height() >= 260;
        showTable = confirmation == null && (wide || chosen == null);
        search = null;
        table = null;
        int top = bounds.y() + 37;
        footer = bounds.y() + bounds.height() - 31;
        panelBottom = footer - 5;
        panelY = showTable ? top + (wide ? 62 : 51) : top;
        panelWidth = wide && showTable ? Math.max(164, content / 3) : content;
        panelX = right - panelWidth;

        if (showTable) {
            var tabs = Tab.values();
            for (int i = 0; i < tabs.length; i++) {
                Tab value = tabs[i];
                int start = i * (content + 4) / tabs.length;
                int end = (i + 1) * (content + 4) / tabs.length;
                Component label = !wide && value == Tab.ONLINE ? royal("invite_tab") : message("tab." + value.name().toLowerCase(Locale.ROOT));
                var button = control(left + start, top, end - start - 4, wide ? 20 : 18, label,
                        null, () -> { tab=value; selected=null; offset=0; page=0; read(); }, () -> !busy(), Style.SECONDARY);
                button.selected(value == tab);
            }
            int searchY = top + (wide ? 24 : 21);
            search = addRenderableWidget(field(font, left, searchY, content - 90, message("search")));
            search.setMaxLength(64);
            search.setValue(query);
            search.setHint(message("search_hint"));
            search.setResponder(value -> query=value);
            search.setEditable(!busy());
            control(right - 85, searchY, 85, 20, message("search"), Icon.SEARCH, this::search, () -> !busy(), Style.SECONDARY);
            int tableWidth = wide ? panelX - left - 8 : content;
            int rowWidth = tableWidth - 5;
            int last = rowWidth - (wide ? 78 : 91);
            int middle = Math.min(rowWidth * 2 / 5 + 10, last - 56);
            List<Component> headers = tab == Tab.MEMBERS
                    ? List.of(royal("name"), royal("role"), royal("presence"))
                    : List.of(royal("name"), royal("city"), royal("presence"));
            table = new RoyalTable(left, panelY, rowWidth, headers, 23, middle, last, rowWidth);
            int pager = panelBottom - 19;
            visible = Math.clamp((pager - 3 - table.bodyY()) / RoyalTable.ROW, 1, PAGE_SIZE);
            if (state != null && !state.entries().isEmpty()) {
                offset = Math.clamp(offset, 0, Math.max(0, state.entries().size() - 1));
                for (int i = offset; i < Math.min(state.entries().size(), offset + visible); i++) {
                    Entry entry = state.entries().get(i);
                    var row = addRenderableWidget(table.row(i - offset, (g, x, y, size) -> PlayerFaces.draw(g, entry.player(), x, y, size), cells(entry), () -> {
                        focusedEntry = entry;
                        selected = entry.id();
                        rebuildWidgets();
                    }));
                    row.selected(entry.id().equals(selected));
                    availability.add(() -> row.active = ready());
                    if (focusedEntry == entry) setInitialFocus(row);
                }
            }
            control(left, pager, 22, 18, message("previous"), Icon.BACK, () -> turn(-1), () -> !busy() && (offset>0 || page>0), Style.ICON);
            control(left + tableWidth - 22, pager, 22, 18, message("next"), Icon.NEXT, () -> turn(1),
                    () -> !busy() && hasNext(), Style.ICON);
            if (wide) actions(chosen);
        } else if (confirmation == null && chosen != null) {
            actions(chosen);
        }

        if (confirmation == null) {
            var back = control(left, footer, 70, 20, text("back"), Icon.BACK, this::onClose, () -> true, Style.SECONDARY);
            if (state != null && state.city() != null)
                control(left + 74, footer, content - 154, 20, Component.translatable("governance.regnum-nations.municipal"),
                        Icon.GOVERNMENT, () -> minecraft.getConnection().sendCommand("regnum government " + state.city() + " municipal"),
                        () -> !busy(), Style.SECONDARY);
            control(right - 75, footer, 75, 20, text("refresh"), Icon.REFRESH, this::read, () -> !busy(), Style.SECONDARY);
            if (getFocused() == null) setInitialFocus(back);
        }
        focusedEntry = null;
        availability.forEach(Runnable::run);
        if (initial) { initial=false; read(); }
    }

    private static Component royal(String key, Object... args) { return NationsUiText.royal(key, args); }

    private List<RoyalTable.Cell> cells(Entry entry) {
        boolean invitation = tab == Tab.INBOX || tab == Tab.OUTGOING;
        Component detail = tab == Tab.MEMBERS && entry.role() != null ? role(entry.role())
                : entry.cityName().isEmpty() ? royal("undisclosed") : Component.literal(entry.cityName());
        Component status = invitation ? royal("seconds", entry.seconds()) : message(entry.online() ? "online" : "offline");
        return List.of(new RoyalTable.Cell(name(entry), RoyalGraphics.INK, false),
                new RoyalTable.Cell(detail, RoyalGraphics.MUTED, false),
                new RoyalTable.Cell(status, invitation ? RoyalGraphics.GOLD : entry.online() ? RoyalGraphics.GREEN : RoyalGraphics.MUTED, true));
    }

    private void actions(Entry entry) {
        int x = panelX + 8, w = panelWidth - 16, y = panelBottom - 24;
        if (tab == Tab.MEMBERS && state != null && state.leave()) {
            control(x, y, w, 19, message("leave"), Icon.BACK, () -> ask(Action.LEAVE),
                    () -> mutable() && state.leave(), Style.DANGER);
            y -= 23;
        }
        if (entry == null) return;
        if (tab == Tab.MEMBERS && entry.role() != CityRole.OWNER && state.manage()) {
            boolean officer = entry.role() == CityRole.OFFICER;
            control(x, y, w, 19, message("kick"), Icon.REMOVE, () -> ask(Action.KICK),
                    () -> mutable() && state.manage(), Style.DANGER);
            control(x, y - 23, w, 19, message(officer ? "demote" : "promote"), Icon.EDIT,
                    () -> ask(officer ? Action.DEMOTE : Action.PROMOTE),
                    () -> mutable() && state.manage() && (officer || entry.role() == CityRole.CITIZEN), Style.SECONDARY);
        } else if (tab == Tab.ONLINE) {
            control(x, y, w, 19, message("invite"), Icon.ADD, () -> mutate(Action.INVITE, entry.id(), state.token()),
                    () -> mutable() && state.invite(), Style.PRIMARY);
        } else if (tab == Tab.INBOX) {
            int half = (w - 4) / 2;
            control(x, y, half, 19, message("accept"), Icon.CONFIRM, () -> mutate(Action.ACCEPT, entry.id(), state.token()),
                    () -> mutable() && state.city() == null && notExpired(entry), Style.PRIMARY);
            control(x + half + 4, y, w - half - 4, 19, message("decline"), Icon.CLOSE,
                    () -> mutate(Action.DECLINE, entry.id(), state.token()), () -> mutable() && notExpired(entry), Style.SECONDARY);
        }
    }

    private void search() { page=0; offset=0; selected=null; read(); }
    private void cancelConfirmation() { confirmation=null; rebuildWidgets(); }
    private boolean hasNext() {
        return state != null && (offset + visible < state.entries().size() || (page + 1) * PAGE_SIZE < state.matches());
    }
    private boolean notExpired(Entry entry) { return System.currentTimeMillis()-received<entry.seconds()*1000L; }
    private void ask(Action action) {
        Entry entry=selected(); confirmation=action; confirmationTarget=action==Action.LEAVE?null:entry.id(); confirmationToken=state.token();
        confirmationText=message("confirm."+action.name().toLowerCase(Locale.ROOT),action==Action.LEAVE?state.cityName():name(entry),
                action==Action.LEAVE?"":"");
        rebuildWidgets();
    }
    private void confirm() { mutate(confirmation,confirmationTarget,confirmationToken); }
    private void turn(int direction) {
        selected=null;
        if (direction>0&&offset+visible<state.entries().size()) { offset+=visible; rebuildWidgets(); }
        else if (direction<0&&offset>0) { offset=Math.max(0,offset-visible); rebuildWidgets(); }
        else { page=Math.max(0,page+direction); offset=direction<0?Math.max(0,PAGE_SIZE-visible):0; read(); }
    }
    private void read() { send(Action.VIEW,null,null); }
    private void mutate(Action action,UUID target,UUID token) { send(action,target,token); }
    private void send(Action action,UUID target,UUID token) {
        if (sent!=0) return;
        if (action==Action.VIEW&&!canRead()) { pendingRead=true; feedback=text("loading"); rebuildWidgets(); return; }
        pendingRead=false;
        if (!ClientPlayNetworking.canSend(Request.TYPE)) { state=null; feedback=text("unavailable"); failed=true; rebuildWidgets(); return; }
        sequence=nextSequence(); sent=System.currentTimeMillis(); failed=false;
        feedback=action==Action.VIEW?text("loading"):text("working");
        if (action!=Action.VIEW) mutationSent(); else readSent();
        ClientPlayNetworking.send(new Request(sequence,action,tab,query,page,state==null?null:state.city(),target,token));
        rebuildWidgets();
    }
    public void acceptPortraits(dev.sakhno.regnum.nations.networking.CitizenPortraits reply) {
        if (!invalidated && state != null && reply.sequence() == state.sequence()) {
            for (var portrait : reply.portraits()) PlayerFaces.accept(portrait.player(), portrait.textures());
        }
    }

    public void accept(State reply) {
        if (sent==0||reply.sequence()!=sequence) return;
        invalidated=false; sent=0; received=System.currentTimeMillis(); confirmation=null; state=reply; tab=reply.tab(); page=reply.page();
        failed=!reply.result().isEmpty()&&!reply.success(); feedback=reply.result().isEmpty()?Component.empty():Component.translatable(reply.result());
        if (reply.success()) { selected=null; parent.invalidate(); }
        rebuildWidgets(); triggerImmediateNarration(false);
    }
    private boolean invalidated;
    public void invalidate() {
        invalidated=true; state=null; confirmation=null; selected=null;
        parent.invalidate();
        rebuildWidgets();
    }
    @Override public void tick() {
        if (invalidated&&sent==0) { invalidated=false; read(); }
        if (minecraft.player==null||minecraft.level==null) { onClose(); return; }
        if (pendingRead&&canRead()) read();
        if (sent!=0&&System.currentTimeMillis()-sent>10000) { sent=0; state=null; confirmation=null; feedback=text("timeout"); failed=true; rebuildWidgets(); }
        availability.forEach(Runnable::run);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER && search != null && search.isFocused() && !busy() && confirmation == null) {
            search();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int tableRight = wide ? panelX - 8 : bounds.right();
        if (!busy() && showTable && state != null && x >= bounds.left() && x < tableRight
                && y >= table.bodyY() && y < panelBottom - 19 && vertical != 0) {
            if (vertical < 0 && hasNext() || vertical > 0 && (offset > 0 || page > 0)) turn(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public void onClose() {
        if (confirmation != null) { cancelConfirmation(); return; }
        if (!wide && selected() != null) { selected=null; rebuildWidgets(); return; }
        parent.refreshOnOpen();
        minecraft.setScreen(parent);
    }

    private Component summary() {
        return state == null ? message("loading") : state.city() == null ? message("no_city")
                : message(state.citizens() == 1 ? "summary_single" : "summary", state.cityName(), state.citizens());
    }

    @Override public Component getNarrationMessage() {
        var narration = title.copy().append(". ").append(summary()).append(". ").append(feedback);
        if (confirmation != null) return narration.append(". ").append(confirmationText);
        var entry = selected();
        if (entry != null) for (var cell : cells(entry)) narration.append(". ").append(cell.text());
        return narration;
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, BACKGROUND);
        if (confirmation!=null) {
            RoyalGraphics.folio(g,font,bounds,royal("confirmation"),Icon.ALERT,Scene.DIPLOMACY,bounds.contentWidth());
            super.render(g,mx,my,delta);
            return;
        }
        RoyalGraphics.surface(g, bounds.x(), bounds.y(), bounds.width(), bounds.height(), Scene.REGISTRY);
        RoyalGraphics.icon(g, Icon.PEOPLE, bounds.left(), bounds.y() + 9, 22);
        RoyalGraphics.heading(g, font, title, bounds.left() + 29, bounds.y() + 8, bounds.contentWidth() - 32, 1.3f);
        RoyalGraphics.line(g, font, summary(), bounds.left() + 29, bounds.y() + 23, bounds.contentWidth() - 34, RoyalGraphics.GOLD);
        RoyalGraphics.divider(g, bounds.left(), footer - 3, bounds.contentWidth());
        if (showTable) renderTable(g);
        if (wide || !showTable) renderDetail(g);
        int feedbackY = showTable ? panelY - (wide ? 13 : 9) : footer - 13;
        int feedbackInset = busy() ? 27 : 0;
        if (!feedback.getString().isEmpty()) {
            if (busy()) RoyalGraphics.loading(g, bounds.left(), feedbackY + 3);
            RoyalGraphics.line(g, font, feedback, bounds.left() + feedbackInset, feedbackY,
                    bounds.contentWidth() - feedbackInset, failed ? RoyalGraphics.RED : RoyalGraphics.MUTED);
        }
        super.render(g, mx, my, delta);
        if (font.width(summary()) > bounds.contentWidth() - 34 && my >= bounds.y() + 22 && my < bounds.y() + 34)
            tooltip(g, font, summary(), mx, my);
        if (my >= feedbackY && my < feedbackY + 10 && font.width(feedback) > bounds.contentWidth() - feedbackInset)
            tooltip(g, font, feedback, mx, my);
    }

    private void renderTable(GuiGraphics g) {
        int w = (wide ? panelX - 8 : bounds.right()) - bounds.left();
        g.fill(bounds.left(), panelY, bounds.left() + w, panelBottom, 0xc2162226);
        table.header(g, font);
        if (state == null || state.entries().isEmpty()) {
            Component empty = state == null ? failed ? feedback : message("loading")
                    : message(state.matches() == 0 && !query.isBlank() ? "no_matches" : "empty." + tab.name().toLowerCase(Locale.ROOT));
            RoyalGraphics.wrapped(g, font, empty, bounds.left() + 8, table.bodyY() + 6, w - 16, RoyalGraphics.MUTED);
        }
        if (state == null) return;
        int start = page * PAGE_SIZE + offset;
        int shown = Math.min(state.entries().size() - offset, visible);
        RoyalGraphics.scrollbar(g, bounds.left() + w - 4, table.bodyY(),
                panelBottom - 22 - table.bodyY(), start, Math.max(1, shown), state.matches());
        Component paging = message("page", shown == 0 ? 0 : start + 1, Math.min(state.matches(), start + shown), state.matches());
        g.drawCenteredString(font, ellipsize(font, paging, w - 50), bounds.left() + w / 2, panelBottom - 14, RoyalGraphics.MUTED);
    }

    private void renderDetail(GuiGraphics g) {
        RoyalGraphics.panel(g, panelX, panelY, panelWidth, panelBottom - panelY);
        var entry = selected();
        int x = panelX + 10, w = panelWidth - 20;
        RoyalGraphics.ribbon(g, font, royal("record"), panelX + 6, panelY + 5, panelWidth - 12);
        if (entry == null) {
            RoyalGraphics.wrapped(g, font, text("select_entry"), x, panelY + 31, w, RoyalGraphics.MUTED);
            return;
        }
        PlayerFaces.draw(g, entry.player(), x, panelY + 27, 24);
        RoyalGraphics.heading(g, font, name(entry), x + 29, panelY + 29, w - 29, 1.15f);
        var cells = cells(entry);
        RoyalGraphics.line(g, font, cells.get(1).text(), x + 29, panelY + 43, w - 29, RoyalGraphics.GOLD);
        RoyalGraphics.divider(g, x, panelY + 58, w);
        RoyalGraphics.line(g, font, tab == Tab.INBOX || tab == Tab.OUTGOING ? royal("expiry") : royal("presence"),
                x, panelY + 67, w / 2, RoyalGraphics.MUTED);
        RoyalGraphics.badge(g, font, cells.get(2).text(), x + w, panelY + 67, w / 2, cells.get(2).color());
    }
}
