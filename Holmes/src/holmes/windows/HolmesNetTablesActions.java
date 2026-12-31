package holmes.windows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.regex.Pattern;

import javax.swing.JOptionPane;
import javax.swing.JTable;

import holmes.analyse.InvariantsTools;
import holmes.analyse.TimeComputations;
import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.StateAccess;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.Transition;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.windows.xtpn.HolmesNodeInfoXTPN;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.petrinet.simulators.StateSimulator;
import holmes.tables.InvariantContainer;
import holmes.tables.InvariantsSimulatorTableModel;
import holmes.tables.InvariantsTableModel;
import holmes.tables.PlacesTableModel;
import holmes.tables.TransitionsTableModel;
import holmes.utilities.Tools;

/**
 * Klasa z metodami obsługującymi okno tabel programu - klasy HolmesNetTables.
 */
public class HolmesNetTablesActions {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private HolmesNetTables antWindow; 
	private ArrayList<Place> tablePlaces;
	private ArrayList<Transition> tableTransitions;
	public ArrayList<InvariantContainer> dataMatrix;
	
	/**
	 * Konstruktor klasy.
	 * @param overlord HolmesNetTables - obiekt obsługiwanego okna
	 */
	public HolmesNetTablesActions(HolmesNetTables overlord) {
		antWindow = overlord;
		dataMatrix = null;
	}
	
	/** Porównujemy tożsamość węzłów i dane widoczne w wierszach, bez uruchamiania symulatora. */
	boolean isCurrent(JTable table) {
		var project = overlord.getWorkspace().getProject();
		var model = table.getModel();
		boolean places = model instanceof PlacesTableModel;
		if (!places && !(model instanceof TransitionsTableModel))
			return true;
		var snapshot = places ? tablePlaces : tableTransitions;
		var nodes = places ? project.getPlaces() : project.getTransitions();
		if (snapshot == null || nodes.size() != model.getRowCount() || snapshot.size() != nodes.size())
			return false;
		for (int i = 0; i < nodes.size(); i++) {
			Node node = nodes.get(i);
			if (node != snapshot.get(i) || !Objects.equals(node.getName(), model.getValueAt(i, 1)))
				return false;
			if (places && !Objects.equals(((Place)node).getTokensNumber(), model.getValueAt(i, 2)))
				return false;
			int in = 0, out = 0;
			for (ElementLocation el : node.getElementLocations()) {
				in += el.getInArcs().size();
				out += el.getOutArcs().size();
			}
			if (!Objects.equals(in, model.getValueAt(i, places ? 3 : 2))
					|| !Objects.equals(out, model.getValueAt(i, places ? 4 : 3)))
				return false;
		}
		return true;
	}

	private boolean allowAction(JTable table, PetriNet project) {
		if (!StateAccess.allow(project, project.getProjectType() == PetriNet.GlobalNetType.XTPN, table))
			return false;
		if (isCurrent(table))
			return true;
		if (antWindow != null)
			antWindow.refreshNodeTable();
		JOptionPane.showMessageDialog(table, lang.getText("SM4_tableChanged"), lang.getText("problem"),
				JOptionPane.WARNING_MESSAGE);
		return false;
	}

	/** Panel PN zmienia samą liczbę tokenów. Dla xTPN otwieramy właściwy edytor z multizbiorem. */
	public void cellClickAction(JTable table) {
		if (!(table.getModel() instanceof PlacesTableModel || table.getModel() instanceof TransitionsTableModel))
			return;
		int row = table.getSelectedRow();
		if (row < 0 || !allowAction(table, overlord.getWorkspace().getProject()))
			return;
		int index = table.convertRowIndexToModel(row);
		antWindow.currentClickedRow = index;
		Node node = table.getModel() instanceof PlacesTableModel ? tablePlaces.get(index) : tableTransitions.get(index);
		try {
			if (node instanceof PlaceXTPN place)
				new HolmesNodeInfoXTPN(place, place.getElementLocations().get(0), antWindow);
			else if (node instanceof TransitionXTPN trans)
				new HolmesNodeInfoXTPN(trans, trans.getElementLocations().get(0), antWindow);
			else if (node instanceof Place place)
				new HolmesNodeInfo(place, antWindow).setVisible(true);
			else
				new HolmesNodeInfo((Transition)node, antWindow).setVisible(true);
		} catch (RuntimeException ex) {
			antWindow.setEnabled(true);
			overlord.log(lang.getText("LOGentry00476exception")+"\n"+ex.getMessage(), "error", true);
		}
	}
	
