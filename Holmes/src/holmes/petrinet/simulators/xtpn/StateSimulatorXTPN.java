package holmes.petrinet.simulators.xtpn;

import holmes.utilities.DiagnosticLog;
import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.elements.*;
import holmes.petrinet.simulators.SimulationCopy;
import holmes.petrinet.simulators.IRandomGenerator;
import holmes.petrinet.simulators.QuickSimTools;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.windows.xtpn.HolmesSimXTPN;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;

/**
 * Klasa symulatora XTPN.
 */
public class StateSimulatorXTPN implements Runnable {
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private SimulatorEngineXTPN engineXTPN;
    private SimulatorGlobals sg;

    // Obiekty z rysunku są używane wyłącznie do identyfikacji wyników (np. kolorowania QuickSim).
    private final ArrayList<TransitionXTPN> originalTransitions = new ArrayList<>();
    private final ArrayList<PlaceXTPN> originalPlaces = new ArrayList<>();
    final ArrayList<TransitionXTPN> transitions = new ArrayList<>();
    final ArrayList<PlaceXTPN> places = new ArrayList<>();
    private SimulatorGlobals engineOptions;
    private boolean initialized;

    private MultisetM backupState_MultisetM = new MultisetM();
    ArrayList<ArrayList<SimulatorEngineXTPN.NextXTPNstep>> nextXTPNsteps;
    SimulatorEngineXTPN.NextXTPNstep infoNode;
    ArrayList<TransitionXTPN> consumingTokensTransitionsXTPN = new ArrayList<>();
    ArrayList<TransitionXTPN> consumingTokensTransitionsClassical = new ArrayList<>();
    ArrayList<TransitionXTPN> producingTokensTransitionsAll = new ArrayList<>();
    ArrayList<ArrayList<TransitionXTPN>> transitionsAfterSubtracting = new ArrayList<>();
    
    private int simulationType;    //aktywny tryb symulacji
    private volatile boolean readyToSimulate = false;
    private volatile boolean terminate = false;
    public double simStepsCounter = 0;
    public double simTimeCounter = 0;
    public double simLastTimeChange = 0.0;
    
    //okna wywołyjące i inne:
    public JProgressBar progressBar;//pasek postępu symulacji
    private HolmesSimXTPN boss;    //okno nadrzędne symulatora
    private QuickSimTools quickSim;
    
    private int pBarProgress = 0;

    /**
     * Główny konstruktor obiektu klasy StateSimulator.
     */
    public StateSimulatorXTPN() {
        engineXTPN = new SimulatorEngineXTPN();
        sg = overlord.simSettings;
    }

    public static final class TransitionStepStats {
        public double inactive = 0;
        public double active = 0;
        public double producing = 0;
        public double fired = 0;

        void addStatus(double status) {
            if (status == 3) fired++;
            else if (status == 2) producing++;
            else if (status == 1) active++;
            else inactive++;
        }

        void normalize(int samples) {
            inactive /= samples;
            active /= samples;
            producing /= samples;
            fired /= samples;
        }
    }

    /**
     * Metoda ta musi być wywołana przed każdym startem symulatora. Inicjalizuje początkowe struktury
     * danych dla symulatora.
     * @param ownSettings (<b>SimulatorGlobals</b>) parametry symulacji.
     * @return (<b>boolean</b>) - true, jeśli wszystko się udało.
     */
    public boolean initiateSim(SimulatorGlobals ownSettings) {
        readyToSimulate = initialized = false;
        terminate = false;
        transitions.clear();
        places.clear();
        originalTransitions.clear();
        originalPlaces.clear();
        var project = overlord.getWorkspace().getProject();
        String problem = project.accessStatesManager().captureProblem(true);
        if (!problem.isEmpty()) {
            overlord.log(problem, "error", true);
            return false;
        }
        var copy = new SimulationCopy();
        for (Place place : project.getPlaces()) {
            if (!(place instanceof PlaceXTPN source))
                return false;
            var target = new PlaceXTPN(source.getID(), copy.locations(source), source.getName(),
                    source.getComment(), source.getTokensNumber());
            target.setGammaModeStatus(source.isGammaModeActive());
            target.setGammaMinValue(source.getGammaMinValue(), true);
            target.setGammaMaxValue(source.getGammaMaxValue(), true);
            var ages = source.copyMultiset();
            ages.sort(java.util.Collections.reverseOrder());
            target.replaceMultiset(ages);
            originalPlaces.add(source);
            places.add(target);
        }
        for (Transition transition : project.getTransitions()) {
            if (!(transition instanceof TransitionXTPN source))
                return false;
            // P-stan z rysunku, parametry i tryby z sieci. Zegary i zwroty READARC startują od zera.
            var target = new TransitionXTPN(source.getID(), copy.locations(source), source.getName(), source.getComment());
            target.setAlphaMinValue(source.getAlphaMinValue(), true);
            target.setAlphaMaxValue(source.getAlphaMaxValue(), true);
            target.setBetaMinValue(source.getBetaMinValue(), true);
            target.setBetaMaxValue(source.getBetaMaxValue(), true);
            target.setAlphaModeStatus(source.isAlphaModeActive());
            target.setBetaModeStatus(source.isBetaModeActive());
            target.setImmediateStatusXTPN(source.isImmediateXTPN());
            target.setMassActionKineticsXTPNstatus(source.isMassActionKineticsActiveXTPN());
            originalTransitions.add(source);
            transitions.add(target);
        }
        if (transitions.isEmpty() || places.isEmpty())
            return false;
        copy.connect(originalTransitions);
        sg = ownSettings.copy();
        engineOptions = overlord.simSettings.copy();
        engineXTPN.setEngine(sg.getNetType(), transitions, places, engineOptions);
        initialized = true;
        restartEngine();
        return true;
    }

