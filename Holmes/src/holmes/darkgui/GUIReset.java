package holmes.darkgui;

import javax.swing.*;

import holmes.analyse.MCTCalculator;
import holmes.clusters.ClusterDataPackage;
import holmes.darkgui.dockwindows.HolmesDockWindowsTable;
import holmes.darkgui.dockwindows.HolmesDockWindowsTable.SubWindow;
import holmes.graphpanel.GraphPanel;
import holmes.petrinet.data.IdGenerator;
import holmes.petrinet.data.MCSDataMatrix;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.simulators.GraphicalSimulator;
import holmes.petrinet.simulators.GraphicalSimulator.SimulatorMode;
import holmes.petrinet.simulators.xtpn.GraphicalSimulatorXTPN;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.workspace.Workspace;

/**
 * Klasa odpowiedzialna za różne rzeczy związane z czyszczeniem wszystkiego i wszystkich w ramach
 * programu.
 * 
 * @author MR
 */
public class GUIReset {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private boolean t_invGenerated = false;
	private boolean p_invGenerated = false;
	private boolean mctGenerated = false;
	private boolean clustersGenerated = false;
	private boolean subNetGenerated = false;

	/**
	 * Metoda przywraca szaro-burą domyslną kolorystykę wyświetlanej sieci - czyści kolory wprowadzone
	 * w wyniku zaznaczania np. inwariantów, mct, etc.
	 */
	public void clearGraphColors() {
		overlord.getWorkspace().getProject().resetNetColors();
		overlord.getWorkspace().getProject().repaintAllGraphPanels();
		overlord.simSettings.quickSimToken = false;
	}
	
	/**
	 * Metoda odpowiedzialna za czyszczenie danych i przywracanie programu do stanu początkowego.
	 * @return boolean - true, jeśli nowy projekt został zainicjowany, false w przeciwnym wypadku/
	 */
	public boolean newProjectInitiated() {
		return newProjectInitiated(() -> true);
	}

	/** Sprawdzenie po ewentualnym zapisie bieżącej sieci, przed pierwszą zmianą arkusza. */
	public boolean newProjectInitiated(java.util.function.BooleanSupplier beforeClear) {
        if (holmes.petrinet.simulators.QuickSimTools.isRunning()) {
            holmes.darkgui.StateAccess.warnBusy(null);
            return false;
        }
		if(isSimulatorActiveWarning(lang.getText("GUIR_reset001"), "Warning")) {
			return false;
		}
		if(isXTPNSimulatorActiveWarning(lang.getText("GUIR_reset002"), "Warning")) {
			return false;
		}

		if (overlord.getNetChangeStatus()) {
			int choice = askBeforeClearing();
			if (choice == 1) {
				if (!overlord.io.saveBeforeDiscard())
					return false;
			} else if (choice != 0) { // Cancel, Esc lub zamknięcie okna
				return false;
			}
		}

		if (!beforeClear.getAsBoolean())
			return false;

		PetriNet pNet = overlord.getWorkspace().getProject();
		for (GraphPanel gp : pNet.getGraphPanels()) {
			gp.getSelectionManager().forceDeselectAllElements();
		}
		clearAll();
		return true;
	}
	
	int askBeforeClearing() {
		Object[] options = {lang.getText("continue"), lang.getText("saveAndCont"), lang.getText("cancel")};
		return JOptionPane.showOptionDialog(overlord.getFrame(),
				lang.getText("GUIR_reset003"), lang.getText("GUIR_reset004"),
				JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[2]);
	}

	/**
	 * Używana w przypadku krytycznego błędu rysowania sieci.
	 */
	public void emergencyRestart() {
		overlord.log(lang.getText("LOGentry00035"), "error", true);
		clearAll();
	}
	
