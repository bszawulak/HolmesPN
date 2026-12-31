package holmes.tables.managers;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.io.Serial;

/** Wiersz sieci, zapisy oraz legenda korzystają z tych samych oznaczeń. */
public final class StatesPlacesTableRendererXTPN extends DefaultTableCellRenderer {
    @Serial
    private static final long serialVersionUID = 1L;

    public enum Tone {
        MATCH(0xd8f4e3, 0x0b5639), DIFFERENT(0xffe7c2, 0x854106), CONFLICT(0xffe0e0, 0x891727),
        NET(0xeaf0f4, 0x17384d), SELECTED(0xdcebff, 0x143951), NORMAL(0xffffff, 0x142f43);

        private final Color background;
        private final Color foreground;

        Tone(int background, int foreground) {
            this.background = new Color(background);
            this.foreground = new Color(foreground);
        }

        public void apply(JLabel label) {
            label.setOpaque(true);
            label.setBackground(background);
            label.setForeground(foreground);
        }
    }

    private final boolean preview;

    public StatesPlacesTableRendererXTPN(JTable table) {
        preview = table.getModel() instanceof StatesPlacesTableModelXTPN.NetPreview;
        setHorizontalAlignment(CENTER);
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                   boolean hasFocus, int row, int column) {
        super.getTableCellRendererComponent(table, value, selected, false, row, column);
        String text = getText();
        boolean marked = !preview && "X".equals(table.getValueAt(row, 0));
        boolean error = column >= 2 && (text.startsWith("!") || text.startsWith("?"));
        Tone tone;
        if (error)
            tone = Tone.CONFLICT;
        else if (!preview)
            tone = selected ? Tone.SELECTED : Tone.NORMAL;
        else if (text.startsWith("="))
            tone = Tone.MATCH;
        else if (text.startsWith("≠"))
            tone = Tone.DIFFERENT;
        else
            tone = Tone.NET;
        tone.apply(this);
        setFont(preview || marked || error ? table.getFont().deriveFont(Font.BOLD) : table.getFont());
        setBorder(hasFocus && !preview ? BorderFactory.createLineBorder(new Color(0x4470a4)) : null);
        return this;
    }
}
