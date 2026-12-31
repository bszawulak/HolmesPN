package holmes.petrinet.simulators.xtpn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.elements.*;
import holmes.petrinet.functions.FunctionsTools;
import holmes.petrinet.simulators.*;

/**
 * Silnik symulatora XTPN. Wyobraźmy sobie sieć XTPN. Każda tranzycja ma wartości Alfa (TPN) oraz Beta (DPN), a każde
 * miejsce ma zakres Gamma. A teraz kombinujemy. Są tranzycje, które nie mają Alfy - to tranzycje DPN. Są też w modelu
 * tranzycje, które nie mają Bety - to czyste tranzycje TPN. Są miejsca bez wartości Gamma - miejsca klasyczne. Oraz
 * tranzycje bez Alfa i Beta - tranzycje klasyczne. Te ostatnie moga być typu 'immediate' - natychmiastowe, uruchamiają
 * się kiedy tylko mogą. Sieć XTPN jest symulowana po przeskokach czasu tau. Gdyby tranzycja klasyczna natychmiastowa
 * mogła faktycznie z tau=0 się uruchamiać, sieć nie robiła by nic innego i również NIC innego by w niej nie drgnęło nawet.
 * Wspominałem o łukach odczytu? Mogą być. Łuki hamujące? Też. A teraz czytelniku wyobraź sobie jeden model, który ma
 * miejsca i tranzycje i łuki tutaj opisane: tranzycje klasyczne natychmiastowe lub nie, tranzycje TPN, DPN, XTPN, miejsca
 * czasowe i klasyczne. To właśnie robi ten symulator. Chociaż nie do końca. On przeprowadza najważniejsze obliczenia,
 * a decyzje o przebiegu animacji zapadają w GraphicalSimulatorXTPN->StepLoopPerformerXTPN.actionPerformed().
 * Z resztą nieważne. Chyba wystarczająco nakreśliłem poziom zaawansowania poniższego kodu.
 */
public class SimulatorEngineXTPN implements IEngineXTPN {
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private SimulatorGlobals sg;
    private SimulatorGlobals.SimNetType netSimTypeXTPN = SimulatorGlobals.SimNetType.XTPN;
    private ArrayList<TransitionXTPN> transitions;
    private ArrayList<PlaceXTPN> places;
    private IRandomGenerator generator;
    private boolean graphicalSimulation = false;

    private boolean globalMAK = false; //mass action kinetics
    public void setGraphicalSimulation(boolean status) {
        this.graphicalSimulation = status;
    }

    /**
     * Klasa kontener, informacje o następnej zmianie stanu sieci XTPN.
     */
    public static class NextXTPNstep {
        Node nodeTP;
        double timeToChange;

        /**
         * 0 - timeToMature, 1 - timeToDie, 2 - transProdStarts, 3 - transProdEnds; 4 - classical transition<br>
         * <b>W przypadku InfoNode: liczba obiektów NextXTPNstep w arraylistach.</b>
         */
        int changeType;

        public NextXTPNstep(Node n, double tau, int change) {
            nodeTP = n;
            timeToChange = tau;
            changeType = change;
        }
    }

    /**
     * Konstruktor obiektu klasy SimulatorXTPN.
     */
    public SimulatorEngineXTPN() {
        generator = new StandardRandom(System.currentTimeMillis());
        this.sg = overlord.simSettings;
        globalMAK = overlord.getSettingsManager().getValue("simXTPNmassAction").equals("1");

        transitions = new ArrayList<>();
        places = new ArrayList<>();
    }

    /**
     * Ustawianie podstawowych parametrów silnika symulatora XTPN.
     * @param simulationType (<b>NetType</b>) - rodzaj symulowanej sieci (XTPN domyślnie).
     * @param transitions (<b>ArrayList[TransitionXTPN]</b>) - wektor tranzycji XTPN.
     * @param places (<b>ArrayList[PlaceXTPN]</b>) - wektor miejsc XTPN.
     */
    public void setEngine(SimulatorGlobals.SimNetType simulationType, ArrayList<TransitionXTPN> transitions
            , ArrayList<PlaceXTPN> places) {
        setEngine(simulationType, transitions, places, overlord.simSettings);
    }

    // State i QuickSim przekazują własne opcje. Nie zmieniamy konfiguracji zatrzymanego Graphical.
    void setEngine(SimulatorGlobals.SimNetType simulationType, ArrayList<TransitionXTPN> transitions,
                   ArrayList<PlaceXTPN> places, SimulatorGlobals settings) {
        this.netSimTypeXTPN = simulationType;
        this.sg = settings;
        this.transitions = transitions;
        this.places = places;
        resetStep();

        globalMAK = overlord.getSettingsManager().getValue("simXTPNmassAction").equals("1");

        boolean readArcPreserveTime = overlord.getSettingsManager().getValue("simXTPNreadArcTokens").equals("1");
        sg.setXTPNreadArcPreserveTokensLifetime(readArcPreserveTime);
        boolean readArcDontTakeTokens = overlord.getSettingsManager().getValue("simXTPNreadArcDoNotTakeTokens").equals("1");
        sg.setXTPNreadArcDontTakeTokens(readArcDontTakeTokens);

        if(sg.getGeneratorType() == 1) {
            this.generator = new HighQualityRandom(System.currentTimeMillis());
        } else {
            this.generator = new StandardRandom(System.currentTimeMillis());
        }
    }