	/**
	 * Automatyczna symulacja BASIC zaczyna od Reset. Przy przeglądaniu i zamianie miejsc
	 * nie wolno w ten sposób nadpisać rysunku ani uruchomić zwykłego silnika dla xTPN.
	 */
	private ArrayList<Double> tableAverages(boolean forPlaces) {
		PetriNet project = overlord.getWorkspace().getProject();
		var states = project.accessStatesManager();
		if (StateAccess.busy() || !project.acceptsSimulatorFamily(false)
				|| !states.compareWithNet(states.selectedStatePN).matches())
			return new ArrayList<>();
		StateSimulator ss = new StateSimulator();
		SimulatorGlobals ownSettings = new SimulatorGlobals();
		ownSettings.setNetType(SimulatorGlobals.SimNetType.BASIC, false);
		ownSettings.setMaxMode(false);
		ownSettings.setSingleMode(false);
		if (!ss.initiateSim(false, ownSettings) || ss.simulateNetSimple(10000, forPlaces, false) <= 0)
			return new ArrayList<>();
		return forPlaces ? ss.getPlacesAvgData() : ss.getTransitionsAvgData();
	}

	/**
	 * Metoda wypełniająca tabelę miejsc danymi.
	 * @param modelPlaces PlacesTableModel - obiekt danych
	 */
	public void addPlacesToModel(PlacesTableModel modelPlaces) {
		addPlacesToModel(modelPlaces, true);
	}

	void addPlacesToModel(PlacesTableModel modelPlaces, boolean sample) {
		tablePlaces = overlord.getWorkspace().getProject().getPlaces();
		var averages = sample && !tablePlaces.isEmpty() ? tableAverages(true) : new ArrayList<Double>();
		for (int i = 0; i < tablePlaces.size(); i++) {
			Place p = tablePlaces.get(i);
			int in = 0, out = 0;
			for (ElementLocation el : p.getElementLocations()) {
				in += el.getInArcs().size();
				out += el.getOutArcs().size();
			}
			float average = i < averages.size() ? averages.get(i).floatValue() : Float.NaN;
			modelPlaces.addNew(i, p.getName(), p.getTokensNumber(), in, out, average);
		}
	}

	public void addTransitionsToModel(TransitionsTableModel modelTransitions) {
		addTransitionsToModel(modelTransitions, true);
	}

	void addTransitionsToModel(TransitionsTableModel modelTransitions, boolean sample) {
		tableTransitions = overlord.getWorkspace().getProject().getTransitions();
		var averages = sample && !tableTransitions.isEmpty() ? tableAverages(false) : new ArrayList<Double>();
		for (int i = 0; i < tableTransitions.size(); i++) {
			Transition t = tableTransitions.get(i);
			int in = 0, out = 0;
			for (ElementLocation el : t.getElementLocations()) {
				in += el.getInArcs().size();
				out += el.getOutArcs().size();
			}
			float average = i < averages.size() ? (float)(100 * averages.get(i)) : Float.NaN;
			modelTransitions.addNew(i, t.getName(), in, out, average, 0);
		}
	}

