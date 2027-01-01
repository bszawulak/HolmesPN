package holmes.petrinet.simulators.xtpn;

import holmes.utilities.DiagnosticLog;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.Timer;

import holmes.darkgui.GUIManager;
import holmes.darkgui.StateAccess;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.functions.FunctionsTools;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.windows.HolmesNotepad;

/**
 * Symulator XTPN. Odpowiada na bardzo mądre pytania, na przykład w stylu: czy jak stanę na torach,
 * i chwycę się linii trakcyjnej, to pojadę jak tramwaj?
 */
public class GraphicalSimulatorXTPN {
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private SimulatorGlobals.SimNetType netSimTypeXTPN;
    private SimulatorModeXTPN simulatorStatusXTPN = SimulatorModeXTPN.STOPPED;
    private SimulatorModeXTPN previousSimStatusXTPN = SimulatorModeXTPN.STOPPED;
    private PetriNet petriNet;
    private SimulatorGlobals sg;
    private int delay = 30;	//opóźnienie
    private boolean simulationActive = false;
    private Timer timer;
    private ArrayList<TransitionXTPN> consumingTokensTransitionsXTPN;
    private ArrayList<TransitionXTPN> consumingTokensTransitionsClassical;
    private ArrayList<TransitionXTPN> producingTokensTransitionsAll;

    //lista tranzycji XTPN i klasycznych które rozpoczęły produkcję
    ArrayList<ArrayList<TransitionXTPN>> transitionsAfterSubtracting;
    private long stepCounter = 0;
    private double simTotalTime = 0.0;
    private DiagnosticLog.Operation diagnosticRun;
    private long startCounter;
    ArrayList<ArrayList<SimulatorEngineXTPN.NextXTPNstep>> nextXTPNsteps;
    SimulatorEngineXTPN.NextXTPNstep infoNode;

    private SimulatorEngineXTPN engineXTPN;

    public enum SimulatorModeXTPN {
        XTPNLOOP, SINGLE_STEP, STOPPED, PAUSED,
    }

    /**
     * Konstruktor obiektu symulatora sieci.
     * @param type (<b>NetType</b>) typ sieci.
     * @param net (<b>PetriNet</b>) sieć do symulacji.
     */
    public GraphicalSimulatorXTPN(SimulatorGlobals.SimNetType type, PetriNet net) {
        netSimTypeXTPN = type;
        petriNet = net;
        consumingTokensTransitionsXTPN = new ArrayList<TransitionXTPN>();
        consumingTokensTransitionsClassical = new ArrayList<TransitionXTPN>();
        producingTokensTransitionsAll = new ArrayList<TransitionXTPN>();
        engineXTPN = new SimulatorEngineXTPN();
        nextXTPNsteps = new ArrayList<>();
    }

    /**
     * Metoda pozwala sprawdzić, czy symulacja jest w tym momencie aktywna.
     * @return (<b>boolean</b>) - true, jeśli symulacja jest aktywna; false w przeciwnym wypadku
     */
    public boolean isSimulationActive() {
        return simulationActive;
    }

    /**
     * Metoda pozwala ustawić, czy symulacja jest w tym momencie aktywna.
     * @param simulationActive (<b>boolean</b>) wartość aktywności symulacji.
     */
    public void setSimulationActive(boolean simulationActive) {
        this.simulationActive = simulationActive;
        petriNet.setSimulationActive(simulationActive);
    }

    // Porównanie tylko na granicy Stop → Start. Samo otwarcie managera, zapis do
    // tabeli, zmiana położenia węzła itp. nie unieważniają trwającej produkcji.
    private record PlaceState(PlaceXTPN place, boolean gamma, double min, double max, int count,
                              List<Double> ages) {}
    private record ReturnState(PlaceXTPN place, int count, List<Double> ages) {}
    private record FunctionState(Arc arc, String formula, boolean enabled) {}
    private record TransitionState(TransitionXTPN transition, boolean alpha, boolean beta,
                                   double aL, double aU, double bL, double bU, boolean immediate,
                                   boolean massAction, boolean knockedOut, boolean functional,
                                   List<FunctionState> functions, boolean active, boolean producing,
                                   double tauA, double tauB, double u, double w, List<ReturnState> returns) {}
    private record ArcState(Arc arc, Node from, Node to, TypeOfArc type, int weight) {}
    private record Options(boolean keepAge, boolean keepToken, boolean massAction, int generator, double accuracy) {}
    private record StoppedRun(Options options, List<PlaceState> places, List<TransitionState> transitions,
                              List<ArcState> arcs) {}
    private StoppedRun stoppedRun;
    private Options runOptions;