    /**
     * Ustawia typ symulacji
     * @param simulationType (<b>SimulatorGlobals.SimNetType</b>) BASIC, TIME, HYBRID, COLOR, XTPN, XTPNfunc, XTPNext, XTPNext_func
     */
    @Override
    public void setNetSimType(SimulatorGlobals.SimNetType simulationType) {
        if(simulationType == SimulatorGlobals.SimNetType.XTPN
                || simulationType == SimulatorGlobals.SimNetType.XTPNfunc
                || simulationType == SimulatorGlobals.SimNetType.XTPNext
                || simulationType == SimulatorGlobals.SimNetType.XTPNext_func) {
            this.netSimTypeXTPN = simulationType;
        } else {
            overlord.log(lang.getText("LOGentry00399")+" "+simulationType, "error", true);
            //this.netSimTypeXTPN = SimulatorGlobals.SimNetType.XTPN;
        }
    }

    /*
     * Plan jest ważny do updateNetTime(). State może go wcześniej obejrzeć, żeby sprawdzić
     * horyzont symulacji. Nie wolno wtedy po raz drugi losować limitów ani powtarzać exp.
     * Po każdym powtórzeniu zapominamy również o niewykonanym planie.
     */
    private ArrayList<ArrayList<NextXTPNstep>> plan = null;
    private final IdentityHashMap<TransitionXTPN, Integer> makBeforeTake = new IdentityHashMap<>();
    private final IdentityHashMap<TransitionXTPN, Boolean> activeBeforeStep = new IdentityHashMap<>();
    private boolean boundaryStep;
    private int zeroSteps;

    void resetStep() {
        plan = null;
        makBeforeTake.clear();
        activeBeforeStep.clear();
        boundaryStep = false;
        zeroSteps = 0;
    }

    /** Jedno miejsce przygotowania kroku dla State i dla Graphical. */
    ArrayList<ArrayList<NextXTPNstep>> nextStep() {
        if(plan == null) {
            ArrayList<NextXTPNstep> classicalInputTransitions = revalidateNetState();
            plan = computeNextState();
            plan.set(4, classicalInputTransitions);
            plan.get(6).get(0).changeType += classicalInputTransitions.size();
        }
        return plan;
    }

    boolean wasActiveDuringStep(TransitionXTPN transition) {
        return activeBeforeStep.containsKey(transition);
    }

    private boolean sameTime(double a, double b) {
        return a == b || Math.abs(a - b) < sg.getCalculationsAccuracy();
    }

    private boolean atBoundary(PlaceXTPN place, double age) {
        double max = place.getGammaMaxValue();
        return age >= max || (age > 0 && sameTime(age, max));
    }

    /*
     * Są trzy różne chwile, w których warto zajrzeć do multizbioru:
     * 1. doszliśmy do gammaMax. Token wciąż jest w miejscu, C3 może go pobrać,
     * 2. wykonujemy zmiany w TEJ SAMEJ chwili (np. koniec beta i start z alfa = 0),
     * 3. chcemy iść dalej w czasie. Dopiero teraz usuwamy to, czego nikt nie pobrał.
     * Przykład E4: w chwili 6 trzeba zauważyć utratę aktywności, zanim w 7 dojrzeje
     * młodszy token. Z kolei przy nakładających się przedziałach (E4P) nic nie zerujemy.
     */
    public ArrayList<NextXTPNstep> revalidateNetState() {
        boundaryStep = false;
        boolean boundary = false;
        for(PlaceXTPN place : places) {
            if(!place.isGammaModeActive() || place.accessMultiset().isEmpty())
                continue;
            // Przy odczycie projektu kolejność tokenów mogła być dowolna. FIFO wymaga
            // najstarszego tokenu na początku. W typowej sytuacji sortowanie jest zbędne.
            ArrayList<Double> ages = place.accessMultiset();
            for(int i=1; i<ages.size(); i++) {
                if(ages.get(i) > ages.get(i-1)) {
                    ages.sort(Collections.reverseOrder());
                    break;
                }
            }
            if(atBoundary(place, ages.get(0)))
                boundary = true;
        }

        ArrayList<NextXTPNstep> classicalInputOnes = checkActivation();
        if(!boundary)
            return classicalInputOnes;

        if(canUseBoundaryNow()) {
            boundaryStep = true; // nie wolno w tym kroku przesunąć czasu
            return classicalInputOnes;
        }

        // exp usuwa wszystkie pozostałe tokeny graniczne jednocześnie. W szczególności
        // nie sprawdzamy inhibitorów pomiędzy czyszczeniem kolejnych miejsc.
        for(PlaceXTPN place : places) {
            if(!place.isGammaModeActive())
                continue;
            ArrayList<Double> ages = place.accessMultiset();
            int removed = 0;
            while(removed < ages.size() && atBoundary(place, ages.get(removed)))
                removed++;
            if(removed > 0) {
                ages.subList(0, removed).clear();
                place.addTokensNumber(-removed);
            }
        }
        // E2: usunięcie może nie tylko wyłączyć tranzycję, ale też odblokować ją teraz.
        return checkActivation();
    }