	/**
	 * Metoda wypełniająca tabelę inwariantów podstawowymi informacjami o nich.
	 * @param modelInvariants DefaultTableModel - obiekt danych
	 */
	public void addBasicInvDataToModel(InvariantsTableModel modelInvariants) {
		//TODO:
		PetriNet pn = overlord.getWorkspace().getProject();
		ArrayList<Transition> transitions = pn.getTransitions();
		if(transitions.isEmpty()) return;
		
		ArrayList<Arc> arcs = pn.getArcs();
		if(arcs.isEmpty()) return;
		
		ArrayList<ArrayList<Integer>> invMatrix = pn.getT_InvMatrix();
		if(invMatrix == null || invMatrix.isEmpty()) return;
		int invMatrixSize = invMatrix.size();

    	if(dataMatrix == null || dataMatrix.isEmpty()) {
    		dataMatrix = new ArrayList<InvariantContainer>();
    		ArrayList<ArrayList<Integer>> nonMinimalInvariants = InvariantsTools.checkSupportMinimalityThorough(invMatrix);
    		ArrayList<ArrayList<Integer>> arcsInfoMatrix = InvariantsTools.getExtendedT_invariantsInfo(invMatrix, true);
    		ArrayList<ArrayList<Integer>> inOutInfoMatrix = InvariantsTools.getT_invInOutTransInfo(invMatrix);
    		ArrayList<Integer> invariantsClassVector = InvariantsTools.getT_invariantsClassVector(invMatrix);
    		ArrayList<Integer> feasibleVector = InvariantsTools.getT_invFeasibilityClassesStatic(invMatrix);
    		ArrayList<Integer> canonicalVector = InvariantsTools.getCanonicalInfo(invMatrix);
    		
    		//int iterIndex = 0;
    		for(int i=0; i<invMatrixSize; i++) {
    			ArrayList<Integer> invariant = invMatrix.get(i);
    			ArrayList<Integer> support = InvariantsTools.getSupport(invariant);
    			
    			InvariantContainer ic = new InvariantContainer();
    			ic.ID = i;
    			ic.name = pn.accessT_InvDescriptions().get(i);
    			ic.transNumber = support.size();

				ic.minimal = nonMinimalInvariants.get(i).isEmpty();
				ic.feasible = feasibleVector.get(i) != -1;
    		
    			ic.pureInTransitions = inOutInfoMatrix.get(i).get(0);
    			ic.inTransitions = inOutInfoMatrix.get(i).get(1);
    			ic.outTransitions = inOutInfoMatrix.get(i).get(2);
    			ic.readArcs = arcsInfoMatrix.get(i).get(0);
    			ic.inhibitors = arcsInfoMatrix.get(i).get(1);
    			
    			if(invariantsClassVector.get(i) == 0) {
    				ic.normalInv = true;
    				ic.sub = false;
    				ic.sur = false;
    			} else if(invariantsClassVector.get(i) == 1) {
    				ic.normalInv = false;
    				ic.sub = false;
    				ic.sur = true;
    			} else if(invariantsClassVector.get(i) == -1) {
    				ic.normalInv = false;
    				ic.sub = true;
    				ic.sur = false;
    			} else {
    				ic.normalInv = false;
    				ic.sub = false;
    				ic.sur = false;
    			}
				ic.canonical = canonicalVector.get(i) == 0;
    			dataMatrix.add(ic);
    		}	
    	}
    	for(InvariantContainer ic : dataMatrix) {
    		modelInvariants.addNew(ic.ID, ic.transNumber, ic.minimal, ic.feasible, ic.pureInTransitions, ic.inTransitions, 
    				ic.outTransitions, ic.readArcs, ic.inhibitors, ic.sur, ic.sub, ic.normalInv, ic.canonical, ic.name);

    	}
	}
	
