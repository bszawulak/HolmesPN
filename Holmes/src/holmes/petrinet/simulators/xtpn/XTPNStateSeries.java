package holmes.petrinet.simulators.xtpn;

import holmes.darkgui.GUIManager;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.petrinet.simulators.SimulatorGlobals;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Zbieranie wyników głównego okna State xTPN. Jeden obiekt na jedno wywołanie simulateNet().
 * Krok w dalszym ciągu wykonuje StateSimulatorXTPN.processSimStep(). To ważne m.in. dla
 * XTPNStateTests, które rejestruje jego przebieg. Klasa nie ingeruje w zwykłe sieci.
 *
 * Po co osobna klasa? Żeby nie mieć trzech wersji sumowania wyników (pierwsze, środkowe
 * i ostatnie powtórzenie) pomnożonych przez dwa tryby symulacji. Każde powtórzenie
 * dokłada dane do tych samych sum. Dzielenie następuje RAZ, na samym końcu.
 */
final class XTPNStateSeries {
    private final StateSimulatorXTPN state;
    private final SimulatorEngineXTPN engine;
    private final SimulatorGlobals sg;
    private final ArrayList<TransitionXTPN> transitions;
    private final ArrayList<PlaceXTPN> places;
    private final BooleanSupplier cancelled;
    private final StateSimDataContainer result = new StateSimDataContainer();

    // Przebiegi A i B mogą mieć odpowiednio 7 i 5 kroków. W wierszu 6 jest wtedy
    // tylko jedna obserwacja, a nie dwie, z których drugiej przypisujemy zero.
    private final ArrayList<Integer> samplesInRow = new ArrayList<>();
    private long allSamples = 0;
    private int lastProgress = -1;
    // Retain totals before normalize() turns simSteps into a per-run average.
    long totalSteps;
    boolean interrupted;
    int quiescentReps;


    private boolean summary;
    private Node observed;
    final ArrayList<Double> nodeValues = new ArrayList<>();
    final ArrayList<StateSimulatorXTPN.TransitionStepStats> nodeStates = new ArrayList<>();
    private int startProgress;
    private int progressSpan = 100;

    /** QuickSim i statystyki węzła nie przechowują pełnego przebiegu. */
    void summary(int start, int span) {
        summary = true;
        startProgress = start;
        progressSpan = span;
    }

    /** Wykres pojedynczego węzła potrzebuje tylko jego próbek i chwil pomiaru. */
    void observe(Node node) {
        observed = node;
    }


    XTPNStateSeries(StateSimulatorXTPN state, SimulatorEngineXTPN engine, SimulatorGlobals sg,
                    ArrayList<TransitionXTPN> transitions, ArrayList<PlaceXTPN> places,
                    BooleanSupplier cancelled) {
        this.state = state;
        this.engine = engine;
        this.sg = sg;
        this.transitions = transitions;
        this.places = places;
        this.cancelled = cancelled;
    }

