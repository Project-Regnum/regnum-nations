package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads.OverviewDetails;
import dev.sakhno.regnum.nations.networking.KingdomManagementPayloads.State;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.RoyalGraphics.*;

final class RoyalOverview {
    private static final int GAP = 5;
    private final Font font;
    private final State state;
    private final OverviewDetails details;
    private final List<Field> dossier = new ArrayList<>();
    private final List<Field> activity = new ArrayList<>();
    private final List<Caption> captions = new ArrayList<>();
    final int x, y, width, height, left, right, top, body, footer;
    private final int navY, navHeight, columns, navGap;
    private final boolean shortRecord;
    private final Component name;

    private record Field(Icon icon, Component label, Component value, int color) {
        Component narration() { return label.copy().append(". ").append(value); }
    }
    private record Caption(Component label, int x, int y, int width) { }

    RoyalOverview(Font font, int screenWidth, int screenHeight, State state, OverviewDetails details) {
        this.font = font;
        this.state = state;
        this.details = details;
        width = Math.min(screenWidth - 12, 690);
        height = Math.min(screenHeight - 12, 420);
        x = (screenWidth - width) / 2;
        y = (screenHeight - height) / 2;
        left = x + 10;
        right = x + width - 10;
        top = y + (width < 400 ? 34 : 39);
        footer = y + height - 27;
        columns = width >= 400 ? 5 : 3;
        int rows = (9 + columns - 1) / columns;
        navGap = columns == 3 ? 3 : GAP;
        navHeight = width < 400 ? 19 : height >= 280 ? Math.min(62, 42 + (height - 280) / 5) : height >= 240 ? 30 : 22;
        navY = footer - rows * (navHeight + navGap);
        body = navY - top - 7;
        shortRecord = body < 118;
        var city = state == null ? null : state.city();
        var realm = state == null ? null : state.overview();
        name = state == null ? text("awaiting") : city == null ? text("no_city")
                : Component.literal(realm == null ? city.name() : realm.name());
        if (city != null) buildFields();
    }

    private void buildFields() {
        var city = state.city();
        var realm = state.overview();
        Component unknown = text("undisclosed");
        Component form = realm == null ? text("municipal")
                : details == null || details.form().isEmpty() ? unknown : government(details.form());
        boolean own = realm == null ? city.id().equals(state.ownSettlement()) : realm.id().equals(state.ownKingdom());

        field(Icon.CROWN, realm == null ? "mayor" : "ruler", Component.literal(realm == null ? city.owner() : realm.founder()));
        if (realm != null) field(Icon.CITY, "capital", details == null || details.capital().isEmpty() ? unknown : Component.literal(details.capital()));
        field(Icon.GOVERNMENT, "charter", form);
        long claims = realm == null ? city.claims() : realm.claims();
        field(Icon.LAND, "land", text(claims == 1 ? "one_chunk" : "chunks", number(claims)));
        field(Icon.CITY, "cities", details == null ? unknown : number(details.cities()));
        field(Icon.PEOPLE, "population", details == null ? unknown : number(details.citizens()));
        field(Icon.STANDARD, realm == null ? "allegiance" : shortRecord ? "city" : "member_city", realm == null ? text("independent") : Component.literal(city.name()));
        boolean knownWar = own && details != null;
        boolean atWar = knownWar && details.wars() > 0;
        dossier.add(new Field(atWar ? Icon.WAR : Icon.PEACE, text(shortRecord ? "presence" : "political_status"), knownWar ? text(atWar ? "at_war" : "at_peace") : unknown,
                !knownWar ? MUTED : atWar ? RED : GREEN));

        if (knownWar) {
            activity.add(new Field(Icon.WAR, text("war_count"), number(details.wars()), atWar ? RED : MUTED));
            activity.add(new Field(Icon.SIEGE, text("siege_count"), number(details.sieges()), details.sieges() > 0 ? GOLD : MUTED));
            activity.add(new Field(Icon.TREATY, text("proposal_count"), number(details.proposals()), details.proposals() > 0 ? GOLD : MUTED));
            if (!details.election().isEmpty())
                activity.add(new Field(Icon.BALLOT, government(details.election()), text("world_day", number(details.electionGameDay())), GOLD));
        }
    }