    private Options options() {
        var settings = overlord.getSettingsManager();
        return new Options("1".equals(settings.getValue("simXTPNreadArcTokens")),
                "1".equals(settings.getValue("simXTPNreadArcDoNotTakeTokens")),
                "1".equals(settings.getValue("simXTPNmassAction")),
                sg.getGeneratorType(), sg.getCalculationsAccuracy());
    }

    private StoppedRun snapshot(Options options) {
        var places = new ArrayList<PlaceState>();
        for (Place place : petriNet.getPlaces()) {
            var p = (PlaceXTPN) place;
            places.add(new PlaceState(p, p.isGammaModeActive(), p.getGammaMinValue(), p.getGammaMaxValue(),
                    p.getTokensNumber(), p.copyMultiset()));
        }
        var transitions = new ArrayList<TransitionState>();
        for (Transition transition : petriNet.getTransitions()) {
            var t = (TransitionXTPN) transition;
            var returns = new ArrayList<ReturnState>();
            for (var r : t.readArcReturnVector)
                returns.add(new ReturnState(r.placeBack, r.tokensBack, new ArrayList<>(r.multisetBack)));
            var functions = new ArrayList<FunctionState>();
            if (t.fpnExtension.isFunctional())
                for (var f : t.fpnExtension.accessFunctionsList())
                    functions.add(new FunctionState(f.arc, f.simpleExpression, f.enabled));
            transitions.add(new TransitionState(t, t.isAlphaModeActive(), t.isBetaModeActive(),
                    t.getAlphaMinValue(), t.getAlphaMaxValue(), t.getBetaMinValue(), t.getBetaMaxValue(),
                    t.isImmediateXTPN(), t.isMassActionKineticsActiveXTPN(), t.isKnockedOut(),
                    t.fpnExtension.isFunctional(), functions, t.isActivated_xTPN(), t.isProducing_xTPN(),
                    t.getTauAlphaValue(), t.getTauBetaValue(), t.getTimerAlfaValue(), t.getTimerBetaValue(), returns));
        }
        var arcs = new ArrayList<ArcState>();
        for (Arc a : petriNet.getArcs())
            arcs.add(new ArcState(a, a.getStartNode(), a.getEndNode(), a.getArcType(), a.getWeight()));
        return new StoppedRun(options, places, transitions, arcs);
    }

    private void clearPhases() {
        consumingTokensTransitionsXTPN.clear();
        consumingTokensTransitionsClassical.clear();
        producingTokensTransitionsAll.clear();
        transitionsAfterSubtracting = null;
        nextXTPNsteps = new ArrayList<>();
        infoNode = null;
    }

    private void clearAnimation(boolean reset) {
        for (Transition t : petriNet.getTransitions()) {
            if (t instanceof TransitionXTPN xt) {
                xt.setLaunching(false);
                if (reset)
                    xt.resetTimeVariables_xTPN();
            }
        }
        for (Arc arc : petriNet.getArcs()) {
            if (arc.getStartNode() == null || arc.getEndNode() == null)
                continue;
            arc.setTransportingTokens(false);
            arc.setSimulationForwardDirection(true);
            if (reset) {
                arc.arcXTPNbox.setXTPNactStatus(false);
                arc.arcXTPNbox.setXTPNprodStatus(false);
            }
        }
    }

    private void showCounters(double delta) {
        if (overlord.getWorkspace() == null || overlord.getWorkspace().getProject() != petriNet
                || overlord.simSettings == null)
            return;
        overlord.simSettings.currentStep = stepCounter;
        overlord.simSettings.currentTime = simTotalTime;
        var box = overlord.getSimulatorBox();
        if (overlord.io != null && box != null && box.getCurrentDockWindow() != null
                && box.getCurrentDockWindow().stepLabelXTPN != null)
            overlord.io.updateTimeStep(true, stepCounter, simTotalTime, delta);
    }