    private boolean canUseBoundaryNow() {
        for(TransitionXTPN transition : transitions) {
            if(transition.isActivated_xTPN() || transition.isProducing_xTPN()) {
                if(timeLeft(transition) == 0)
                    return true;
            } else if(!transition.isAlphaModeActive() && !transition.isBetaModeActive()
                    && isEnabled(transition)) {
                // Klasyczna może zabrać token graniczny. Sam odczyt bez pobierania nie
                // może w nieskończoność odraczać exp. Inne klasyczne pozostają w kroku.
                for(Arc arc : transition.getInputArcs()) {
                    if(!takesTokens(arc))
                        continue;
                    if(arc.getArcType() == Arc.TypeOfArc.READARC && sg.isXTPNreadArcPreserveTokensLifetime())
                        continue; // wróciłby natychmiast w tym samym wieku
                    PlaceXTPN place = (PlaceXTPN) arc.getStartNode();
                    if(place.isGammaModeActive() && !place.accessMultiset().isEmpty()
                            && atBoundary(place, place.accessMultiset().get(0)))
                        return true;
                }
            }
        }
        return false;
    }

    /** Sprawdź również źródła. Wejściowa z knockout nie powinna produkować. */
    private ArrayList<NextXTPNstep> checkActivation() {
        ArrayList<NextXTPNstep> classicalInputOnes = new ArrayList<>();
        for(TransitionXTPN transition : transitions) {
            if(transition.isProducing_xTPN())
                continue; // produkcji nie przerywamy z powodu utraty tokenów na wejściu
            if(!isEnabled(transition)) {
                if(transition.isActivated_xTPN())
                    deactivate(transition);
                continue;
            }
            if(transition.isActivated_xTPN())
                continue; // aktywność trwa, więc nie losuj limitu od nowa!

            if(transition.isAlphaModeActive()) {
                double min = transition.getAlphaMinValue();
                double max = transition.getAlphaMaxValue();
                double rand = getSafeRandomValueXTPN(transition, min, max);
                // Alfa = 0 to normalny kandydat do pobrania w czasie 0. Przejście
                // od razu do beta pomijałoby pobranie tokenów i rozstrzyganie konfliktu.
                transition.setTauAlphaValue(rand);
                transition.setTimerAlfaValue(0.0);
                transition.setActivationStatusXTPN(true);
            } else if(transition.isBetaModeActive()) {
                double min = transition.getBetaMinValue();
                double max = transition.getBetaMaxValue();
                double rand = getSafeRandomValueXTPN(transition, min, max);
                transition.setTauBetaValue(rand);
                transition.setTimerBetaValue(0.0);

                // Czysta DPN. Pozostawiamy dotychczasowe późne pobranie tokenów.
                // Źródło nie ma czego pobierać, od początku jest w fazie produkcji.
                if(transition.isInputTransition())
                    transition.setProductionStatus_xTPN(true);
                else
                    transition.setActivationStatusXTPN(true);
            } else {
                if(transition.isInputTransition())
                    classicalInputOnes.add(new NextXTPNstep(transition, 0, 3));
                continue; // klasyczne są dodawane w computeNextState()
            }
            if(graphicalSimulation) {
                for(Arc arc : transition.getInputArcs())
                    arc.arcXTPNbox.setXTPNactStatus(true);
                if(!transition.isAlphaModeActive())
                    for(Arc arc : transition.getOutputArcs())
                        arc.arcXTPNbox.setXTPNprodStatus(true);
            }
        }
        return classicalInputOnes;
    }

    private void deactivate(TransitionXTPN transition) {
        transition.deactivateTransitionXTPN(graphicalSimulation);
        if(graphicalSimulation) {
            for(Arc arc : transition.getOutputArcs())
                arc.arcXTPNbox.setXTPNprodStatus(false);
        }
    }