	/**
	 * Metoda służąca do wypełniania tabeli inwariantów.
	 * @param modelInvariants InvariantsTableModel - model tablicy inwariantów
	 * @param invariantsMatrix ArrayList[ArrayList[Integer]] - macierz inwariantów
	 * @param simSteps int - ile kroków symulacji
	 * @param maximumMode boolean - true: tryb maximum
	 * @param singleMode boolean - true: 1 odpalenie tranzycji na turę(krok)
	 * @param invSimNetType NetType - rodzaj symulacji sieci
	 */
	public boolean addInvariantsToModel(InvariantsSimulatorTableModel modelInvariants, ArrayList<ArrayList<Integer>> invariantsMatrix,
			int simSteps, boolean maximumMode, boolean singleMode, SimulatorGlobals.SimNetType invSimNetType) {
		StateSimulator ss = new StateSimulator();
		
		SimulatorGlobals ownSettings = new SimulatorGlobals();
		ownSettings.setNetType(invSimNetType, false);
		ownSettings.setMaxMode(maximumMode);
		ownSettings.setSingleMode(singleMode);
		if (simSteps <= 0 || !ss.initiateSim(false, ownSettings) || ss.simulateNetSimple(simSteps, false, false) <= 0)
			return false;
		ArrayList<Double> resVector = ss.getTransitionsAvgData();
		
		ArrayList<Integer> rowsWithZero = new ArrayList<Integer>();
		ArrayList<Integer> zeroDeadTrans = new ArrayList<Integer>();
		int transNo = overlord.getWorkspace().getProject().getTransitions().size();
		for(int i=0; i<transNo; i++)
			zeroDeadTrans.add(0); //to co pozostanie zerem jest niepokrytą żadnym inwariantem tranzycją

		for(int row=0; row<invariantsMatrix.size(); row++) {
			ArrayList<Integer> dataV = invariantsMatrix.get(row);
			ArrayList<String> newRow = new ArrayList<String>();
			
			ArrayList<Integer> invSupport = InvariantsTools.getSupport(dataV);
			 
			newRow.add(""+row);
			//newRow.add(""+invSize.get(row));
			newRow.add(""+invSupport.size());
			
			for(int t=0; t<dataV.size(); t++) { //dla każdej tranzycji
				int value = dataV.get(t);
				if(value>0) { //jeśli działa w ramach inwariantu
					zeroDeadTrans.set(t, 1); //ustaw stan tranzycji na aktywną w inwariancie
					double avg = resVector.get(t);
					
					if(avg == 0) { //dane o inwariantach z zagłodzonymi tranzycjami
						if(!rowsWithZero.contains(row))
							rowsWithZero.add(row);
						zeroDeadTrans.set(t, -1); //aktywna, ale zagłodzona
					}
					
					avg *= 100; // do 100%
					String cell = value+"("+Tools.cutValue(avg)+"%)";
					newRow.add(cell);
				} else {
					newRow.add("");
					
				}
			}
			modelInvariants.addNew(newRow);
		}
		modelInvariants.setInfeasibleInvariants(rowsWithZero);
		modelInvariants.setZeroDeadTransitions(zeroDeadTrans);
		return true;
	}