    /** Kasuje przebieg, nie podmienia M i nie wyznacza kroku (zwłaszcza na granicy γU). */
    public void resetSimulator() {
        if (diagnosticRun != null) finishDiagnostics("reset");
        if (timer != null)
            timer.stop();
        timer = null;
        stoppedRun = null;
        runOptions = null;
        previousSimStatusXTPN = SimulatorModeXTPN.STOPPED;
        setSimulatorStatus(SimulatorModeXTPN.STOPPED);
        if (simulationActive)
            setSimulationActive(false);
        stepCounter = 0;
        simTotalTime = 0.0;
        clearPhases();
        engineXTPN.resetStep();
        if (petriNet.hasNonXTPNnodes())
            return;
        for (Place p : petriNet.getPlaces())
            p.freeReservedTokens();
        clearAnimation(true);
        if (petriNet.checkIfXTPNpresent() || petriNet.getProjectType() == PetriNet.GlobalNetType.XTPN)
            showCounters(0);
    }

    /** Start z rysunku albo wznowienie niezmienionego, zatrzymanego przebiegu. */
    public void startSimulation(SimulatorModeXTPN simulatorMode) {
        if ((simulatorMode != SimulatorModeXTPN.XTPNLOOP && simulatorMode != SimulatorModeXTPN.SINGLE_STEP)
                || simulatorStatusXTPN != SimulatorModeXTPN.STOPPED
                || !StateAccess.allow(petriNet, true, null))
            return;

        sg = overlord.simSettings;
        var options = options();
        var places = petriNet.getPlaces();
        if (petriNet.getTransitions().stream().anyMatch(t -> t.fpnExtension.isFunctional())) {
            HolmesNotepad notepad = new HolmesNotepad(640, 480);
            if (FunctionsTools.validateFunctionNet(notepad, places))
                notepad.setVisible(true);
            else
                notepad.dispose();
        }
        boolean resume = stoppedRun != null && stoppedRun.equals(snapshot(options));
        if (!resume) {
            String problem = petriNet.accessStatesManager().captureProblem(true);
            if (!problem.isEmpty()) {
                StateAccess.showProblem(null, problem);
                return;
            }
            resetSimulator();
        }
        startCounter = stepCounter;
        diagnosticRun = DiagnosticLog.start("sim.graph.xTPN", "source=Net mode=" + simulatorMode
                + " resume=" + resume + " counter=" + stepCounter + " time=" + simTotalTime
                + " generator=" + options.generator() + " accuracy=" + options.accuracy()
                + " keepAge=" + options.keepAge() + " keepToken=" + options.keepToken()
                + " massAction=" + options.massAction());
        try {
            startGraphicalRun(simulatorMode, resume, options, places);
        } catch (RuntimeException | Error failure) {
            diagnosticRun.fail(failure);
            throw failure;
        }
    }

    private void startGraphicalRun(SimulatorModeXTPN simulatorMode, boolean resume,
                                   Options options, ArrayList<Place> places) {
        if (!resume) {
            engineXTPN.setEngine(SimulatorGlobals.SimNetType.XTPN,
                    convertTransitionsToXTPN(petriNet.getTransitions()), convertPlacesToXTPN(places));
            engineXTPN.setGraphicalSimulation(true);
        } else {
            // Inne narzędzia korzystają ze wspólnych ustawień. Zachowaj generator,
            // liczniki, tau i zwroty READARC z poprzedniego kroku.
            sg.setXTPNreadArcPreserveTokensLifetime(options.keepAge());
            sg.setXTPNreadArcDontTakeTokens(options.keepToken());
            showCounters(0);
        }
        runOptions = options;
        stoppedRun = null;
        setSimulatorStatus(simulatorMode);
        setSimulationActive(true);
        overlord.getSimulatorBox().getCurrentDockWindow().allowOnlySimulationDisruptButtonsXTPN();
        setTimer(new Timer(getDelay(), new StepLoopPerformerXTPN(simulatorMode == SimulatorModeXTPN.XTPNLOOP)));
        timer.start();
    }