    private void field(Icon icon, String label, Component value) {
        dossier.add(new Field(icon, text(label), value, INK));
    }

    private static Component government(String key) {
        return Component.translatable("governance.regnum-nations." + key);
    }

    private static Component number(long number) {
        var language = Minecraft.getInstance().getLanguageManager().getSelected().split("_", 2);
        return Component.literal(NumberFormat.getIntegerInstance(java.util.Locale.forLanguageTag(String.join("-", language))).format(number));
    }

    RoyalAction destination(int index, Component label, Icon icon, Scene scene, Runnable press) {
        // Five primary cards followed by four complementary destinations, filling both rows.
        int row = index / columns;
        int count = Math.min(columns, 9 - row * columns);
        int space = right - left - (count - 1) * GAP;
        int col = index % columns;
        int start = col * space / count;
        int end = (col + 1) * space / count;
        return new RoyalAction(left + start + col * GAP, navY + row * (navHeight + navGap), end - start, navHeight,
                label, icon, RoyalAction.Style.NAVIGATION, scene, press);
    }

    Component narration() {
        var message = text("overview").copy().append(". ").append(name);
        for (var field : dossier) message.append(". ").append(field.narration());
        for (var field : activity) message.append(". ").append(field.narration());
        if (state != null && state.city() == null) message.append(". ").append(text("no_city_hint"));
        return message;
    }

    void render(GuiGraphics g, Component feedback, boolean failed, boolean busy, int mx, int my) {
        captions.clear();
        surface(g, x, y, width, height, Scene.TOWN);
        icon(g, Icon.CROWN, left + 2, y + 10, 22);
        heading(g, font, Component.literal("Regnum Nations"), left + 30, y + 9, width - 85, 1.25f);
        line(g, font, text("overview"), left + 30, y + 23, width - 85, GOLD);

        int available = right - left;
        int activityWidth = Math.clamp(available / 3, 96, 192);
        int recordWidth = available - activityWidth - GAP;
        if (state != null && state.city() == null) {
            renderUnaffiliated(g, available);
        } else {
            panel(g, left, top, recordWidth, body);
            panel(g, right - activityWidth, top, activityWidth, body);
            renderDossier(g, recordWidth);
            renderActivity(g, right - activityWidth, activityWidth);
        }
        divider(g, left, footer - 2, available);
        if (!feedback.getString().isEmpty()) {
            if (busy) loading(g, left + 101, footer + 13);
            caption(g, feedback, left + (busy ? 128 : 101), footer + 10, available - (busy ? 135 : 108), failed ? RED : GOLD);
        }

        for (Caption caption : captions) {
            if (mx >= caption.x() && mx < caption.x() + caption.width() && my >= caption.y() && my < caption.y() + 10) {
                KingdomUi.tooltip(g, font, caption.label(), mx, my);
                break;
            }
        }
    }

    private void renderUnaffiliated(GuiGraphics g, int w) {
        scene(g, Scene.TOWN, left + 4, top + 4, w - 8, body - 8);
        g.fillGradient(left + 4, top + 4, right - 4, top + body - 4, 0xd217242a, 0x1017242a);
        rim(g, left, top, w, body, Metal.FRAME);
        icon(g, Icon.MAP, left + 11, top + 11, shortRecord ? 18 : 26);
        int titleX = left + (shortRecord ? 34 : 46);
        heading(g, font, name, titleX, top + 13, right - titleX - 14, shortRecord ? 1.2f : 1.85f);
        int copyWidth = Math.min(w - 28, 263);
        wrapped(g, font, text("no_city_hint"), left + 14, top + (shortRecord ? 37 : 46), copyWidth, INK);
    }