    /*
     * Np. E3: po upływie czasu inhibitor już blokuje t. Za chwilę inna tranzycja
     * zabierze mu token. Jeżeli sprawdzimy aktywność dopiero po całym kroku, t
     * zachowa zegar, którego mieć już nie powinna. To samo może się zdarzyć
     * pomiędzy pobraniem i zwrotem tokenów. Tu kasujemy tylko UTRACONE aktywacje.
     */
    private void checkLostActivations() {
        for(TransitionXTPN transition : transitions) {
            if(transition.isActivated_xTPN() && !isEnabled(transition))
                deactivate(transition);
        }
    }

    private double timeLeft(TransitionXTPN transition) {
        if(transition.isActivated_xTPN() && transition.isAlphaModeActive())
            return Math.max(0, transition.getTauAlphaValue() - transition.getTimerAlfaValue());
        return Math.max(0, transition.getTauBetaValue() - transition.getTimerBetaValue());
    }


    /**
     * Oblicza minimalny czas do zmiany i zbiera wszystkie remisy. Zachowujemy stary
     * układ list: 0 dojrzewanie, 1 osiągnięcie gammaMax, 2 pobranie, 3 produkcja,
     * 4 klasyczne wejściowe (informacyjnie), 5 wszystkie klasyczne, 6 InfoNode.
     */
    public ArrayList<ArrayList<NextXTPNstep>> computeNextState() {
        ArrayList<ArrayList<NextXTPNstep>> stateVector = new ArrayList<>();
        ArrayList<NextXTPNstep> placesMaturity = new ArrayList<>();
        ArrayList<NextXTPNstep> placesAging = new ArrayList<>();
        ArrayList<NextXTPNstep> transProdStart = new ArrayList<>();
        ArrayList<NextXTPNstep> transProdEnd = new ArrayList<>();
        ArrayList<NextXTPNstep> transOtherClassical = new ArrayList<>();
        double currentMinTime = boundaryStep ? 0.0 : Double.POSITIVE_INFINITY;

        // Najpierw zbieramy najbliższe terminy dla każdego miejsca i tranzycji.
        // Dopiero na końcu odrzucamy późniejsze. Ten sam warunek dotyczy także DPN.
        for(PlaceXTPN place : places) {
            if(!place.isGammaModeActive() || place.accessMultiset().isEmpty())
                continue;
            double gammaMin = place.getGammaMinValue();
            double gammaMax = place.getGammaMaxValue();
            double oldest = place.accessMultiset().get(0);
            if(!atBoundary(place, oldest)) {
                double timeDifference = gammaMax - oldest;
                placesAging.add(new NextXTPNstep(place, timeDifference, 1));
                currentMinTime = Math.min(currentMinTime, timeDifference);
            }

            // Wystarczy pierwszy niedojrzały token. Wszystkie równie stare tokeny
            // dojrzeją razem z nim w updateNetTime().
            for(double kappa : place.accessMultiset()) {
                if(!mature(kappa, gammaMin)) {
                    double timeDifference = gammaMin - kappa;
                    placesMaturity.add(new NextXTPNstep(place, timeDifference, 0));
                    currentMinTime = Math.min(currentMinTime, timeDifference);
                    break;
                }
            }
        }

        int inputClassical = 0;
        for(TransitionXTPN transition : transitions) {
            if(!transition.isAlphaModeActive() && !transition.isBetaModeActive()) {
                if(isEnabled(transition)) {
                    transOtherClassical.add(new NextXTPNstep(transition, 0, 4));
                    if(transition.isInputTransition())
                        inputClassical++;
                }
                continue;
            }

            if(!transition.isActivated_xTPN() && !transition.isProducing_xTPN())
                continue;
            double timeDifference = timeLeft(transition);
            currentMinTime = Math.min(currentMinTime, timeDifference);
            if(transition.isProducing_xTPN()) {
                transProdEnd.add(new NextXTPNstep(transition, timeDifference, 3));
            } else {
                transProdStart.add(new NextXTPNstep(transition, timeDifference, 2));
                // TPN produkuje od razu. W czystej DPN w tej chwili upływa beta,
                // czyli pobranie i zwrot następują w tym samym kroku (B1 oraz B2).
                if(!transition.isBetaModeActive() || !transition.isAlphaModeActive())
                    transProdEnd.add(new NextXTPNstep(transition, timeDifference, 3));
            }
        }

        if(currentMinTime == Double.POSITIVE_INFINITY)
            currentMinTime = 0.0;

        keepEarliest(placesMaturity, currentMinTime);
        keepEarliest(placesAging, currentMinTime);
        keepEarliest(transProdStart, currentMinTime);
        keepEarliest(transProdEnd, currentMinTime);
        stateVector.add(placesMaturity);
        stateVector.add(placesAging);
        stateVector.add(transProdStart);
        stateVector.add(transProdEnd);
        stateVector.add(new ArrayList<>()); // listę wejściowych wstawia wywołujący
        stateVector.add(transOtherClassical);

        // Gdy jedyną aktywną tranzycją jest klasyczna wewnętrzna, to też jest praca (CL).
        // Wejściowe z listy 5 zostaną już doliczone przy wstawianiu listy 4.
        int elements = placesMaturity.size() + placesAging.size() + transProdStart.size()
                + transProdEnd.size() + transOtherClassical.size() - inputClassical;
        ArrayList<NextXTPNstep> specialVector = new ArrayList<>();
        specialVector.add(new NextXTPNstep(null, currentMinTime, elements));
        stateVector.add(specialVector);
        return stateVector;
    }