    // Testy HX sterują wyłącznie silnikiem badanej serii.
    void configureReadArcs(boolean preserveAge, boolean dontTake) {
        engineOptions.setXTPNreadArcPreserveTokensLifetime(preserveAge);
        engineOptions.setXTPNreadArcDontTakeTokens(dontTake);
    }

    public void restartEngine() {
        terminate = false;
        simStepsCounter = 0;
        simTimeCounter = 0.0;
        simLastTimeChange = 0.0;
        readyToSimulate = initialized;
    }

    public IRandomGenerator getRandomGenerator() {
        return engineXTPN.getGenerator();
    }

    /**
     * Metoda ustawiająca obiekty dla symulacji w osobnym wątku.
     * @param simulationType int - typ symulacji: 1 - Node info window 2-qSim 3 - ...
     * @param blackBox Object... - zależy od trybu powyżej
     */
    public void setThreadDetails(int simulationType, Object... blackBox) {
        this.simulationType = simulationType;
        if (simulationType == 4)
            boss = (HolmesSimXTPN) blackBox[0];
        else
            quickSim = (QuickSimTools) blackBox[0];
        sg = ((SimulatorGlobals) blackBox[1]).copy();
        progressBar = (JProgressBar) blackBox[2];
    }

    private long executedSteps, startedReps, quiescentReps;
    private boolean interruptedSeries;

    /** One experiment, even for the paired knockout and reference in QuickSim. */
    public DiagnosticLog.Operation startDiagnostics() {
        executedSteps = startedReps = quiescentReps = 0;
        interruptedSeries = false;
        int reps = simulationType == 1 ? 1 : sg.getSimRepetitions_XTPN();
        String limit = sg.isTimeSimulation_XTPN() ? " timeLimit=" + sg.getSimTime_XTPN()
                : " stepLimit=" + sg.getSimSteps_XTPN();
        return DiagnosticLog.start(simulationType == 4 ? "sim.state.xTPN" : "sim.quick.xTPN",
                "source=Net timing=Net mode=" + (simulationType == 3 ? "knockout+reference" : "normal")
                + limit + " repLimit=" + (simulationType == 3 ? 2L * reps : reps)
                + " generator=" + engineOptions.getGeneratorType() + " accuracy=" + sg.getCalculationsAccuracy()
                + " keepAge=" + engineOptions.isXTPNreadArcPreserveTokensLifetime()
                + " keepToken=" + engineOptions.isXTPNreadArcDontTakeTokens());
    }

    public void finishDiagnostics(DiagnosticLog.Operation run, boolean cancelled) {
        String counts = "steps=" + executedSteps + " repsStarted=" + startedReps
                + " quiescentReps=" + quiescentReps;
        if (cancelled || terminate) run.stop("reason=user " + counts);
        else if (interruptedSeries) run.stop("reason=no_time_progress " + counts);
        else if (quiescentReps > 0) run.success("reason=quiescence " + counts);
        else run.success((sg.isTimeSimulation_XTPN() ? "reason=time_limit " : "reason=limit ") + counts);
    }

    /**
     * Uruchamiania zdalnie, zakłada, że wszystko co potrzebne zostało już ustawione za pomocą setThreadDetails(...)
     */
    public void run() {
        // Stop może nadejść między start() wątku a wejściem do run().
        if (simulationType == 4) {
            var run = startDiagnostics();
            try {
                var data = simulateNet();
                finishDiagnostics(run, terminate);
                boss.completeSimulationProcedures_Mk1(data);
            } catch (RuntimeException | Error failure) {
                run.fail(failure);
                throw failure;
            }
        } else if (simulationType == 3) {
            var results = quickSimKnockout();
            if (!terminate)
                quickSim.finishedStatsDataXTPN_Knockout(results, originalTransitions, originalPlaces);
        } else if (simulationType == 1 || simulationType == 2) {
            var result = simulationType == 1 ? quickSimGatherData() : quickSimGatherDataRepetitions(false, 0);
            if (!terminate)
                quickSim.finishedStatsDataXTPN(result, originalTransitions, originalPlaces);
        }
    }

    /**
     * Ustawia status wymuszonego kończenia symulacji.
     * @param status (<b>boolean</b>) true, jeśli symulator ma zakończyć działanie.
     */
    public void setCancelStatus(boolean status) {
        this.terminate = status;
    }

