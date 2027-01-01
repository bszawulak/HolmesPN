package holmes.petrinet.simulators;

import holmes.utilities.DiagnosticLog;
import java.util.ArrayList;

import javax.swing.JOptionPane;
import javax.swing.JProgressBar;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.NetSimulationData;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.Transition;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.elements.Transition.TransitionType;
import holmes.petrinet.elements.TransitionColored;
import holmes.petrinet.elements.PlaceColored;
import holmes.petrinet.data.StatePlacesVector;
import javax.swing.SwingUtilities;
import holmes.petrinet.functions.FunctionsTools;
import holmes.windows.ssim.HolmesSim;

/**
 * Klasa symulatora. Różnica między nią a symulatorem graficznym jest taka, że poniższe metody potrafią wygenerować
 * dziesiątki tysięcy stanów na sekundę.
 */
public class StateSimulator implements Runnable {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private ArrayList<Transition> transitions;
    private ArrayList<Place> places;
	private boolean readyToSimulate = false;
	public double timeNetStepCounter = 0;
	public double timeNetPartStepCounter = 0;
	
	private ArrayList<ArrayList<Integer>> placesData = null;
	private ArrayList<Double> placesAvgData = null; //średnia liczba tokenów w miejscu
	private ArrayList<Long> placesTotalData = null; //średnia liczba tokenów w miejscu
	private ArrayList<ArrayList<Integer>> transitionsData = null;
	private ArrayList<Integer> transitionsTotalFiring = null; //wektor sumy odpaleń tranzycji
	private ArrayList<Double> transitionsAvgData = null;
	// Oryginały służą tylko do powiązania wejścia i wyniku z edytorem.
	private ArrayList<Place> sourcePlaces;
	private ArrayList<Transition> sourceTransitions;
	private StatePlacesVector start;
	private SimulatorGlobals settings;
	private int sourceRow;
	private int lastProgress = -1;
	private int seriesKnockout = -1;
	public int sourceRow() { return sourceRow; }
	public void setSeriesKnockout(int index) { seriesKnockout = index; }

	// Counters are sampled at repetition boundaries. Progress percentages include
	// skipped steps on deadlock and cannot be used to recover the actual totals.
	private long executedSteps;
	private int startedReps, deadlockedReps;

	DiagnosticLog.Operation startDiagnostics() {
		executedSteps = 0;
		startedReps = deadlockedReps = 0;
		int reps = simulationType == 1 || simulationType >= 6 ? 1 : settings.getRepetitions();
		String mode = switch (simulationType) {
			case 2 -> "reference";
			case 3 -> "knockout";
			case 4 -> "knockout_" + seriesKnockout;
			default -> "normal";
		};
		return DiagnosticLog.start(simulationType >= 5 ? "sim.quick.PN" : "sim.state.PN",
				"source=m0(" + (sourceRow + 1) + ") mode=" + mode + " net=" + settings.getNetType()
				+ " stepLimit=" + settings.getSimSteps() + " repLimit=" + reps
				+ " max=" + settings.isMaxMode() + " single=" + settings.isSingleMode()
				+ " emptySteps=" + settings.isEmptySteps() + " engine=" + settings.getSimulatorType()
				+ " generator=" + settings.getGeneratorType());
	}

	void finishDiagnostics(DiagnosticLog.Operation run, boolean cancelled) {
		String counts = "steps=" + executedSteps + " repsStarted=" + startedReps
				+ " deadlocks=" + deadlockedReps;
		if (cancelled || terminate) run.stop("reason=user " + counts);
		else if (startedReps == 0) run.fail("reason=no_run " + counts);
		else run.success((deadlockedReps > 0 ? "reason=deadlock " : "reason=limit ") + counts);
	}


	private IEngine engine;
	
	//runtime:
	private volatile boolean terminate;
	
	public JProgressBar progressBar;//pasek postępu symulacji
	private HolmesSim boss;	//okno nadrzędne symulatora
	private int simulationType;	//aktywny tryb symulacji

	private NetSimulationData currentDataPackage;
	private QuickSimTools quickSim;

	/**
	 * Główny konstruktor obiektu klasy StateSimulator.
	 */
	public StateSimulator() {
		engine = new SimulatorStandardPN();
	}

	/**
	 * Metoda ustawiająca obiekty dla symulacji w osobnym wątku.
	 * @param simulationType int - typ symulacji: 1 - standard; 2 - ref. zbieranie danych, 3 - knockout (jak ref)
	 * @param blackBox Object... - zależy od trybu powyżej
	 */
	public void setThreadDetails(int simulationType, Object... blackBox) {
		this.simulationType = simulationType;
		if(simulationType == 1) { //standardowy tryb symulacji
			this.boss = (HolmesSim)blackBox[0];
			this.progressBar = (JProgressBar)blackBox[1];
		} else if(simulationType == 2) { //obliczenie zbioru referencyjnego
			this.boss = (HolmesSim)blackBox[0];
			this.progressBar = (JProgressBar)blackBox[1];
			this.currentDataPackage = (NetSimulationData)blackBox[2];
		} else if(simulationType == 3) { //obliczenie danych przy knockoutcie elementów
			this.boss = (HolmesSim)blackBox[0];
			this.progressBar = (JProgressBar)blackBox[1];
			this.currentDataPackage = (NetSimulationData)blackBox[2];
		} else if(simulationType == 4) { //obliczenie danych przy knockoutcie elementów
			this.boss = (HolmesSim)blackBox[0];
			this.progressBar = (JProgressBar)blackBox[1];
			this.currentDataPackage = (NetSimulationData)blackBox[2];
		} else if(simulationType == 5) { //QuickSimReps
			this.progressBar = (JProgressBar)blackBox[0];
			this.quickSim = (QuickSimTools)blackBox[1];
		} else if(simulationType == 6) { //QuickSimNoReps
			this.progressBar = (JProgressBar)blackBox[0];
			this.quickSim = (QuickSimTools)blackBox[1];
		} else if(simulationType == 7) { //SSA v1.0
			this.progressBar = (JProgressBar)blackBox[0];
			this.quickSim = (QuickSimTools)blackBox[1];
		}
	}