    private void keepEarliest(ArrayList<NextXTPNstep> list, double min) {
        // Nie dołączamy dodatniego opóźnienia do operacji zeroczasowych.
        list.removeIf(step -> min == 0 ? step.timeToChange > 0 : !sameTime(step.timeToChange, min));
    }

    /**
     * Metoda zwiększa czas wszystkich czasowych komponentów sieci o tau.
     * Tu nie usuwamy tokenów w wieku równym gammaMax.
     */
    public void updateNetTime(double tau) {
        plan = null; // od tej chwili plan jest już wykonywany przez klienta
        makBeforeTake.clear();
        activeBeforeStep.clear();
        zeroSteps = tau == 0 ? zeroSteps + 1 : 0;
        for(PlaceXTPN place : places) {
            if(place.isGammaModeActive() && tau > 0)
                place.incTokensTime_XTPN(tau);
        }
        for(TransitionXTPN transition : transitions) {
            if(transition.isActivated_xTPN())
                activeBeforeStep.put(transition, true);
            if(transition.getTimerAlfaValue() >= 0)
                transition.updateTimerAlfaValue(tau);
            if(transition.getTimerBetaValue() >= 0)
                transition.updateTimerBetaValue(tau);
        }
        if(tau > 0)
            checkLostActivations();
    }

    /*
     * State w trybie czasu nie ma limitu liczby kroków. Np. klasyczna pętla z samym
     * łukiem odczytu może pozostać w tej samej chwili dowolnie długo. To bezpiecznik
     * symulatora, nie dowód cyklu i nie definicja semantyki sieci.
     */
    boolean noTimeProgress() {
        return zeroSteps >= 10000;
    }

    private boolean takesTokens(Arc arc) {
        if(arc.getArcType() == Arc.TypeOfArc.INHIBITOR)
            return false;
        return arc.getArcType() != Arc.TypeOfArc.READARC || !sg.isXTPNreadArcDontTakeTokens();
    }

    private boolean mature(double kappa, double gammaMin) {
        return kappa >= gammaMin || kappa + sg.getCalculationsAccuracy() > gammaMin;
    }

    private int available(PlaceXTPN place) {
        if(!place.isGammaModeActive())
            return place.getNonReservedTokensNumber();
        int matureTokens = 0;
        for(double kappa : place.accessMultiset()) {
            if(!mature(kappa, place.getGammaMinValue()))
                break;
            matureTokens++;
        }
        return matureTokens;
    }

    /*
     * Wagi łuków jednego pobrania ustalamy PRZED zmianą któregokolwiek miejsca.
     * Dla zwykłego przypadku (jeden łuk z miejsca) warunek jest taki sam jak
     * w TransitionXTPN.isActiveTransitionXTPN(). Tutaj uwzględniamy także wagę
     * funkcyjną i sumę żądań kilku łuków pobierających z tego samego miejsca.
     */
    private static class InputData {
        ArrayList<Arc> arcs;
        int[] weights;
        int multiplier = 1;
    }

    private InputData checkInputs(TransitionXTPN transition) {
        if(transition.isKnockedOut() || transition.isProducing_xTPN())
            return null;

        InputData input = new InputData();
        input.arcs = transition.getInputArcs();
        input.weights = new int[input.arcs.size()];
        IdentityHashMap<PlaceXTPN, Integer> required = new IdentityHashMap<>();
        int multiplier = Integer.MAX_VALUE;
        boolean anyInput = false;
        for(int i=0; i<input.arcs.size(); i++) {
            Arc arc = input.arcs.get(i);
            PlaceXTPN place = (PlaceXTPN) arc.getStartNode();
            int weight = arc.getWeight();
            if(transition.fpnExtension.isFunctional())
                weight = FunctionsTools.getFunctionalArcWeight(transition, arc, place);
            input.weights[i] = weight;
            int tokens = available(place);
            if(arc.getArcType() == Arc.TypeOfArc.INHIBITOR) {
                if(tokens >= weight)
                    return null;
                continue; // inhibitor nie jest substratem dla MAK
            }

            if(weight <= 0)
                continue; // nie wywołuj removeTokensForProduction_XTPN(0,...)
            int demand = weight;
            if(takesTokens(arc)) {
                int previous = required.getOrDefault(place, 0);
                if(previous > tokens - weight)
                    return null;
                demand += previous;
                required.put(place, demand);
            }
            if(demand > tokens)
                return null;
            multiplier = Math.min(multiplier, tokens / demand);
            anyInput = true;
        }
        if(anyInput)
            input.multiplier = Math.max(1, multiplier);
        return input;
    }