    /**
     * Główna metoda przetwarzająca krok symulacji oraz zapisująca historię stanów tranzycji.
     * @return (<b>ArrayList[ArrayList[Double]]</b>) - dwa wektory: placesTokensVector oraz placesTimeVector.
     */
    protected ArrayList<ArrayList<Double>> processSimStep() {
        ArrayList<Double> placesTokensVector = new ArrayList<>();
        ArrayList<Double> placesTimeVector = new ArrayList<>();
        ArrayList<ArrayList<Double>> placesResultVectors = new ArrayList<>();
        placesResultVectors.add(placesTokensVector);
        placesResultVectors.add(placesTimeVector);

        nextXTPNsteps = engineXTPN.nextStep();
        infoNode = nextXTPNsteps.get(6).get(0);
        engineXTPN.updateNetTime(infoNode.timeToChange);
        simStepsCounter++;
        simTimeCounter += infoNode.timeToChange;

        consumingTokensTransitionsXTPN = engineXTPN.returnConsumingTransXTPNVector(nextXTPNsteps);
        consumingTokensTransitionsClassical = engineXTPN.returnConsumingTransClassicalVector(nextXTPNsteps);
        producingTokensTransitionsAll = engineXTPN.returnProducingTransVector(nextXTPNsteps);

        if (!consumingTokensTransitionsXTPN.isEmpty() || !consumingTokensTransitionsClassical.isEmpty()) {
            //faza zabierana tokenów, czyli uruchamianie tranzycji:
            transitionsAfterSubtracting = consumeTokensSubphase();
            //wszystko co trafia poniżej dostaje status production(true), tranzycje XTPN - nowy timer beta:
            engineXTPN.endSubtractPhase(transitionsAfterSubtracting);
        }

        if (!producingTokensTransitionsAll.isEmpty()) { //tylko produkcja tokenów
            engineXTPN.endProductionPhase(producingTokensTransitionsAll);
        }

        //STATYSTYKI (PAMIĘTANE W OBIEKCIE TRANZYCJI / MIEJSCA):
        ArrayList<TransitionXTPN> stateChangedTransitions = new ArrayList<>();

        for (TransitionXTPN trans : producingTokensTransitionsAll) {
            trans.simHistoryXTPN.simFiredState++; //wyprodukowały coś w tym kroku, state=3
            if (trans.isBetaModeActive() && (trans.isAlphaModeActive() || trans.isInputTransition())) {
                trans.simHistoryXTPN.simProductionState++;
                trans.simHistoryXTPN.simProductionTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(2.0, infoNode.timeToChange);
            } else if (trans.isAlphaModeActive()) { // wcześniej była w fazie aktywności (TPN)
                trans.simHistoryXTPN.simActiveState++;
                trans.simHistoryXTPN.simActiveTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(1.0, infoNode.timeToChange);
            } else { // klasyczna, ale żeby odpalić musiała być przecież aktywna...
                trans.simHistoryXTPN.simActiveState++;
                trans.simHistoryXTPN.simActiveTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(1.0, infoNode.timeToChange);
            }
            if (trans.simHistoryXTPN.storeHistory)
                trans.simHistoryXTPN.addHistoryMoment(3.0, infoNode.timeToChange);
            stateChangedTransitions.add(trans);
        }
        if (transitionsAfterSubtracting.size() == 3) {
            for (TransitionXTPN trans : transitionsAfterSubtracting.get(2)) { //deaktywowane przed pobraniem tokenów
                trans.simHistoryXTPN.simActiveState++; //deaktywowana, ale do tego momentu musiała być  aktywna
                trans.simHistoryXTPN.simActiveTime += infoNode.timeToChange; // musiała być wcześniej aktywna

                stateChangedTransitions.add(trans);

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(1.0, infoNode.timeToChange);
            }
            for (TransitionXTPN trans : transitionsAfterSubtracting.get(0)) {
                //wciąż produkują (XTPN), get(1) to klasyczne i one już były przerobione dla producingTokensTransitionsAll
                if (producingTokensTransitionsAll.contains(trans))
                    continue;

                if (trans.isBetaModeActive()) { //DPN? XTPN?
                    trans.simHistoryXTPN.simActiveState++; //rozpoczęła produkcję, ale do tego momentu musiała być aktywna
                    trans.simHistoryXTPN.simActiveTime += infoNode.timeToChange; // musiała być do tego momentu aktywna

                    if (trans.simHistoryXTPN.storeHistory)
                        trans.simHistoryXTPN.addHistoryMoment(1.0, infoNode.timeToChange);
                }
                stateChangedTransitions.add(trans);
            }
        }

        for (TransitionXTPN trans : transitions) {
            if (stateChangedTransitions.contains(trans)) //już przetworzona
                continue;

            if (engineXTPN.wasActiveDuringStep(trans)) { // przed zmianą na końcu przedziału
                trans.simHistoryXTPN.simActiveState++;
                trans.simHistoryXTPN.simActiveTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(1.0, infoNode.timeToChange);
            } else if (trans.isProducing_xTPN()) { //jeśli produkująca
                trans.simHistoryXTPN.simProductionState++;
                trans.simHistoryXTPN.simProductionTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(2.0, infoNode.timeToChange);
            } else { //nieaktywna:
                trans.simHistoryXTPN.simInactiveState++;
                trans.simHistoryXTPN.simInactiveTime += infoNode.timeToChange;

                if (trans.simHistoryXTPN.storeHistory)
                    trans.simHistoryXTPN.addHistoryMoment(0.0, infoNode.timeToChange);
            }
        }

        for (PlaceXTPN place : places) {
            if (place.isGammaModeActive()) {
                placesTokensVector.add((double) place.accessMultiset().size());
            } else {
                placesTokensVector.add((double) place.getTokensNumber());
            }
        }
        placesTimeVector.add(simTimeCounter);
        //KONIEC LICZENIA STATYSTYK

        consumingTokensTransitionsXTPN.clear();
        consumingTokensTransitionsClassical.clear();
        producingTokensTransitionsAll.clear();
        transitionsAfterSubtracting.clear();
        nextXTPNsteps.clear();
        simLastTimeChange = infoNode.timeToChange;

        return placesResultVectors;
    }

    /**
     * W zasadzie jest to główna metoda ''odpalania'' tranzycji. Te które są aktywne pobierają tokeny i
     * są umieszczane na listach launchedXTPN oraz (potem) launchedClassical. Te tranzycje dla których
     * zabrakło tokenów są deaktywowane oraz umieszczane w trzeciej tablicy: deactivated.
     * @return (<b>ArrayList[ArrayList[TransitionXTPN]]</b>) - trzy listy:
     * <b>launchedXTPN</b> (.get(0)), <b>launchedClassical</b> (.get(1)) oraz <b>deactivated</b> (.get(2)).
     */
    public ArrayList<ArrayList<TransitionXTPN>> consumeTokensSubphase() {
        return engineXTPN.consumeTokensSubphase(consumingTokensTransitionsXTPN,
                consumingTokensTransitionsClassical, producingTokensTransitionsAll, infoNode.timeToChange);
    }

    /**
     * Metoda przygotowuje backup stanu sieci przed symulacją.
     */
    public void createBackupState() {
        backupState_MultisetM.clearMultiset();
        for (PlaceXTPN place : places) {
            if ((place.isGammaModeActive())) {
                backupState_MultisetM.addMultiset_K_toMultiset_M(new ArrayList<>(place.accessMultiset()), 1);
            } else {
                int tokens = place.getTokensNumber();
                ArrayList<Double> fakeMultiset = new ArrayList<>();
                fakeMultiset.add((double) tokens);
                backupState_MultisetM.addMultiset_K_toMultiset_M(fakeMultiset, 0);
            }
        }
        engineXTPN.resetStep();
        for (TransitionXTPN trans : transitions) {
            trans.setLaunching(false);
            trans.resetTimeVariables_xTPN();
            trans.simHistoryXTPN.resetSimVariables_XTPN();
            trans.simHistoryXTPN.cleanHistoryVectors();
        }
    }

