package holmes.darkgui.dockwindows;

import holmes.darkgui.GUIController;
import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.StateAccess;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.windows.HolmesNotepad;
import holmes.windows.managers.HolmesStatesManager;

import javax.swing.*;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** Read-only, whole-project comparison. X always means the reset row, never the highlighted row. */
@SuppressWarnings("serial")
final class SheetStatePanel extends JPanel {
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private final Runnable refreshHeader;
    private final JLabel title = new JLabel(), status = new JLabel(), detail = new JLabel();
    private final JButton differences = button("SM7_show"), manager = button("SM7_manager");
    private long revision = -1;
    private PetriNet lastProject;
    private boolean busy;

    private enum Tone {
        NONE(0xEEF2F6, 0x3B4D60), SAME(0xDBF3E4, 0x125738),
        CHANGED(0xFFEACD, 0x804006), CONFLICT(0xFFE3E5, 0x891729);

        final Color background, foreground;
        Tone(int bg, int fg) {
            background = new Color(bg);
            foreground = new Color(fg);
        }
    }

    private record Summary(String title, String status, String detail, Tone tone, boolean canOpen) {}

    SheetStatePanel(Runnable refreshHeader) {
        super(new BorderLayout(0, 6));
        this.refreshHeader = refreshHeader;
        setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0,
                new Color(0xA6B4C0)), BorderFactory.createEmptyBorder(5, 0, 2, 0)));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        JPanel info = new JPanel(new GridLayout(3, 1));
        for (JLabel label : new JLabel[]{title, status, detail}) {
            label.setBorder(BorderFactory.createEmptyBorder(0, 7, 0, 5));
            label.setOpaque(true);
            info.add(label);
        }
        add(info, BorderLayout.CENTER);
        JPanel actions = new JPanel(new GridLayout(1, 2, 6, 0));
        actions.setPreferredSize(new Dimension(290, 33));
        actions.add(differences);
        actions.add(manager);
        add(actions, BorderLayout.SOUTH);
        manager.setToolTipText(lang.getText("SM6_qOpen") + " (Ctrl+T)");
        manager.addActionListener(e -> {
            HolmesStatesManager.open(SwingUtilities.getWindowAncestor(this));
            refresh(true, null);
        });
        differences.addActionListener(e -> showReport());

        // Only watch the busy flag and revision while visible. Never scan tokens on every timer tick.
        Timer watch = new Timer(250, e -> refresh(false, null));
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) {
                refresh(true, null);
                watch.start();
            } else {
                watch.stop();
            }
        });
    }

    private static JButton button(String key) {
        String text = lang.getText(key);
        JButton button = new HolmesRoundedButton(text, "pearl_bH1_neutr.png",
                "pearl_bH2_hover.png", "pearl_bH3_press.png");
        button.setMargin(new Insets(0, 0, 0, 0));
        button.getAccessibleContext().setAccessibleName(text);
        return button;
    }

    private void refresh(boolean force, StringBuilder report) {
        var gui = GUIManager.getDefaultGUIManager();
        var project = gui.getWorkspace().getProject();
        long next = StateAccess.comparisonRevision();
        boolean running = StateAccess.busy();
        if (!force && next == revision && project == lastProject && running == busy) return;
        busy = running;
        lastProject = project;
        revision = next;
        if (!running) refreshHeader.run();
        Summary result = running
                ? new Summary(lang.getText("SM7_compare"), lang.getText("SM7_busy"),
                              lang.getText("SM7_wait"), Tone.NONE, false)
                : compare(project, report);
        title.setText(result.title);
        title.setToolTipText(result.title);
        status.setText(result.status);
        status.setToolTipText(result.status);
        detail.setText(result.detail);
        detail.setToolTipText(result.detail);
        for (JLabel label : new JLabel[]{title, status, detail}) {
            label.setForeground(result.tone.foreground);
            label.setBackground(result.tone.background);
        }
        differences.setEnabled(result.tone == Tone.CHANGED || result.tone == Tone.CONFLICT);
        manager.setEnabled(result.canOpen);
    }

    private void showReport() {
        // Re-read both sides on the EDT. Never open a previous project's report.
        var text = new StringBuilder();
        refresh(true, text);
        if (!differences.isEnabled() || text.isEmpty()) return;
        var note = new HolmesNotepad(820, 560, true);
        note.setTitle(lang.getText("SM7_report"));
        note.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        note.addTextLine(text.toString(), "regular");
        note.setCaretFirstLine();
        note.setLocationRelativeTo(SwingUtilities.getWindowAncestor(this));
        note.setVisible(true);
    }

    private static Summary compare(PetriNet project, StringBuilder report) {
        boolean xtpn = GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN;
        String heading = lang.getText(xtpn ? "SM7_pState" : "SM7_marking");
        if (!project.acceptsSimulatorFamily(xtpn))
            return new Summary(heading, lang.getText("SM7_badType"), "", Tone.NONE, false);
        var places = project.getPlaces();
        int total = places.size();
        if (total == 0)
            return new Summary(heading, lang.getText("SM35_noPlaces"), "", Tone.NONE, true);

        var states = project.accessStatesManager();
        int index = xtpn ? states.selectedStateXTPN : states.selectedStatePN;
        var saved = xtpn ? states.getMultiset_M(index) : null;
        var marking = xtpn ? null : states.getStatePN(index);
        if (xtpn ? saved == null : marking == null)
            return new Summary(heading, lang.getText("SM7_noX"), "", Tone.NONE, true);
        heading += "   ·   X = m0(" + (index + 1) + ")";
        if (xtpn ? !saved.hasDimensions(total) : marking.getSize() != total)
            return new Summary(heading, lang.getText("SM7_badSize"), lang.getText("SM35_blocked"), Tone.NONE, true);
        String description = singleLine(xtpn ? saved.getDescription() : marking.getDescription());
        if (!description.isEmpty()) heading += "   ·   " + description;

        int changed = 0, conflicts = 0;
        boolean blocked = false;
        StringJoiner ids = new StringJoiner(", ");
        StringBuilder rows = report == null ? null : new StringBuilder();
        for (int p = 0; p < total; p++) {
            Place place = places.get(p);
            var result = xtpn ? P_StateManager.comparePlace(saved, (PlaceXTPN) place, p)
                    : compareCounts(place, marking.accessVector().get(p), p);
            if (result.matches()) continue;
            if (++changed <= 3) ids.add("p" + p);
            if (!result.savedProblem().isEmpty()) blocked = true;
            if (!result.netProblem().isEmpty() || !result.savedProblem().isEmpty()) conflicts++;
            if (rows != null)
                appendPlace(rows, place, p, saved, xtpn ? null : marking.accessVector().get(p), result);
        }

        String counts = lang.getText("SM7_counts").formatted(changed, total, percent(changed, total));
        String state = changed == 0 ? "Net = X" : "Net ≠ X";
        String hint = "";
        if (conflicts > 0) {
            state = lang.getText(blocked ? "SM35_blocked" : "SM35_netIssue");
            hint = conflicts == 1 ? lang.getText("SM35_singleConflict")
                    : lang.getText("SM35_conflict").formatted(conflicts);
        }
        state += "   ·   " + counts;
        if (report != null && changed > 0) {
            report.append(lang.getText("SM7_report")).append("   ·   ")
                    .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                    .append('\n').append(singleLine(project.getName())).append("   ·   ").append(heading)
                    .append('\n').append(state).append('\n');
            if (!hint.isEmpty()) report.append(hint).append('\n');
            report.append(lang.getText("SM7_legend")).append('\n');
            if (xtpn) report.append(lang.getText("SM7_ages")).append('\n');
            report.append(rows);
        }
        if (changed > 0 && changed <= 3)
            hint = ids + (hint.isEmpty() ? "" : "   ·   " + hint);
        if (hint.isEmpty()) hint = lang.getText(changed == 0 ? "SM7_equal" : "SM7_all");
        return new Summary(heading, state, hint,
                conflicts > 0 ? Tone.CONFLICT : changed == 0 ? Tone.SAME : Tone.CHANGED, true);
    }

    private static P_StateManager.PlaceComparison compareCounts(Place place, Double saved, int p) {
        String drawing = place.getTokensNumber() < 0 ? lang.getText("SM2_countError").formatted(p) : "";
        String row = saved == null || !P_StateManager.validCount(saved)
                ? lang.getText("SM2_countError").formatted(p) : "";
        return new P_StateManager.PlaceComparison(drawing.isEmpty() && row.isEmpty()
                && saved == place.getTokensNumber(), drawing, row);
    }

    private static String percent(int changed, int total) {
        double value = 100.0 * changed / total;
        var format = new DecimalFormat("0.#");
        if (changed > 0 && value < 0.1) return "<" + format.format(0.1) + "%";
        if (changed < total && value > 99.9) return ">" + format.format(99.9) + "%";
        return format.format(value) + "%";
    }

    private static String singleLine(String text) {
        return Objects.toString(text, "").replace('\n', ' ').replace('\r', ' ').strip();
    }

    private static void appendPlace(StringBuilder out, Place place, int p, MultisetM saved,
                                    Double count, P_StateManager.PlaceComparison result) {
        String net = Integer.toString(place.getTokensNumber());
        String row = count == null ? "?" : count.toString();
        if (saved != null) {
            var current = (PlaceXTPN) place;
            net = describe(current.isGammaModeActive(), current.getTokensNumber(), current.accessMultiset());
            if (saved.hasValidCell(p)) {
                boolean gamma = saved.isPlaceStoredAsGammaActive(p);
                var ages = saved.accessMultiset_K(p);
                row = describe(gamma, gamma ? ages.size() : ages.get(0).intValue(), ages);
            }
        } else if (count != null && P_StateManager.validCount(count)) {
            row = Integer.toString(count.intValue());
        }
        out.append("\np").append(p).append("   ").append(singleLine(place.getName()))
                .append("\n    Net   ").append(net).append("\n    X     ").append(row).append('\n');
        if (!result.netProblem().isEmpty()) out.append("    ! Net   ").append(result.netProblem()).append('\n');
        if (!result.savedProblem().isEmpty()) out.append("    ! X     ").append(result.savedProblem()).append('\n');
    }

    private static String describe(boolean gamma, int count, List<Double> ages) {
        if (!gamma) return lang.getText("SM35_count").formatted(count);
        if (ages == null || ages.contains(null)) return lang.getText("SM35_ages").formatted(count, "?");
        // Sort a copy. Identical ages are grouped, with all multiplicities preserved.
        var sorted = new ArrayList<>(ages);
        sorted.sort(Comparator.reverseOrder());
        var values = new StringJoiner(", ", "[", "]");
        for (int i = 0; i < sorted.size();) {
            int end = i + 1;
            while (end < sorted.size() && sorted.get(i).equals(sorted.get(end))) end++;
            String value = sorted.get(i).toString();
            if (value.endsWith(".0")) value = value.substring(0, value.length() - 2);
            values.add(end - i == 1 ? value : (end - i) + " × " + value);
            i = end;
        }
        return lang.getText("SM35_ages").formatted(count, values);
    }
}
