package holmes.windows.decompositions;

import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.StatePlacesVector;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.Place;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.IdentityHashMap;
import java.util.List;

/** Read-only view. A and B have independent, local p/t numbers, even after sorting. */
final class ProjectMergePreview extends JPanel {
    private final Side active = new Side("A   /   Current project");
    private final Side incoming = new Side("B   /   Holmes project");
    private final JLabel summary = new JLabel();
    private final JRadioButton right = new JRadioButton("To the right");
    private final JRadioButton below = new JRadioButton("Below", true);
    private final JRadioButton places = new JRadioButton("Places", true);

    ProjectMergePreview(PetriNet target) {
        super(new BorderLayout(0, 8));
        JPanel options = new JPanel(new BorderLayout());
        options.add(choices("Compare", places, new JRadioButton("Transitions")), BorderLayout.WEST);
        options.add(choices("Place B", below, right), BorderLayout.EAST);
        places.addItemListener(e -> {
            active.showRows(places.isSelected());
            incoming.showRows(places.isSelected());
        });
        add(options, BorderLayout.NORTH);
        JPanel columns = new JPanel(new GridLayout(1, 2, 12, 0));
        columns.add(active);
        columns.add(incoming);
        add(columns);
        JPanel notes = new JPanel(new GridLayout(0, 1, 0, 4));
        summary.setFont(summary.getFont().deriveFont(Font.BOLD));
        summary.setForeground(new Color(17, 74, 95));
        notes.add(summary);
        notes.add(new JLabel("Net = drawing. X = selected marking. Matching names stay separate. Select a row to inspect its arcs."));
        add(notes, BorderLayout.SOUTH);
        active.bind(target.getFileName() == null || target.getFileName().isBlank() ? "Current drawing" : target.getFileName(), target, true);
        clearSource();
    }