    private boolean isEnabled(TransitionXTPN transition) {
        return checkInputs(transition) != null;
    }

    /**
     * Wspólna część consumeTokensSubphase (State) i prepareSubtractPhaseGraphics (Graphical).
     * Obie klasy dostają te same listy. Zostawiamy też trzecią, odrzuconych, dla historii State.
     */
    ArrayList<ArrayList<TransitionXTPN>> consumeTokensSubphase(
            ArrayList<TransitionXTPN> consumingTokensTransitionsXTPN,
            ArrayList<TransitionXTPN> consumingTokensTransitionsClassical,
            ArrayList<TransitionXTPN> producingTokensTransitionsAll, double time) {
        ArrayList<ArrayList<TransitionXTPN>> launchedTransitions = new ArrayList<>();
        ArrayList<TransitionXTPN> launchedXTPN = new ArrayList<>();
        ArrayList<TransitionXTPN> launchedClassical = new ArrayList<>();
        ArrayList<TransitionXTPN> deactivated = new ArrayList<>();

        // Kandydaci są już w losowej kolejności. Wygrana pierwszej tranzycji
        // może oznaczać, że dla drugiej nie wystarczyło tokenów.
        for(TransitionXTPN transition : consumingTokensTransitionsXTPN) {
            if(transition.isActivated_xTPN() && takeTokens(transition)) {
                launchedXTPN.add(transition);
            } else {
                deactivate(transition);
                deactivated.add(transition);
                producingTokensTransitionsAll.remove(transition);
            }
        }

        // Jeśli zostały same klasyczne, przynajmniej jedna powinna się uruchomić.
        int producedXTPN = producingTokensTransitionsAll.size() - consumingTokensTransitionsClassical.size();
        boolean mustFireSOMETHING = launchedXTPN.isEmpty() && producedXTPN == 0 && time == 0.0;
        for(TransitionXTPN transition : consumingTokensTransitionsClassical) {
            boolean mustFire = mustFireSOMETHING && launchedClassical.isEmpty();
            if(!mustFire && !transition.isImmediateXTPN() && generator.nextInt(100) < 50) {
                deactivate(transition);
                producingTokensTransitionsAll.remove(transition);
                continue;
            }
            if(takeTokens(transition)) {
                launchedClassical.add(transition);
            } else {
                deactivate(transition);
                deactivated.add(transition);
                producingTokensTransitionsAll.remove(transition);
            }
        }
        launchedTransitions.add(launchedXTPN);
        launchedTransitions.add(launchedClassical);
        launchedTransitions.add(deactivated);
        return launchedTransitions;
    }

    private boolean takeTokens(TransitionXTPN transition) {
        InputData input = checkInputs(transition);
        if(input == null)
            return false;

        // Zapisujemy liczbę możliwych uruchomień przed zabraniem ostatniego tokenu.
        if(globalMAK || transition.isMassActionKineticsActiveXTPN())
            makBeforeTake.put(transition, input.multiplier);

        transition.readArcReturnVector.clear();
        if(graphicalSimulation)
            transition.setLaunching(true);
        for(int i=0; i<input.arcs.size(); i++) {
            Arc arc = input.arcs.get(i);
            int weight = input.weights[i];
            if(!takesTokens(arc) || weight <= 0)
                continue; // dotyczy również klasycznych w sieci xTPN (R2b)
            if(graphicalSimulation) {
                arc.setSimulationForwardDirection(true);
                arc.setTransportingTokens(true);
            }
            PlaceXTPN place = (PlaceXTPN) arc.getStartNode();
            ArrayList<Double> removedTokens = place.removeTokensForProduction_XTPN(weight, 0, generator);
            if(arc.getArcType() == Arc.TypeOfArc.READARC)
                transition.readArcReturnVector.add(new TransitionXTPN.TokensBack(place, weight, removedTokens));
        }
        return true;
    }