	/**
	 * Uruchamiania zdalnie, zakłada, że wszystko co potrzebne zostało już ustawione za pomocą setThreadDetails(...)
	 */
	public void run() {
		if (simulationType >= 5) {
			var stats = simulationType == 5 ? quickSimGatherData() : quickSimGatherDataNoReps();
			if (!terminate)
				quickSim.finishedStatsData(stats, sourceTransitions, sourcePlaces);
			return;
		}
		var run = startDiagnostics();
		try {
			if (simulationType == 1) {
				simulateNetAll();
				finishDiagnostics(run, terminate);
				SwingUtilities.invokeLater(boss::completeSimulationProcedures);
				return;
			}
			for (int i = 0; i < transitions.size(); i++)
				transitions.get(i).setKnockout(simulationType == 4 ? i == seriesKnockout
						: simulationType == 3 && currentDataPackage.disabledTotals.contains(i));
			NetSimulationData data = simulateNetReferenceAndKnockout();
			finishDiagnostics(run, terminate);
			SwingUtilities.invokeLater(() -> {
				var action = boss.accessKnockoutTab().action;
				try {
					if (terminate || data == null)
						action.abortExperiment(simulationType == 4);
					else if (simulationType == 2)
						action.completeRefSimulationResults(data, transitions, places);
					else if (simulationType == 3)
						action.completeKnockoutSimulationResults(data, transitions, places);
					else
						action.pingPongSimulation(data, transitions, places, false);
				} catch (RuntimeException error) {
					action.abortExperiment(simulationType == 4);
					overlord.log(error.toString(), "error", true);
				}
			});
		} catch (RuntimeException | Error failure) {
			run.fail(failure);
			SwingUtilities.invokeLater(() -> {
				if (simulationType == 1) boss.simulationFailed();
				else boss.accessKnockoutTab().action.abortExperiment(simulationType == 4);
			});
			overlord.log(failure.toString(), "error", true);
			if (failure instanceof Error fatal) throw fatal;
		}
	}
	
	/**
	 * Metoda ta musi być wywołana przed każdym startem symulatora. Inicjalizuje początkowe struktury
	 * danych dla symulatora.
	 * @param useGlobals boolean - jeśli true, parametry SimulatorGlobals brane z obiektu globalSettings
	 * @param ownSettings SimulatorGlobals - jeśli powyższej jest = false, to stąd są brane parametry
	 * @return boolean - true, jeśli wszystko się udało
	 */
	public boolean initiateSim(boolean useGlobals, SimulatorGlobals ownSettings) {
		readyToSimulate = false;
		terminate = false;
		var project = overlord.getWorkspace().getProject();
		var states = project.accessStatesManager();
		sourceRow = states.selectedStatePN;
		if (!project.acceptsSimulatorFamily(false) || !states.validationProblem(sourceRow, false).isEmpty())
			return false;
		sourcePlaces = project.getPlaces();
		sourceTransitions = project.getTransitions();
		if (sourcePlaces.isEmpty() || sourceTransitions.isEmpty()) return false;
		settings = (useGlobals || ownSettings == null ? overlord.simSettings : ownSettings).copy();
		if (settings.getNetType().name().startsWith("XTPN")) return false;
		        checkEngine(useGlobals);
        if (engine instanceof SSAengine) return false; // Gillespie is still a stub.
        if (engine instanceof SimulatorStandardPN standard) standard.setCancelCheck(() -> terminate);
		var selected = states.getCurrentStatePN();
		start = new StatePlacesVector();
		start.accessVector().addAll(selected.accessVector());
		start.setDescription(selected.getDescription());
		start.setStateType(selected.getStateType());
		try {
			var copy = new SimulationCopy();
			places = new ArrayList<>();
			transitions = new ArrayList<>();
			for (Place p : sourcePlaces) {
				int tokens = (int)start.getTokens(places.size());
				Place local;
				if (p instanceof PlaceColored colored) {
					var target = new PlaceColored(p.getID(), copy.locations(p), p.getName(), p.getComment(), tokens);
					for (int i = 1; i < 6; i++)
						target.setColorTokensNumber(colored.getColorTokensNumber(i), i);
					local = target;
				} else {
					local = new Place(p.getID(), copy.locations(p), p.getName(), p.getComment(), tokens);
				}
				local.setPlaceType(p.getPlaceType());
				local.setSSAvalue(p.getSSAvalue());
				local.setSSAconcentrationStatus(p.isSSAconcentration());
				places.add(local);
			}
			for (Transition t : sourceTransitions) {
				Transition local;
				if (t instanceof TransitionColored colored) {
					var target = new TransitionColored(t.getID(), copy.locations(t), t.getName(), t.getComment());
					for (int i = 0; i < 6; i++)
						target.setRequiredColoredTokens(colored.getRequiredColoredTokens(i), i);
					local = target;
				} else {
					local = new Transition(t.getID(), copy.locations(t), t.getName(), t.getComment());
				}
				local.setTransType(t.getTransType());
				var time = local.timeExtension;
				time.setTPNstatus(t.timeExtension.isTPN());
				time.setDPNstatus(t.timeExtension.isDPN());
				time.setLFT(t.timeExtension.getLFT());
				time.forceSetEFT(t.timeExtension.getEFT());
				time.setDPNduration(t.timeExtension.getDPNduration());
				local.spnExtension.setFiringRate(t.spnExtension.getFiringRate());
				local.spnExtension.setSPNtype(t.spnExtension.getSPNtype());
				transitions.add(local);
			}
			copy.connect(sourceTransitions);
			clearData();
			configureEngine();
			readyToSimulate = true;
			return true;
		} catch (RuntimeException failure) {
			overlord.log(failure.toString(), "error", true);
			return false;
		}
	}

	private void configureEngine() {
		var timed = new ArrayList<Transition>();
		for (Transition t : transitions)
			if (t.getTransType() == TransitionType.TPN) timed.add(t);
		engine.setEngine(settings.getNetType(), settings.isMaxMode(), settings.isSingleMode(),
				transitions, timed, places);
	}
	