	/**
	 * Wewnętrzna metoda czyszcząca dane programu. Aż nie będzie niczego, Duch będzie unosić
	 * się nad wodami a Kukiz zostanie premierem.
	 */
	private void clearAll() {
		PetriNet pNet = overlord.getWorkspace().getProject();
		overlord.log(lang.getText("GUIR_reset005"), "text", true);
		
		//CLEAR PETRI NET DATA, kolejność MA ZNACZENIE JAK CHOLERA!!! Nie zmieniać bo coś j...tj. "się" zepsuje.
		pNet.resetData(); // tylko w ten sposób!!!!
		pNet.setProjectType(PetriNet.GlobalNetType.PN);
		pNet.setT_InvMatrix(null, false);
		pNet.setP_InvMatrix(null);
		pNet.setMCTMatrix(null, false);
		pNet.accessMCTnames().clear();
		pNet.accessStatesManager().resetPN(true);
		pNet.accessStatesManager().removeAllMultisets_M(true);
		pNet.accessSSAmanager().reset(false);
		pNet.accessFiringRatesManager().reset(false);
		pNet.setMCSdataCore(new MCSDataMatrix());
		overlord.simSettings.reset();
		pNet.clearSimKnockoutData();
		pNet.resetComm();
		pNet.setMCTanalyzer(new MCTCalculator(pNet));
		pNet.setSimulator(new GraphicalSimulator(SimulatorGlobals.SimNetType.BASIC, pNet));
		pNet.setSimulatorXTPN(new GraphicalSimulatorXTPN(SimulatorGlobals.SimNetType.XTPN, pNet));
		pNet.setSimulationActive(false);
		pNet.setFileName("");

		overlord.simSettings.currentStep = 0;
		overlord.simSettings.currentTime = 0;
		overlord.accessStateSimulatorWindow().resetSimWindow();
		overlord.accessStateSimulatorXTPNWindow().resetSimWindow();
		overlord.accessClusterWindow().resetWindow();
		overlord.getSimulatorBox().createSimulatorProperties(false);
		overlord.resetModuls();
		pNet.repaintAllGraphPanels();
		
		Workspace workspace = overlord.getWorkspace();
		workspace.deleteAllSheetButFirst();
		
		reset2ndOrderData(false);
		IdGenerator.resetIDgenerator();
		overlord.getFrame().setTitle("Holmes "+overlord.getSettingsManager().getValue("holmes_version"));
		overlord.markNetSaved();
	}
	
	/** A successful append keeps the drawing and the joined markings, but invalidates derived data. */
	public void afterProjectAppend(java.awt.Dimension required) {
		PetriNet net = overlord.getWorkspace().getProject();
		// Invalidate results even if they came from a file and a window flag is stale.
		t_invGenerated |= net.getT_InvMatrix() != null;
		p_invGenerated |= net.getP_InvMatrix() != null;
		mctGenerated |= net.getMCTMatrix() != null;
		net.setT_InvMatrix(null, false);
		net.setP_InvMatrix(null);
		net.setMCTMatrix(null, false);
		if (net.getMCTtransIndicesVector() != null) net.getMCTtransIndicesVector().clear();
		net.setMCSdataCore(new MCSDataMatrix());
		net.clearSimKnockoutData();
		net.resetComm();
		net.setMCTanalyzer(new MCTCalculator(net));
		net.getSimulator().discardExecution();
		overlord.simSettings.currentStep = 0;
		overlord.simSettings.currentTime = 0;

		overlord.getFrame().setTitle("Holmes " + overlord.getSettingsManager().getValue("holmes_version")
				+ "  Merged project");
		GraphPanel panel = net.getGraphPanel(0);
		var old = panel.getOriginSize();
		if (old == null) old = panel.getSize();
		panel.setOriginSize(new java.awt.Dimension(Math.max(old.width, required.width),
				Math.max(old.height, required.height)));
		panel.setZoom(panel.getZoom(), panel.getZoom());
		net.selectProperSimulatorBox(false);
		overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("0");
		clearGraphColors();
		panel.getSelectionManager().deselectAllElements();
		panel.getSelectionManager().selectSheet();
		reset2ndOrderData(true);
	}

	/**
	 * Kasowanie informacji o: inwariantanch, MCT, klastrach, przede wszystkim w kontekście
	 * okien programu. Przy okazji reset protokołu I/O.
	 * @param clearWindows boolean - jeśli true, wtedy nakazuje czystkę dużych okien programu, np. klastry
	 */
	public void reset2ndOrderData(boolean clearWindows) {
		//"I nie będzie niczego." Księga Kononowicza
		PetriNet pNet = overlord.getWorkspace().getProject();
		//clearGraphColors();
		
		if(clearWindows) {
			overlord.simSettings.currentStep = 0;
			overlord.simSettings.currentTime = 0;
			overlord.accessStateSimulatorWindow().resetSimWindow();
			overlord.accessStateSimulatorXTPNWindow().resetSimWindow();
			overlord.accessClusterWindow().resetWindow();
		}
	
		if(t_invGenerated) {
			overlord.accessNetTablesWindow().resetT_invData();
			resetCommunicationProtocol();
			pNet.setT_InvMatrix(null, false);
			pNet.getMCSdataCore().resetMSC();

			if(overlord.getT_invBox().getCurrentDockWindow() != null) {
				overlord.getT_invBox().getCurrentDockWindow().cleanTINVsubwindowFields();
			}

			t_invGenerated = false;
			overlord.log(lang.getText("LOGentry00036"), "text", true);
		}
		
		if(mctGenerated) {
			pNet.setMCTMatrix(null, false);
			pNet.accessMCTnames().clear();

			if(overlord.getMctBox().getCurrentDockWindow() != null) {
				overlord.getMctBox().getCurrentDockWindow().cleanMCtsubwindowFields();
			}

			mctGenerated = false;
			overlord.log(lang.getText("LOGentry00037"), "text", true);
		}

		if(p_invGenerated) {
			//resetCommunicationProtocol();
			pNet.setP_InvMatrix(null);

			if(overlord.getP_invBox().getCurrentDockWindow() != null) {
				overlord.getP_invBox().getCurrentDockWindow().cleanPInvSubwindowData();
			}

			p_invGenerated = false;
			overlord.log(lang.getText("LOGentry00038"), "text", true);
		}
		
		if(clustersGenerated) {
			if(overlord.getClusterSelectionBox().getCurrentDockWindow() != null) {
				overlord.getClusterSelectionBox().getCurrentDockWindow().removeAll();
				overlord.getClusterSelectionBox().getCurrentDockWindow().cleanClustersSubwindowData();
			}
			overlord.getClusterSelectionBox().setCurrentDockWindow(new HolmesDockWindowsTable(SubWindow.CLUSTERS, new ClusterDataPackage()));
			
			clustersGenerated = false;
			overlord.log(lang.getText("LOGentry00039"), "text", true);
		}

		if(subNetGenerated){
			subNetGenerated = false;
			overlord.log(lang.getText("LOGentry00040"), "text", true);
		}
	}
	