    /**
     * Każda tranzycja, która tu trafia, zmienia status na rozpoczęcie produkcji.
     * Tranzycje XTPN dostają nowy czas tau-beta. Dla DPN termin beta już nadszedł.
     */
    public void endSubtractPhase(ArrayList<ArrayList<TransitionXTPN>> launchedTransitions) {
        ArrayList<TransitionXTPN> launchedXTPN = launchedTransitions.get(0);
        ArrayList<TransitionXTPN> launchedClassical = launchedTransitions.get(1);
        for(TransitionXTPN transition : launchedXTPN) {
            transition.setLaunching(false);
            if(transition.isAlphaModeActive() && transition.isBetaModeActive()) {
                double min = transition.getBetaMinValue();
                double max = transition.getBetaMaxValue();
                double rand = getSafeRandomValueXTPN(transition, min, max);
                transition.setTauBetaValue(rand);
                transition.setTimerBetaValue(0.0);
            }
            transition.setTauAlphaValue(-1.0);
            transition.setTimerAlfaValue(-1.0);
            transition.setProductionStatus_xTPN(true); //samo zrobi activation=false

            if(graphicalSimulation) {
                for(Arc arc : transition.getInputArcs())
                    arc.arcXTPNbox.setXTPNactStatus(false);
                for(Arc arc : transition.getOutputArcs())
                    arc.arcXTPNbox.setXTPNprodStatus(true);
            }
        }
        for(TransitionXTPN transition : launchedClassical)
            transition.setProductionStatus_xTPN(true);

        // Gdy za chwilę nastąpi także produkcja, samo sprawdzenie na końcu
        // całego kroku mogłoby przeoczyć utratę aktywności innej tranzycji.
        makBeforeTake.clear();
        checkLostActivations();
    }


    /**
     * Metoda uruchamia fazę dodawania tokenów do miejsc wyjściowych odpalonych tranzycji. Następnie deaktywuje
     * tranzycje oraz ustawia ich status produkcji na false.
     * @param producingTokensTransitionsAll (<b>ArrayList[TransitionXTPN]</b>) lista tranzycji które mają coś wyprodukować.
     */
    public void endProductionPhase(ArrayList<TransitionXTPN> producingTokensTransitionsAll) {
        ArrayList<Arc> arcs;
        for (TransitionXTPN transition : producingTokensTransitionsAll) {
            transition.setLaunching(false);
            // skoro tutaj dotarliśmy, to znaczy że tranzycja już swoje zrobiła
            // i jej status aktywnej się skończy w tym kroku.
            arcs = transition.getOutputArcs();

            //dodaj odpowiednią liczbę tokenów do miejsc
            for (Arc arc : arcs) {
                if(graphicalSimulation) { //koniec zaznaczania łuku jako produkcyjnego
                    arc.arcXTPNbox.setXTPNprodStatus(false);
                }
                PlaceXTPN place = (PlaceXTPN) arc.getEndNode();
                if(!(arc.getArcType() == Arc.TypeOfArc.NORMAL || arc.getArcType() == Arc.TypeOfArc.READARC)) {
                    String strB = "err.";
                    try {
                        strB = String.format(lang.getText("LOGentry00400"), place.getName(), arc);
                    } catch (Exception e) {
                        overlord.log(lang.getText("LOGentryLNGexc")+" "+"LOGentry00400", "error", true);
                    }
                    overlord.log(strB, "warning", true);
                }

                if(arc.getArcType() == Arc.TypeOfArc.READARC) {
                    if(sg.isXTPNreadArcDontTakeTokens())
                        continue; //nie pobieraliśmy, więc też nie zwracamy
                    if(sg.isXTPNreadArcPreserveTokensLifetime() && place.isGammaModeActive())
                        continue; //zwrotem zajmie się pętla niżej
                }
                int weight = arc.getWeight();
                if(transition.fpnExtension.isFunctional())
                    weight = FunctionsTools.getFunctionalArcWeight(transition, arc, place);
                if(weight > 0)
                    place.addTokens_XTPN(weight, 0.0);
            }

            // R3: doliczamy czas, jaki token spędził POZA miejscem. Dla DPN
            // pobraliśmy go dopiero teraz, a zatem jego wiek już uwzględnia beta.
            if(!sg.isXTPNreadArcDontTakeTokens() && sg.isXTPNreadArcPreserveTokensLifetime()) {
                double tau = 0.0;
                if(transition.isAlphaModeActive() && transition.isBetaModeActive())
                    tau = Math.max(0, transition.getTimerBetaValue());

                for(TransitionXTPN.TokensBack box : transition.readArcReturnVector) {
                    if(!box.placeBack.isGammaModeActive())
                        continue; //miejsce klasyczne dostało już tokeny wyżej
                    double gammaMax = box.placeBack.getGammaMaxValue();
                    for(double age : box.multisetBack) {
                        double newAge = age + tau;
                        if(newAge <= gammaMax || sameTime(newAge, gammaMax))
                            box.placeBack.addTokens_XTPN(1, Math.min(newAge, gammaMax));
                    }
                }
            }
            deactivate(transition);
            transition.readArcReturnVector.clear();
        }
    }