    /**
     * Metoda ta przywraca stan sieci przed rozpoczęciem symulacji.
     */
    public void restoreInternalMarkingZero() {
        for (int placeIndex = 0; placeIndex < places.size(); placeIndex++) {
            PlaceXTPN place = places.get(placeIndex);
            if (backupState_MultisetM.isPlaceStoredAsGammaActive(placeIndex)) {
                place.replaceMultiset(new ArrayList<>(backupState_MultisetM.accessMultiset_K(placeIndex)));
                place.setTokensNumber(backupState_MultisetM.accessMultiset_K(placeIndex).size());
            } else {
                place.setGammaModeStatus(false);
                place.accessMultiset().clear();
                double tokensNo = backupState_MultisetM.accessMultiset_K(placeIndex).get(0);
                place.setTokensNumber((int) tokensNo);
            }
        }
        engineXTPN.resetStep();
        for (TransitionXTPN trans : transitions) {
            trans.setLaunching(false);
            trans.resetTimeVariables_xTPN();
            trans.simHistoryXTPN.resetSimVariables_XTPN();
            trans.simHistoryXTPN.cleanHistoryVectors();
        }
    }

    /**
     * Metoda wywoływana przez okno informacji o miejscu XTPN. Zwraca dwa wektory informacji o tokenach w miejscu.
     * @param ownSettings (<b>SimulatorGlobals</b>) ważne informacje: czy symulacja po czasie czy po krokach, ile kroków, ile czasu?
     * @param place (<b>PlaceXTPN</b>) obiekt miejsca XTPN, którego tokeny są liczone.
     * @param repetitions (<b>int</b>) liczba powtórzeń.
     * @return (<b>ArrayList[ArrayList[Double]]</b>) - dwa wektory, pierwszy liczy tokeny w każdym kroku, drugi
     * zawiera informację o czasie wykonania kroku.
     */
    public ArrayList<ArrayList<Double>> simulateNetSinglePlace(SimulatorGlobals ownSettings, PlaceXTPN place, int repetitions) {
        int index = originalPlaces.indexOf(place);
        if (index < 0 || !readyToSimulate)
            return null;
        var series = series(ownSettings, repetitions);
        series.observe(places.get(index));
        var data = collect(series, ownSettings.isTimeSimulation_XTPN());
        var result = new ArrayList<ArrayList<Double>>();
        result.add(series.nodeValues);
        result.add(data.avgTimeForStep);
        return result;
    }

    public record TransitionChart(ArrayList<TransitionStepStats> points, ArrayList<Double> times,
                                  ArrayList<Double> statistics) {}

    public TransitionChart simulateNetSingleTransition(SimulatorGlobals ownSettings,
                                                      TransitionXTPN transition, int repetitions) {
        int index = originalTransitions.indexOf(transition);
        if (index < 0 || !readyToSimulate)
            return null;
        var series = series(ownSettings, repetitions);
        series.observe(transitions.get(index));
        var data = collect(series, ownSettings.isTimeSimulation_XTPN());
        return new TransitionChart(series.nodeStates, data.avgTimeForStep, transitionStats(data, index));
    }

    public ArrayList<Double> simulateNetSingleTransitionStatistics(SimulatorGlobals ownSettings, TransitionXTPN transition) {
        return simulateNetSingleTransitionStatistics(ownSettings, transition, 1);
    }

    public ArrayList<Double> simulateNetSingleTransitionStatistics(SimulatorGlobals ownSettings,
                                                                  TransitionXTPN transition, int repetitions) {
        int index = originalTransitions.indexOf(transition);
        if (index < 0 || !readyToSimulate)
            return new ArrayList<>();
        var series = series(ownSettings, repetitions);
        series.summary(0, 100);
        return transitionStats(collect(series, ownSettings.isTimeSimulation_XTPN()), index);
    }

    private ArrayList<Double> transitionStats(StateSimDataContainer data, int index) {
        var stats = new ArrayList<Double>();
        stats.add(data.simSteps);
        stats.add(data.simTime);
        stats.addAll(data.transitionsStatistics.get(index));
        return stats;
    }


    /**
     * Główny symulator programu dla wykresów. Rozdziela zadanie sumulacji na jedną z dwóch metod, zależnie czy
     * symulacja ma być po liczbie kroków, czy po czasie.
     * @return (<b>QuickSimMatrix</b>) obiekt danych z wynikami.
     */
    public StateSimDataContainer simulateNet() {
        // Wcześniejsze wersje obu pętli zachowałem niżej z przyrostkiem Old.
        return simulateSeries(sg.isTimeSimulation_XTPN());
    }
    
    public StateSimDataContainer simulateNetSteps() {
        return simulateSeries(false);
    }
    
    public StateSimDataContainer simulateNetTime() {
        return simulateSeries(true);
    }
    
    private StateSimDataContainer simulateSeries(boolean byTime) {
        return collect(series(sg, sg.getSimRepetitions_XTPN()), byTime);
    }

    private XTPNStateSeries series(SimulatorGlobals settings, int repetitions) {
        if (!readyToSimulate)
            throw new IllegalStateException(lang.getText("SSXTPN_entry001"));
        SimulatorGlobals options = settings.copy();
        options.setSimRepetitions_XTPN(repetitions);
        return new XTPNStateSeries(this, engineXTPN, options, transitions, places, () -> terminate);
    }