	/**
	 * Metoda sprawdza, czy obiekt silnika zgadza się z aktualnie ustawionym w opcjach symulacji. Jeśli nie,
	 * tworzy odpowiedni obiekt. Jeśli useGlobals == false, wtedy domyślnie sprawdza czy działa normalny symulator, jeśl
	 * nie, to go przywraca.
	 * @param useGlobals boolean - true, jeśli mają być respektowane główne ustawienia symulacji
	 */
	private void checkEngine(boolean useGlobals) {
		if(useGlobals) {
			int engineType = overlord.simSettings.getSimulatorType();
			if(engineType == 0) {
				if(!(engine instanceof SimulatorStandardPN)) {
					engine = new SimulatorStandardPN();
				}
			} else if (engineType == 1) {
				if(!(engine instanceof SPNengine)) {
					engine = new SPNengine();
				}
			} else if (engineType == 2) {
				if(!(engine instanceof SSAengine)) {
					engine = new SSAengine();
				}
			} else { //domyślnie standardowy silnik
				if(!(engine instanceof SimulatorStandardPN)) {
					engine = new SimulatorStandardPN();
				}
			}
		} else { //domyślny, prosty tryb
			if(!(engine instanceof SimulatorStandardPN)) {
				engine = new SimulatorStandardPN();
			}
		}
	}

	/**
	 * Szybsza wersja initiateSim(...), metoda zeruje wektory danych.
	 */
	public void clearData() {
		placesData = new ArrayList<ArrayList<Integer>>();
		placesAvgData = new ArrayList<Double>();
		placesTotalData = new ArrayList<Long>();
		transitionsData = new ArrayList<ArrayList<Integer>>();
		transitionsTotalFiring = new ArrayList<Integer>();
		transitionsAvgData = new ArrayList<Double>();
		for(int t=0; t<transitions.size(); t++) {
			transitionsTotalFiring.add(0);
		}
		for(int p=0; p<places.size(); p++) {
			placesAvgData.add(0.0);
			placesTotalData.add(0L);
		}
		terminate = false;
		readyToSimulate = true;
	}

	/**
	 * Metoda pracująca w wątku. Metoda symuluje podaną liczbę kroków sieci Petriego dla wybranego wcześniej trybu, tj.
	 * jeśli maximumMode = true, wtedy każda aktywna tranzycja musi się uruchomić.
	 */
	public void simulateNetAll() {
		if(!readyToSimulate) {
			JOptionPane.showMessageDialog(null,lang.getText("Simulation cannot start, engine initialization failed."), 
					lang.getText("problem"),JOptionPane.ERROR_MESSAGE);
			return;
		}
		
		prepareNetM0();
		
		ArrayList<Transition> launchableTransitions;
		int stepsLimit = settings.getSimSteps();
		
		String max = lang.getText("SS_entry002");
		if(settings.isMaxMode())
			max = lang.getText("SS_entry003");

		String strB = "err.";
		try {
			strB = String.format(lang.getText("SS_entry004"), stepsLimit, max);
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentryLNGexc")+" "+"SS_entry004", "error", true);
		}
		overlord.log(strB, "text", true);
		
		int trueSteps = 0;
		for(int i=0; i<stepsLimit; i++) {
			if(terminate)
				break;
			

			if (isPossibleStep()){ 
				launchableTransitions = engine.getTransLaunchList(settings.isEmptySteps());
				launchSubtractPhase(launchableTransitions); //zabierz tokeny poprzez aktywne tranzycje
				removeDPNtransition(launchableTransitions);

				ArrayList<Integer> transRow = new ArrayList<Integer>();
				for(int t=0; t<transitions.size(); t++)
					transRow.add(0);
				
				if(launchableTransitions != null) {
					for(Transition trans : launchableTransitions) {
						int index = transitions.lastIndexOf(trans);
						transRow.set(index, 1); //dodaj tylko tranzycjom, które odpaliły
						int fired = transitionsTotalFiring.get(index);
						transitionsTotalFiring.set(index, fired+1); //wektor sumy odpaleń
					}
				}
				transitionsData.add(transRow);
				
			} else {
				break;
			}
			launchAddPhase(launchableTransitions);
			reportProgress(++trueSteps, stepsLimit);
			
			//zbierz informacje o tokenach w miejsach:
			ArrayList<Integer> marking = new ArrayList<Integer>();
			for(int p=0; p<places.size(); p++) {
				int tokens = places.get(p).getTokensNumber();
				marking.add(tokens);
				
				double sumOfTokens = placesAvgData.get(p);
				placesAvgData.set(p, sumOfTokens+tokens);
			}
			placesData.add(marking);
		}
		
		executedSteps = trueSteps;
		startedReps = 1;
		if (!terminate && trueSteps < stepsLimit) deadlockedReps = 1;

		for(int p=0; p<places.size(); p++) {
			double sumOfTokens = placesAvgData.get(p);
			placesTotalData.set(p, (long) sumOfTokens);
		}
		
		for(int t=0; t<transitions.size(); t++) {
			transitionsAvgData.add(trueSteps == 0 ? 0.0 : (double)transitionsTotalFiring.get(t)/trueSteps);
		}
		for(int p=0; p<places.size(); p++) {
			double sumOfTokens = placesAvgData.get(p);
			placesAvgData.set(p, trueSteps == 0 ? start.getTokens(p) : sumOfTokens/trueSteps);
		}
		overlord.log(lang.getText("LOGentry00414"), "text", true);
		readyToSimulate = false;
		restoreInternalMarkingZero();
	}

