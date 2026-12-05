package me.badpa.dimswap.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * A scrolling list of form rows: a label on the left and controls right-aligned. All drawing
 * that depends on the Minecraft version lives here and in {@link EditorScreen#render}.
 */
final class FormList extends ContainerObjectSelectionList<FormList.Row> {
    static final int ROW_HEIGHT = 22;
    private final int rowWidth;

    FormList(Minecraft mc, int width, int height, int y, int rowWidth) {
        super(mc, width, height, y, ROW_HEIGHT);
        this.rowWidth = rowWidth;
    }

    void add(Row row) {
        addEntry(row);
    }

    void setRows(Collection<Row> rows) {
        replaceEntries(rows);
    }

    @Override
    public int getRowWidth() {
        return rowWidth;
    }

    @Override
    protected int getScrollbarPosition() {
        return getRowLeft() + rowWidth + 6;
    }

    /** One line of the form. */
    static final class Row extends ContainerObjectSelectionList.Entry<Row> {
        final Component label;
        final int color;
        final List<AbstractWidget> widgets;
        @Nullable final Component tooltip;
        final boolean header;

        Row(Component label, int color, boolean header, @Nullable Component tooltip, List<AbstractWidget> widgets) {
            this.label = label;
            this.color = color;
            this.header = header;
            this.tooltip = tooltip;
            this.widgets = new ArrayList<>(widgets);
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int width, int height,
                           int mouseX, int mouseY, boolean hovering, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = left + width;
            int labelRight = x;
            for (int i = widgets.size() - 1; i >= 0; i--) {
                AbstractWidget w = widgets.get(i);
                x -= w.getWidth();
                w.setX(x);
                w.setY(top);
                w.render(g, mouseX, mouseY, partialTick);
                x -= 4;
                labelRight = x;
            }
            int textY = top + (20 - font.lineHeight) / 2 + 1;
            if (header) {
                g.drawString(font, label, left, textY, color);
                g.fill(left, top + 19, left + width, top + 20, 0x40FFFFFF);
            } else {
                int maxW = labelRight - left;
                String s = font.plainSubstrByWidth(label.getString(), maxW);
                Component shown = s.length() < label.getString().length() ? Component.literal(s) : label;
                g.drawString(font, shown, left + 4, textY, color);
            }
            if (tooltip != null && hovering && mouseX < labelRight && mouseY >= top && mouseY < top + 20) {
                var screen = Minecraft.getInstance().screen;
                if (screen != null) screen.setTooltipForNextRenderPass(font.split(tooltip, 240));
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return widgets;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return widgets;
        }
    }
}
