package dev.sakhno.regnum.nations.client.ui;

import dev.sakhno.regnum.nations.kingdom.PoliticalColors;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import static dev.sakhno.regnum.ui.client.RegnumUi.*;
import dev.sakhno.regnum.ui.client.RoyalTabs;

final class KingdomUi {
    static final int UNKNOWN = 0xff141b18, WILDERNESS = 0xff2c322b, GRID = 0x184f594c;
    private static final int SWATCH_DISABLED = 0x7020242b;
    private KingdomUi() { }

    private static int sequence;
    private static long lastReadAt, lastMutationAt;
    static boolean canRead() { return System.currentTimeMillis()-lastReadAt >= 175; }
    static void readSent() { lastReadAt = System.currentTimeMillis(); }
    static boolean canMutate() { return System.currentTimeMillis()-lastMutationAt >= 550; }
    static void mutationSent() { lastMutationAt = System.currentTimeMillis(); }
    static int nextSequence() { return ++sequence; }
    static Component text(String key, Object... args) { return Component.translatable("ui.regnum-nations." + key, args); }
    static Component dimension(ResourceLocation id) {
        if (id.getNamespace().equals("minecraft")) {
            String key = switch (id.getPath()) { case "overworld" -> "overworld"; case "the_nether" -> "nether"; case "the_end" -> "end"; default -> ""; };
            if (!key.isEmpty()) return Component.translatable("map.regnum-nations." + key);
        }
        String fallback = id.getPath().replace('_', ' ').replace('/', ' ');
        return Component.translatableWithFallback("dimension." + id.getNamespace() + "." + id.getPath().replace('/', '.'), fallback);
    }
    static <E extends Enum<E>> void sections(int x, int y, int width, E current, E[] values,
            java.util.function.Function<E, Component> label, java.util.function.Consumer<E> select,
            java.util.function.Consumer<RoyalButton> add, java.util.function.BooleanSupplier enabled) {
        var labels = java.util.Arrays.stream(values).map(label).toList();
        RoyalTabs.tabs(Minecraft.getInstance().font, x, y, width, labels, java.util.Arrays.asList(values).indexOf(current), 0,
                index -> { if (enabled.getAsBoolean()) select.accept(values[index]); }, enabled.getAsBoolean()).forEach(add);
    }

    static final class ColorSwatch extends RoyalButton {
        private final int index;
        private final IntSupplier selection;
        ColorSwatch(int x,int y,int width,int index,IntSupplier selection,IntConsumer select) {
            super(x,y,width,text("color_"+index),b -> select.accept(index));
            this.index=index; this.selection=selection;
        }
        @Override protected boolean isSelected() { return selection.getAsInt()==index; }
        @Override protected void renderContent(GuiGraphics g,int color,int offset) {
            g.fill(getX()+3+offset,getY()+3+offset,getRight()-3+offset,getBottom()-3+offset,PoliticalColors.rgb(index));
            if (isSelected()) {
                // Geometric check: works with every font and never relies on color alone.
                int x=getX()+getWidth()/2-3+offset,y=getY()+9+offset;
                g.fill(x-1,y-1,x+3,y+5,BACKGROUND); g.fill(x+2,y-4,x+7,y+3,BACKGROUND);
                g.fill(x,y,x+2,y+4,SELECTED); g.fill(x+2,y+2,x+4,y+4,SELECTED); g.fill(x+4,y-3,x+6,y+3,SELECTED);
            }
            if (!active) g.fill(getX()+2,getY()+2,getRight()-2,getBottom()-2,SWATCH_DISABLED);
        }
        @Override public void updateWidgetNarration(NarrationElementOutput output) {
            super.updateWidgetNarration(output);
            if (!isSelected()) output.add(NarratedElementType.HINT,text("select_color"));
        }
    }
}