	/**
	 * Uniwersalna metoda pracująca w osobnym wątku, zbierająca dane o symulacji sieci przez zadaną liczbe kroków
	 * oraz przez ustaloną liczbę powtórek symulacji. Zwraca obiekt klasy kontenerowej NetSimulationData. Może być
	 * to zarówno pakiet danych referencyjnych, jak i pakiet danych dla wyłączonych odpowiednich tranzycji. Oczywiście
	 * musi być to wszystko ustawione przed jej uruchomieniem.
	 * @return <b>NetSimulationData</b> - pakiet danych z powtórzonych symulacji.
	 */
	public NetSimulationData simulateNetReferenceAndKnockout() {
		if(!readyToSimulate) {
			JOptionPane.showMessageDialog(null,lang.getText("SS_entry001"), 
					lang.getText("problem"),JOptionPane.ERROR_MESSAGE);
			return null;
		}
		prepareNetM0();
		ArrayList<Transition> launchingTransitions; //odpalone tranzycje
		
		//	INIT MAIN VECTORS:
		ArrayList<Long> totalPlaceTokensInTurn = new ArrayList<Long>();
		ArrayList<Integer> totalTransFiringInTurn = new ArrayList<Integer>();
		
		ArrayList<ArrayList<Double>> placesAll = new ArrayList<>();
		ArrayList<ArrayList<Double>> transAll = new ArrayList<>();
		
		int stepsLimit = settings.getSimSteps();
		int repetitions = settings.getRepetitions();
		if (stepsLimit <= 0 || repetitions <= 0) return null;
		boolean emptySteps = settings.isEmptySteps();
		
		//NetSimulationData netData = new NetSimulationData();
		int placeNumber = places.size();
		int transNumber = transitions.size();
		currentDataPackage.maxMode = settings.isMaxMode();
		currentDataPackage.netSimType = settings.getNetType();
		currentDataPackage.steps = stepsLimit;
		currentDataPackage.reps = repetitions;
		currentDataPackage.placesNumber = placeNumber;
		currentDataPackage.transNumber = transNumber;
		for(int p=0; p<placeNumber; p++) {
			totalPlaceTokensInTurn.add((long) 0);
			currentDataPackage.placeTokensAvg.add(0.0);
			currentDataPackage.placeTokensMin.add(Double.MAX_VALUE);
			currentDataPackage.placeTokensMax.add(0.0);
			currentDataPackage.placeZeroTokens.add(0);
			
		}
		for(int t=0; t<transNumber; t++) {
			totalTransFiringInTurn.add(0);
			currentDataPackage.transFiringsAvg.add(0.0);
			currentDataPackage.transFiringsMin.add(Double.MAX_VALUE);
			currentDataPackage.transFiringsMax.add(0.0);
			currentDataPackage.transZeroFiring.add(0);
			
			//poniższe dzieje się przed uruchomieniem symulatora:
			//if(transitions.get(t).isOffline())
			//	currentDataPackage.disabledTransitionsIDs.add(t);
		}
		//	INIT VECTORS COMPLETED
		
		currentDataPackage.startingState = start;
		
		for(int turn=0; turn<repetitions; turn++) {
			startedReps = turn + 1;
			int realStepCounter = 0;
			for(int p=0; p<placeNumber; p++)
				totalPlaceTokensInTurn.set(p, (long) 0);
			for(int t=0; t<transNumber; t++)
				totalTransFiringInTurn.set(t, 0);
			
			for(int i=0; i<stepsLimit; i++) {
				if (terminate) {
					executedSteps += realStepCounter;
					return null;
				}

				if (isPossibleStep()){ 
					launchingTransitions = engine.getTransLaunchList(emptySteps);
					launchSubtractPhase(launchingTransitions); //zabierz tokeny poprzez aktywne tranzycje
					removeDPNtransition(launchingTransitions);
					
					if(launchingTransitions != null) {
						for(Transition trans : launchingTransitions) {
							int index = transitions.lastIndexOf(trans);
							int val = totalTransFiringInTurn.get(index) + 1;
							totalTransFiringInTurn.set(index, val);
						}
					}
				} else {
					break;
				}
				launchAddPhase(launchingTransitions);
				realStepCounter++;
				reportProgress((long)turn * stepsLimit + realStepCounter, (long)repetitions * stepsLimit);
				
				for(int p=0; p<placeNumber; p++) {
					long val = totalPlaceTokensInTurn.get(p) + places.get(p).getTokensNumber();
					totalPlaceTokensInTurn.set(p, val);
				}
			}
			
			executedSteps += realStepCounter;
			if (terminate) return null;
			if (realStepCounter < stepsLimit) deadlockedReps++;
			ArrayList<Double> histVector = new ArrayList<>();
			for(int p=0; p<placeNumber; p++) {
				double simTokenValue = totalPlaceTokensInTurn.get(p);
				simTokenValue = realStepCounter == 0 ? start.getTokens(p) : simTokenValue / realStepCounter;
				histVector.add(simTokenValue);
				
				double oldVal = currentDataPackage.placeTokensAvg.get(p) + simTokenValue;
				currentDataPackage.placeTokensAvg.set(p, oldVal);
				
				double oldMin = currentDataPackage.placeTokensMin.get(p);
				if(simTokenValue < oldMin)
					currentDataPackage.placeTokensMin.set(p, simTokenValue);
				
				double oldMax = currentDataPackage.placeTokensMax.get(p);
				if(simTokenValue > oldMax) {
					currentDataPackage.placeTokensMax.set(p, simTokenValue);
				}
				
				if(simTokenValue == 0) {
					int val = currentDataPackage.placeZeroTokens.get(p) + 1;
					currentDataPackage.placeZeroTokens.set(p, val);
				}
			}
			placesAll.add(histVector);
			
			histVector = new ArrayList<Double>();
			for(int t=0; t<transNumber; t++) {
				double simFiringValue = totalTransFiringInTurn.get(t);
				simFiringValue = realStepCounter == 0 ? 0.0 : simFiringValue / realStepCounter;
				histVector.add(simFiringValue);
				
				double oldVal = currentDataPackage.transFiringsAvg.get(t) + simFiringValue;
				currentDataPackage.transFiringsAvg.set(t, oldVal);
				
				double oldMin = currentDataPackage.transFiringsMin.get(t);
				if(simFiringValue < oldMin)
					currentDataPackage.transFiringsMin.set(t, simFiringValue);
				
				double oldMax = currentDataPackage.transFiringsMax.get(t);
				if(simFiringValue > oldMax)
					currentDataPackage.transFiringsMax.set(t, simFiringValue);

				if(simFiringValue == 0) {
					int val = currentDataPackage.transZeroFiring.get(t) + 1;
					currentDataPackage.transZeroFiring.set(t, val);
				}
			}
			transAll.add(histVector);
			
			restoreInternalMarkingZero();
			reportProgress((long)(turn + 1) * stepsLimit, (long)repetitions * stepsLimit);
		} //kolejna powtórka
		
		//uśrednianie po zakończeniu powtórek:
		for(int p=0; p<placeNumber; p++) {
			double oldVal = currentDataPackage.placeTokensAvg.get(p) / (double)repetitions;
			currentDataPackage.placeTokensAvg.set(p, oldVal);
			
		}
		for(int t=0; t<transNumber; t++) {
			double oldVal = currentDataPackage.transFiringsAvg.get(t) / (double)repetitions;
			currentDataPackage.transFiringsAvg.set(t, oldVal);
		}
		
		//stats data:
		double variance;
		for(int p=0; p<placeNumber; p++) {
			variance = 0;
			double avg = currentDataPackage.placeTokensAvg.get(p);
			for(int r=0; r<repetitions;  r++) {
				double val = placesAll.get(r).get(p);
				val = avg - val;
				variance += val * val;
			}
			variance /= repetitions;
			currentDataPackage.placeStdDev.add(Math.sqrt(variance)); //standard deviation for place
		}
		for(int t=0; t<transNumber; t++) {
			variance = 0;
			double avg = currentDataPackage.transFiringsAvg.get(t);
			for(int r=0; r<repetitions;  r++) {
				double val = transAll.get(r).get(t);
				val = avg - val;
				variance += val * val;
			}
			variance /= repetitions;
			double sigma = Math.sqrt(variance);
			currentDataPackage.transStdDev.add(sigma); //standard deviation for transition
		}
		
		//within stdDev range:
		for(int p=0; p<placeNumber; p++) {
			double stdDev = currentDataPackage.placeStdDev.get(p);
			double avg = currentDataPackage.placeTokensAvg.get(p);

			int support = 0;
			int support2 = 0;
			int support3 = 0;
			int support4 = 0;
			int support5 = 0;
			for(int r=0; r<repetitions;  r++) {
				double val = placesAll.get(r).get(p);
				if((avg-5*stdDev) < val && val < (avg+5*stdDev)) {
					support5++;
					
					if((avg-4*stdDev) < val && val < (avg+4*stdDev)) {
						support4++;
						
						if((avg-3*stdDev) < val && val < (avg+3*stdDev)) {
							support3++;
							
							if((avg-2*stdDev) < val && val < (avg+2*stdDev)) {
								support2++;
								
								if((avg-stdDev) < val && val < (avg+stdDev))
									support++;
							}
						}
					}
				}
			}
			ArrayList<Integer> res = new ArrayList<>();
			res.add(support);
			res.add(support2);
			res.add(support3);
			res.add(support4);
			res.add(support5);
			currentDataPackage.placeWithinStdDev.add(res);
		}
		for(int t=0; t<transNumber; t++) {
			double stdDev = currentDataPackage.transStdDev.get(t);
			double avg = currentDataPackage.transFiringsAvg.get(t);

			int support = 0;
			int support2 = 0;
			int support3 = 0;
			int support4 = 0;
			int support5 = 0;
			for(int r=0; r<repetitions;  r++) {
				double val = transAll.get(r).get(t);
				if((avg-5*stdDev) < val && val < (avg+5*stdDev)) {
					support5++;
					
					if((avg-4*stdDev) < val && val < (avg+4*stdDev)) {
						support4++;
						
						if((avg-3*stdDev) < val && val < (avg+3*stdDev)) {
							support3++;
							
							if((avg-2*stdDev) < val && val < (avg+2*stdDev)) {
								support2++;
								
								if((avg-stdDev) < val && val < (avg+stdDev))
									support++;
							}
						}
					}
				}
			}
			ArrayList<Integer> res = new ArrayList<>();
			res.add(support);
			res.add(support2);
			res.add(support3);
			res.add(support4);
			res.add(support5);
			currentDataPackage.transWithinStdDev.add(res);
		}

		//readyToSimulate = false;
		restoreInternalMarkingZero();
		return currentDataPackage;
	}