    private StateSimDataContainer collect(XTPNStateSeries series, boolean byTime) {
        createBackupState();
        try {
            var result = series.simulate(byTime);
            executedSteps += series.totalSteps;
            quiescentReps += series.quiescentReps;
            startedReps += (long) result.simReps;
            interruptedSeries |= series.interrupted;
            return result;
        } finally {
            readyToSimulate = false;
            restoreInternalMarkingZero();
        }
    }

    /**
     * Metoda symulacji po liczbie kroków.
     * @return (<b>QuickSimMatrix</b>) obiekt danych z wynikami.
     */
    private StateSimDataContainer simulateNetStepsOld() {
        StateSimDataContainer resMatrix = new StateSimDataContainer();
        ArrayList<Double> averageTransFire = new ArrayList<>();
        ArrayList<ArrayList<Double>> tokensInSteps = new ArrayList<>();
        ArrayList<Double> avgTimeForStep = new ArrayList<>();
        Date dateStart = new Date();
        
        //powtórzenia symulacji:
        int repetitionsValue = sg.getSimRepetitions_XTPN();

        //czy zapisywać tylko wybrane kroki?
        boolean onlySelected = sg.isPartialRecordingSteps();
        int selSteps = 0;
        if (onlySelected)
            selSteps = sg.getRecordedSteps();

        //czy obliczać statystyki tranzycji?
        boolean recordStats = sg.isStatsRecorded();

        //inicjalizacja wektora tokenów miejsc
        ArrayList<Double> averageTokens = new ArrayList<>();
        ArrayList<ArrayList<Double>> transStatsFinal = new ArrayList<>();

        for(PlaceXTPN ignored : places) {
            averageTokens.add(0.0);
        }

        for (TransitionXTPN trans : transitions) {
            trans.simHistoryXTPN.storeHistory = true;
            averageTransFire.add(0.0);

            //stwórz tyle wektorów ile jest tranzycji:
            transStatsFinal.add(new ArrayList<>(Arrays.asList(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
            resMatrix.transitionsSimHistory.add(new ArrayList<>());
        }

        progressBar.setValue(0);
        progressBar.setMaximum(repetitionsValue * 10);

        int progress = 0;
        resMatrix.simReps = repetitionsValue;

        for (int rep = 0; rep < sg.getSimRepetitions_XTPN(); rep++) {
            int tenth = (int) sg.getSimSteps_XTPN() / 10;
            int maxUpdate = 0;
            int realStep = 0; //bo pradziwy step może podlegać ignorowaniu bo "onlySelected = true"
            for (int step = 0; step < sg.getSimSteps_XTPN(); step++) {
                if (terminate)
                    break;

                ArrayList<ArrayList<Double>> placesStatusVectors = processSimStep();

                if(step > 0 && onlySelected) {
                    if( !(step % selSteps == 0) ) {
                        if (step % tenth == 0 && maxUpdate < 10) {
                            progressBar.setValue(progress++);
                            progressBar.update(progressBar.getGraphics());
                            /*
                            pBarProgress = progress++;
                            SwingUtilities.invokeLater(new Runnable() {
                                public void run() {
                                    progressBar.setValue(pBarProgress);
                                    progressBar.update(progressBar.getGraphics());
                                }
                            });*/
                            maxUpdate++;
                        }
                        continue;
                    }
                }

                if(rep == 0) { //pierwsza iteracja powtórzeń symulacji
                    //dokładna liczba tokenów w każdym kroku:
                    tokensInSteps.add(placesStatusVectors.get(0));

                    //zapis średniej liczby tokenów w krokach:
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        averageTokens.set(placeID, averageTokens.get(placeID) + placesStatusVectors.get(0).get(placeID) );
                    }

                    //średni czas wykonania kroku:
                    avgTimeForStep.add(placesStatusVectors.get(1).get(0)) ; //i tak jest tylko jedna wartość po kroku

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get( trans.simHistoryXTPN.statesHistory.size() - 1 );
                        if(state == 0) {
                            //stepHist.inactive++;
                            stepHist.inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //stepHist.active++;
                            stepHist.active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //stepHist.producing++;
                            stepHist.producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //stepHist.fired++;
                            stepHist.fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                        resMatrix.transitionsSimHistory.get(tID).add(stepHist);
                    }
                } else if (rep < repetitionsValue - 1) { //od drugiego do przedostatniego powtórzenia:
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        double tokens = placesStatusVectors.get(0).get(placeID);
                        //dokładna liczba tokenów w każdym kroku (dodaj aktualną)
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) + tokens );
                        //zapis tokenów w krokach:
                        averageTokens.set(placeID, averageTokens.get(placeID) + tokens );
                    }

                    //średni czas wykonania kroku step:
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) + placesStatusVectors.get(1).get(0) );

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get(trans.simHistoryXTPN.statesHistory.size() - 1);

                        if(state == 0) {
                            //resMatrix.transitionsSimHistory.get(realStep).inactive++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //resMatrix.transitionsSimHistory.get(realStep).active++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //resMatrix.transitionsSimHistory.get(realStep).producing++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //resMatrix.transitionsSimHistory.get(realStep).fired++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                    }

                    realStep++;
                } else { //ostatnie powtórzenie:
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        double tokens = placesStatusVectors.get(0).get(placeID);
                        //dokładna liczba tokenów w każdym kroku (dodaj aktualną)
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) + tokens );
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) / repetitionsValue );
                        //zapis tokenów w krokach:
                        averageTokens.set(placeID, averageTokens.get(placeID) + tokens );
                        //tokensAvgFinal.set(placeID, tokensAvgFinal.get(placeID) / sg.getSimSteps_XTPN() );
                    }

                    //średni czas wykonania kroku step:
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) + placesStatusVectors.get(1).get(0) );
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) / repetitionsValue );

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get(trans.simHistoryXTPN.statesHistory.size() - 1);

                        if(state == 0) {
                            //resMatrix.transitionsSimHistory.get(realStep).inactive++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //resMatrix.transitionsSimHistory.get(realStep).active++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //resMatrix.transitionsSimHistory.get(realStep).producing++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //resMatrix.transitionsSimHistory.get(realStep).fired++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                    }
                    realStep++;
                }

                if (step % tenth == 0 && maxUpdate < 10) {
                    progressBar.setValue(progress++);
                    progressBar.update(progressBar.getGraphics());
                    /*
                    pBarProgress = progress++;
                    SwingUtilities.invokeLater(new Runnable() {
                        public void run() {
                            progressBar.setValue(pBarProgress);
                            progressBar.update(progressBar.getGraphics());
                        }
                    });*/
                    maxUpdate++;
                }
            }
            resMatrix.simSteps += sg.getSimSteps_XTPN();

            for (int transID = 0; transID < transitions.size(); transID++) {
                transStatsFinal.get(transID).set(0, transStatsFinal.get(transID).get(0) + transitions.get(transID).simHistoryXTPN.simInactiveState);
                transStatsFinal.get(transID).set(1, transStatsFinal.get(transID).get(1) + transitions.get(transID).simHistoryXTPN.simActiveState);
                transStatsFinal.get(transID).set(2, transStatsFinal.get(transID).get(2) + transitions.get(transID).simHistoryXTPN.simProductionState);
                transStatsFinal.get(transID).set(3, transStatsFinal.get(transID).get(3) + transitions.get(transID).simHistoryXTPN.simFiredState);
                transStatsFinal.get(transID).set(4, transStatsFinal.get(transID).get(4) + transitions.get(transID).simHistoryXTPN.simInactiveTime);
                transStatsFinal.get(transID).set(5, transStatsFinal.get(transID).get(5) + transitions.get(transID).simHistoryXTPN.simActiveTime);
                transStatsFinal.get(transID).set(6, transStatsFinal.get(transID).get(6) + transitions.get(transID).simHistoryXTPN.simProductionTime);
            }

            resMatrix.simTime += simTimeCounter;
            simTimeCounter = 0.0;
            restoreInternalMarkingZero(); //restore p-state

            for (TransitionXTPN trans : transitions) {
                trans.simHistoryXTPN.storeHistory = true;
            }
        }

        progressBar.setValue(repetitionsValue * 10);
        progressBar.update(progressBar.getGraphics());
        /*
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                progressBar.setValue(repetitionsValue * 10);
                progressBar.update(progressBar.getGraphics());
            }
        });*/

        //podsumowanie całości, zebranie danych:
        int realSimulatedSteps = tokensInSteps.size();
        for (int transID = 0; transID < transitions.size(); transID++) {
            transStatsFinal.get(transID).set(0, transStatsFinal.get(transID).get(0) / repetitionsValue);
            transStatsFinal.get(transID).set(1, transStatsFinal.get(transID).get(1) / repetitionsValue);
            transStatsFinal.get(transID).set(2, transStatsFinal.get(transID).get(2) / repetitionsValue);
            transStatsFinal.get(transID).set(3, transStatsFinal.get(transID).get(3) / repetitionsValue);
            transStatsFinal.get(transID).set(4, transStatsFinal.get(transID).get(4) / repetitionsValue);
            transStatsFinal.get(transID).set(5, transStatsFinal.get(transID).get(5) / repetitionsValue);
            transStatsFinal.get(transID).set(6, transStatsFinal.get(transID).get(6) / repetitionsValue);

            averageTransFire.set(transID, averageTransFire.get(transID) / (repetitionsValue * realSimulatedSteps) ); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
            transitions.get(transID).simHistoryXTPN.cleanHistoryVectors();
        }
        for (int pID = 0; pID < places.size(); pID++) {
            //wcześniej pod kożdą pozycja była SUMA średnich po krokach symulacji, teraz dzielimy przez liczbę powtórzeń symulacji
            averageTokens.set(pID, averageTokens.get(pID) / ( repetitionsValue * realSimulatedSteps) );
        }

        resMatrix.simSteps /= repetitionsValue;  // ile kroków na powtórzenie
        resMatrix.simTime /= repetitionsValue; // ile czasu na powtórzenie
        resMatrix.avgTokens = averageTokens; //średnia liczba tokenów
        resMatrix.avgFired = averageTransFire; //średnia liczba uruchomień tranzycji po wszystkich krokach i powtórzeniach
        resMatrix.avgTimeForStep = avgTimeForStep; //średni czas wykonania się danego kroku
        resMatrix.fullTokensHistory = tokensInSteps;
        //resMatrix.transitionsSimHistory - wypełnione w procesie symulacji kroków powyżej
        resMatrix.transitionsStatistics = transStatsFinal; //główne statystyki symulacji
        Date dateEnd = new Date();
        resMatrix.compTime = dateEnd.getTime() - dateStart.getTime(); //czas trwania oblicze

        return resMatrix;
    }

    /**
     * Metoda symulacji po czasie. Działa w ramach powtórzeń tak, że piersze powtórzenie wyznacza maks. liczbę kroków symulacji.
     * @return (<b>QuickSimMatrix</b>) obiekt danych z wynikami.
     */
    private StateSimDataContainer simulateNetTimeOld() {
        StateSimDataContainer resMatrix = new StateSimDataContainer();
        ArrayList<Double> averageTransFire = new ArrayList<>();
        ArrayList<ArrayList<Double>> tokensInSteps = new ArrayList<>();
        Date dateStart = new Date();

        //powtórzenia symulacji
        int repetitionsValue = sg.getSimRepetitions_XTPN();
        //średni czas w którym nastepował dany krok symulacji
        ArrayList<Double> avgTimeForStep = new ArrayList<>();
        //tutaj są statystyki tranzycji zbiorcze:
        ArrayList<ArrayList<Double>> transStatsFinal = new ArrayList<>();

        for (TransitionXTPN trans : transitions) {
            trans.simHistoryXTPN.storeHistory = true;
            averageTransFire.add(0.0);
            transStatsFinal.add(new ArrayList<>(Arrays.asList(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
            resMatrix.transitionsSimHistory.add(new ArrayList<>());
        }

        //inicjalizacja wektora tokenów miejsc
        //ArrayList<Double> tokensAvg = new ArrayList<>();
        ArrayList<Double> averageTokens = new ArrayList<>();
        for (PlaceXTPN ignored : places) {
            //tokensAvg.add(0.0);
            averageTokens.add(0.0);
        }

        progressBar.setValue(0);
        progressBar.setMaximum(repetitionsValue * 10);
        int progress = 0;
        resMatrix.simReps = repetitionsValue;

        for (int rep = 0; rep < repetitionsValue; rep++) {
            int tenth = (int) sg.getSimTime_XTPN() / 10;
            int maxUpdate = 0;
            int step = 0;
            int realStep = 0; //bo pradziwy step może podlegać ignorowaniu bo "onlySelected = true"
            boolean rep2forceContinue = false;
            if(rep > 0)
                rep2forceContinue = true; //do skutku, tj. do osiągnięcia poprzedniej liczby kroków

            while(simTimeCounter < sg.getSimTime_XTPN() || rep2forceContinue) {
                if (terminate)
                    break;

                if(rep > 0) { //nie więcej niż liczba kroków pierwszego powtórzenia
                    if(step >= avgTimeForStep.size() ) {
                        break;
                    }
                }

                ArrayList<ArrayList<Double>> placesStatusVectors = processSimStep();
                if(rep == 0) {
                    //dokładna liczba tokenów w każdym kroku:
                    tokensInSteps.add(placesStatusVectors.get(0));

                    //zapis średniej liczby tokenów w krokach:
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        averageTokens.set(placeID, averageTokens.get(placeID) + placesStatusVectors.get(0).get(placeID) );
                    }

                    //średni czas wykonania kroku:
                    avgTimeForStep.add(placesStatusVectors.get(1).get(0)) ; //i tak jest tylko jedna wartość po kroku

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get( trans.simHistoryXTPN.statesHistory.size() - 1 );
                        if(state == 0) {
                            //stepHist.inactive++;
                            stepHist.inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //stepHist.active++;
                            stepHist.active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //stepHist.producing++;
                            stepHist.producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //stepHist.fired++;
                            stepHist.fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                        resMatrix.transitionsSimHistory.get(tID).add(stepHist);
                    }
                } else if (rep < repetitionsValue - 1){
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        double tokens = placesStatusVectors.get(0).get(placeID);
                        //dokładna liczba tokenów w każdym kroku (dodaj aktualną)
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) + tokens );
                        //zapis tokenów w krokach:
                        averageTokens.set(placeID, averageTokens.get(placeID) + tokens );
                    }

                    //średni czas wykonania kroku step:
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) + placesStatusVectors.get(1).get(0) );

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get(trans.simHistoryXTPN.statesHistory.size() - 1);

                        if(state == 0) {
                            //resMatrix.transitionsSimHistory.get(realStep).inactive++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //resMatrix.transitionsSimHistory.get(realStep).active++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //resMatrix.transitionsSimHistory.get(realStep).producing++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //resMatrix.transitionsSimHistory.get(realStep).fired++;
                            resMatrix.transitionsSimHistory.get(tID).get(realStep).fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                    }

                    realStep++;
                } else { //ostatnie powtórzenie:
                    for (int placeID = 0; placeID < placesStatusVectors.get(0).size(); placeID++) {
                        double tokens = placesStatusVectors.get(0).get(placeID);
                        //dokładna liczba tokenów w każdym kroku (dodaj aktualną)
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) + tokens );
                        tokensInSteps.get(realStep).set(placeID, tokensInSteps.get(realStep).get(placeID) / repetitionsValue);
                        //zapis tokenów w krokach:
                        averageTokens.set(placeID, averageTokens.get(placeID) + tokens );
                        averageTokens.set(placeID, averageTokens.get(placeID) / sg.getSimSteps_XTPN() );
                    }

                    //średni czas wykonania kroku step:
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) + placesStatusVectors.get(1).get(0) );
                    avgTimeForStep.set(realStep, avgTimeForStep.get(realStep) / repetitionsValue);

                    //dane tranzycji dla każdego kroku:
                    for (int tID = 0; tID < transitions.size(); tID++) {
                        TransitionXTPN trans = transitions.get(tID);
                        TransitionStepStats stepHist = new TransitionStepStats();
                        double state = trans.simHistoryXTPN.statesHistory.get(trans.simHistoryXTPN.statesHistory.size() - 1);

                        if(state == 0) {
                            //resMatrix.transitionsSimHistory.get(realStep).inactive++;
                            resMatrix.transitionsSimHistory.get(realStep).get(tID).inactive += (1.0 / repetitionsValue);
                        } else if(state == 1) {
                            //resMatrix.transitionsSimHistory.get(realStep).active++;
                            resMatrix.transitionsSimHistory.get(realStep).get(tID).active += (1.0 / repetitionsValue);
                        } else if(state == 2) {
                            //resMatrix.transitionsSimHistory.get(realStep).producing++;
                            resMatrix.transitionsSimHistory.get(realStep).get(tID).producing += (1.0 / repetitionsValue);
                        } else if(state == 3) {
                            //resMatrix.transitionsSimHistory.get(realStep).fired++;
                            resMatrix.transitionsSimHistory.get(realStep).get(tID).fired += (1.0 / repetitionsValue);
                            averageTransFire.set(tID, averageTransFire.get(tID) + 1); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
                        }
                    }
                    realStep++;
                }

                if (step % tenth == 0 && maxUpdate < 10) {
                    progressBar.setValue(progress++);
                    progressBar.update(progressBar.getGraphics());
                    /*
                    pBarProgress = progress++;
                    SwingUtilities.invokeLater(new Runnable() {
                        public void run() {
                            progressBar.setValue(pBarProgress);
                            progressBar.update(progressBar.getGraphics());
                        }
                    });*/
                    maxUpdate++;
                }
                step++;
            }
            resMatrix.simSteps += sg.getSimSteps_XTPN();

            for (int transID = 0; transID < transitions.size(); transID++) {
                transStatsFinal.get(transID).set(0, transStatsFinal.get(transID).get(0) + transitions.get(transID).simHistoryXTPN.simInactiveState);
                transStatsFinal.get(transID).set(1, transStatsFinal.get(transID).get(1) + transitions.get(transID).simHistoryXTPN.simActiveState);
                transStatsFinal.get(transID).set(2, transStatsFinal.get(transID).get(2) + transitions.get(transID).simHistoryXTPN.simProductionState);
                transStatsFinal.get(transID).set(3, transStatsFinal.get(transID).get(3) + transitions.get(transID).simHistoryXTPN.simFiredState);
                transStatsFinal.get(transID).set(4, transStatsFinal.get(transID).get(4) + transitions.get(transID).simHistoryXTPN.simInactiveTime);
                transStatsFinal.get(transID).set(5, transStatsFinal.get(transID).get(5) + transitions.get(transID).simHistoryXTPN.simActiveTime);
                transStatsFinal.get(transID).set(6, transStatsFinal.get(transID).get(6) + transitions.get(transID).simHistoryXTPN.simProductionTime);
            }

            resMatrix.simTime += simTimeCounter;
            simTimeCounter = 0.0;
            restoreInternalMarkingZero(); //restore p-state

            for (TransitionXTPN trans : transitions) {
                trans.simHistoryXTPN.storeHistory = true;
            }
        }
        progressBar.setValue(repetitionsValue * 10);
        progressBar.update(progressBar.getGraphics());

        //podsumowanie całości, zebranie danych:
        int realSimulatedSteps = tokensInSteps.size();
        for (int tID = 0; tID < transitions.size(); tID++) {
            transStatsFinal.get(tID).set(0, transStatsFinal.get(tID).get(0) / repetitionsValue);
            transStatsFinal.get(tID).set(1, transStatsFinal.get(tID).get(1) / repetitionsValue);
            transStatsFinal.get(tID).set(2, transStatsFinal.get(tID).get(2) / repetitionsValue);
            transStatsFinal.get(tID).set(3, transStatsFinal.get(tID).get(3) / repetitionsValue);
            transStatsFinal.get(tID).set(4, transStatsFinal.get(tID).get(4) / repetitionsValue);
            transStatsFinal.get(tID).set(5, transStatsFinal.get(tID).get(5) / repetitionsValue);
            transStatsFinal.get(tID).set(6, transStatsFinal.get(tID).get(6) / repetitionsValue);

            averageTransFire.set(tID, averageTransFire.get(tID) / (repetitionsValue * realSimulatedSteps) ); //tyle razy została uruchomiana w krokach symulacji tego powtórzenia
            transitions.get(tID).simHistoryXTPN.cleanHistoryVectors();
        }
        for (int pID = 0; pID < places.size(); pID++) {
            //wcześniej pod kożdą pozycja była SUMA średnich po krokach symulacji, teraz dzielimy przez liczbę powtórzeń symulacji
            averageTokens.set(pID, averageTokens.get(pID) / (repetitionsValue * realSimulatedSteps) );
        }

        resMatrix.simSteps /= repetitionsValue;  // ile kroków na powtórzenie
        resMatrix.simTime /= repetitionsValue; // ile czasu na powtórzenie
        resMatrix.avgTokens = averageTokens; //średnia liczba tokenów
        resMatrix.avgFired = averageTransFire; //średnia liczba uruchomień tranzycji po wszystkich krokach i powtórzeniach
        resMatrix.avgTimeForStep = avgTimeForStep; //średni czas wykonania się danego kroku
        resMatrix.fullTokensHistory = tokensInSteps;
        //resMatrix.transitionsSimHistory - wypełnione w procesie symulacji kroków powyżej
        resMatrix.transitionsStatistics = transStatsFinal; //główne statystyki symulacji
        Date dateEnd = new Date();
        resMatrix.compTime = dateEnd.getTime() - dateStart.getTime(); //czas trwania obliczeń

        return resMatrix;
    }

    //***************************************************************************************************************
    //****************************************   quickSim   *********************************************************
    //****************************************              *********************************************************
    //****************************************     XTPN     *********************************************************
    //***************************************************************************************************************

    /** Ta sama semantyka kroków i horyzontu jak w State, bez macierzy historii. */
    public StateSimDataContainer quickSimGatherData() {
        return quickSeries(1, 0, 100);
    }

    public StateSimDataContainer quickSimGatherDataRepetitions(boolean knockoutSubSim, int startingProgress) {
        return quickSeries(sg.getSimRepetitions_XTPN(), knockoutSubSim && startingProgress > 0 ? 50 : 0,
                knockoutSubSim ? 50 : 100);
    }

    private StateSimDataContainer quickSeries(int repetitions, int start, int span) {
        var series = series(sg, repetitions);
        series.summary(start, span);
        return collect(series, sg.isTimeSimulation_XTPN());
    }

    public ArrayList<StateSimDataContainer> quickSimKnockout() {
        var result = new ArrayList<StateSimDataContainer>();
        var knockout = quickSeries(sg.getSimRepetitions_XTPN(), 0, 50);
        if (terminate)
            return result;

        var disabled = new ArrayList<Boolean>();
        try {
            for (TransitionXTPN trans : transitions) {
                disabled.add(trans.isKnockedOut());
                trans.setKnockout(false);
            }
            // restartEngine() kasuje także żądanie Stop, którego nie wolno tu zgubić.
            readyToSimulate = true;
            var reference = quickSeries(sg.getSimRepetitions_XTPN(), 50, 50);
            if (!terminate) {
                result.add(reference);
                result.add(knockout);
            }
        } finally {
            for (int i = 0; i < disabled.size(); i++)
                transitions.get(i).setKnockout(disabled.get(i));
        }
        return result;
    }
}