    private static JPanel choices(String label, JRadioButton one, JRadioButton two) {
        ButtonGroup group = new ButtonGroup();
        group.add(one);
        group.add(two);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 0));
        row.add(new JLabel(label + ": "));
        row.add(one);
        row.add(two);
        return row;
    }

    boolean toRight() {
        return right.isSelected();
    }

    String totals() {
        return summary.getText();
    }

    void clearSource() {
        incoming.bind("Choose a .project file", null, places.isSelected());
        summary.setText("Load a second classical PN to preview the result.");
        right.setEnabled(false);
        below.setEnabled(false);
    }

    void showSource(String filename, PetriNet net) {
        incoming.bind(filename, net, places.isSelected());
        summary.setText("Result     " + (active.p.size() + incoming.p.size()) + " places     "
                + (active.t.size() + incoming.t.size()) + " transitions     "
                + (active.arcs + incoming.arcs) + " arcs     "
                + (active.rows + incoming.rows - 1) + " markings     X = A"
                + active.selected + " + B" + incoming.selected);
        right.setEnabled(true);
        below.setEnabled(true);
    }

    private static final class Side extends JPanel {
        final JLabel name = new JLabel();
        final JLabel counts = new JLabel();
        final JTextArea details = new JTextArea(5, 1);
        final Rows model = new Rows();
        final JTable table = new JTable(model);
        StatePlacesVector x;
        final IdentityHashMap<Node,String> ids = new IdentityHashMap<>();
        List<? extends Node> p = List.of(), t = List.of();
        int rows, selected, arcs;

        Side(String title) {
            super(new BorderLayout(0, 8));
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title),
                    BorderFactory.createEmptyBorder(3, 8, 8, 8)));
            name.setFont(name.getFont().deriveFont(Font.BOLD));
            JPanel caption = new JPanel(new GridLayout(2, 1, 0, 4));
            caption.add(name);
            caption.add(counts);
            add(caption, BorderLayout.NORTH);

            table.setAutoCreateRowSorter(true);
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.getTableHeader().setReorderingAllowed(false);
            table.setFillsViewportHeight(true);
            table.setRowHeight(Math.max(23, table.getFontMetrics(table.getFont()).getHeight() + 6));
            table.setShowVerticalLines(false);
            table.setGridColor(new Color(219, 228, 230));
            table.getTableHeader().setFont(table.getFont().deriveFont(Font.BOLD));
            table.setDefaultRenderer(Integer.class, new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable view, Object value,
                        boolean selected, boolean focus, int row, int column) {
                    int id = view.convertRowIndexToModel(row);
                    if (column == 0) value = (model.places ? "p" : "t") + id;
                    super.getTableCellRendererComponent(view, value, selected, focus, row, column);
                    setHorizontalAlignment(CENTER);
                    setToolTipText(value == null ? null : value.toString());
                    if (!selected) {
                        boolean changed = column == 4 && model.x != null
                                && !model.getValueAt(id, 4).equals(model.getValueAt(id, 5));
                        setBackground(changed ? new Color(255, 236, 199) : view.getBackground());
                        setForeground(view.getForeground());
                    }
                    return this;
                }
            });
            table.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) inspect();
            });
            add(new JScrollPane(table));
            details.setEditable(false);
            details.setLineWrap(true);
            details.setWrapStyleWord(true);
            details.setMargin(new Insets(4, 6, 4, 6));
            details.setFont(table.getFont());
            JScrollPane scroller = new JScrollPane(details);
            scroller.setBorder(BorderFactory.createTitledBorder("Connections and weights"));
            add(scroller, BorderLayout.SOUTH);
        }

        void bind(String file, PetriNet net, boolean places) {
            ids.clear();
            p = net == null ? List.of() : net.getPlaces();
            t = net == null ? List.of() : net.getTransitions();
            for (int i = 0; i < p.size(); i++) ids.put(p.get(i), "p" + i);
            for (int i = 0; i < t.size(); i++) ids.put(t.get(i), "t" + i);
            arcs = net == null ? 0 : net.getArcs().size();
            rows = net == null ? 0 : net.accessStatesManager().accessStateMatrix().size();
            selected = net == null ? 0 : net.accessStatesManager().selectedStatePN + 1;
            name.setText(file);
            name.setToolTipText(file);
            counts.setText(net == null ? "One sheet  ·  Normal, double and read arcs"
                    : p.size() + " places   " + t.size() + " transitions   " + arcs
                    + " arcs   " + rows + " markings   X = " + selected);
            x = net == null ? null : net.accessStatesManager().getCurrentStatePN();
            showRows(places);
        }

        void showRows(boolean places) {
            table.clearSelection();
            var order = table.getRowSorter().getSortKeys().stream()
                    .filter(key -> key.getColumn() < 4).toList();
            model.fill(places ? p : t, places, x);
            for (int c = 0; c < model.getColumnCount(); c++) {
                if (c == 1) continue;
                var column = table.getColumnModel().getColumn(c);
                int width = c == 0 ? 58 : c >= 4 ? 55 : 44;
                column.setPreferredWidth(width);
                column.setMaxWidth(width + 4);
            }
            table.getRowSorter().setSortKeys(order);
            if (table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
            else inspect();
        }

        private void inspect() {
            int row = table.getSelectedRow();
            if (row < 0) {
                details.setText(ids.isEmpty() ? "" : "Select a row to inspect its arcs.");
                return;
            }
            Node n = model.nodes.get(table.convertRowIndexToModel(row));
            StringBuilder info = new StringBuilder(ids.get(n)).append("   ").append(n.getName());
            if (n instanceof Place place) info.append("   ·   Tokens: ").append(place.getTokensNumber());
            if (n.isPortal()) info.append("   ·   Portal × ").append(n.getElementLocations().size());
            for (Arc arc : n.getInputArcs()) describe(info, arc, true);
            for (Arc arc : n.getOutputArcs())
                if (arc.getArcType() != Arc.TypeOfArc.READARC) describe(info, arc, false);
            details.setText(info.toString());
            details.setCaretPosition(0);
        }

        private void describe(StringBuilder text, Arc arc, boolean in) {
            Node other = in ? arc.getStartNode() : arc.getEndNode();
            boolean read = arc.getArcType() == Arc.TypeOfArc.READARC;
            text.append(read ? "\nRead   ↔   " : in ? "\nIn   ←   " : "\nOut   →   ")
                    .append(ids.get(other)).append("   ").append(other.getName())
                    .append("   ·   weight ").append(arc.getWeight());
            if (arc.isDoubleArc()) text.append("   (double)");
        }
    }

    private static final class Rows extends AbstractTableModel {
        private static final String[] HEAD = {"ID", "Name", "In", "Out", "Net", "X"};
        private boolean places;
        private StatePlacesVector x;
        private List<? extends Node> nodes = List.of();
        private int[] in = {}, out = {};

        void fill(List<? extends Node> list, boolean showPlaces, StatePlacesVector marking) {
            places = showPlaces;
            x = marking != null && marking.getSize() == list.size() ? marking : null;
            nodes = list;
            in = new int[list.size()];
            out = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                in[i] = list.get(i).getInputArcs().size();
                out[i] = list.get(i).getOutputArcs().size();
            }
            fireTableStructureChanged();
        }

        @Override public int getRowCount() { return nodes.size(); }
        @Override public int getColumnCount() { return places ? 6 : 4; }
        @Override public String getColumnName(int col) { return HEAD[col]; }
        @Override public Class<?> getColumnClass(int col) { return col == 1 ? String.class : Integer.class; }
        @Override public Object getValueAt(int row, int col) {
            return switch (col) {
                case 0 -> row;
                case 1 -> nodes.get(row).getName();
                case 2 -> in[row];
                case 3 -> out[row];
                case 4 -> ((Place) nodes.get(row)).getTokensNumber();
                case 5 -> x == null ? null : (int)x.getTokens(row);
                default -> throw new IndexOutOfBoundsException(col);
            };
        }
    }
}
