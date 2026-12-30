package holmes.darkgui;

import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.simulators.GraphicalSimulator;
import holmes.petrinet.simulators.QuickSimTools;
import holmes.petrinet.simulators.xtpn.GraphicalSimulatorXTPN;

import javax.swing.JOptionPane;
import java.awt.Component;

/** Wspólna kontrola dostępu z interfejsu do stanów. Silnik ma własne operacje na stanie. */
public final class StateAccess {
    private StateAccess() {}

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

    /** Minimalna kontrola struktury przed zastosowaniem przez manager lub Reset. */
    public static boolean readable(MultisetM state, int size) {
        if (state == null || state.getMultiset_M_Size() != size || state.accessPlacesGammaVector().size() != size)
            return false;
        for (int p = 0; p < size; p++) {
            Integer mode = state.accessPlacesGammaVector().get(p);
            var k = state.accessMultiset_K(p);
            if (k == null || mode == null || (mode != 0 && mode != 1))
                return false;
            if (mode == 0 && (k.size() != 1 || k.get(0) == null || !Double.isFinite(k.get(0))
                    || k.get(0) < 0 || k.get(0) > Integer.MAX_VALUE || k.get(0) != Math.rint(k.get(0))))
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
        int size = project.getPlaces().size();
        if (id < 0 || (xtpn ? !readable(states.getMultiset_M(id), size)
                : states.getStatePN(id) == null || states.getStatePN(id).getSize() != size)) {
            LanguageManager lang = GUIManager.getLanguageManager();
            JOptionPane.showMessageDialog(parent, lang.getText("HSMwin_entry031"),
                    lang.getText("error"), JOptionPane.ERROR_MESSAGE);
            return;
        }
        project.restoreMarkingZero();
    }
}