    private void renderDossier(GuiGraphics g, int w) {
        var city = state == null ? null : state.city();
        var realm = state == null ? null : state.overview();
        int standardSize = shortRecord ? 18 : Math.min(body * 4 / 5 - 13, w / 3);
        int standardHeight = standardSize * 80 / 64;
        int standardY = shortRecord ? top + 4 : top + (body - standardHeight) / 2;
        heraldry(g, realm == null ? null : realm.id(), city == null ? 0xff4d5551 : city.color(),
                city == null ? Icon.MAP : Icon.CITY, left + 8, standardY, standardSize);
        int start = left + standardSize + 15, span = left + w - start - 8;
        heading(g, font, name, start, top + 8, span, shortRecord ? 1.2f : 1.85f);
        int nameWidth = (int)(span / (shortRecord ? 1.2f : 1.85f));
        if (font.width(name) > nameWidth) captions.add(new Caption(name, start, top + 8, span));
        if (city == null) {
            var message = text("awaiting_hint");
            int hintX = shortRecord ? left + 9 : start;
            int hintWidth = shortRecord ? w - 18 : span;
            wrapped(g, font, message, hintX, top + 28, hintWidth, MUTED);
            return;
        }
        int origin = top + 26;
        if (shortRecord) {
            start = left + 7;
            span = w - 14;
            int col = (span - 4) / 2;
            int step = Math.min(22, (body - 27) / 4);
            for (int i = 0; i < dossier.size(); i++) {
                var field = dossier.get(i);
                int fx = start + i % 2 * (col + 4), fy = origin + i / 2 * step;
                g.fill(fx, fy, fx + col, fy + step - 1, (i / 2 & 1) == 0 ? 0xd3233237 : 0xa61a292e);
                icon(g, field.icon(), fx + 2, fy, 9);
                caption(g, field.label(), fx + 13, fy, col - 15, GOLD);
                caption(g, field.value(), fx + 13, fy + 8, col - 15, field.color());
            }
        } else {
            int tag = Math.min(Math.max(span * 2 / 5, 84), 110);
            int step = Math.min(24, (body - 30) / dossier.size());
            for (int i = 0; i < dossier.size(); i++) {
                var field = dossier.get(i);
                int fy = origin + i * step;
                g.fill(start, fy, start + span, fy + step - 1, (i & 1) == 0 ? 0xd3233237 : 0xa61a292e);
                icon(g, field.icon(), start + 3, fy + (step - 12) / 2, 12);
                int ty = fy + (step - 8) / 2;
                caption(g, field.label(), start + 18, ty, tag - 19, GOLD);
                caption(g, field.value(), start + tag + 2, ty, span - tag - 4, field.color());
            }
        }
    }

    private void renderActivity(GuiGraphics g, int ax, int w) {
        ribbon(g, font, text(shortRecord ? "activity_short" : "activity"), ax + 7, top + 5, w - 14);
        if (activity.isEmpty()) {
            wrapped(g, font, text("no_disclosure"),
                    ax + 9, top + 29, w - 18, MUTED);
            return;
        }
        int stride = Math.min(38, (body - (shortRecord ? 35 : 30)) / activity.size());
        for (int i = 0; i < activity.size(); i++) {
            var event = activity.get(i);
            int fy = top + 25 + i * stride;
            int itemHeight = shortRecord && event.icon() == Icon.BALLOT ? stride + 5 : stride;
            g.fill(ax + 6, fy, ax + w - 6, fy + itemHeight - 2, 0xff253339);
            icon(g, event.icon(), ax + 8, fy + (itemHeight - 16) / 2, 16);
            if (shortRecord && event.icon() == Icon.BALLOT) {
                caption(g, text("elections"), ax + 27, fy + 1, w - 36, INK);
                captions.add(new Caption(event.narration(), ax + 27, fy + 1, w - 36));
                caption(g, event.value(), ax + 27, fy + 10, w - 36, event.color());
            } else if (stride >= 23) {
                int ty = fy + (stride - 19) / 2;
                caption(g, event.label(), ax + 28, ty, w - 36, INK);
                caption(g, event.value(), ax + 28, ty + 10, w - 36, event.color());
            } else {
                int ty = fy + (stride - 8) / 2;
                int value = Math.min(w / 3, font.width(event.value()));
                caption(g, event.label(), ax + 26, ty, w - 35 - value, INK);
                caption(g, event.value(), ax + w - 8 - value, ty, value, event.color());
            }
        }
    }

    private void caption(GuiGraphics g, Component value, int x, int y, int w, int color) {
        if (w <= 0) return;
        line(g, font, value, x, y, w, color);
        if (font.width(value) > w) captions.add(new Caption(value, x, y, w));
    }
}
