package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.ui.client.RegnumUi;
import dev.sakhno.regnum.ui.client.RoyalTabs;
import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.Font;
import dev.sakhno.regnum.ui.client.RegnumUi.RoyalButton;
import static dev.sakhno.regnum.nations.client.ui.KingdomUi.*;

/** Small native atlas controls shared by the folios; no independent widget lifecycle. */
final class AtlasWidgets {
    private AtlasWidgets() { }
    static List<RoyalButton> tabs(Font font, int x, int y, int width, int selected, int color,
                             IntConsumer navigate, boolean economy) {
        var destinations = economy ? new int[]{0, 1, 3, 4, 5} : new int[]{0, 1, 3, 5};
        var keys = new String[]{"city_section", "kingdom_section", "", "map_section", "economy_section", "overview_section"};
        var labels = java.util.Arrays.stream(destinations).mapToObj(i -> text(keys[i])).toList();
        return RoyalTabs.tabs(font, x, y, width, labels, selected, color, index -> navigate.accept(destinations[index]));
    }
}
