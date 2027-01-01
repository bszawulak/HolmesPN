package holmes.darkgui;

import holmes.utilities.DiagnosticLog;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.simulators.GraphicalSimulator;
import holmes.petrinet.simulators.QuickSimTools;
import holmes.petrinet.simulators.xtpn.GraphicalSimulatorXTPN;

import javax.swing.JOptionPane;
import java.awt.Component;
import java.util.concurrent.atomic.AtomicLong;

/** Wspólna kontrola dostępu z interfejsu do stanów. Silnik ma własne operacje na stanie. */
public final class StateAccess {
    private StateAccess() {}

    // The sheet compares places only when needed. Reset and short simulation steps
    // can change the drawing without changing the project's unsaved flag.
    private static final AtomicLong comparisonRevision = new AtomicLong();

    public static void invalidateComparison() {
        comparisonRevision.incrementAndGet();
    }

    public static long comparisonRevision() {
        return comparisonRevision.get();
    }

    public static boolean busy() {
        GUIManager gui = GUIManager.getDefaultGUIManager();
        PetriNet net = gui.getWorkspace().getProject();
        var pn = net.getSimulator();
        var xtpn = net.getSimulatorXTPN();
        var state = gui.accessStateSimulatorWindow();
        var stateX = gui.accessStateSimulatorXTPNWindow();
        return QuickSimTools.isRunning() || net.isSimulationActive()
                || (pn != null && pn.getSimulatorStatus() != GraphicalSimulator.SimulatorMode.STOPPED)
                || (xtpn != null && xtpn.getsimulatorStatusXTPN() != GraphicalSimulatorXTPN.SimulatorModeXTPN.STOPPED)
                || (state != null && state.isWorkInProgress())
                || (stateX != null && stateX.isWorkInProgress());
    }

    public static void warnBusy(Component parent) {
        LanguageManager lang = GUIManager.getLanguageManager();
        JOptionPane.showMessageDialog(parent, lang.getText("LOGentry00042"),
                lang.getText("DM_menuNetDataPStateMQ2"), JOptionPane.WARNING_MESSAGE);
    }

    /** Weryfikuj ponownie po oknie potwierdzenia. Stary panel mógł już stracić swój projekt. */
    public static boolean allow(PetriNet project, boolean xtpn, Component parent) {
        if (project != GUIManager.getDefaultGUIManager().getWorkspace().getProject()
                || xtpn != (GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN)
                || !project.acceptsSimulatorFamily(xtpn))
            return false;
        if (busy()) {
            warnBusy(parent);
            return false;
        }
        return true;
    }

    /** Wiersz można edytować również po obniżeniu γU poniżej zapisanego wieku. */
    public static boolean readable(MultisetM state, int size) {
        if (state == null || !state.hasDimensions(size))
            return false;
        for (int p = 0; p < size; p++)
            if (!state.hasValidCell(p))
                return false;
        return true;
    }

    public static void showProblem(Component parent, String problem) {
        LanguageManager lang = GUIManager.getLanguageManager();
        JOptionPane.showMessageDialog(parent, problem.isEmpty() ? lang.getText("HSMwin_entry031") : problem,
                lang.getText("error"), JOptionPane.ERROR_MESSAGE);
    }

    /** Wstępne oszacowanie kosztu listy wieku, jej kopii i sortowania. */
    public static boolean roomForAges(int count) {
        Runtime runtime = Runtime.getRuntime();
        long available = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        return count >= 0 && count <= Integer.MAX_VALUE - 8 && count * 64L <= available;
    }

    /** Konwersja γ OFF → ON tworzy osobny wpis dla każdego tokenu. */
    public static boolean allowGammaChange(PlaceXTPN place, boolean expectedMode, int count, Component parent) {
        PetriNet project = GUIManager.getDefaultGUIManager().getWorkspace().getProject();
        if (!allow(project, true, parent) || !project.getPlaces().contains(place)
                || place.isGammaModeActive() != expectedMode || place.getTokensNumber() != count)
            return false;
        if (!expectedMode && !roomForAges(count)) {
            showProblem(parent, GUIManager.getLanguageManager().getText("SM2_noTokenMemory"));
            return false;
        }
        return true;
    }

    public static void reset(boolean xtpn, Component parent) {
        PetriNet project = GUIManager.getDefaultGUIManager().getWorkspace().getProject();
        if (!allow(project, xtpn, parent))
            return;
        var states = project.accessStatesManager();
        int id = xtpn ? states.selectedStateXTPN : states.selectedStatePN;
        var run = DiagnosticLog.start("sim.reset." + (xtpn ? "xTPN" : "PN"), "source=m0(" + (id + 1) + ")");
        try {
            resetSelected(xtpn, parent, project, id, run);
        } catch (RuntimeException | Error failure) {
            run.fail(failure);
            throw failure;
        }
    }

    private static void resetSelected(boolean xtpn, Component parent, PetriNet project, int id,
                                      DiagnosticLog.Operation run) {
        var states = project.accessStatesManager();
        String problem = states.validationProblem(id, xtpn);
        if (!problem.isEmpty()) {
            run.fail("reason=invalid_state");
            showProblem(parent, problem);
            return;
        }
        int changes = xtpn ? states.gammaModeDifferences(id) : 0;
        if (changes > 0) {
            LanguageManager lang = GUIManager.getLanguageManager();
            Object[] options = {lang.getText("HSMwin_entry030op1"), lang.getText("HSMwin_entry030op2")};
            String message = lang.getText("HSMwin_entry030").formatted(id + 1)
                    + "\n" + lang.getText("SM2_modes").formatted(changes);
            int answer = JOptionPane.showOptionDialog(parent, message, lang.getText("HSMwin_entry030t"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            if (answer != 0 || !allow(project, true, parent) || project.accessStatesManager() != states
                    || states.selectedStateXTPN != id || states.gammaModeDifferences(id) != changes) {
                run.cancel(answer != 0 ? "reason=user" : "reason=changed");
                return;
            }
        }
        boolean changed = xtpn && !states.compareWithNet(id).matches();
        project.restoreMarkingZero();
        if (xtpn) {
            if (changed)
                GUIManager.getDefaultGUIManager().markNetChange();
            refreshXTPNPlace(project);
        }
        run.success("gammaChanges=" + changes);
    }

    public static void refreshXTPNPlace(PetriNet project) {
        var gui = GUIManager.getDefaultGUIManager();
        var box = gui.getPropertiesBox();
        if (gui.getWorkspace().getProject() == project && box != null && box.getCurrentDockWindow() != null)
            box.getCurrentDockWindow().refreshXTPNPlace(project);
    }
}