	/**
	 * Podmienianie protokołu I/O na nowy obiekt.
	 */
	public void resetCommunicationProtocol() {
		overlord.getWorkspace().getProject().resetComm();
	}
	
	//*****************************************************************************************************
	//*****************************************************************************************************
	//*****************************************************************************************************
	
	/**
	 * Metoda ta ustawia status t-inwariantów w programie.
	 * @param status boolean - true, jeśli są dostepne
	 */
	public void setT_invariantsStatus(boolean status) {
		t_invGenerated = status;
	}
	
	/**
	 * Metoda ta ustawia status p-inwariantów w programie.
	 * @param status boolean - true, jeśli są dostepne
	 */
	public void setP_invariantsStatus(boolean status) {
		p_invGenerated = status;
	}
	
	/**
	 * Metoda ta ustawia status zbiorów MCT w programie.
	 * @param status boolean - true, jeśli są dostepne
	 */
	public void setMCTStatus(boolean status) {
		mctGenerated = status;
	}
	
	/**
	 * Metoda ta ustawia status klastrów w programie.
	 * @param status boolean - true, jeśli są dostepne
	 */
	public void setClustersStatus(boolean status) {
		clustersGenerated = status;
	}

	@SuppressWarnings("unused")
	public void setDecompositionStatus(boolean status) {
		subNetGenerated = status;
	}
	
	/**
	 * Metoda zwraca wartość true jeśli symulator działa.
	 * @return boolean - true, jeśli symulator jest włączony, false w przeciwnym wypadku
	 */
	@SuppressWarnings("unused")
	public boolean isSimulatorActive() {
		GraphicalSimulator ns = overlord.getSimulatorBox().getCurrentDockWindow().getSimulator();
		return ns.getSimulatorStatus() != SimulatorMode.STOPPED; // STOPPED => return false (czyli NOT active);
	}
	
	/**
	 * Metoda zwraca wartość true jeśli symulator działa. Dodatkowo wyświetla okno z ostrzeżeniem
	 * @return (<b>boolean</b>) - true, jeśli symulator jest włączony, false w przeciwnym wypadku
	 */
	public boolean isSimulatorActiveWarning(String msg, String msgTitle) {
		GraphicalSimulator obj = overlord.getWorkspace().getProject().getSimulator();// overlord.getSimulatorBox().getCurrentDockWindow().getSimulator();
		if(obj != null) {
			if(obj.getSimulatorStatus() == SimulatorMode.STOPPED) {
				return false;
			} else {
				JOptionPane.showMessageDialog(null, msg, msgTitle, JOptionPane.WARNING_MESSAGE);
				return true;
			}
		}
		return false;
	}

	/**
	 * Metoda zwraca wartość true jeśli symulator XTPN działa. Dodatkowo wyświetla okno z ostrzeżeniem.
	 * @param msg String, komunikat
	 * @param msgTitle String, tytuł okna
	 * @return boolean - true, jeśli symulator jest włączony, false w przeciwnym wypadku
	 */
	public boolean isXTPNSimulatorActiveWarning(String msg, String msgTitle) {
		GraphicalSimulatorXTPN obj = overlord.getWorkspace().getProject().getSimulatorXTPN();
		if(obj != null) {
			if(obj.getsimulatorStatusXTPN() == GraphicalSimulatorXTPN.SimulatorModeXTPN.STOPPED) {
				return false;
			} else {
				JOptionPane.showMessageDialog(null, msg, msgTitle, JOptionPane.WARNING_MESSAGE);
				return true;
			}
		}
		return false;
	}
}