	/**
	 * Metoda symuluje podaną liczbę kroków sieci Petriego dla wybranego wcześniej trybu, tj.
	 * jeśli maximumMode = true, wtedy każda aktywna tranzycja musi się uruchomić.
	 * Od simulate różni się tym, że nie zbiera historii odpaleń i tokenów dla miejsc, tylko
	 * średnie wartości. Dzięki temu działa szybciej i nie zabiera tyle miejsca w pamięci.
	 * @param steps <b>int</b> - liczba kroków do symulacji
	 * @param placesToo <b>boolean</b> - true, jeśli ma gromadzić też dane dla miejsc
	 * @param emptySteps <b>boolean</b> - true, jeśli dozwolone puste przebiegi
	 * @return <b>int</b> - liczba rzeczywiście wykonanych kroków
	 */
	public int simulateNetSimple(int steps, boolean placesToo, boolean emptySteps) {
		if(!readyToSimulate) {
			overlord.log("Simulation simple mode cannot start.", "warning", true);
			return 0;
		}
		prepareNetM0(); //backup, m0, etc.
		ArrayList<Transition> launchableTransitions;
		int internalSteps = 0;
		//boolean emptySteps = settings.isEmptySteps();
		for(int i=0; i<steps; i++) {
			if (isPossibleStep()){ 
				launchableTransitions = engine.getTransLaunchList(emptySteps);
				launchSubtractPhase(launchableTransitions);
				removeDPNtransition(launchableTransitions);
				
				//TODO: przeniesiono znad tych dwóch polecenia wyżej
				if(launchableTransitions != null) {
					for(Transition trans : launchableTransitions) {
						int index = transitions.lastIndexOf(trans);
						int fired = transitionsTotalFiring.get(index);
						transitionsTotalFiring.set(index, fired+1); //wektor sumy odpaleń
					}
				}
			} else {
				break;
			}
			launchAddPhase(launchableTransitions);
			internalSteps++;
			
			if(placesToo)
				for(int p=0; p<places.size(); p++) {
					int tokens = places.get(p).getTokensNumber();
					double sumOfTokens = placesAvgData.get(p);
					placesAvgData.set(p, sumOfTokens+tokens);
				}
		}
		
		for(int p=0; p<places.size(); p++) {
			double sumOfTokens = placesAvgData.get(p);
			placesTotalData.set(p, (long) sumOfTokens);
		}
		
		for(int t=0; t<transitions.size(); t++) {
			transitionsAvgData.add(internalSteps == 0 ? 0.0 : (double)transitionsTotalFiring.get(t)/internalSteps);
		}
		
		if(placesToo)
			for(int p=0; p<places.size(); p++) {
				double sumOfTokens = placesAvgData.get(p);
				placesAvgData.set(p, internalSteps == 0 ? start.getTokens(p) : sumOfTokens/internalSteps);
			}
	
		readyToSimulate = false;
		restoreInternalMarkingZero();
		return internalSteps;
	}
	
