package holmes.windows.managers;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.StateAccess;
import holmes.darkgui.dockwindows.XTPNTimeFormatter;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.TransitionProfiles;
import holmes.petrinet.data.TransitionProfiles.Profile;
import holmes.petrinet.data.TransitionProfiles.Snapshot;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.petrinet.elements.TransitionXTPN.Interval;
import holmes.petrinet.elements.TransitionXTPN.Timing;
import holmes.tables.managers.StatesPlacesTableRendererXTPN.Tone;
import holmes.windows.managers.HolmesStatesManager.Result;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.*;
import java.text.ParseException;
import java.util.List;
import java.util.function.IntFunction;

/** Selection drives only the preview. The sheet reference and live transition data are independent. */
@SuppressWarnings("serial")
final class TransitionProfilesPanel extends JPanel {
    private static final int INTERVAL_WIDTH = 142;
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private final HolmesStatesManager owner;
    private final PetriNet project;
    private final TransitionProfiles manager;
    private final XTPNTimeFormatter numbers = new XTPNTimeFormatter(Double.MAX_VALUE);

    private Snapshot view;
    private List<Timing> live = List.of();
    private int[] differences;
    private String[] conflicts;
    private int row = -1;
    private boolean loading;

    private final ProfilesModel profilesModel = new ProfilesModel();
    private final DetailsModel detailsModel = new DetailsModel();
    private final JTable profiles = new JTable(profilesModel);
    private final JTable details = new JTable(detailsModel) {
        @Override public boolean getScrollableTracksViewportWidth() {
            return getParent() != null && getParent().getWidth() >= getMinimumSize().width;
        }
    };
    private final JTextArea description = new JTextArea(2, 1);
    private final JLabel caption = new JLabel(), summary = new JLabel();
    private final JTextArea note = new JTextArea(2, 1);
    private final HolmesRoundedButton capture, duplicate, apply, overwrite, select, delete, edit;

