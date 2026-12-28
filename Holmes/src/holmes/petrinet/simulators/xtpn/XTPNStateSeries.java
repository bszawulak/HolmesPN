package holmes.petrinet.simulators.xtpn;

import holmes.darkgui.GUIManager;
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
        int interval = sg.isPartialRecordingSteps() ? Math.max(1, sg.getRecordedSteps()) : 1;

        for(PlaceXTPN ignored : places)
            result.avgTokens.add(0.0);
        for(TransitionXTPN ignored : transitions) {
            result.avgFired.add(0.0);
            result.transitionsSimHistory.add(new ArrayList<>());
            result.transitionsStatistics.add(new ArrayList<>(Arrays.asList(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)));
        }

        progress(0);
        boolean interrupted = false;
        for(int rep=0; rep<repetitions && !cancelled.getAsBoolean(); rep++) {
            if(rep > 0)
                state.restoreInternalMarkingZero();
            state.simTimeCounter = 0;
            state.simStepsCounter = 0;
            state.simLastTimeChange = 0;
            for(TransitionXTPN transition : transitions)
                transition.simHistoryXTPN.storeHistory = true;

            long step = 0;
            int row = 0;
            // Przy symulacji po czasie K nie określa ani liczby kroków, ani mianownika.
            while(byTime || step < maxSteps) {
                if(cancelled.getAsBoolean())
                    break;

                // W tej metodzie tylko oglądamy plan. processSimStep pobierze TEN SAM plan.
                SimulatorEngineXTPN.NextXTPNstep info = engine.nextStep().get(6).get(0);
                if(info.changeType == 0 && step > 0)
                    break; // koniec TEGO powtórzenia. Nie doliczamy pustego kroku do średniej.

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

                ArrayList<ArrayList<Double>> values = state.processSimStep();
                if(step % interval == 0)
                    addSample(row++, values.get(0));
                if(info.changeType == 0)
                    break; // S5: jedna obserwacja stanu stałego, zero wykonanych zmian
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
        normalize();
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
        if(row == samplesInRow.size()) {
            samplesInRow.add(0);
            result.avgTimeForStep.add(0.0);
            ArrayList<Double> empty = new ArrayList<>();
            for(PlaceXTPN ignored : places)
                empty.add(0.0);
            result.fullTokensHistory.add(empty);
            for(int t=0; t<transitions.size(); t++)
                result.transitionsSimHistory.get(t).add(new StateSimulatorXTPN.TransitionStepStats());
        }

        allSamples++;
        samplesInRow.set(row, samplesInRow.get(row) + 1);
        result.avgTimeForStep.set(row, result.avgTimeForStep.get(row) + state.simTimeCounter);
        ArrayList<Double> sum = result.fullTokensHistory.get(row);
        for(int p=0; p<places.size(); p++) {
            sum.set(p, sum.get(p) + tokens.get(p));
            result.avgTokens.set(p, result.avgTokens.get(p) + tokens.get(p));
        }

        for(int t=0; t<transitions.size(); t++) {
            TransitionXTPN transition = transitions.get(t);
            ArrayList<Double> history = transition.simHistoryXTPN.statesHistory;
            StateSimulatorXTPN.TransitionStepStats data = result.transitionsSimHistory.get(t).get(row);
            // Ostatni zapis 3 oznacza zakończenie produkcji w tym kroku.
            double status;
            if(history.isEmpty()) {
                if(transition.isProducing_xTPN())
                    status = 2;
                else if(transition.isActivated_xTPN())
                    status = 1;
                else
                    status = 0;
            } else {
                status = history.get(history.size() - 1);
            }
            if(status == 3) {
                data.fired++;
                result.avgFired.set(t, result.avgFired.get(t) + 1);
            } else if(status == 2) {
                data.producing++;
            } else if(status == 1) {
                data.active++;
            } else {
                data.inactive++;
            }
        }
    }

    private void addTransitionStatistics() {
        for(int t=0; t<transitions.size(); t++) {
            ArrayList<Double> sum = result.transitionsStatistics.get(t);
            var history = transitions.get(t).simHistoryXTPN;
            sum.set(0, sum.get(0) + history.simInactiveState);
            sum.set(1, sum.get(1) + history.simActiveState);
            sum.set(2, sum.get(2) + history.simProductionState);
            sum.set(3, sum.get(3) + history.simFiredState);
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
            ArrayList<Double> sum = result.fullTokensHistory.get(row);
            for(int p=0; p<places.size(); p++)
                sum.set(p, sum.get(p) / n);
            for(int t=0; t<transitions.size(); t++) {
                StateSimulatorXTPN.TransitionStepStats data = result.transitionsSimHistory.get(t).get(row);
                data.inactive /= n;
                data.active /= n;
                data.producing /= n;
                data.fired /= n;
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
        if(state.progressBar == null || value == lastProgress)
            return;
        lastProgress = value;
        JProgressBar bar = state.progressBar;
        SwingUtilities.invokeLater(() -> {
            bar.setMaximum(100);
            bar.setValue(value);
        });
    }
}