	/**
	 * Metoda symuluje podaną liczbę kroków sieci Petriego dla wybranego wcześniej trybu, dla konkretnego
	 * miejsca. Dane dla wybranego miejsca funkcja zwraca jako ArrayList[Integer].
	 * @param steps <b>int</b> - liczba kroków do symulacji
	 * @param place <b>Place</b> - wybrane miejsce do testowania
	 * @param emptySteps <b>boolean</b> - true, jeśli dozwolone puste przebiegi
	 * @return ArrayList[<b>Integer</b>] - wektor danych o tokenach w miejscu
	 */
	public ArrayList<Integer> simulateNetSinglePlace(int steps, Place place, boolean emptySteps) {
		if(!readyToSimulate) {
			String strB = "err.";
			try {
				strB = String.format(lang.getText("SS_entry005"), place.getName());
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"SS_entry005", "error", true);
			}
			overlord.log(strB, "warning", true);
			return null;
		}
		int index = sourcePlaces.indexOf(place);
		if (index < 0) return null;
		place = places.get(index);
		prepareNetM0();

		ArrayList<Integer> placeDataVector = new ArrayList<Integer>();
		//int internalSteps = 0;
		ArrayList<Transition> launchableTransitions;
		for(int i=0; i<steps; i++) {
			//internalSteps++;
			if (isPossibleStep()){ 
				launchableTransitions = engine.getTransLaunchList(emptySteps); //wypełnia launchableTransitions
				launchSubtractPhase(launchableTransitions);
				removeDPNtransition(launchableTransitions);
			} else {
				break;
			}
			launchAddPhase(launchableTransitions);
			placeDataVector.add(place.getTokensNumber());
		}
		readyToSimulate = false;
		restoreInternalMarkingZero();
		return placeDataVector;
	}
	
	/**
	 * Metoda symuluje podaną liczbę kroków sieci Petriego dla wybranego wcześniej trybu, dla konkretnej
	 * tranzycji. Dane dla wybranej tranzycji funkcja zwraca jako ArrayList[Integer].
	 * @param steps <b>int</b> - liczba kroków do symulacji
	 * @param trans <b>Transition</b> - wybrana tranzycja do testowania
	 * @param emptySteps <b>boolean</b> - true, jeśli dozwolone kroki bez odpalonych tranzycji
	 * @return ArrayList[<b>Integer</b>] - wektor danych o odpalaniu tranzycji
	 */
	public ArrayList<Integer> simulateNetSingleTransition(int steps, Transition trans, boolean emptySteps) {
		if(!readyToSimulate) {
			String strB = "err.";
			try {
				strB = String.format(lang.getText("SS_entry006"), trans.getName());
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"SS_entry006", "error", true);
			}
			overlord.log(strB, "warning", true);
			return null;
		}
		int index = sourceTransitions.indexOf(trans);
		if (index < 0) return null;
		trans = transitions.get(index);
		prepareNetM0();
		ArrayList<Transition> launchableTransitions;
		int sum = 0;
		int internalSteps = 0;
		ArrayList<Integer> transDataVector = new ArrayList<Integer>();
		for(int i=0; i<steps; i++) {
			if (isPossibleStep()){ 
				launchableTransitions = engine.getTransLaunchList(emptySteps);
				launchSubtractPhase(launchableTransitions); //zabierz tokeny poprzez aktywne tranzycje
				removeDPNtransition(launchableTransitions);
				
				if(launchableTransitions != null) {
					if(launchableTransitions.contains(trans)) {
						transDataVector.add(1);
						sum++;
					} else {
						transDataVector.add(0);
					}
				} else {
					transDataVector.add(0);
				}
			} else {
				break;
			}
			launchAddPhase(launchableTransitions);
			internalSteps++;
		}
		readyToSimulate = false;
		transDataVector.add(sum);
		transDataVector.add(internalSteps);
		restoreInternalMarkingZero();
		return transDataVector;
	}
	
	/**
	 * Symulacja na potrzeby okna podglądu inwariantów - dane o odpaleniach tranzycji w inwariancie.
	 * @param steps <b>int</b> - ile kroków symulacji
	 * @param reps <b>int</b> - ile powtórek
	 * @param emptySteps <b>boolean</b> - true, jeśli dozwolone kroki bez odpalania tranzycji
	 * @return ArrayList[ArrayList[<b>Double</b>]] - dwa wektory danych, pierwszy to średnie, drugi - odchylenie standardowe
	 */
	public ArrayList<ArrayList<Double>> simulateForInvariantTrans(int steps, int reps, boolean emptySteps) {
		if(!readyToSimulate) {
			overlord.log("Simulation simple mode cannot start.", "warning", true);
			return null;
		}
		var stats = gather(steps, reps, emptySteps, false);
		if (stats != null) stats.remove(2);
		return stats;
	}
	
	//********************************************************************************************************************************
	//****************************************              **************************************************************************
	//****************************************   INTERNALS  **************************************************************************
	//****************************************              **************************************************************************
	//********************************************************************************************************************************
	
	/**
	 * Ustawia status wymuszonego kończenia symulacji. 
	 * @param val <b>boolean</b> - true, jeśli symulator ma zakończyć działanie
	 */
	public void setCancelStatus(boolean val) {
		this.terminate = val;
	}
	
	/**
	 * Zwraca flagę wymuszonego kończenia symulacji.
	 * @return <b>boolean</b> - true, jeśli symulator został awaryjnie wyłączony
	 */
	public boolean getCancelStatus() {
		return this.terminate;
	}
	
	/**
	 * Metoda sprawdza, czy tranzycja DPN jest w fazie liczenia wewnętrznego zegara aż do punktu
	 * określonego zmienną duration. Czyli jeśli timer to 0, to tranzycja liczy. Jeśli w takim wypadku
	 * duration > 0, wtedy ją usuwamy z listy launchingTransitions (tokeny już odjęto z miejsc, dodanie
	 * nastąpi kilka kroków później). Jeśli timer = duration = 0, tranzycja zostaje na liście.
	 * @param launchingTransitions ArrayList[<b>Integer</b>] - lista tranzycji odpalających
	 */
	private void removeDPNtransition(ArrayList<Transition> launchingTransitions) {
		if(launchingTransitions == null)
			return;
		
		for(int t=0; t<launchingTransitions.size(); t++) {
			Transition test_t = launchingTransitions.get(t);
			if(test_t.timeExtension.isDPN()) {
				if(test_t.timeExtension.getDPNtimer() == 0 && test_t.timeExtension.getDPNduration() != 0) {
					launchingTransitions.remove(test_t);
					t--;
				}
			}
		}
	}
	
	/**
	 * Metoda uruchamia fazę odejmowania tokenów z miejsc wejściowych do odpalonych tranzycji
	 * @param launchingTransitions ArrayList[<b>Transition</b>] - lista uruchamianych tranzycji
	 */
	private void launchSubtractPhase(ArrayList<Transition> launchingTransitions) {
		if(launchingTransitions == null)
			return;
		
		ArrayList<Arc> arcs;
		for (Transition transition : launchingTransitions) {
			if(transition.timeExtension.getDPNtimer() > 0) //yeah, trust me, I'm an engineer
				continue;
			//innymi słowy: nie odejmuj tokenów, jeśli timer DPN to 1, 2 lub więcej. Odejmuj gdy = 0, a gdy jest
			//równy -1, to w ogóle nie będzie takiej tranzycji na liście transitions tutaj.
			
			transition.setLaunching(true);
			arcs = transition.getInputArcs();
			for (Arc arc : arcs) {
				Place place = (Place)arc.getStartNode();
				
				if(arc.getArcType() == TypeOfArc.INHIBITOR) {
					// nic nie zabieraj
				} else if(arc.getArcType() == TypeOfArc.READARC) {
					// nic nie zabieraj
				} else if(arc.getArcType() == TypeOfArc.RESET) {
					int tokens = place.getTokensNumber();
					place.addTokensNumber(-tokens);
				} else if(arc.getArcType() == TypeOfArc.EQUAL) {
					place.addTokensNumber(-arc.getWeight());
				} else {
					FunctionsTools.functionalExtraction(transition, arc, place);
					//place.modifyTokensNumber(-arc.getWeight());
				}
			}
		}
	}
	
	/**
	 * Metoda sprawdzająca, czy krok jest możliwy - czy istnieje choć jedna aktywna tranzycja.
	 * @return <b>boolean</b> - true jeśli jest choć jedna aktywna tranzycja; false w przeciwnym wypadku
	 */
	private boolean isPossibleStep() {
		if(engine instanceof SimulatorStandardPN) {
			for (Transition transition : transitions) {
				if (transition.isActive() || ((settings.getNetType() == SimulatorGlobals.SimNetType.TIME
                        || settings.getNetType() == SimulatorGlobals.SimNetType.HYBRID)
                        && transition.timeExtension.isDPN() && transition.timeExtension.getDPNtimer() >= 0))
					return true;
			}
			return false;
		} else
			return true; //sprawdzane inaczej
	}
	
	/**
	 * Metoda uruchamia fazę faktycznego dodawania tokenów do miejsc wyjściowych z odpalonych tranzycji. 
	 * @param launchingTransitions ArrayList[<b>Transition</b>] - lista odpalanych tranzycji
	 */
	private void launchAddPhase(ArrayList<Transition> launchingTransitions) {
		if(launchingTransitions == null)
			return;
		
		ArrayList<Arc> arcs;
		for (Transition transition : launchingTransitions) {
			transition.setLaunching(false);  // skoro tutaj dotarliśmy, to znaczy że tranzycja już
			//swoje zrobiła i jej status aktywnej się kończy w tym kroku
			arcs = transition.getOutputArcs();
			// dodaj odpowiednią liczbę tokenów do miejsc
			for (Arc arc : arcs) {
				Place place = (Place)arc.getEndNode();
				if(arc.getArcType() == TypeOfArc.READARC)
					continue;
				
				if(arc.getArcType() != TypeOfArc.NORMAL) {
					//overlord.log("Error: non-standard arc used to produce tokens: "+place.getName()+ " arc: "+ arc, "error", true);
				}
				
				FunctionsTools.functionalAddition(transition, arc, place);
				//place.modifyTokensNumber(arc.getWeight());
			}
			transition.timeExtension.resetTimeVariables();
		}
		launchingTransitions.clear(); //wyczyść listę tranzycji 'do uruchomienia' (już swoje zrobiły)
	}
	
	/**
	 * Metoda zwraca tablicę liczb tokenów w czasie dla miejsc.
	 * @return ArrayList[ArrayList[<b>Integer</b>]] - tablica po symulacji
	 */
	public ArrayList<ArrayList<Integer>> getPlacesData() {
		return placesData;
	}
	
	/**
	 * Metoda zwraca tablicę uruchomień dla tranzycji.
	 * @return ArrayList[ArrayList[<b>Integer</b>]] - tablica po symulacji
	 */
	public ArrayList<ArrayList<Integer>> getTransitionsData() {
		return transitionsData;
	}
	
	/**
	 * Metoda zwraca wektor sumy uruchomień dla tranzycji.
	 * @return ArrayList[<b>Integer</b>] - wektor tranzycji po symulacji
	 */
	public ArrayList<Integer> getTransitionsCompactData() {
		return transitionsTotalFiring;
	}
	
	/**
	 * Metoda zwraca wektor średnich uruchomień tranzycji po wszystkich krokach.
	 * @return ArrayList[<b>Double</b>] - wektor średniej liczby uruchomień tranzycji po symulacji
	 */
	public ArrayList<Double> getTransitionsAvgData() {
		return transitionsAvgData;
	}
	
	/**
	 * Metoda zwraca wektor średniej liczby tokenów w miejsach po wszystkich krokach.
	 * @return ArrayList[<b>Double</b>] - wektor średniej liczby tokenów
	 */
	public ArrayList<Double> getPlacesAvgData() {
		return placesAvgData;
	}
	
	/**
	 * Zwraca wektor zawierający sumę wszystkich tokenów w miejsach po wszystkich krokach symulacji.
	 * @return ArrayList[<b>Long</b>] - wektor sumy tokenów
	 */
	public ArrayList<Long> getPlacesTotalData() {
		return placesTotalData;
	}
	
	//********************************************************************************************************************************
	//****************************************   INTERNAL   **************************************************************************
	//****************************************              **************************************************************************
	//****************************************    BACKUP    **************************************************************************
	//********************************************************************************************************************************
	
	/**
	 * Przywrócenie M0 na kopii roboczej.
	 */
	public void prepareNetM0() {
		lastProgress = -1;
		restoreInternalMarkingZero();
	}

	/** Tylko prywatna kopia. Nie resetuje rysunku, historii ani zegarów symulatora graficznego. */
	public void restoreInternalMarkingZero() {
		for (int i = 0; i < places.size(); i++) {
			places.get(i).setTokensNumber((int)start.getTokens(i));
			places.get(i).freeReservedTokens();
		}
		for (Transition t : transitions) {
			t.setLaunching(false);
			t.timeExtension.resetTimeVariables();
		}
		if (engine instanceof SPNengine || engine instanceof SSAengine) configureEngine();
	}

	private void reportProgress(long completed, long total) {
		if (progressBar == null || total <= 0) return;
		int percent = (int)(100L * completed / total);
		if (percent == lastProgress) return;
		lastProgress = percent;
		JProgressBar bar = progressBar;
		SwingUtilities.invokeLater(() -> {
			bar.setMaximum(100);
			bar.setValue(percent);
		});
	}
	
	/**
	 * Metoda tworzy nowy obiekt silnika symulacji.
	 * @param type int - typ:<br>
	 * 		1 - SS (Stochastic Simulation) for SPN<br>
	 * 		2 - Gillespie SSA (Stochastic Simulation Algorith)<br>
	 * 		0 lub każdy inny niz powyższy - standardowy symulator tokenów
	 */
	public void setEngine(int type) {
		readyToSimulate = false;
		if(type == 1) {
			engine = new SPNengine();
			overlord.simSettings.setSimulatorType(1);
		} else if(type == 2) {
			engine = new SSAengine();
			overlord.simSettings.setSimulatorType(2);
		} else {
			engine = new SimulatorStandardPN();
			overlord.simSettings.setSimulatorType(0);
		}
	}
	
	/**
	 * Zwraca obiekt/interface aktualnie ustawionego silnika symulacji.
	 * @return IEngine - interface silnika
	 */
	public IEngine getEngine() {
		return this.engine;
	}
	
	//********************************************************************************************************************************
	//****************************************    	        **************************************************************************
	//****************************************   quickSim   **************************************************************************
	//****************************************              **************************************************************************
	//********************************************************************************************************************************
	
	/** Ta sama liczba powtórzeń w panelu i w eksperymencie. */
	public ArrayList<ArrayList<Double>> quickSimGatherData() {
		return gather(settings.getSimSteps(), settings.getRepetitions(), settings.isEmptySteps(), true);
	}

	public ArrayList<ArrayList<Double>> quickSimGatherDataNoReps() {
		return gather(settings.getSimSteps(), 1, settings.isEmptySteps(), true);
	}

	public ArrayList<ArrayList<Double>> quickSimGatherDataSSA() {
		return quickSimGatherDataNoReps();
	}

	/** Only an early exit from the step loop counts here. Stop and a zero step limit are separate. */
	record QuickDeadlock(int count, int repetitions, int lastStep) {}
	private QuickDeadlock quickDeadlock;
	QuickDeadlock quickDeadlock() { return quickDeadlock; }

	/** Średnia oraz wariancja populacji z rzeczywistych długości przebiegów, bez pełnej historii. */
	private ArrayList<ArrayList<Double>> gather(int steps, int reps, boolean emptySteps, boolean tokens) {
		quickDeadlock = null;
		int deadlocks = 0, lastStep = -1;
		if (!readyToSimulate || steps <= 0 || reps <= 0) return null;
		double[] avg = new double[transitions.size()], m2 = new double[transitions.size()];
		double[] counts = new double[avg.length], sums = new double[places.size()], means = new double[sums.length];
		var indexes = new java.util.IdentityHashMap<Transition, Integer>();
		for (int t = 0; t < avg.length; t++) indexes.put(transitions.get(t), t);
		long total = (long)steps * reps;
		prepareNetM0();
		try {
			for (int r = 0; r < reps; r++) {
				if (terminate) return null;
				java.util.Arrays.fill(counts, 0);
				java.util.Arrays.fill(sums, 0);
				int done = 0;
				while (done < steps && !terminate && isPossibleStep()) {
					var firing = engine.getTransLaunchList(emptySteps);
					launchSubtractPhase(firing);
					removeDPNtransition(firing);
					if (firing != null)
						for (Transition t : firing) counts[indexes.get(t)]++;
					launchAddPhase(firing);
					if (tokens)
						for (int p = 0; p < sums.length; p++) sums[p] += places.get(p).getTokensNumber();
					reportProgress((long)r * steps + ++done, total);
				}
				executedSteps += done;
				startedReps = r + 1;
				if (terminate) return null;
				if (tokens && done < steps) {
					deadlockedReps++;
					// isPossibleStep() returned false. The saved marking is the same in every run.
					if (done == 0) {
						if (r == 0) quickDeadlock = new QuickDeadlock(1, reps, 0);
						return null;
					}
					deadlocks++;
					lastStep = done;
				}
				for (int t = 0; t < avg.length; t++) {
					double value = done == 0 ? 0 : counts[t] / done;
					double delta = value - avg[t];
					avg[t] += delta / (r + 1);
					m2[t] += delta * (value - avg[t]);
				}
				if (tokens)
					for (int p = 0; p < sums.length; p++)
						means[p] += (sums[p] / done - means[p]) / (r + 1);
				reportProgress((long)(r + 1) * steps, total);
				if (r + 1 < reps) restoreInternalMarkingZero();
			}
			var result = new ArrayList<ArrayList<Double>>();
			for (int i = 0; i < 3; i++) result.add(new ArrayList<>());
			for (int t = 0; t < avg.length; t++) {
				result.get(0).add(avg[t]);
				result.get(1).add(Math.sqrt(Math.max(0, m2[t] / reps)));
			}
			for (double mean : means) result.get(2).add(mean);
			if (deadlocks > 0) quickDeadlock = new QuickDeadlock(deadlocks, reps, lastStep);
			return result;
		} finally {
			readyToSimulate = false;
		}
	}
}
