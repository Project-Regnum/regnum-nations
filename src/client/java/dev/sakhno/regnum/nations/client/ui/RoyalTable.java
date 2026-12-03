package dev.sakhno.regnum.nations.client.ui;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import static dev.sakhno.regnum.nations.client.ui.RoyalGraphics.*;

/** Ledger geometry shared by the header and native selectable row widgets. */
final class RoyalTable {
    static final int HEADER = 17, ROW = 20;
    record Cell(Component text, int color, boolean status) { }

    private final int x, y, width;
    private final List<Component> headings;
    private final int[] edges;

    RoyalTable(int x, int y, int width, List<Component> headings, int... edges) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.headings = headings;
        this.edges = edges;
    }

    int bodyY() { return y + HEADER; }

    void header(GuiGraphics g, Font font) {
        g.fillGradient(x, y, x + width, bodyY(), 0xff51493a, 0xff282f30);
        for (int i = 0; i < headings.size(); i++)
            line(g, font, headings.get(i), x + edges[i], y + 5, edges[i + 1] - edges[i] - 3, GOLD);
    }

    @FunctionalInterface
    interface Marker { void draw(GuiGraphics graphics, int x, int y, int size); }

    RoyalAction row(int index, Icon icon, List<Cell> cells, Runnable select) {
        return row(index, (g, x, y, size) -> icon(g, icon, x, y, size), cells, select);
    }

    RoyalAction row(int index, Marker marker, List<Cell> cells, Runnable select) {
        var label = Component.empty();
        for (Cell cell : cells) {
            if (!label.getSiblings().isEmpty()) label.append(". ");
            label.append(cell.text());
        }
        var row = new RoyalAction(x, bodyY() + index * ROW, width, ROW, label, null, RoyalAction.Style.ROW, null, select) {
            @Override protected void renderLabel(GuiGraphics g, Font font, int color, int offset) {
                int oy = getY() + offset;
                marker.draw(g, x + 4, oy + 2, 16);
                for (int i = 0; i < cells.size(); i++) {
                    var cell = cells.get(i);
                    int colWidth = edges[i + 1] - edges[i] - 4;
                    if (cell.status()) badge(g, font, cell.text(), x + edges[i + 1] - 5, oy + 6, colWidth, cell.color());
                    else line(g, font, cell.text(), x + edges[i], oy + 6, colWidth, cell.color());
                }
            }
        };
        row.setTooltip(Tooltip.create(label));
        row.setTooltipDelay(java.time.Duration.ofMillis(650));
        return row;
    }
}