    StateSimDataContainer simulate(boolean byTime) {
        long start = System.currentTimeMillis();
        int repetitions = sg.getSimRepetitions_XTPN();
        double horizon = sg.getSimTime_XTPN();
        long maxSteps = sg.getSimSteps_XTPN();
        if (repetitions <= 0 || (byTime ? !Double.isFinite(horizon) || horizon <= 0 : maxSteps <= 0))
            throw new IllegalArgumentException("Invalid xTPN simulation limit");
        int interval = !summary && observed == null && sg.isPartialRecordingSteps()
                ? Math.max(1, sg.getRecordedSteps()) : 1;

        for(PlaceXTPN ignored : places)
            result.avgTokens.add(0.0);
        for(TransitionXTPN ignored : transitions) {
            result.avgFired.add(0.0);
            result.transitionsSimHistory.add(new ArrayList<>());
            result.transitionsStatistics.add(new ArrayList<>(Arrays.asList(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
        }

        progress(0);
        interrupted = false;
        for(int rep=0; rep<repetitions && !cancelled.getAsBoolean(); rep++) {
            if(rep > 0)
                state.restoreInternalMarkingZero();
            state.simTimeCounter = 0;
            state.simStepsCounter = 0;
            state.simLastTimeChange = 0;
            for(TransitionXTPN transition : transitions)
                transition.simHistoryXTPN.storeHistory = !summary && (observed == null || observed == transition);

            long step = 0;
            int row = 0;
            // Przy symulacji po czasie K nie określa ani liczby kroków, ani mianownika.
            while(byTime || step < maxSteps) {
                if(cancelled.getAsBoolean())
                    break;

                // W tej metodzie tylko oglądamy plan. processSimStep pobierze TEN SAM plan.
                SimulatorEngineXTPN.NextXTPNstep info = engine.nextStep().get(6).get(0);
                if(info.changeType == 0 && (step > 0 || summary || observed != null)) {
                    quiescentReps++;
                    break; // koniec TEGO powtórzenia. Nie doliczamy pustego kroku do średniej.
                }

                if(byTime) {
                    if(state.simTimeCounter >= horizon && info.timeToChange > 0)
                        break; // również gdy beta jest mniejsza od dokładności obliczeń
                    double nextTime = state.simTimeCounter + info.timeToChange;
                    if(info.timeToChange > 0 && nextTime == state.simTimeCounter) {
                        GUIManager.getDefaultGUIManager().log("xTPN: dodatni przyrost nie zmienia czasu double."
                                + " Przerwano serię, wyniki są częściowe.", "error", true);
                        interrupted = true;
                        break;
                    }
                    if(nextTime > horizon) {
                        if(nextTime - horizon >= sg.getCalculationsAccuracy())
                            break;
                        info.timeToChange = Math.max(0, horizon - state.simTimeCounter);
                    }
                    // Dopuszczamy jeszcze zdarzenia w tej samej chwili H, np. beta = 0.
                    // Zabezpieczenie przed pętlą bez postępu w trybie bez limitu kroków.
                    if(info.timeToChange == 0 && engine.noTimeProgress()) {
                        GUIManager.getDefaultGUIManager().log("xTPN: 10000 kolejnych kroków bez upływu czasu."
                                + " Przerwano serię, wyniki są częściowe.", "error", true);
                        interrupted = true;
                        break;
                    }
                }

                // Wystarcza ostatni stan fazy. W szczególności nie buduj pełnej historii
                // w każdej tranzycji przy zapisie co n-ty krok.
                for (TransitionXTPN transition : transitions) {
                    var history = transition.simHistoryXTPN;
                    if (history.storeHistory) {
                        history.statesHistory.clear();
                        history.statesTimeHistory.clear();
                    }
                }
                ArrayList<ArrayList<Double>> values = state.processSimStep();
                if(step % interval == 0)
                    addSample(row++, values.get(0));
                if(info.changeType == 0) {
                    quiescentReps++;
                    break; // S5: jedna obserwacja stanu stałego, zero wykonanych zmian
                }
                step++;

                double fraction = byTime ? (horizon > 0 ? state.simTimeCounter / horizon : 0)
                        : (double)step / maxSteps;
                progress((int)(100.0 * (rep + fraction) / repetitions));
            }
            // Nie dopisujemy próbki za samo końcowe exp. Jeżeli ostatnie zdarzenie
            // jest osiągnięciem gammaMax, ostatni wiersz opisuje stan przed exp.
            // H może wypaść przed pierwszym zdarzeniem. Istnieje wtedy m0, ale nie
            // wykonujemy zdarzenia spoza horyzontu po to, żeby wypełnić wykres.
            if(row == 0)
                initialSample();
            addTransitionStatistics();
            result.simTime += state.simTimeCounter;
            result.simSteps += step;
            result.simReps++;
            if(interrupted)
                break;
        }

        // Okno HolmesSimXTPN odczytuje ostatni wiersz także przy bardzo wczesnym Stop.
        if(allSamples == 0)
            initialSample();
        totalSteps = (long) result.simSteps;
        normalize();
        if (!cancelled.getAsBoolean())
            progress(100);
        result.compTime = System.currentTimeMillis() - start;
        return result;
    }

    private void initialSample() {
        state.simTimeCounter = 0;
        ArrayList<Double> tokens = new ArrayList<>();
        for(PlaceXTPN place : places)
            tokens.add((double) place.getTokensNumber());
        addSample(0, tokens);
    }

    private void addSample(int row, ArrayList<Double> tokens) {
        allSamples++;
        if (summary) {
            for (int p = 0; p < places.size(); p++)
                result.avgTokens.set(p, result.avgTokens.get(p) + tokens.get(p));
            return;
        }
        if(row == samplesInRow.size()) {
            samplesInRow.add(0);
            result.avgTimeForStep.add(0.0);
            if (observed instanceof TransitionXTPN) {
                nodeStates.add(new StateSimulatorXTPN.TransitionStepStats());
            } else if (observed instanceof PlaceXTPN) {
                nodeValues.add(0.0);
            } else {
                ArrayList<Double> empty = new ArrayList<>();
                for(PlaceXTPN ignored : places)
                    empty.add(0.0);
                result.fullTokensHistory.add(empty);
                for(int t=0; t<transitions.size(); t++)
                    result.transitionsSimHistory.get(t).add(new StateSimulatorXTPN.TransitionStepStats());
            }
        }

        samplesInRow.set(row, samplesInRow.get(row) + 1);
        result.avgTimeForStep.set(row, result.avgTimeForStep.get(row) + state.simTimeCounter);
        if (observed instanceof TransitionXTPN t) {
            // Kody faz są kategoriami. Średnia z 0 i 2 nie oznacza aktywacji.
            nodeStates.get(row).addStatus(status(t));
            return;
        }
        if (observed instanceof PlaceXTPN p) {
            nodeValues.set(row, nodeValues.get(row) + p.getTokensNumber());
            return;
        }
        ArrayList<Double> sum = result.fullTokensHistory.get(row);
        for(int p=0; p<places.size(); p++) {
            sum.set(p, sum.get(p) + tokens.get(p));
            result.avgTokens.set(p, result.avgTokens.get(p) + tokens.get(p));
        }

        for(int t=0; t<transitions.size(); t++) {
            TransitionXTPN transition = transitions.get(t);
            StateSimulatorXTPN.TransitionStepStats data = result.transitionsSimHistory.get(t).get(row);
            double status = status(transition);
            data.addStatus(status);
            if(status == 3)
                result.avgFired.set(t, result.avgFired.get(t) + 1);
        }
    }

    private double status(TransitionXTPN transition) {
        var history = transition.simHistoryXTPN.statesHistory;
        if (!history.isEmpty())
            return history.get(history.size() - 1);
        return transition.isProducing_xTPN() ? 2 : transition.isActivated_xTPN() ? 1 : 0;
    }

    private void addTransitionStatistics() {
        for(int t=0; t<transitions.size(); t++) {
            ArrayList<Double> sum = result.transitionsStatistics.get(t);
            var history = transitions.get(t).simHistoryXTPN;
            sum.set(0, sum.get(0) + history.simInactiveState);
            sum.set(1, sum.get(1) + history.simActiveState);
            sum.set(2, sum.get(2) + history.simProductionState);
            sum.set(3, sum.get(3) + history.simFiredState);
            if (summary)
                result.avgFired.set(t, sum.get(3));
            sum.set(4, sum.get(4) + history.simInactiveTime);
            sum.set(5, sum.get(5) + history.simActiveTime);
            sum.set(6, sum.get(6) + history.simProductionTime);
        }
    }

    private void normalize() {
        // Każdy punkt wykresu ma własny mianownik.
        for(int row=0; row<samplesInRow.size(); row++) {
            int n = samplesInRow.get(row);
            result.avgTimeForStep.set(row, result.avgTimeForStep.get(row) / n);
            if (observed instanceof TransitionXTPN) {
                nodeStates.get(row).normalize(n);
                continue;
            }
            if (observed instanceof PlaceXTPN) {
                nodeValues.set(row, nodeValues.get(row) / n);
                continue;
            }
            ArrayList<Double> sum = result.fullTokensHistory.get(row);
            for(int p=0; p<places.size(); p++)
                sum.set(p, sum.get(p) / n);
            for(int t=0; t<transitions.size(); t++) {
                StateSimulatorXTPN.TransitionStepStats data = result.transitionsSimHistory.get(t).get(row);
                data.normalize(n);
            }
        }
        // avgTokens i avgFired to średnie po zapisanych próbkach, nie po jednostkach czasu.
        for(int p=0; p<places.size(); p++)
            result.avgTokens.set(p, result.avgTokens.get(p) / allSamples);
        for(int t=0; t<transitions.size(); t++) {
            result.avgFired.set(t, result.avgFired.get(t) / allSamples);
            ArrayList<Double> sum = result.transitionsStatistics.get(t);
            if(result.simReps > 0)
                for(int i=0; i<sum.size(); i++)
                    sum.set(i, sum.get(i) / result.simReps);
        }
        // simTime oznacza średni czas dojścia do ostatniego wykonanego zdarzenia.
        if(result.simReps > 0) {
            result.simSteps /= result.simReps;
            result.simTime /= result.simReps;
        }
    }

    private void progress(int value) {
        int percent = startProgress + progressSpan * value / 100;
        if(state.progressBar == null || percent == lastProgress)
            return;
        lastProgress = percent;
        JProgressBar bar = state.progressBar;
        SwingUtilities.invokeLater(() -> {
            bar.setMaximum(100);
            bar.setValue(percent);
        });
    }
}