    /**
     * Zwraca rodzaj ustawionej sieci do symulacji.
     * @return (<b>NetType</b>) BASIC, TIME, HYBRID, COLOR, XTPN, XTPNfunc, XTPNext, XTPNext_func
     */
    public SimulatorGlobals.SimNetType getSimNetType() {
        return netSimTypeXTPN;
    }

    /**
     * Metoda zatrzymuje symulację po zakończeniu aktualnego kroku (gdy zostaną odpalone
     * wszystkie odpalane w tym momencie tranzycje).
     */
    public void stop() {
        if (timer == null || simulatorStatusXTPN == SimulatorModeXTPN.STOPPED)
            return;
        var performer = (SimulationPerformer) timer.getActionListeners()[0];
        if (performer.newStateChangeStarts) {
            stopSimulation("user");
            return;
        }
        performer.scheduleStop();
        if (simulatorStatusXTPN == SimulatorModeXTPN.PAUSED)
            unpauseSimulation();
    }

    /**
     * Jeśli aktualnie trwa symulacja, metoda ta przerwie ją natychmiast, i zablokuje wszystkie
     * inne funkcje w symulatorze, poza opcją uruchomienia tej metody. Jeśli symulacja została
     * już zatrzymana tą metodą, ponowne jej wywołanie spowoduje kontynuowanie jej od momentu, w
     * którym została przerwana.
     */
    public void pause() {
        if (timer != null && ((SimulationPerformer) timer.getActionListeners()[0]).scheduledStop)
            return;
        if (simulatorStatusXTPN != SimulatorModeXTPN.PAUSED && simulatorStatusXTPN != SimulatorModeXTPN.STOPPED) {
            pauseSimulation();
        } else if (getsimulatorStatusXTPN() == SimulatorModeXTPN.PAUSED) {
            unpauseSimulation();
        } else if (getsimulatorStatusXTPN() == SimulatorModeXTPN.STOPPED) {
            JOptionPane.showMessageDialog(null,
                    lang.getText("GSXTPN_entry001"), lang.getText("GSXTPN_entry001t"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void finishDiagnostics(String reason) {
        if (diagnosticRun == null) return;
        String details = "reason=" + reason + " steps=" + (stepCounter - startCounter)
                + " counter=" + stepCounter + " time=" + simTotalTime;
        if (reason.equals("user") || reason.equals("reset")) diagnosticRun.stop(details);
        else diagnosticRun.success(details);
        diagnosticRun = null;
    }

    /**
     * Metoda uruchamiana przez klasy pomocniczne dziedziczące z SimulationPerformer, odpowiedzialna
     * za zatrzymanie symulacji.
     */
    private void stopSimulation(String reason) {
        timer.stop();
        timer = null;
        clearPhases();
        clearAnimation(false);
        stoppedRun = snapshot(runOptions);
        setSimulatorStatus(SimulatorModeXTPN.STOPPED);
        setSimulationActive(false);
        overlord.getSimulatorBox().getCurrentDockWindow().allowOnlySimulationInitiateButtonsXTPN();
        StateAccess.refreshXTPNPlace(petriNet);
        petriNet.repaintAllGraphPanels();
        finishDiagnostics(reason);
    }

    /**
     * Metoda uruchamiana przez klasy pomocniczne dziedziczące z SimulationPerformer, odpowiedzialna
     * za pauzowanie symulacji.
     */
    private void pauseSimulation() {
        overlord.getSimulatorBox().getCurrentDockWindow().allowOnlyUnpauseButtonXTPN();
        timer.stop();
        previousSimStatusXTPN = simulatorStatusXTPN;
        setSimulatorStatus(SimulatorModeXTPN.PAUSED);

       // nsl.logSimPause(true);
    }

    /**
     * Metoda uruchamiana przez klasy pomocniczne dziedziczące z SimulationPerformer, odpowiedzialna
     * za ponowne uruchomienie (po pauzie) symulacji.
     */
    private void unpauseSimulation() {
        overlord.getSimulatorBox().getCurrentDockWindow().allowOnlySimulationDisruptButtonsXTPN();
        if (previousSimStatusXTPN != SimulatorModeXTPN.STOPPED) {
            timer.start();
            setSimulatorStatus(previousSimStatusXTPN);
        }

       // nsl.logSimPause(false);
    }

    /**
     * Metoda pozwala pobrać zegar odpowiadający za wątek symulacji.
     * @return Timer - zegar odpowiadający za wątek symulacji
     */
    public Timer getTimer() {
        return timer;
    }

    /**
     * Metoda pozwalająca ustawić nowy zegar dla wątku symulacji.
     * @param timer Timer - zegar
     */
    private void setTimer(Timer timer) {
        this.timer = timer;
    }

    /**
     * Metoda pozwala pobrać interwał czasowy pomiędzy kolejnymi krokami symulacji.
     * @return Integer - interwał czasowy pomiędzy kolejnymi krokami symulacji wyrażony w milisekundach
     */
    public int getDelay() {
        return delay;
    }

    /**
     * Metoda pozwala ustawić interwał czasowy pomiędzy kolejnymi krokami symulacji.
     * @param delay Integer - interwał czasowy pomiędzy kolejnymi krokami symulacji wyrażony w milisekundach
     */
    public void setDelay(Integer delay) {
        if (timer != null)
            timer.setDelay(delay);
        this.delay = delay;
    }

    /**
     * Metoda pozwala pobrać aktualny tryb pracy symulatora XTPN.
     * @return (<b>SimulatorModeXTPN</b>) tryb pracy symulatora XTPN.
     */
    public SimulatorModeXTPN getsimulatorStatusXTPN() {
        return simulatorStatusXTPN;
    }

    /**
     * Metoda ustawiająca nowy tryb pracy dla symulatora XTPN.
     * @param mode (<b>SimulatorModeXTPN</b>) tryb pracy symulatora XTPN.
     */
    private void setSimulatorStatus(SimulatorModeXTPN mode) {
        this.simulatorStatusXTPN = mode;
    }

    /**
     * Metoda zwraca wartość aktualnego kroku symulacji (numer, tj. czas).
     * @return (<b>long</b>) - nr kroku symulacji
     */
    public long getStepsCounterXTPN() {
        return stepCounter;
    }

    public double getTimeCounterXTPN() {
        return simTotalTime;
    }

    // ================================================================================
    // Simulation task performer class
    // ================================================================================

    /**
     * Po tej klasie dziedziczy szereg klas implementujących konkretne tryby pracy symulatora.
     * Metoda actionPerformed() jest wykonywana w każdym kroku symulacji przez timer obiektu
     * GraphicalSimulator.
     */
    private class SimulationPerformer implements ActionListener {
        protected int repaintSteps = overlord.simSettings.getTransitionGraphicDelay(); // licznik kroków graficznych
        protected boolean newStateChangeStarts = true;
        protected boolean subtractPhase = false; // true - subtract, false - add
        protected boolean addPhase = false;
        protected boolean scheduledStop = false;

        /**
         * Metoda aktualizuje wyświetlanie graficznej części symulacji po wykonaniu każdego kroku.
         */
        protected void initiateTokensMoveGraphics() {
            petriNet.incrementGraphicalSimulationStep();
        }

        /**
         * Metoda inicjuje zatrzymanie symulacji po zakończeniu aktualnego kroku. Wywoływana przez przycisk w oknie
         * symulatora, ale pośrednio - poprzez metodę stop() w ramach action listener. Tak, też tego nie ogarniam,
         * jak do tego doszło, nie wiem. Albo i wiem, ale winny jest poza zasięgiem.
         */
        public void scheduleStop() {
            scheduledStop = true;
        }

        /**
         * Metoda natychmiast zatrzymuje symulację. Wywoływana na początku głównej metody działającej
         * w wątku ( actionPerformed(ActionEvent event) ), po tym jak coś ustawiło zmienną scheduledStop
         * na true. Na przykład przycisk okna interfejsu.
         */
        public void executeScheduledStop() {
            stopSimulation("user");
            scheduledStop = false;
        }

        /**
         * Metoda faktycznie wykonywana jako każdy kolejny krok przez symulator.
         * Szkielet oferowany przez StepPerformer automatycznie aktualizuje graficzną
         * część symulacji na początku każdego kroku.
         * @param event ActionEvent - zdarzenie, które spowodowało wykonanie metody
         */
        @Override public final void actionPerformed(ActionEvent event) {
            try {
                performTick(event);
            } catch (RuntimeException | Error failure) {
                if (diagnosticRun != null) diagnosticRun.fail(failure);
                throw failure;
            }
        }

        protected void performTick(ActionEvent event) {
            petriNet.incrementGraphicalSimulationStep();
        }
    }

    private ArrayList<TransitionXTPN> convertTransitionsToXTPN(ArrayList<Transition> transitionsVector) {
        ArrayList<TransitionXTPN> transitions = new ArrayList<>();
        for(Transition trans : transitionsVector) {
            if( !(trans instanceof TransitionXTPN)) {
                transitions.clear();
                overlord.log(lang.getText("LOGentry00397"), "error", true);
                return transitions;
            }
            transitions.add( (TransitionXTPN) trans);
        }
        return transitions;
    }

    private ArrayList<PlaceXTPN> convertPlacesToXTPN(ArrayList<Place> placesVector) {
        ArrayList<PlaceXTPN> places = new ArrayList<>();
        for(Place place : placesVector) {
            if( !(place instanceof PlaceXTPN)) {
                places.clear();
                overlord.log(lang.getText("LOGentry00398"), "error", true);
                return places;
            }
            places.add( (PlaceXTPN) place);
        }
        return places;
    }
    
    //************************************************************************************************
    //************************************************************************************************
    //******************************************            ******************************************
    //****************************************** EngineCore ******************************************
    //******************************************            ******************************************
    //************************************************************************************************
    //************************************************************************************************

    /**
     *  Główna podklasa symulacji. Bo tak.
     */
    private class StepLoopPerformerXTPN extends SimulationPerformer {
        private boolean loop;

        /**
         * Konstruktor bezparametrowy obiektu klasy StepPerformer
         */
        public StepLoopPerformerXTPN() {
            loop = false;
        }

        /**
         * Konstruktor obiektu klasy StepPerformer
         * @param looping (<b>boolean</b>)  true, jeśli działanie ciągłe, false jeśli tylko jeden stan na raz.
         */
        public StepLoopPerformerXTPN(boolean looping) {
            loop = looping;
        }

        /**
         * Metoda wykonywana jako kolejny krok przez symulator. Straszy.
         * @param event (<b>ActionEvent</b>) zdarzenie, które spowodowało wykonanie metody. Nie ma przypadków. Są tylko znaki.
         */
        @Override protected void performTick(ActionEvent event) {
            if (timer == null || event.getSource() != timer || simulatorStatusXTPN == SimulatorModeXTPN.PAUSED)
                return;
            int DEFAULT_COUNTER = overlord.simSettings.getTransitionGraphicDelay(); //def: 25

            //TUTAJ USTALENIE JAK WYGLĄDA AKTUALNY STAN, I O ILE CZASU IDZIEMY DO PRZODU Z SYMULACJĄ
            if(newStateChangeStarts) { //nowy krok symulacji
                if (scheduledStop) { // jeśli symulacja ma się zatrzymać, np. bo przycisk
                    executeScheduledStop(); // egzorcyzmuj symulator
                    return;
                }
                nextXTPNsteps = engineXTPN.nextStep();

                //azali, czy jestże coś do rozp... uruchomienia:
                infoNode = nextXTPNsteps.get(6).get(0); //7-ta lista, pierwszy obiekt (8 wrota...)
                if(infoNode.changeType == 0) {
                    engineXTPN.resetStep();
                    stopSimulation("deadlock");
                    JOptionPane.showMessageDialog(null, lang.getText("GSXTPN_entry002"),
                            lang.getText("GSXTPN_entry002t"), JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                //TUTAJ NASTĘPUJE UPDATE STANU O WYLICZONĄ WCZEŚNIEJ WARTOŚĆ +TAU (infoNode.timeToChange)
                //teraz trzeba uaktualnić stan sieci (poza usunięciem tokenów starych, to na samym końcu,
                //może coś je zje przedtem:
                engineXTPN.updateNetTime(infoNode.timeToChange);

                //aktualizacja czasu i kroku symulacji, wyświetlanie w oknie symulatora:
                stepCounter++;
                simTotalTime += infoNode.timeToChange;
                showCounters(infoNode.timeToChange);

                //tutaj przygotowujemy wektory tranzycji które zabiorą tokeny (dwa, na razie klasyczne w drugiej
                //kolejności po XTPN), oraz wspólny wektor tranzycji, które później wyprodukują tokeny.
                consumingTokensTransitionsXTPN = engineXTPN.returnConsumingTransXTPNVector(nextXTPNsteps);
                consumingTokensTransitionsClassical = engineXTPN.returnConsumingTransClassicalVector(nextXTPNsteps);
                producingTokensTransitionsAll = engineXTPN.returnProducingTransVector(nextXTPNsteps);

                newStateChangeStarts = false;
                repaintSteps = 0;
                if(!consumingTokensTransitionsXTPN.isEmpty() || !consumingTokensTransitionsClassical.isEmpty()) {
                    //faza zabierana tokenów, czyli uruchamianie tranzycji gdy timeAlfa = tauAlfa
                    subtractPhase = true;
                } else if(!producingTokensTransitionsAll.isEmpty()) { //tylko produkcja tokenów
                    addPhase = true;
                } else { //tylko upływ czasu, co już miało miejsce
                    endThisSimulationStep();
                }
                petriNet.repaintAllGraphPanels();
            }

            //GRAFIKA
            //tutaj faza zabierania tokenów:
            if(subtractPhase) {
                if(repaintSteps == 0) {
                    transitionsAfterSubtracting = prepareSubtractPhaseGraphics();
                }

                if(repaintSteps < DEFAULT_COUNTER) {
                    repaintSteps++;
                    initiateTokensMoveGraphics();
                } else { //zakończenie fazy zabierania tokenów
                    engineXTPN.endSubtractPhase(transitionsAfterSubtracting);

                    subtractPhase = false;
                    repaintSteps = 0;
                    if(!producingTokensTransitionsAll.isEmpty()) { //jeszcze produkcja
                        addPhase = true;
                    } else { //tylko upływ czasu?
                        endThisSimulationStep();
                    }
                }
            }
            if(addPhase) {
                if(repaintSteps == 0) {
                    prepareProductionPhaseGraphics();
                }
                if(repaintSteps < DEFAULT_COUNTER) {
                    repaintSteps++;
                    initiateTokensMoveGraphics();
                } else { //zakończenie fazy produkcji tokenów
                    engineXTPN.endProductionPhase(producingTokensTransitionsAll);
                    addPhase = false;
                    repaintSteps = 0;
                    endThisSimulationStep();
                }
            }
        }

        /**
         * Metoda kończąca aktualny krok symulacji, gdy już wszystko się wykonało co miało.
         */
        private void endThisSimulationStep() {
            newStateChangeStarts = true;
            clearPhases();
            if (!loop || scheduledStop)
                stopSimulation(scheduledStop ? "user" : "step");
        }

        /**
         * Metoda uruchamia fazę odejmowania tokenów z miejsc wejściowych tranzycji XTPN oraz osobno zwykłych.
         * [2022-07-15] Na razie osobno, czyli priorytet mają XTPN nad klasycznymi.
         * @return (<b>ArrayList[ArrayList[TransitionXTPN]]</b>) trzy listy: uruchomione XTPN, klasyczne i odrzucone
         */
        public ArrayList<ArrayList<TransitionXTPN>> prepareSubtractPhaseGraphics() {
            return engineXTPN.consumeTokensSubphase(consumingTokensTransitionsXTPN,
                    consumingTokensTransitionsClassical, producingTokensTransitionsAll, infoNode.timeToChange);
        }

        /**
         * Metoda uruchamia fazę wizualizacji dodawania tokenów do miejsc wyjściowych odpalonych tranzycji
         * (lub wejściowych, dla trybu cofania).
         */
        public void prepareProductionPhaseGraphics() {
            ArrayList<Arc> arcs;
            for (TransitionXTPN tran : producingTokensTransitionsAll) {
                tran.setLaunching(true);
                arcs = tran.getOutputArcs();

                for (Arc arc : arcs) { //read arc...
                    if(arc.getArcType() == TypeOfArc.INHIBITOR )
                        continue;
                    if(arc.getArcType() == TypeOfArc.READARC && sg.isXTPNreadArcDontTakeTokens())  {
                        continue; //tylko jeżeli w ogóle nie pobieramy tokenów z miejsc, to i ich nie zwracamy...
                    }

                    arc.setSimulationForwardDirection(true);
                    arc.setTransportingTokens(true);

                    arc.arcXTPNbox.setXTPNprodStatus(true); //ustaw produkcję tokenów na łuku (kolor)
                }
            }
        }
    }
}
















        /*
        private void testDzialaniaSymulacji() { //for training purposes only, if u dont know how simulator works
            int DEFAULT_COUNTER = overlord.simSettings.getTransDelay(); //def: 25
            if (scheduledStop) { // jeśli symulacja ma się zatrzymać
                executeScheduledStop();
            }

            if (!isPossibleStep()) {
                setSimulationActive(false);
                stopSimulation();
                JOptionPane.showMessageDialog(null, "Simulation stopped, no active transitions.",
                        "Simulation stopped", JOptionPane.INFORMATION_MESSAGE);
            }

            if(!timePassPhase && !subtractPhase && !addPhase
                    && !finishedAddPhase) {
                timePassPhase = true;
                repaintSteps = 0;
            }

            if(timePassPhase) {
                if(repaintSteps >= DEFAULT_COUNTER) {
                    repaintSteps = 0;
                    timePassPhase = false;
                    subtractPhase = true;
                } else {
                    repaintSteps++;
                    overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("Time pass...");
                    consumingTokensTransitionsXTPN = engineXTPN.getTransLaunchList(false);
                    for(Transition t : consumingTokensTransitionsXTPN) {
                        t.setInvisibility(false);
                        t.setLaunching(true);
                        ArrayList<Arc> arcs = t.getInArcs();

                        // odejmij odpowiednią liczbę tokenów:
                        for (Arc arc : arcs) {
                            arc.setSimulationForwardDirection(true);
                            arc.setTransportingTokens(true);
                        }
                    }
                    petriNet.repaintAllGraphPanels();
                }
            }

            if(subtractPhase) {
                if(repaintSteps >= DEFAULT_COUNTER) {
                    repaintSteps = 0;
                    subtractPhase = false;
                    addPhase = true;
                } else {
                    repaintSteps++;
                    overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("Activated...");
                    consumingTokensTransitionsXTPN = engineXTPN.getTransLaunchList(false);
                    for(Transition t : consumingTokensTransitionsXTPN) {
                        t.setLaunching(false);
                        t.setGlowedINV(true, repaintSteps);
                        ArrayList<Arc> arcs = t.getInArcs();
                        // odejmij odpowiednią liczbę tokenów:
                        for (Arc arc : arcs) {
                            arc.setSimulationForwardDirection(true);
                            arc.setTransportingTokens(false);
                        }
                    }
                    petriNet.repaintAllGraphPanels();
                }
            }

            if(addPhase) {
                if(repaintSteps >= DEFAULT_COUNTER) {
                    repaintSteps = 0;
                    addPhase = false;
                    finishedAddPhase = true;
                } else {
                    repaintSteps++;
                    overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("Producing...");
                    consumingTokensTransitionsXTPN = engineXTPN.getTransLaunchList(false);
                    for(Transition t : consumingTokensTransitionsXTPN) {
                        t.setFunctional(true);
                        t.setGlowedINV(false, repaintSteps);
                    }
                    petriNet.repaintAllGraphPanels();
                }
            }

            if(finishedAddPhase) {
                if(repaintSteps >= DEFAULT_COUNTER) {
                    repaintSteps = 0;
                    finishedAddPhase = false;
                } else {
                    repaintSteps++;
                    overlord.getSimulatorBox().getCurrentDockWindow().timeStepLabelValue.setText("Produced...");
                    consumingTokensTransitionsXTPN = engineXTPN.getTransLaunchList(false);
                    for(Transition t : consumingTokensTransitionsXTPN) {
                        t.setFunctional(false);
                        t.setInvisibility(true);
                    }
                    petriNet.repaintAllGraphPanels();
                }
            }
        }
        */