    TransitionProfilesPanel(HolmesStatesManager owner, PetriNet project) {
        super(new BorderLayout(6, 0));
        this.owner = owner;
        this.project = project;
        manager = project.accessTransitionProfiles();
        capture = pearl("capture", index -> append(manager.capture("")));
        duplicate = pearl("duplicate", index -> append(manager.duplicate(index)));
        apply = pearl("apply", this::applyProfile);
        overwrite = pearl("overwrite", this::overwriteProfile);
        select = pearl("select", index -> complete(manager.select(index), index));
        delete = pearl("delete", this::deleteProfile);
        edit = pearl("edit", this::editTransition);
        add(sidePanel(), BorderLayout.EAST);
        add(comparisonPanel(), BorderLayout.CENTER);
        profiles.getSelectionModel().addListSelectionListener(event -> {
            if (!loading && !event.getValueIsAdjusting()) preview(profiles.getSelectedRow());
        });
        details.getSelectionModel().addListSelectionListener(event -> {
            if (!loading && !event.getValueIsAdjusting()) updateEdit();
        });
        details.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2
                        && details.rowAtPoint(event.getPoint()) == details.getSelectedRow()) edit.doClick(0);
            }
        });
        details.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "editTiming");
        details.getActionMap().put("editTiming", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { edit.doClick(0); }
        });
        description.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { saveDescription(); }
            public void removeUpdate(DocumentEvent event) { saveDescription(); }
            public void changedUpdate(DocumentEvent event) { saveDescription(); }
        });
        reload(manager.snapshot().selected());
    }

    private static String text(String key) { return lang.getText("SM9_ui_" + key); }
    private static String id(int index) { return index < 0 ? "—" : "I(" + (index + 1) + ")"; }
    private int profileCount() { return view == null ? 0 : view.profiles().size(); }
    private Profile selected() { return view.profiles().get(row); }
    JTable detailsTable() { return details; }

    private JPanel sidePanel() {
        JPanel groups = new JPanel(new GridLayout(3, 1, 0, 5));
        groups.add(group(text("newGroup"), capture, duplicate));
        groups.add(group(lang.getText("SM6_transferGroup"), apply, overwrite));
        groups.add(group(text("manage"), select, delete));
        groups.setMaximumSize(groups.getPreferredSize());
        groups.setMinimumSize(new Dimension(groups.getPreferredSize().width, 0));
        JPanel sizing = new JPanel();
        sizing.add(owner.fitWidthButton());
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.add(groups);
        side.add(Box.createVerticalGlue());
        side.add(sizing);
        sizing.setMaximumSize(sizing.getPreferredSize());
        return side;
    }

    private JPanel group(String title, JButton first, JButton second) {
        JPanel panel = new JPanel(new GridLayout(2, 1, 0, 5));
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title),
                BorderFactory.createEmptyBorder(3, 5, 6, 5)));
        panel.add(first);
        panel.add(second);
        return panel;
    }

    private HolmesRoundedButton pearl(String key, IntFunction<Result> action) {
        var button = new HolmesRoundedButton(text(key), "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        button.setName("Profiles." + key);
        button.setPreferredSize(new Dimension(174, 42));
        button.setFocusPainted(true);
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setToolTipText(text(key + "Tip"));
        button.getAccessibleContext().setAccessibleName(text(key));
        button.addActionListener(event -> HolmesStatesManager.runAction("xtpn.profile." + key,
                () -> "row=" + (row + 1) + " Ref=" + (view.selected() + 1)
                        + ("edit".equals(key) ? " transition=" + details.getSelectedRow() : ""),
                () -> row >= 0 && current(view, row) ? action.apply(row) : Result.STALE));
        return button;
    }

    private static void label(HolmesRoundedButton button, String title, String sub) {
        button.setNewText("<html><center>" + title + "<br>" + sub + "</center></html>");
        button.getAccessibleContext().setAccessibleName(title + "   " + sub);
    }

    private JPanel comparisonPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(3, 0, 3, 0);
        note.setEditable(false);
        note.setFocusable(false);
        note.setOpaque(false);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setFont(caption.getFont());
        note.setMinimumSize(note.getPreferredSize());
        note.setToolTipText(text("hint"));
        panel.add(note, c);
        c.weighty = 0.37;
        panel.add(tablePane(profiles, "profiles"), c);
        c.weighty = 0;
        caption.setLabelFor(description);
        panel.add(caption, c);
        description.setName("Profiles.description");
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setMargin(new Insets(3, 5, 3, 5));
        panel.add(new JScrollPane(description), c);
        summary.setFont(summary.getFont().deriveFont(Font.BOLD));
        summary.setLabelFor(details);
        panel.add(summary, c);
        c.weighty = 0.63;
        panel.add(tablePane(details, "transition"), c);
        c.weighty = 0;
        JPanel controls = new JPanel(new BorderLayout(4, 0));
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEADING, 3, 8));
        legend.add(chip(Tone.MATCH, "same"));
        legend.add(chip(Tone.DIFFERENT, "diff"));
        legend.add(chip(Tone.CONFLICT, "blocked"));
        controls.add(legend, BorderLayout.CENTER);
        controls.add(edit, BorderLayout.EAST);
        panel.add(controls, c);
        return panel;
    }

    private JLabel chip(Tone tone, String key) {
        JLabel label = new JLabel(text(key));
        label.setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5));
        tone.apply(label);
        return label;
    }

    private JScrollPane tablePane(JTable table, String key) {
        table.setName("Profiles." + key);
        table.getAccessibleContext().setAccessibleName(text(key));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(Math.max(24, table.getFontMetrics(table.getFont()).getHeight() + 8));
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new Cells());
        table.setFillsViewportHeight(true);
        table.setShowGrid(true);
        table.setGridColor(new Color(0xd8dfe5));
        table.setPreferredScrollableViewportSize(new Dimension(100, 65));
        if (table == profiles) {
            for (int i : new int[]{0, 1, 3}) {
                int width = i == 0 ? 50 : 81;
                var col = profiles.getColumnModel().getColumn(i);
                col.setMinWidth(width);
                col.setMaxWidth(width);
            }
        } else {
            // Reserve the spare width for transition names. Keep the four interval columns aligned.
            var columns = table.getColumnModel();
            columns.getColumn(0).setMinWidth(110);
            columns.getColumn(0).setPreferredWidth(160);
            for (int i = 1; i < columns.getColumnCount(); i++) {
                var column = columns.getColumn(i);
                column.setMinWidth(INTERVAL_WIDTH);
                column.setMaxWidth(INTERVAL_WIDTH);
                column.setPreferredWidth(INTERVAL_WIDTH);
            }
        }
        JScrollPane pane = new JScrollPane(table);
        pane.setMinimumSize(new Dimension(90, 58));
        return pane;
    }

    private void reload(int index) {
        loading = true;
        try {
            view = manager.snapshot();
            live = view.transitions().stream().map(TransitionXTPN::timing).toList();
            differences = new int[profileCount()];
            for (int p = 0; p < profileCount(); p++) {
                List<Timing> saved = view.profiles().get(p).timings();
                for (int t = 0; t < live.size(); t++)
                    if (!saved.get(t).equals(live.get(t))) differences[p]++;
            }
            profilesModel.fireTableDataChanged();
            if (profileCount() > 0) {
                index = Math.max(0, Math.min(index, profileCount() - 1));
                profiles.setRowSelectionInterval(index, index);
                profiles.scrollRectToVisible(profiles.getCellRect(index, 0, true));
            }
        } finally {
            loading = false;
        }
        preview(profiles.getSelectedRow());
    }

    private void preview(int index) {
        loading = true;
        try {
            row = index;
            boolean ready = row >= 0 && owner.canEdit(true);
            boolean usable = ready && !live.isEmpty();
            String profile = id(row);
            String problem = "";
            conflicts = new String[live.size()];
            if (row >= 0) {
                for (int i = 0; i < live.size(); i++) {
                    conflicts[i] = manager.problem(i, selected().timings().get(i));
                    if (problem.isEmpty()) problem = conflicts[i];
                }
            }
            String hint = live.isEmpty() ? text("blank") : problem.isEmpty() ? text("note") : problem;
            note.setText(hint);
            note.setToolTipText(problem.isEmpty() ? text("hint") : problem);
            note.setCaretPosition(0);
            note.setForeground(problem.isEmpty() ? new Color(0x334a60) : new Color(0x9b2328));
            caption.setText(text("selected").formatted(profile));
            description.setEditable(ready);
            description.setText(row < 0 ? "" : selected().description());
            description.setCaretPosition(0);
            summary.setText(text("vsNet").formatted(profile, row < 0 ? 0 : differences[row], live.size())
                    + "      ·      " + text("ref") + "   " + id(view.selected()));
            summary.setToolTipText(text("hint"));

            int active = details.getSelectedRow();
            detailsModel.fireTableDataChanged();
            for (int col = 0; col < details.getColumnCount(); col++) {
                var column = details.getColumnModel().getColumn(col);
                column.setHeaderValue(detailsModel.getColumnName(col));
            }
            details.getTableHeader().repaint();
            if (row >= 0 && !live.isEmpty()) {
                active = Math.max(0, Math.min(active, live.size() - 1));
                details.setRowSelectionInterval(active, active);
                details.scrollRectToVisible(details.getCellRect(active, 0, true));
            }
            label(apply, text("apply"), profile + " → Net");
            label(overwrite, text("overwrite"), "Net → " + profile);
            capture.setEnabled(usable);
            duplicate.setEnabled(ready);
            apply.setEnabled(usable && problem.isEmpty());
            apply.setToolTipText(problem.isEmpty() ? text("applyTip") : problem);
            overwrite.setEnabled(usable);
            select.setEnabled(ready && view.selected() != row);
            delete.setEnabled(ready && profileCount() > 1);
            updateEdit();
        } finally {
            loading = false;
        }
    }

    private void updateEdit() {
        int transition = details.getSelectedRow();
        edit.setEnabled(transition >= 0 && row >= 0 && owner.canEdit(true));
        label(edit, text("edit"), id(row) + (transition < 0 ? "" : "   ·   t" + transition));
    }

    private void saveDescription() {
        if (loading || row < 0 || !description.isEditable()) return;
        String next = description.getText();
        if (selected().description().equals(next)) return;
        if (owner.canEdit(true) && manager.snapshot() == view && manager.rename(row, next)) {
            view = manager.snapshot();
            profilesModel.fireTableCellUpdated(row, 2);
        } else {
            // A document listener cannot replace the text during notification.
            description.setEditable(false);
            SwingUtilities.invokeLater(() -> {
                if (owner.canEdit(true)) reload(row);
            });
        }
    }

    boolean finishEditing() {
        saveDescription();
        return true;
    }

    /** Recheck after the nested event loop of every modal question. */
    private boolean current(Snapshot expected, int index) {
        if (!StateAccess.allow(project, true, this) || !owner.canEdit(true)
                || manager != project.accessTransitionProfiles()) return false;
        boolean valid = index == row && expected == view && manager.snapshot() == expected;
        for (int i = 0; valid && i < live.size(); i++)
            valid = live.get(i).equals(view.transitions().get(i).timing());
        if (!valid) {
            reload(index);
            StateAccess.showProblem(this, text("stale"));
        }
        return valid;
    }

    private Result complete(boolean success, int index) {
        reload(index);
        if (!success) StateAccess.showProblem(this, text("failure"));
        return success ? Result.OK : Result.REJECTED;
    }

    private Result append(boolean success) {
        Result result = complete(success, success ? profileCount() : row);
        if (success) {
            description.requestFocusInWindow();
            description.selectAll();
        }
        return result;
    }

    private Result confirm(String key, String question, String hint) {
        Snapshot before = view;
        int target = row;
        String details = selected().description();
        Object message = new Object[]{question, hint};
        if (!details.isBlank()) {
            JTextArea copy = new JTextArea(details, 4, 36);
            copy.setEditable(false);
            copy.setLineWrap(true);
            copy.setWrapStyleWord(true);
            copy.setCaretPosition(0);
            message = new Object[]{question, new JScrollPane(copy), hint};
        }
        String action = HolmesStatesManager.confirmationLabel(text(key));
        String[] choices = {action, lang.getText("cancel")};
        int answer = JOptionPane.showOptionDialog(this, message, action, JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, choices, choices[1]);
        if (answer != 0) return Result.CANCELLED;
        return current(before, target) ? Result.OK : Result.STALE;
    }

    private Result applyProfile(int index) {
        String problem = manager.problem(index);
        if (!problem.isEmpty()) {
            StateAccess.showProblem(this, problem);
            return Result.BLOCKED;
        }
        int count = differences[index];
        String question = count == 0 ? text("referenceOnly").formatted(id(index))
                : text("applyAsk").formatted(id(index), count);
        var sim = project.getSimulatorXTPN();
        String hint = sim != null && sim.getStepsCounterXTPN() > 0 && manager.affectsTiming(index)
                ? lang.getText("SM6_runWarn") : "";
        Result answer = confirm("apply", question, hint);
        return answer == Result.OK ? complete(manager.apply(index), index) : answer;
    }

    private Result overwriteProfile(int index) {
        Result answer = confirm("overwrite", text("overwriteAsk").formatted(id(index)), "");
        return answer == Result.OK ? complete(manager.overwrite(index), index) : answer;
    }

    private Result deleteProfile(int index) {
        int ref = view.selected();
        String hint = index == ref ? text("deleteRef").formatted(id(index == 0 ? 1 : 0))
                : text("deleteKeep").formatted(id(ref > index ? ref - 1 : ref));
        Result answer = confirm("delete", text("deleteAsk").formatted(id(index)), hint);
        if (answer != Result.OK) return answer;
        boolean ok = manager.delete(index);
        return complete(ok, ok && ref == index ? 0 : index);
    }

    private Result editTransition(int index) {
        int t = details.getSelectedRow();
        if (t < 0) return Result.BLOCKED;
        Snapshot before = view;
        Timing old = selected().timings().get(t);
        var editor = new JPanel(new GridLayout(3, 3, 5, 6));
        for (String title : List.of("mode", "min", "max")) editor.add(new JLabel(text(title)));
        RangeFields alpha = new RangeFields(editor, "α", old.alpha());
        RangeFields beta = new RangeFields(editor, "β", old.beta());
        String name = view.transitions().get(t).getName().replaceAll("\\s+", " ");
        if (name.length() > 40) name = name.substring(0, 40) + "…";
        String[] choices = {text("save"), lang.getText("cancel")};
        Object[] message = {"t" + t + "   " + name, editor, text("savedOnly").formatted(id(index))};
        while (true) {
            int answer = JOptionPane.showOptionDialog(this, message, text("edit") + "   " + id(index),
                    JOptionPane.YES_NO_OPTION, JOptionPane.PLAIN_MESSAGE, null, choices, choices[1]);
            if (answer != 0) return Result.CANCELLED;
            if (!current(before, index) || details.getSelectedRow() != t) return Result.STALE;
            try {
                Timing value = new Timing(alpha.read(), beta.read());
                if (value.equals(old)) return Result.UNCHANGED;
                String problem = manager.problem(t, value);
                if (problem.isEmpty()) {
                    return complete(manager.edit(index, t, value), index);
                }
                StateAccess.showProblem(this, problem);
            } catch (ParseException ex) {
                StateAccess.showProblem(this, text("badValue"));
            } catch (IllegalArgumentException ex) {
                StateAccess.showProblem(this, ex.getMessage());
            }
            if (!current(before, index) || details.getSelectedRow() != t) return Result.STALE;
        }
    }

    private final class RangeFields {
        final String symbol;
        final Interval old;
        final JCheckBox mode;
        final JTextField min, max;

        RangeFields(JPanel parent, String symbol, Interval old) {
            this.symbol = symbol;
            this.old = old;
            mode = new JCheckBox("", old.enabled());
            min = new JTextField(numbers.valueToString(old.min()), 11);
            max = new JTextField(numbers.valueToString(old.max()), 11);
            mode.addActionListener(event -> showMode());
            showMode();
            parent.add(mode);
            parent.add(min);
            parent.add(max);
        }

        void showMode() {
            mode.setText(symbol + (mode.isSelected() ? "   ON" : "   OFF"));
            for (var field : List.of(min, max)) {
                field.setHorizontalAlignment(JTextField.RIGHT);
                field.setToolTipText(lang.getText(mode.isSelected() ? "SM8_onTip" : "SM8_offTip"));
                field.setBackground(mode.isSelected() ? UIManager.getColor("TextField.background") : new Color(0xfff2d5));
                field.setForeground(mode.isSelected() ? UIManager.getColor("TextField.foreground") : new Color(0x5c3607));
            }
        }

        Interval read() throws ParseException {
            // An unchanged dormant legacy range may include a negative sentinel.
            if (!mode.isSelected() && !old.enabled() && min.getText().equals(numbers.valueToString(old.min()))
                    && max.getText().equals(numbers.valueToString(old.max()))) return old;
            var value = new Interval(mode.isSelected(), numbers.stringToValue(min.getText()), numbers.stringToValue(max.getText()));
            if (!value.validBounds()) throw new IllegalArgumentException(text("badOrder").formatted(symbol));
            return value;
        }
    }

    private final class ProfilesModel extends AbstractTableModel {
        private final String[] headers = {text("ref"), text("identifier"), text("description"), text("differences")};
        @Override public int getRowCount() { return profileCount(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }
        @Override public String getValueAt(int p, int column) {
            return switch (column) {
                case 0 -> p == view.selected() ? text("ref") : "";
                case 1 -> id(p);
                case 2 -> view.profiles().get(p).description().replaceAll("\\s+", " ");
                default -> Integer.toString(differences[p]);
            };
        }
    }

    private final class DetailsModel extends AbstractTableModel {
        @Override public int getRowCount() { return row < 0 ? 0 : live.size(); }
        @Override public int getColumnCount() { return 5; }
        @Override public String getColumnName(int column) {
            if (column == 0) return text("transition");
            return (column < 3 ? "α   " : "β   ") + (column % 2 == 0 ? "Net" : id(row));
        }

        Interval interval(int t, int column) {
            Timing timing = column % 2 == 0 ? live.get(t) : selected().timings().get(t);
            return column < 3 ? timing.alpha() : timing.beta();
        }

        @Override public String getValueAt(int t, int column) {
            if (column == 0) return "t" + t + "   " + view.transitions().get(t).getName();
            Interval range = interval(t, column);
            String prefix = "";
            if (column % 2 != 0)
                prefix = !conflicts[t].isEmpty() ? "!   " : range.equals(interval(t, column + 1)) ? "=   " : "≠   ";
            return prefix + (range.enabled() ? "ON" : "OFF") + " [" + numbers.valueToString(range.min())
                    + "; " + numbers.valueToString(range.max()) + "]";
        }
    }

    private final class Cells extends DefaultTableCellRenderer {
        Cells() { putClientProperty("html.disable", Boolean.TRUE); }

        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                                                                 boolean selected, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(table, value, selected, false, r, c);
            boolean top = table == profiles;
            boolean marked = top && r == view.selected();
            Tone tone = selected ? Tone.SELECTED : Tone.NORMAL;
            if (top) {
                if (c == 3) tone = differences[r] == 0 ? Tone.MATCH : Tone.DIFFERENT;
                if (c == 0 && marked) tone = Tone.NET;
            } else if (c > 0) {
                if (c % 2 == 0) tone = selected ? Tone.SELECTED : Tone.NET;
                else if (!conflicts[r].isEmpty()) tone = Tone.CONFLICT;
                else tone = getText().startsWith("=") ? Tone.MATCH : Tone.DIFFERENT;
            }
            tone.apply(this);
            setFont(marked || (selected && c == 0) ? table.getFont().deriveFont(Font.BOLD) : table.getFont());
            setHorizontalAlignment((top && c == 2) || (!top && c == 0) ? LEFT : CENTER);
            setBorder(selected ? BorderFactory.createMatteBorder(1, c == 0 ? 3 : 0, 1, 0, new Color(0x4470a4))
                    : BorderFactory.createEmptyBorder(1, 3, 1, 3));
            String hint = top ? text("hint") : !conflicts[r].isEmpty() ? conflicts[r] : getText();
            setToolTipText(hint);
            return this;
        }
    }
}