	/**
	 * Metoda ta zamienia miejscami obiekty w tablicy miejsc lub tranzycji, wpływając na identyfikatory
	 * powyższych.
	 * @param table JTable - tablica z zaznaczonymi wierszami
	 * @return boolean - true, jeśli udało się zamienić
	 */
	public boolean switchSelected(JTable table) {
		boolean places = table.getModel() instanceof PlacesTableModel;
		if (!places && !(table.getModel() instanceof TransitionsTableModel)) {
			JOptionPane.showMessageDialog(table, lang.getText("HNTAwin_entry001"),
					lang.getText("HNTAwin_entry001t"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		PetriNet project = overlord.getWorkspace().getProject();
		if (!allowAction(table, project))
			return false;
		int[] rows = table.getSelectedRows();
		if (rows.length != 2) {
			JOptionPane.showMessageDialog(table, lang.getText("SM4_selectTwo"),
					lang.getText("HNTAwin_entry002t"), JOptionPane.WARNING_MESSAGE);
			return false;
		}

		// Zbiory knockout mają własną numerację miejsc i tranzycji. Nie zmieniaj jej pod wynikami.
		var results = project.accessSimKnockoutData();
		if (results != null && (!results.accessReferenceSets().isEmpty() || !results.accessKnockoutDataSets().isEmpty())) {
			JOptionPane.showMessageDialog(table, lang.getText("SM4_knockoutIndices"),
					lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		int a = table.convertRowIndexToModel(rows[0]);
		int b = table.convertRowIndexToModel(rows[1]);
		if (!(places ? swapPlaces(project, a, b) : swapTransitions(project, a, b))) {
			JOptionPane.showMessageDialog(table, lang.getText("SM4_badColumns"),
					lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		overlord.markNetChange();
		if (project.getProjectType() == PetriNet.GlobalNetType.XTPN)
			project.invalidateXTPNContinuation();
		overlord.reset.reset2ndOrderData(true);
		project.getMCSdataCore().resetMSC();
		project.setT_InvMatrix(null, false);
		project.setP_InvMatrix(null);
		project.setMCTMatrix(null, false);
		if (project.getMCTtransIndicesVector() != null)
			Collections.fill(project.getMCTtransIndicesVector(), -1);
		dataMatrix = null;
		project.repaintAllGraphPanels();
		var snapshot = places ? tablePlaces : tableTransitions;
		overlord.log("Swapped " + snapshot.get(a).getName() + " and " + snapshot.get(b).getName() + ".", "text", true);
		return true;
	}

	private boolean swapTransitions(PetriNet project, int a, int b) {
		var vectors = project.accessFiringRatesManager().accessSPNmatrix();
		for (var vector : vectors) {
			if (vector == null || vector.getSize() != tableTransitions.size())
				return false;
		}
		// Indeksy t dotyczą tylko tranzycji. Węzły na arkuszu mogą być dowolnie przeplatane.
		var nodes = project.getNodes();
		int first = nodes.indexOf(tableTransitions.get(a));
		int second = nodes.indexOf(tableTransitions.get(b));
		if (first < 0 || second < 0 || first == second)
			return false;
		Collections.swap(nodes, first, second);
		for (var vector : vectors)
			Collections.swap(vector.accessVector(), a, b);
		return true;
	}

	private boolean swapPlaces(PetriNet project, int a, int b) {
		for (var vector : project.accessSSAmanager().accessSSAmatrix()) {
			if (vector == null || vector.getSize() != tablePlaces.size())
				return false;
		}
		if (!project.swapPlaces(a, b))
			return false;

		// Zapisane funkcje łuków wskazują miejsca przez pN, również gdy funkcja jest wyłączona.
		// Jednoczesna podmiana p1 i p2 pozostawia p10 oraz p20 bez zmian.
		Pattern ids = Pattern.compile("p(" + a + "|" + b + ")(?![0-9])");
		for (var t : project.getTransitions()) {
			for (var fc : t.fpnExtension.accessFunctionsList()) {
				fc.fID = swapReferences(fc.fID, ids, a, b);
				fc.simpleExpression = swapReferences(fc.simpleExpression, ids, a, b);
				var first = fc.involvedPlaces.remove("p" + a);
				var second = fc.involvedPlaces.remove("p" + b);
				if (first != null) fc.involvedPlaces.put("p" + b, first);
				if (second != null) fc.involvedPlaces.put("p" + a, second);
			}
		}
		return true;
	}

	private String swapReferences(String value, Pattern ids, int a, int b) {
		if (value == null || value.isEmpty())
			return value;
		return ids.matcher(value).replaceAll(m -> "p" + (m.group().equals("p" + a) ? b : a));
	}
	
	/**
	 * Metoda pokazuje dane czasowe inwariantów.
	 */
	public void showTimeDataNotepad() {
		PetriNet pn = overlord.getWorkspace().getProject();
		ArrayList<Transition> transitions = pn.getTransitions();
		ArrayList<ArrayList<Integer>> invMatrix = pn.getT_InvMatrix();
		if(invMatrix == null || invMatrix.isEmpty())
			return;
		int invMatrixSize = invMatrix.size();
		
		HolmesNotepad note = new HolmesNotepad(800, 600);
		
		note.addTextLineNL(" No.           Min.         Avg.          Max.    PN   TPN  DPN TDPN", "text");
		for(int i=0; i<invMatrixSize; i++) {
			ArrayList<Integer> invariant = invMatrix.get(i);
			ArrayList<Double> timeVector = TimeComputations.getT_InvTimeValues(invariant, transitions);
			
			String line = "";
			String eftStr = String.format("%.2f", timeVector.get(0)+timeVector.get(3));
			String lftStr = String.format("%.2f", timeVector.get(1)+timeVector.get(3));
			String avgStr = String.format("%.2f", timeVector.get(2)+timeVector.get(3));

			String normal = ""+timeVector.get(4).intValue();
			String tpn = ""+timeVector.get(5).intValue();
			String dpn = ""+timeVector.get(6).intValue();
			String tdpn = ""+timeVector.get(7).intValue();
			
			line += Tools.setToSize("i_"+i, 5, false);
			line += Tools.setToSize(eftStr, 14, true);
			line += Tools.setToSize(avgStr, 14, true);
			line += Tools.setToSize(lftStr, 14, true);
			line += "    ";
			line += Tools.setToSize(normal, 5, false);
			line += Tools.setToSize(tpn, 5, false);
			line += Tools.setToSize(dpn, 5, false);
			line += Tools.setToSize(tdpn, 5, false);
			note.addTextLineNL(line, "text");
		}
		
		note.setCaretFirstLine();
		note.setVisible(true);
	}
}
