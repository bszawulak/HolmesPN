package holmes.windows.decompositions;

import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.ProjectAppend;
import holmes.petrinet.data.ProjectAppend.Link;
import holmes.petrinet.data.StatePlacesVector;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.Place;
import holmes.utilities.DiagnosticLog;
import holmes.utilities.Tools;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.util.ArrayList;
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

    private final Plan plan = new Plan();
    private final JTable pairs = new JTable(plan);
    private final JLabel title = new JLabel();
    private final JTextArea status = new JTextArea(2, 1);
    private final JButton addPair = new JButton("Add pair", Tools.getResIcon32("/icons/mergeWindow/mergeNodes.png"));
    private final JButton removePair = new JButton("Remove pair", Tools.getResIcon32("/icons/mergeWindow/removeMergeLine.png"));

    ProjectMergePreview(PetriNet target) {
        super(new BorderLayout(0, 4));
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
        add(planPanel(), BorderLayout.SOUTH);
        active.bind(target.getFileName() == null || target.getFileName().isBlank() ? "Current drawing" : target.getFileName(), target, true);
        clearSource();
    }

    private JPanel planPanel() {
        var panel = new JPanel(new BorderLayout(0, 3));
        var buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        buttons.add(title);
        buttons.add(addPair);
        buttons.add(removePair);
        buttons.add(new JLabel("No changes until you confirm Merge nets."));
        addPair.addActionListener(e -> planPair());
        removePair.addActionListener(e -> forgetPair());
        panel.add(buttons, BorderLayout.NORTH);

        pairs.getTableHeader().setReorderingAllowed(false);
        pairs.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pairs.setFillsViewportHeight(true);
        pairs.setGridColor(new Color(219, 228, 230));
        pairs.setRowHeight(Math.max(22, pairs.getFontMetrics(pairs.getFont()).getHeight() + 6));
        pairs.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable view, Object value,
                    boolean selected, boolean focus, int row, int column) {
                super.getTableCellRendererComponent(view, value, selected, focus, row, column);
                var pair = plan.items.get(row);
                boolean differs = switch (column) {
                    case 2 -> pair.netDiff();
                    case 3 -> pair.xDiff();
                    case 4 -> pair.otherDiff > 0;
                    default -> false;
                };
                setHorizontalAlignment(column < 2 ? LEFT : CENTER);
                setToolTipText(value.toString());
                if (differs) {
                    setBackground(selected ? new Color(255, 220, 159) : new Color(255, 236, 199));
                    setForeground(new Color(106, 49, 0));
                } else {
                    setBackground(selected ? view.getSelectionBackground() : view.getBackground());
                    setForeground(selected ? view.getSelectionForeground() : view.getForeground());
                }
                return this;
            }
        });
        for (int c = 0; c < pairs.getColumnCount(); c++)
            pairs.getColumnModel().getColumn(c).setPreferredWidth(c < 2 ? 205 : 145);
        pairs.getSelectionModel().addListSelectionListener(e -> removePair.setEnabled(pairs.getSelectedRow() >= 0));
        pairs.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "removePair");
        pairs.getActionMap().put("removePair", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { forgetPair(); }
        });
        panel.add(new JScrollPane(pairs) {
            @Override public Dimension getPreferredSize() {
                int rows = ProjectMergePreview.this.getHeight() < 470 ? 2 : 3;
                return new Dimension(1, (rows + 1) * pairs.getRowHeight() + 4);
            }
        });

        var notes = new JPanel(new BorderLayout(0, 3));
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setOpaque(false);
        status.setFont(summary.getFont());
        var message = new JScrollPane(status, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        message.setBorder(null);
        message.getViewport().setOpaque(false);
        message.setOpaque(false);
        notes.add(message);
        summary.setFont(summary.getFont().deriveFont(Font.BOLD));
        summary.setForeground(new Color(17, 74, 95));
        notes.add(summary, BorderLayout.SOUTH);
        panel.add(notes, BorderLayout.SOUTH);
        return panel;
    }

    private void planPair() {
        var left = active.selectedNode();
        var right = incoming.selectedNode();
        if (left == null || right == null) return;
        var link = new Link(left, right);
        var candidate = new ArrayList<>(links());
        candidate.add(link);
        var log = DiagnosticLog.start("merge.pair.add", "type=" + (left instanceof Place ? "place" : "transition"));
        try {
            ProjectAppend.validateLinks(active.net, incoming.net, candidate);
        } catch (IllegalArgumentException ex) {
            log.cancel("reason=conflict pairs=" + plan.items.size());
            status.setForeground(new Color(166, 35, 29));
            status.setText("Pair not added. " + ex.getMessage());
            status.setCaretPosition(0);
            return;
        }
        int row = plan.items.size();
        plan.items.add(describe(link));
        plan.fireTableRowsInserted(row, row);
        pairs.setRowSelectionInterval(row, row);
        pairs.scrollRectToVisible(pairs.getCellRect(row, 0, true));
        updatePlan();
        log.success("pairs=" + plan.items.size());
    }

    private void forgetPair() {
        int row = pairs.getSelectedRow();
        if (row < 0) return;
        var log = DiagnosticLog.start("merge.pair.remove", "pairs=" + plan.items.size());
        plan.items.remove(row);
        plan.fireTableRowsDeleted(row, row);
        pairs.clearSelection();
        updatePlan();
        log.success("pairs=" + plan.items.size());
    }

    // One comparison per resulting row. Rows other than X(A) use X(B).
    // For extra B variants the shared column would be replaced by X(A).
    private Planned describe(Link link) {
        String a = active.ids.get(link.a()) + "   " + link.a().getName();
        String b = incoming.ids.get(link.b()) + "   " + link.b().getName();
        if (!(link.a() instanceof Place pa) || !(link.b() instanceof Place pb))
            return new Planned(link, a, b, null, null, 0);
        int i = active.p.indexOf(pa), j = incoming.p.indexOf(pb);
        int xa = (int)active.x.getTokens(i), xb = (int)incoming.x.getTokens(j);
        int other = 0;
        var am = active.net.accessStatesManager();
        var bm = incoming.net.accessStatesManager();
        for (int r = 0; r < active.rows; r++)
            if (r != am.selectedStatePN && am.getStatePN(r).getTokens(i) != xb) other++;
        for (int r = 0; r < incoming.rows; r++)
            if (r != bm.selectedStatePN && bm.getStatePN(r).getTokens(j) != xa) other++;
        return new Planned(link, a, b, new Counts(pa.getTokensNumber(), pb.getTokensNumber()),
                new Counts(xa, xb), other);
    }

    private record Counts(int a, int b) {
        @Override public String toString() { return a + (a == b ? "  =  " : "  ≠  ") + b; }
    }

    private record Planned(Link link, String a, String b, Counts net, Counts x, int otherDiff) {
        boolean netDiff() { return net != null && net.a != net.b; }
        boolean xDiff() { return x != null && x.a != x.b; }
    }

    private static final class Plan extends AbstractTableModel {
        private static final String[] HEAD = {"A  ·  keep", "B  ·  add as portal", "Net (A / B)", "X (A / B)", "Other markings ≠"};
        final List<Planned> items = new ArrayList<>();
        @Override public int getRowCount() { return items.size(); }
        @Override public int getColumnCount() { return HEAD.length; }
        @Override public String getColumnName(int col) { return HEAD[col]; }
        @Override public Object getValueAt(int row, int col) {
            var pair = items.get(row);
            return switch (col) {
                case 0 -> pair.a;
                case 1 -> pair.b;
                case 2 -> pair.net == null ? "—" : pair.net;
                case 3 -> pair.x == null ? "—" : pair.x;
                case 4 -> pair.net == null ? "—" : pair.otherDiff;
                default -> throw new IndexOutOfBoundsException(col);
            };
        }
    }

    private int sharedPlaces() {
        return (int)plan.items.stream().filter(p -> p.net != null).count();
    }

    List<Link> links() {
        return plan.items.stream().map(Planned::link).toList();
    }

    String pairSummary() {
        if (plan.items.isEmpty()) return "All nodes remain separate, even when their names match.";
        int p = sharedPlaces();
        String result = "Shared nodes: places " + p + ", transitions " + (plan.items.size() - p) + ". A keeps its names and settings.";
        if (p == 0) return result;
        long net = plan.items.stream().filter(Planned::netDiff).count();
        long x = plan.items.stream().filter(Planned::xDiff).count();
        long other = plan.items.stream().mapToLong(Planned::otherDiff).sum();
        return result + "\nShared places keep A’s tokens. Extra B rows use X(A). Counts are never added."
                + "\nDifferent token counts: " + (net + x + other)
                + " cells (Net " + net + ", X " + x + ", other markings " + other + ").";
    }

    private void updatePlan() {
        int p = sharedPlaces(), t = plan.items.size() - p;
        title.setText("Planned pairs (" + plan.items.size() + ")");
        addPair.setEnabled(active.selectedNode() != null && incoming.selectedNode() != null);
        removePair.setEnabled(pairs.getSelectedRow() >= 0);
        status.setForeground(summary.getForeground());
        status.setText(p > 0
                ? "A’s values replace B’s at shared places. Extra B markings use X(A). Token counts are never added.\nThe last column counts differences in other markings. Remove a pair to keep both nodes separate."
                : "Select one node on each side, then click Add pair. Paired nodes keep A’s name and settings.\nNet = drawing. X = selected marking. Unpaired nodes stay separate even if their names match.");
        status.setCaretPosition(0);
        summary.setText(incoming.net == null ? "Load a second classical PN to preview the result."
                : "Result     " + (active.p.size() + incoming.p.size() - p) + " places     "
                + (active.t.size() + incoming.t.size() - t) + " transitions     "
                + (active.arcs + incoming.arcs) + " arcs     "
                + (active.rows + incoming.rows - 1) + " markings     X = A"
                + active.selected + " + B" + incoming.selected);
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
        showSource("Choose a .project file", null);
    }

    void showSource(String filename, PetriNet net) {
        plan.items.clear();
        plan.fireTableDataChanged();
        incoming.bind(filename, net, places.isSelected());
        right.setEnabled(net != null);
        below.setEnabled(net != null);
        updatePlan();
    }

    private final class Side extends JPanel {
        PetriNet net;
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
            super(new BorderLayout(0, 4));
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
                if (!event.getValueIsAdjusting()) {
                    inspect();
                    updatePlan();
                }
            });
            add(new JScrollPane(table));
            details.setEditable(false);
            details.setLineWrap(true);
            details.setWrapStyleWord(true);
            details.setMargin(new Insets(4, 6, 4, 6));
            details.setFont(table.getFont());
            JScrollPane scroller = new JScrollPane(details) {
                @Override public Dimension getPreferredSize() {
                    var size = super.getPreferredSize();
                    size.height = Math.min(size.height, Math.max(50, Side.this.getHeight() / 3));
                    return size;
                }
            };
            scroller.setBorder(BorderFactory.createTitledBorder("Connections and weights"));
            add(scroller, BorderLayout.SOUTH);
        }

        void bind(String file, PetriNet net, boolean places) {
            this.net = net;
            ids.clear();
            p = net == null ? List.of() : net.getPlaces();
            t = net == null ? List.of() : net.getTransitions();
            for (int i = 0; i < p.size(); i++) ids.put(p.get(i), "p" + i);
            for (int i = 0; i < t.size(); i++) ids.put(t.get(i), "t" + i);
            arcs = net == null ? 0 : net.getArcs().size();
            rows = net == null ? 0 : net.accessStatesManager().accessStateMatrix().size();
            selected = net == null ? 0 : net.accessStatesManager().selectedStatePN + 1;
            name.putClientProperty("html.disable", true);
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

        Node selectedNode() {
            int row = table.getSelectedRow();
            return row < 0 ? null : model.nodes.get(table.convertRowIndexToModel(row));
        }

        private void inspect() {
            int row = table.getSelectedRow();
            if (row < 0) {
                details.setText(ids.isEmpty() ? "" : "Select a row to inspect its arcs.");
                return;
            }
            Node n = selectedNode();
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