    /**
     * Metoda tworzy listę tranzycji XTPN, które w tym kroku muszą pobrać tokeny.
     * @param nextXTPNsteps (<b>ArrayList[ArrayList[NextXTPNstep]]</b>) lista potencjalnych tranzycji.
     * @return (<b>ArrayList[NextXTPNstep]</b>) lista tranzycji XTPN konsumujących tokeny.
     */
    public ArrayList<TransitionXTPN> returnConsumingTransXTPNVector(ArrayList<ArrayList<NextXTPNstep>> nextXTPNsteps) {
        //nextXTPNsteps : [0] places maturity [1] places aging [2] transProdStart [3] transProdEnd
        //              [4] transInputClassical [5] transOtherClassical
        // konsumujące: 2 oraz 5
        // produkujące: 3 oraz 5 (4 jest podzbiorem 5)
        ArrayList<TransitionXTPN> consumingTokensTransitionsXTPN = new ArrayList<>();
        for(NextXTPNstep element : nextXTPNsteps.get(2)) {
            consumingTokensTransitionsXTPN.add((TransitionXTPN) element.nodeTP);
        }

        Collections.shuffle(consumingTokensTransitionsXTPN);
        return consumingTokensTransitionsXTPN;
    }

    /**
     * Metoda tworzy listę tranzycji klasycznych, które w tym kroku muszą pobrać tokeny.
     * @param nextXTPNsteps (<b>ArrayList[ArrayList[NextXTPNstep]]</b>) lista potencjalnych tranzycji.
     * @return (<b>ArrayList[NextXTPNstep]</b>) lista tranzycji klasycznych konsumujących tokeny.
     */
    public ArrayList<TransitionXTPN> returnConsumingTransClassicalVector(ArrayList<ArrayList<NextXTPNstep>> nextXTPNsteps) {
        //nextXTPNsteps : [0] places maturity [1] places aging [2] transProdStart [3] transProdEnd
        //              [4] transInputClassical [5] transOtherClassical
        // konsumujące: 2 oraz 5
        // produkujące: 3 oraz 5 (4 jest podzbiorem 5)
        ArrayList<TransitionXTPN> consumingTokensTransitionsClassical = new ArrayList<>();
        for(NextXTPNstep element : nextXTPNsteps.get(5)) {
            consumingTokensTransitionsClassical.add((TransitionXTPN) element.nodeTP);
        }
        Collections.shuffle(consumingTokensTransitionsClassical);
        return consumingTokensTransitionsClassical;
    }


    /**
     * Metoda tworzy listę tranzycji XTPN oraz klasycznych, które w tym kroku wyprodukują tokeny.
     * Nie sprawdzamy drugi raz zgodności dwóch liczb double. Lista 3 uwzględnia już czyste DPN.
     * Przegrani w konflikcie zostaną usunięci w consumeTokensSubphase().
     */
    public ArrayList<TransitionXTPN> returnProducingTransVector(ArrayList<ArrayList<NextXTPNstep>> nextXTPNsteps) {
        ArrayList<TransitionXTPN> producingTokensTransitions = new ArrayList<>();
        for(NextXTPNstep element : nextXTPNsteps.get(3))
            producingTokensTransitions.add((TransitionXTPN) element.nodeTP);
        for(NextXTPNstep element : nextXTPNsteps.get(5))
            producingTokensTransitions.add((TransitionXTPN) element.nodeTP);
        return producingTokensTransitions;
    }


    /**
     * Zwraca wartość losową pomiędzy min a max, jeśli są takie same, wtedy zwraca min. Chodzi o to, że
     * zgadywanie czasu dla double jest problematyczne, i NIE CHCEMY uruchamiać .nextDouble gdy np.
     * min i max są równe.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji.
     * @param min (<b>double</b>) minimalna wartość.
     * @param max (<b>double</b>) maksymalna wartość.
     * @return (<b>double</b>) - wartość losowa [min, max) lub min jeśli są równe.
     */
    private double getSafeRandomValueXTPN(TransitionXTPN transition, double min, double max) {
        double range = max - min;
        if(range <= 0 || range < sg.getCalculationsAccuracy())
            return min; // pozostawiamy dotychczasowe stałe czasy także przy MAK

        double rand = generator.nextDouble(min, max);
        if(transition.isMassActionKineticsActiveXTPN() || globalMAK) {
            Integer denominator = makBeforeTake.get(transition);
            if(denominator == null) {
                // Losowanie przy aktywacji. Nie było jeszcze pobrania.
                InputData input = checkInputs(transition);
                denominator = input == null ? 1 : input.multiplier;
            }
            rand /= Math.max(1, denominator);
        }
        return rand;
    }


    /**
     * Zwraca aktualnie ustawiony generator liczb pseudolosowych.
     * @return IRandomGenerator
     */
    @Override
    public IRandomGenerator getGenerator() {
        return this.generator;
    }
}
