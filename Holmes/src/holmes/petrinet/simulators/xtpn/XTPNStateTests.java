package holmes.petrinet.simulators.xtpn;

import holmes.darkgui.GUIManager;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.containers.TransitionXTPNhistoryContainer;
import holmes.petrinet.simulators.GraphicalSimulator;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.windows.HolmesNotepad;
import holmes.windows.xtpn.HolmesSimXTPN;

import javax.swing.*;
import java.awt.Graphics;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Tryb diagnostyczny HX (baza 12d3f796) i HX2 (Z01–Z24), 27.12.2026.
 * Nie implementuje silnika. Obserwuje krok i wynik oryginalnego StateSimulatorXTPN.
 * Ustawienia K, R, H należą do próby. Nie modyfikujemy pól liczbowych w GUI.
 */
public final class XTPNStateTests extends StateSimulatorXTPN {
    private static final String TITLE = "Test xTPN";
    private static boolean busy; // odczyt i zapis tylko na EDT

    /** Zastępuje samo powiązanie przycisku. Brak zaznaczenia wywołuje oryginalną metodę. */
    public static ActionListener action(HolmesSimXTPN owner, JPanel panel, Runnable normal) {
        JCheckBox test = new JCheckBox(TITLE, false);
        test.setBounds(410, 40, 150, 20); // pod etykietą m0, nad paskiem postępu
        test.setOpaque(false);
        test.setToolTipText("Tylko sieci HX. Parametry z testu, wyniki w HolmesNotepad.");
        panel.add(test);
        return e -> {
            if (busy || owner.isWorkInProgress()) return;
            if (!test.isSelected()) {
                normal.run();
                return;
            }
            GUIManager gui = GUIManager.getDefaultGUIManager();
            var dock = gui.getSimulatorBox().getCurrentDockWindow();
            if (dock.getSimulator().getSimulatorStatus() != GraphicalSimulator.SimulatorMode.STOPPED
                    || dock.getSimulatorXTPN().getsimulatorStatusXTPN() != GraphicalSimulatorXTPN.SimulatorModeXTPN.STOPPED) {
                JOptionPane.showMessageDialog(owner, "Najpierw zatrzymaj oba symulatory graficzne.");
                return;
            }
            final XTPNStateTests probe;
            try {
                probe = new XTPNStateTests(gui);
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(owner, ex.getMessage(), TITLE, JOptionPane.WARNING_MESSAGE);
                return;
            }
            // Niewidoczny pasek jest odłączony od okna, nie rysujemy z wątku symulacji.
            JProgressBar sink = new JProgressBar() {
                @Override public void update(Graphics g) { }
                @Override public void setValue(int n) { }
                @Override public void setMaximum(int n) { }
            };
            boolean mainEnabled = gui.getFrame().isEnabled();
            Runnable unlock = () -> {
                owner.setWorkInProgress(false);
                owner.setEnabled(true);
                gui.getFrame().setEnabled(mainEnabled);
                busy = false;
            };
            SwingWorker<String, Void> worker = new SwingWorker<>() {
                @Override protected String doInBackground() {
                    return probe.executeTest(sink);
                }
                @Override protected void done() {
                    String report;
                    try {
                        report = get();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        report = "Przerwano odczyt wyniku.";
                    } catch (ExecutionException ex) {
                        report = "Błąd testu " + probe.id + "\n" + ex.getCause();
                    } finally {
                        unlock.run();
                    }
                    HolmesNotepad pad = new HolmesNotepad(1080, 715, true);
                    pad.setTitle(TITLE + " / " + probe.id + " / StateSimulatorXTPN");
                    pad.addText(report, "text", false, false);
                    pad.setCaretFirstLine();
                    pad.setVisible(true);
                }
            };
            busy = true;
            owner.setWorkInProgress(true);
            owner.setEnabled(false);
            gui.getFrame().setEnabled(false);
            try {
                worker.execute();
            } catch (RuntimeException ex) {
                unlock.run();
                throw ex;
            }
        };
    }

    private final GUIManager gui;
    private final SimulatorGlobals cfg = new SimulatorGlobals();
    private final ArrayList<PlaceXTPN> ps = new ArrayList<>();
    private final ArrayList<TransitionXTPN> ts = new ArrayList<>();
    private final String id;
    private final StringBuilder trace = new StringBuilder();
    private final ArrayList<String> taken = new ArrayList<>(), rejected = new ArrayList<>();
    private final ArrayList<Integer> repLengths = new ArrayList<>();
    private boolean newRep = true;
    private int calls, zeroEvents;
    private double firstOutput = -1, firstTake = -1, ageAtTwo = -1;
    private double sampledAlpha = -1, sampledBeta = -1;
    private int peakOutput;
    private boolean infinite;
    private final int K, R, H, stride;

    XTPNStateTests(GUIManager gui) {
        this.gui = gui;
        var net = gui.getWorkspace().getProject();
        String hint = "Wczytaj oryginalny plik .project z pakietu HX lub odznacz Test xTPN.";
        if (net.getPlaces().isEmpty() || net.getPlaces().size() > 5 || net.getTransitions().size() > 3
                || net.getArcs().size() > 8) throw new IllegalArgumentException(hint);
        for (Place p : net.getPlaces()) {
            if (!(p instanceof PlaceXTPN x) || x.accessMultiset().size() > 6) throw new IllegalArgumentException(hint);
            ps.add(x);
        }
        for (Transition t : net.getTransitions()) {
            if (!(t instanceof TransitionXTPN x) || x.fpnExtension.isFunctional()) throw new IllegalArgumentException(hint);
            ts.add(x);
        }
        String[] parts = ps.get(0).getName().split("_", 3);
        if (parts.length != 3 || !parts[0].equals("HX")) throw new IllegalArgumentException(hint);
        id = parts[1];
        String expected = expectedModel(id);
        if (expected == null) throw new IllegalArgumentException(hint);
        String actual = describe();
        if (!expected.equals(actual))
            throw new IllegalArgumentException("Niezgodny model " + id + ". Wczytaj plik ponownie.\n"
                    + "Oczekiwano\n" + expected + "\nOdczytano\n" + actual);
        if ("1".equals(gui.getSettingsManager().getValue("simXTPNmassAction")))
            throw new IllegalArgumentException("Wyłącz globalny MAK. W teście MAK flaga jest ustawiona na tranzycji.");
        // HX2. K, H (0 oznacza tryb krokowy), R, odstęp zapisu próbek.
        int[] plan = switch (id) {
            case "Z01" -> new int[] {3, 0, 1, 1};
            case "Z02" -> new int[] {3, 0, 1, 1};
            case "Z03" -> new int[] {3, 0, 1, 1};
            case "Z04" -> new int[] {3, 0, 1, 1};
            case "Z05" -> new int[] {10, 13, 1, 1};
            case "Z06" -> new int[] {10, 13, 1, 1};
            case "Z07" -> new int[] {10, 13, 1, 1};
            case "Z08" -> new int[] {3, 0, 1, 1};
            case "Z09" -> new int[] {10, 7, 1, 1};
            case "Z10" -> new int[] {10, 7, 1, 1};
            case "Z11" -> new int[] {10, 4, 1, 1};
            case "Z12" -> new int[] {10, 4, 1, 1};
            case "Z13" -> new int[] {10, 4, 1, 1};
            case "Z14" -> new int[] {2, 0, 10, 1};
            case "Z15" -> new int[] {3, 0, 1, 1};
            case "Z16" -> new int[] {10, 3, 3, 1};
            case "Z17" -> new int[] {10, 2, 3, 1};
            case "Z18" -> new int[] {11, 0, 3, 3};
            case "Z19" -> new int[] {10, 7, 24, 1};
            case "Z20" -> new int[] {3, 0, 1, 1};
            case "Z21" -> new int[] {4, 0, 1, 1};
            case "Z22" -> new int[] {1, 0, 4, 1};
            case "Z23" -> new int[] {2, 0, 10, 1};
            case "Z24" -> new int[] {60, 0, 2, 1};
            default -> null;
        };
        if (plan == null) {
            K = id.equals("S8") ? 100 : 10;
            H = id.equals("S8") || id.equals("S11") ? 10 : 0;
            R = id.equals("S7") || id.equals("S5") || id.equals("S11") ? 2 : 1;
            stride = 1;
        } else {
            K = plan[0];
            H = plan[1];
            R = plan[2];
            stride = plan[3];
        }
        cfg.setNetType(SimulatorGlobals.SimNetType.XTPN, true);
        cfg.setCalculationsAccuracy(gui.simSettings.getCalculationsAccuracy());
        cfg.setGeneratorType(gui.simSettings.getGeneratorType());
        cfg.setPartialRecordingStetsStatus(stride > 1);
        if (stride > 1) cfg.setRecordedSteps(stride);
        cfg.setStatsRecordingStatus(true);
        cfg.setSimSteps_XTPN(K);
        cfg.setSimRepetitions_XTPN(R);
        cfg.setTimeSimulationStatus_XTPN(H > 0);
        if (H > 0) cfg.setSimTime_XTPN(H);
    }

    private static String range(boolean enabled, double lo, double hi) {
        return enabled ? "[" + lo + "," + hi + "]" : "OFF";
    }

    private String describe() {
        var lines = new ArrayList<String>();
        for (PlaceXTPN p : ps) {
            lines.add(p.getName() + " G=" + range(p.isGammaModeActive(), p.getGammaMinValue(), p.getGammaMaxValue())
                    + " N=" + p.getTokensNumber() + " ages=" + p.accessMultiset());
        }
        for (TransitionXTPN t : ts) {
            lines.add(t.getName() + " A=" + range(t.isAlphaModeActive(), t.getAlphaMinValue(), t.getAlphaMaxValue())
                    + " B=" + range(t.isBetaModeActive(), t.getBetaMinValue(), t.getBetaMaxValue())
                    + " MAK=" + t.isMassActionKineticsActiveXTPN() + " KO=" + t.isKnockedOut()
                    + " immediate=" + t.isImmediateXTPN());
        }
        List<String> arcs = new ArrayList<>();
        for (Arc a : gui.getWorkspace().getProject().getArcs()) {
            arcs.add(a.getStartNode().getName() + " -> " + a.getEndNode().getName() + " "
                    + a.getArcType().name() + " " + a.getWeight());
        }
        Collections.sort(arcs);
        lines.addAll(arcs);
        return String.join("\n", lines);
    }



    // Izolacja danych pomocniczych. Zwykła procedura przywraca miejsca, ale np. bufor
    // odczytu może przetrwać przerwanie. Tu chronimy także wcześniejsze obiekty GUI.
    private final List<Runnable> undo = new ArrayList<>();
    private void saveModel() {
        var g = gui.simSettings;
        boolean dont = g.isXTPNreadArcDontTakeTokens(), keep = g.isXTPNreadArcPreserveTokensLifetime();
        undo.add(() -> {
            g.setXTPNreadArcDontTakeTokens(dont);
            g.setXTPNreadArcPreserveTokensLifetime(keep);
        });
        for (PlaceXTPN p : ps) {
            var original = p.accessMultiset();
            int n = p.getTokensNumber();
            boolean show = p.isGammaRangeVisible();
            undo.add(() -> {
                p.replaceMultiset(original);
                p.setTokensNumber(n);
                p.setGammaRangeVisibility(show);
            });
            p.replaceMultiset(p.copyMultiset());
        }
        for (TransitionXTPN t : ts) {
            var history = t.simHistoryXTPN;
            var returns = t.readArcReturnVector;
            boolean launch = t.isLaunching(), active = t.isActivated_xTPN(), producing = t.isProducing_xTPN();
            double a = t.getTauAlphaValue(), b = t.getTauBetaValue();
            double u = t.getTimerAlfaValue(), v = t.getTimerBetaValue();
            undo.add(() -> {
                t.simHistoryXTPN = history;
                t.readArcReturnVector = returns;
                t.setLaunching(launch);
                t.setActivationStatusXTPN(active);
                t.setProductionStatus_xTPN(producing);
                t.setTauAlphaValue(a);
                t.setTauBetaValue(b);
                t.setTimerAlfaValue(u);
                t.setTimerBetaValue(v);
            });
            t.simHistoryXTPN = new TransitionXTPNhistoryContainer();
            t.readArcReturnVector = new ArrayList<>();
            t.resetTimeVariables_xTPN();
        }
    }

    String executeTest(JProgressBar sink) {
        String before = describe();
        var report = new StringBuilder("HX/1  ").append(id).append("  StateSimulatorXTPN  base=12d3f796\n");
        report.append("mode=").append(H > 0 ? "TIME" : "STEPS").append(" K=").append(K)
                .append(" R=").append(R).append(" H=").append(H).append(" partial=").append(stride > 1).append(stride > 1 ? " stride=" + stride : "").append(" globalMAK=false")
                .append(" eps=").append(cfg.getCalculationsAccuracy()).append(" generator=")
                .append(cfg.getGeneratorType()).append('\n');
        try {
            saveModel();
            if (!initiateSim(cfg)) throw new IllegalStateException("initiateSim=false");
            // setEngine czyta ustawienia globalne. Tylko na czas testu synchronizujemy odczyt
            // w obu obiektach, bez zmian SettingsManager lub plików konfiguracyjnych.
            boolean keep = List.of("R3","Z12","Z21","Z22").contains(id);
            boolean dontTake = !keep && !id.equals("Z13");
            for (SimulatorGlobals settings : List.of(cfg, gui.simSettings)) {
                settings.setXTPNreadArcDontTakeTokens(dontTake);
                settings.setXTPNreadArcPreserveTokensLifetime(keep);
            }
            report.append("dontTake=").append(dontTake).append(" preserveAge=").append(keep)
                    .append("\nMODEL\n").append(before).append('\n');
            // Konfiguracja jak w trybie 4. Nie wywołujemy run() ani callbacku do wykresów.
            setThreadDetails(4, null, cfg, sink);
            StateSimDataContainer data = simulateNet();
            report.append("CHECK ").append(check(data)).append('\n');
            if (id.startsWith("Z")) {
                report.append("HX2 assertions=").append(checked).append(" failures=").append(failed).append('\n');
                report.append(details);
            }
            report.append("calls=").append(calls).append(" callsByRep=").append(repLengths)
                    .append(" events0=").append(zeroEvents).append(" firstAccepted=").append(firstTake)
                    .append(" firstR=").append(firstOutput).append(" peakR=").append(peakOutput).append('\n');
            report.append("RESULT simSteps=").append(data.simSteps).append(" simTime=").append(data.simTime)
                    .append(" simReps=").append(data.simReps).append(" rows=").append(data.fullTokensHistory.size())
                    .append("\navgTokens=").append(data.avgTokens).append(" avgFired=").append(data.avgFired)
                    .append("\ntransitionStats [inactive, active, producing, fired, timeI, timeA, timeB]=")
                    .append(data.transitionsStatistics).append('\n');
            report.append("HISTORY k / T / N (place order) / [I,A,B,F] per transition\n");
            for (int i = 0; i < data.fullTokensHistory.size(); i++) {
                report.append(i+1).append(" / ").append(data.avgTimeForStep.get(i)).append(" / ")
                        .append(data.fullTokensHistory.get(i)).append(" / ");
                for (var hist : data.transitionsSimHistory) {
                    var q = hist.get(i);
                    report.append('[').append(q.inactive).append(',').append(q.active).append(',')
                            .append(q.producing).append(',').append(q.fired).append("] ");
                }
                report.append('\n');
            }
        } catch (RuntimeException | AssertionError ex) {
            report.append("ERROR ").append(ex).append('\n');
            for (StackTraceElement item : ex.getStackTrace())
                if (item.getClassName().startsWith("holmes.")) report.append("  ").append(item).append('\n');
        } finally {
            for (Runnable r : undo) r.run();
            undo.clear();
        }
        report.append("modelRestored=").append(before.equals(describe())).append("\nTRACE\n").append(trace);
        return report.append("END HX ").append(id).append('\n').toString();
    }

    @Override public void restoreInternalMarkingZero() {
        super.restoreInternalMarkingZero();
        if (id.startsWith("Z")) checkRestore();
        newRep = true;
    }

    @Override public ArrayList<ArrayList<TransitionXTPN>> consumeTokensSubphase() {
        // Kandydaci po upływie czasu, przed pobraniem. Nie wywołujemy ponownie losowania.
        for (TransitionXTPN t : consumingTokensTransitionsXTPN) {
            trace.append("  candidate ").append(t.getName()).append(" u/limit=")
                    .append(t.getTimerAlfaValue()).append('/').append(t.getTauAlphaValue())
                    .append(" v/limit=").append(t.getTimerBetaValue()).append('/').append(t.getTauBetaValue()).append('\n');
        }
        var actual = super.consumeTokensSubphase();
        for (int i = 0; i < actual.size(); i++)
            for (var t : actual.get(i)) (i < 2 ? taken : rejected).add(t.getName());
        return actual;
    }

    @Override protected ArrayList<ArrayList<Double>> processSimStep() {
        if (calls >= 128) throw new IllegalStateException("Limit testu: 128 wywolan kroku");
        if (newRep) {
            newRep = false;
            repLengths.add(0);
        }
        int index = repLengths.size()-1, step = repLengths.get(index)+1;
        repLengths.set(index,step);
        calls++;
        int[] fired = new int[ts.size()];
        for (int i = 0; i < ts.size(); i++) fired[i] = ts.get(i).simHistoryXTPN.simFiredState;
        taken.clear();
        rejected.clear();
        trace.append("rep=").append(index+1).append(" k=").append(step).append(" from=").append(simTimeCounter).append('\n');
        var result = super.processSimStep();
        double time = simTimeCounter;
        if (infoNode.changeType == 0) zeroEvents++;
        if (firstTake < 0 && !taken.isEmpty()) firstTake = time;
        var ended = new ArrayList<String>();
        for (int i = 0; i < ts.size(); i++)
            if (ts.get(i).simHistoryXTPN.simFiredState > fired[i]) ended.add(ts.get(i).getName());
        trace.append("  T=").append(time).append(" dt=").append(simLastTimeChange)
                .append(" events=").append(infoNode.changeType).append(" accepted=").append(taken)
                .append(" rejected=").append(rejected).append(" end=").append(ended).append('\n');
        for (PlaceXTPN p : ps) {
            String name = p.getName();
            int n = p.getTokensNumber();
            trace.append("  ").append(name).append(" N=").append(n);
            if (p.isGammaModeActive()) trace.append(" ages=").append(p.accessMultiset());
            trace.append('\n');
            if (name.equals("r") || name.endsWith("_r")) {
                if (n > 0 && firstOutput < 0) firstOutput = time;
                peakOutput = Math.max(n,peakOutput);
            }
            if (name.endsWith("_p") && near(time, 2) && p.accessMultiset().size()==1)
                ageAtTwo = p.accessMultiset().get(0);
        }
        for (TransitionXTPN t : ts) {
            trace.append("  ").append(t.getName()).append(" flag=")
                    .append(t.isProducing_xTPN() ? "B" : t.isActivated_xTPN() ? "A" : "-")
                    .append(" eligible=").append(t.isActiveTransitionXTPN(cfg.getCalculationsAccuracy()))
                    .append(" u/limit=").append(t.getTimerAlfaValue()).append('/').append(t.getTauAlphaValue())
                    .append(" v/limit=").append(t.getTimerBetaValue()).append('/').append(t.getTauBetaValue())
                    .append(" pendingRead=").append(t.readArcReturnVector.size()).append('\n');
            if (!Double.isFinite(t.getTauBetaValue()) || !Double.isFinite(t.getTauAlphaValue())) infinite = true;
            if (id.equals("C7")) {
                if (near(time,1)) sampledAlpha = t.getTauAlphaValue();
                if (near(time,4) && !near(sampledBeta,t.getTauBetaValue())) sampledBeta = -1;
                if (taken.contains("t")) sampledBeta = t.getTauBetaValue();
            }
        }
        if (id.startsWith("Z")) {
            if (step == 1) runs.add(new ArrayList<>());
            runs.get(index).add(new Sample(time, ended));
        }
        return result;
    }




    private static boolean near(double x, double y) { return Math.abs(x-y) < 1e-8; }

    /** Jedno kryterium na test. To nie jest ogólny werdykt o poprawności całej trajektorii. */
    private String check(StateSimDataContainer data) {
        if (id.startsWith("Z")) return checkHX2(data);
        double n1 = data.fullTokensHistory.get(0).get(0);
        double avg = data.avgTokens.get(0);
        int ends = 0;
        for (var stats : data.transitionsStatistics) ends += (int)Math.round(stats.get(3) * R);
        boolean ok;
        switch (id) {
            case "E1", "E4", "E4I", "E5" -> ok = peakOutput == 0 && !data.transitionsStatistics.isEmpty()
                    && near(data.transitionsStatistics.get(ts.size()-1).get(3),0);
            case "C3" -> ok = near(firstTake,2) && near(firstOutput,3) && peakOutput == 1;
            case "E4P" -> ok = near(firstOutput,9) && peakOutput == 1;
            case "E2" -> ok = near(firstOutput,4) && peakOutput == 1;
            case "E3" -> { return "POLICY firstR=" + firstOutput + " (separate=6, grouped=4)"; }
            case "B1", "B2" -> { return "PAIR compare firstAccepted=" + firstTake + " firstR=" + firstOutput; }
            case "CL" -> { return "COMPARE events0=" + zeroEvents + " peakR=" + peakOutput; }
            case "C2" -> ok = peakOutput == 1 && near(firstOutput,5) && ends == 1;
            case "C6" -> ok = near(ageAtTwo,2) && near(firstOutput,3);
            case "C7" -> ok = sampledAlpha >= 2 && sampledAlpha <= 3 && sampledBeta >= 3 && sampledBeta <= 4
                    && near(firstTake,sampledAlpha) && near(firstOutput,sampledAlpha+sampledBeta);
            case "A0" -> ok = near(n1,0) && near(firstOutput,1) && peakOutput == 1;
            case "MAK" -> ok = !infinite && firstOutput > 1 && peakOutput == 1;
            case "KO" -> ok = peakOutput == 0 && ends == 0;
            case "R1", "R3" -> ok = near(ageAtTwo,2);
            case "R2b" -> ok = near(n1,1);
            case "S5" -> ok = near(avg,1) && ends == 0;
            case "S7" -> {
                ok = repLengths.equals(List.of(10,10)) && near(avg,5.5) && near(data.avgFired.get(0),1)
                        && data.fullTokensHistory.size() == 10;
                for (int i=0; i<10 && ok; i++) ok = near(data.fullTokensHistory.get(i).get(0),i+1);
            }
            case "S8" -> ok = near(data.simSteps, calls) && data.simTime <= H && peakOutput == 3;
            case "S11" -> ok = near(avg,1) && near(n1,1) && repLengths.equals(List.of(1,1));
            default -> { return "REVIEW"; }
        }
        return ok ? "OK" : "DIFF";
    }

    // ------------------- HX2. Druga seria prób dla State xTPN -------------------
    // Zapisujemy kopie liczb, ponieważ po zakończeniu symulacji obiekty sieci
    // mają już przywrócone m0. Nie pytamy drugi raz silnika o następny krok.
    private final List<List<Sample>> runs = new ArrayList<>();
    private final StringBuilder details = new StringBuilder();
    private int checked, failed, restores;
    private String context = "";

    private final class Sample {
        final double time;
        final int[] n = new int[ps.size()];
        final List<List<Double>> ages = new ArrayList<>();
        final List<String> start = List.copyOf(taken);
        final List<String> lost = List.copyOf(rejected);
        final List<String> end;
        final int pending = ts.get(0).readArcReturnVector.size();
        final double beta = ts.get(0).getTauBetaValue();
        final long producing = ts.stream().filter(TransitionXTPN::isProducing_xTPN).count();

        Sample(double time, List<String> ends) {
            this.time = time;
            this.end = List.copyOf(ends);
            for (int p = 0; p < ps.size(); p++) {
                n[p] = ps.get(p).getTokensNumber();
                ages.add(new ArrayList<>(ps.get(p).accessMultiset()));
            }
        }

        void marking(int... expected) {
            expect(java.util.Arrays.equals(n,expected), "M = " + java.util.Arrays.toString(n)
                    + ", oczekiwano " + java.util.Arrays.toString(expected));
        }

        // We wszystkich próbach HX2 jedynym miejscem z zegarem jest pierwsze.
        void agesP(double... values) {
            List<Double> actual = ages.get(0);
            boolean ok = actual.size() == values.length;
            for (int i=0; ok && i<values.length; i++) ok = near(actual.get(i),values[i]);
            expect(ok, "T=" + time + " wiek p " + actual + ", oczekiwano " + java.util.Arrays.toString(values));
        }
    }

    // Zwykłe assert Javy wymaga -ea. Tu test ma działać także bez opcji JVM.
    private void expect(boolean ok, String message) {
        checked++;
        if (ok) return;
        failed++;
        if (failed <= 12) details.append("DETAIL ").append(context).append(' ').append(message).append('\n');
    }

    private void equal(double actual, double expected, String what) {
        expect(near(actual, expected), what + " = " + actual + ", oczekiwano " + expected);
    }

    private void times(List<Sample> run, double... wanted) {
        expect(run.size() == wanted.length, "liczba kroków " + run.size() + ", oczekiwano " + wanted.length);
        for (int i=0; i<Math.min(run.size(),wanted.length); i++)
            equal(run.get(i).time, wanted[i], "czas kroku " + (i+1));
    }

    private void checkRestore() {
        context = "reset " + (++restores);
        expect(expectedModel(id).equals(describe()), "po restoreInternalMarkingZero stan różni się od m0");
        for (TransitionXTPN t : ts) {
            expect(t.readArcReturnVector.isEmpty(), t.getName() + " niepusty bufor READ");
            expect(!t.isActivated_xTPN() && !t.isProducing_xTPN(), t.getName() + " pozostała w fazie A lub B");
        }
    }

    private String checkHX2(StateSimDataContainer data) {
        context = id;
        equal(data.simReps, R, "liczba powtórzeń");
        expect(restores == R, "liczba przywróceń stanu " + restores);
        expect(!infinite && zeroEvents == 0, "nieskończony limit lub pusty krok");
        if (id.equals("Z17")) {
            // H przed pierwszym zdarzeniem. Tutaj NIE ma processSimStep().
            expect(calls == 0 && runs.isEmpty(), "wykonano krok poza H");
            equal(data.simTime,0,"czas");
            equal(data.simSteps,0,"kroki");
            expect(data.fullTokensHistory.equals(List.of(List.of(1.0,0.0)))
                    && data.avgTokens.equals(List.of(1.0,0.0)), "oczekiwano tylko m0");
            expect(data.avgTimeForStep.equals(List.of(0.0)), "czas m0");
            equal(data.transitionsStatistics.get(0).get(3),0,"odpalenia");
            equal(data.avgFired.get(0),0,"średnia odpaleń");
        } else {
            expect(runs.size() == R, "powtórzenia z krokami " + runs.size() + " z " + R);
            for (int i=0; i<runs.size(); i++) {
                context = id + " rep=" + (i+1);
                try {
                    checkPath(runs.get(i));
                } catch (IndexOutOfBoundsException ex) {
                    expect(false, "za krótki przebieg lub niepełne dane " + ex);
                }
            }
            if (!runs.isEmpty()) {
                context = id + " seria";
                try {
                    checkSeries(data);
                } catch (IndexOutOfBoundsException ex) {
                    expect(false, "brak wiersza lub kolumny " + ex);
                }
            }
        }
        if (id.equals("Z19")) {
            long lengthCount = repLengths.stream().distinct().count();
            details.append("COVERAGE distinctLengths=").append(lengthCount)
                    .append(lengthCount < 2 ? " (powtórz dla różnych długości)" : "").append('\n');
        }
        return failed == 0 ? "OK" : "DIFF";
    }

    // Sprawdzamy każdy przebieg z osobna. Średnia może ukryć dwa przeciwne błędy.
    private void checkPath(List<Sample> run) {
        double previous = 0;
        for (Sample s : run) {
            expect(Double.isFinite(s.time) && s.time >= previous && (H == 0 || s.time <= H+1e-8),
                    "czas poza zakresem " + s.time);
            previous = s.time;
            for (int i=0; i<ps.size(); i++) {
                expect(s.n[i] >= 0, "ujemne znakowanie");
                if (!ps.get(i).isGammaModeActive()) continue;
                expect(s.ages.get(i).size() == s.n[i], "liczność multizbioru");
                double limit = ps.get(i).getGammaMaxValue();
                for (double age : s.ages.get(i)) {
                    expect(Double.isFinite(age) && age >= 0 && age <= limit+1e-8, "wiek lub kolejność " + age);
                    limit = age;
                }
            }
        }
        Sample first = run.get(0);
        Sample last = run.get(run.size()-1);
        switch (id) {
            case "Z01", "Z02" -> {
                double d = id.equals("Z01") ? 1 : 10;
                times(run,d,2*d,3*d);
                for (int i=0; i<3; i++) {
                    run.get(i).marking(1, i==2 ? 1 : 0);
                    run.get(i).agesP((i+1)*d);
                }
                expect(first.start.equals(List.of("t")) && last.end.equals(List.of("t")), "pobranie dwóch najstarszych");
            }
            case "Z03", "Z20" -> {
                if (id.equals("Z03")) times(run,2,2,3);
                else times(run,0.1,0.3,0.4);
                first.marking(1,0,1,0);
                first.agesP(first.time);
                run.get(1).marking(0,0,0,0);
                last.marking(0,0,0,1);
                expect(run.get(1).start.equals(List.of("t")) && last.end.equals(List.of("t")), "pobranie na gammaMax");
            }
            case "Z04" -> {
                times(run,2,2.001);
                first.marking(1,1,0,0);
                last.marking(0,0,1,0);
                expect(run.stream().noneMatch(s -> s.start.contains("t")), "pobranie po gammaMax");
            }
            case "Z05", "Z06", "Z07" -> {
                // Dostawa pomocnicza w T=9 umożliwia dokończenie także po utracie A.
                if (id.equals("Z05")) times(run,4.75,5,7,9);
                if (id.equals("Z06")) times(run,5,7,9);
                if (id.equals("Z07")) times(run,5,5.25,9,10.25,12.25);
                double due = id.equals("Z07") ? 12.25 : 7;
                expect(run.stream().filter(s -> s.end.contains("t")).count() == 1, "liczba odpaleń t");
                for (Sample s : run) {
                    expect(s.n[1] == (s.time >= due-1e-8 ? 1 : 0), "licznik r przy T=" + s.time);
                    expect(s.start.contains("t") == near(s.time,due), "ciągłość alfa przy T=" + s.time);
                }
                if (id.equals("Z07")) {
                    run.get(1).agesP(0);
                    last.marking(0,1,0);
                } else {
                    if (id.equals("Z06")) first.agesP(5,0);
                    last.marking(1,1,0);
                }
            }
            case "Z08" -> {
                times(run,2,3,4);
                first.agesP(4,2);
                run.get(1).marking(0,0);
                expect(run.get(1).start.contains("t"), "przerwano alfa przy dojrzewaniu");
                last.marking(0,1);
            }
            case "Z09" -> {
                times(run,1,2,3,4,5,6,7);
                for (int i=0; i<run.size(); i++) {
                    run.get(i).marking(1,i+1,0);
                    expect(!run.get(i).start.contains("t"), "inhibitor nie zablokował t");
                }
            }
            case "Z10" -> {
                times(run,2,4,7);
                first.marking(0,0,0);
                run.get(1).marking(0,1,0);
                last.marking(0,1,1);
                expect(first.start.contains("t") && last.end.contains("t"), "inhibitor przerwał beta");
            }
            case "Z11", "Z12", "Z13" -> {
                if (id.equals("Z11")) {
                    times(run,1,3,4);
                    first.agesP(4,1);
                    run.get(1).agesP(6,3);
                    expect(first.pending == 0, "odczyt zostawił bufor");
                } else {
                    times(run,1,4);
                    first.marking(0,0);
                    expect(first.pending == 1, "brak bufora READ");
                }
                if (id.equals("Z13")) last.agesP(0,0);
                else last.agesP(4);
                expect(last.pending == 0 && last.n[1] == 1 && last.end.contains("t"), "koniec READ");
            }
            case "Z14" -> {
                times(run,1,3);
                boolean x = first.start.contains("x");
                expect(first.start.equals(List.of(x ? "x" : "y")) && first.lost.equals(List.of(x ? "y" : "x")),
                        "konflikt musi mieć dokładnie jednego zwycięzcę");
                first.marking(1,x?0:1,x?1:0,0,0);
                last.marking(1,x?0:1,x?1:0,x?1:0,x?0:1);
                expect(last.end.equals(first.start), "produkcja innej tranzycji");
            }
            case "Z15" -> {
                times(run,1,2,4);
                first.marking(0,1,0);
                run.get(1).marking(0,0,0);
                last.marking(0,0,5);
                expect(last.end.containsAll(List.of("x","y")), "dwie produkcje w tej samej chwili");
            }
            case "Z16" -> {
                times(run,3,3);
                first.marking(0,0);
                last.marking(0,1);
                expect(first.start.contains("t") && last.end.contains("t"), "krok zerowy w H");
            }
            case "Z18", "Z19" -> {
                if (id.equals("Z18")) expect(run.size() == 11, "oczekiwano 11 kroków");
                else expect(run.size() >= 1 && run.size() <= 3 && last.time > 3-1e-8, "liczba kroków albo koniec przed H");
                double from = 0;
                for (int i=0; i<run.size(); i++) {
                    Sample s = run.get(i);
                    s.marking(i+1);
                    expect(s.end.equals(List.of("s")), "produkcja źródła");
                    double dt = s.time-from;
                    if (id.equals("Z18")) equal(dt,2,"okres źródła");
                    else expect(dt >= 2-1e-8 && dt <= 4+1e-8, "wylosowany okres " + dt);
                    from = s.time;
                }
            }
            case "Z21" -> {
                times(run,1,3,3,4);
                first.marking(0,0,0);
                run.get(1).marking(1,1,0);
                run.get(1).agesP(5);
                run.get(2).marking(0,0,0);
                expect(run.get(2).start.equals(List.of("u")), "pobranie po zwrocie READ");
                last.marking(0,0,1);
            }
            case "Z22" -> {
                times(run,1);
                first.marking(0,0);
                expect(first.pending == 1 && first.producing == 1 && first.end.isEmpty(), "urwana beta z READ");
            }
            case "Z23" -> {
                times(run,1,1+first.beta);
                expect(first.beta >= 3 && first.beta < 4, "MAK, dzielnik 4/2, beta=" + first.beta);
                first.marking(2,0,0);
                last.marking(2,0,1);
            }
            case "Z24" -> {
                expect(run.size() == 60, "liczba kroków w cyklu");
                int[] dt = {1,3,5,8};
                for (int i=0; i<run.size(); i++) {
                    Sample s = run.get(i);
                    equal(s.time, 8*(i/4) + dt[i%4], "chwila k=" + (i+1));
                    s.marking(i%4==3 ? 1 : 0, i%4==1 ? 1 : 0);
                    expect(s.n[0]+s.n[1]+s.producing == 1, "bilans tokenu w kroku " + (i+1));
                    String name = i%4 < 2 ? "t" : "u";
                    expect((i%2 == 0 ? s.start : s.end).equals(List.of(name)), "faza cyklu k=" + (i+1));
                }
            }
            default -> expect(false,"brak kryterium");
        }
    }

    // Kontrolne przeliczenie w innej kolejności niż w XTPNStateSeries.
    // Samodzielnie wybieramy zapisane kroki i grupujemy je po numerze wiersza.
    private void checkSeries(StateSimDataContainer data) {
        int longest = Collections.max(repLengths);
        int rows = (longest+stride-1)/stride;
        expect(data.fullTokensHistory.size() == rows && data.avgTimeForStep.size() == rows, "liczba wierszy");
        equal(data.simSteps, (double)calls/R, "średnia liczba kroków");
        double lastTimes = 0;
        List<Sample> saved = new ArrayList<>();
        for (List<Sample> run : runs) {
            lastTimes += run.get(run.size()-1).time;
            for (int i=0; i<run.size(); i+=stride) saved.add(run.get(i));
        }
        equal(data.simTime, lastTimes/R, "średni czas końcowy");
        for (int p=0; p<ps.size(); p++) {
            int sum = 0;
            for (Sample s : saved) sum += s.n[p];
            equal(data.avgTokens.get(p),(double)sum/saved.size(),"avgTokens p" + p);
        }
        for (int t=0; t<ts.size(); t++) {
            String name = ts.get(t).getName();
            long fired = saved.stream().filter(s -> s.end.contains(name)).count();
            equal(data.avgFired.get(t),(double)fired/saved.size(),"avgFired " + name);
            var stat = data.transitionsStatistics.get(t);
            long count = runs.stream().flatMap(List::stream).filter(s -> s.end.contains(name)).count();
            equal(stat.get(3),(double)count/R,"wszystkie odpalenia " + name);
            equal(stat.get(4)+stat.get(5)+stat.get(6),lastTimes/R,"czas I+A+B " + name);
            equal(stat.get(0)+stat.get(1)+stat.get(2),(double)calls/R,"kroki I+A+B " + name);
            expect(data.transitionsSimHistory.get(t).size() == rows, "liczba wierszy " + name);
        }
        for (int row=0; row<rows; row++) {
            int k = row*stride;
            List<Sample> samples = new ArrayList<>();
            for (var run : runs) if (run.size() > k) samples.add(run.get(k));
            String label = "wiersz " + (row+1) + " (k=" + (k+1) + ", n=" + samples.size() + ") ";
            equal(data.avgTimeForStep.get(row),samples.stream().mapToDouble(s -> s.time).average().orElseThrow(),label+"T");
            for (int p=0; p<ps.size(); p++) {
                int sum = 0;
                for (Sample s : samples) sum += s.n[p];
                equal(data.fullTokensHistory.get(row).get(p),(double)sum/samples.size(),label+"p"+p);
            }
            for (int t=0; t<ts.size(); t++) {
                String name = ts.get(t).getName();
                var hist = data.transitionsSimHistory.get(t).get(row);
                equal(hist.inactive+hist.active+hist.producing+hist.fired,1,label+name+" I+A+B+F");
                long ends = samples.stream().filter(s -> s.end.contains(name)).count();
                equal(hist.fired,(double)ends/samples.size(),label+name+" F");
            }
        }
        if (id.equals("Z10")) {
            equal(data.transitionsStatistics.get(0).get(5),2,"czas A");
            equal(data.transitionsStatistics.get(0).get(6),5,"czas B");
        }
        if (id.equals("Z18")) {
            equal(data.avgTokens.get(0),5.5,"średnia próbek 1,4,7,10");
            equal(data.transitionsStatistics.get(0).get(3),11,"odpalenia także poza zapisem");
        }
    }


    // Wzorce opisują strukturę i stan początkowy, niezależnie od wyniku symulacji.
    private static String expectedModel(String id) {
        return switch (id) {
            case "C3" -> "HX_C3_p G=[0.0,2.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[2.0,2.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_C3_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E4" -> "HX_E4_s G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "p G=[4.0,6.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "a A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "t A=[4.0,4.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E4_s -> a NORMAL 1" + "\n"
                    + "a -> p NORMAL 1" + "\n"
                    + "p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E4I" -> "HX_E4I_s G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "p G=[4.0,6.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "z G=[6.5,100.0] N=1 ages=[0.0]" + "\n"
                    + "a A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "t A=[4.0,4.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E4I_s -> a NORMAL 1" + "\n"
                    + "a -> p NORMAL 1" + "\n"
                    + "p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E4P" -> "HX_E4P_s G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "p G=[4.0,7.5] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "a A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "t A=[4.0,4.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E4P_s -> a NORMAL 1" + "\n"
                    + "a -> p NORMAL 1" + "\n"
                    + "p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E2" -> "HX_E2_q G=[0.0,10.0] N=1 ages=[0.0]" + "\n"
                    + "p G=[0.0,2.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E2_q -> t NORMAL 1" + "\n"
                    + "p -> t INHIBITOR 1" + "\n"
                    + "t -> r NORMAL 1";
            case "S7" -> "HX_S7_r G=OFF N=0 ages=[]" + "\n"
                    + "t A=OFF B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "t -> HX_S7_r NORMAL 1";
            case "E5" -> "HX_E5_s G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "p G=[4.0,6.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "a A=[0.95,1.05] B=[1.95,2.05] MAK=false KO=false immediate=false" + "\n"
                    + "t A=[3.3,4.7] B=[1.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E5_s -> a NORMAL 1" + "\n"
                    + "a -> p NORMAL 1" + "\n"
                    + "p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E1" -> "HX_E1_p G=[2.0,4.0] N=2 ages=[3.0, 0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[3.0,3.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E1_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "E3" -> "HX_E3_p G=[2.0,100.0] N=2 ages=[2.0, 0.0]" + "\n"
                    + "s G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "q G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "a A=[2.0,2.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "t A=[3.0,3.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_E3_p -> a NORMAL 1" + "\n"
                    + "HX_E3_p -> t INHIBITOR 2" + "\n"
                    + "q -> t NORMAL 1" + "\n"
                    + "s -> a NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "C2" -> "HX_C2_p G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "a A=[2.0,2.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "b A=[2.0,2.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_C2_p -> a NORMAL 1" + "\n"
                    + "HX_C2_p -> b NORMAL 1" + "\n"
                    + "a -> r NORMAL 1" + "\n"
                    + "b -> r NORMAL 1";
            case "C6" -> "HX_C6_p G=[1.0,100.0] N=3 ages=[3.0, 2.0, 0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[2.0,2.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_C6_p -> t NORMAL 2" + "\n"
                    + "t -> r NORMAL 1";
            case "C7" -> "HX_C7_p G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "u G=[1.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "v G=[4.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "t A=[2.0,3.0] B=[3.0,4.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_C7_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "B1" -> "HX_B1_p G=[0.0,20.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=OFF B=[5.0,5.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_B1_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "B2" -> "HX_B2_p G=[0.0,20.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "z G=[1.0,20.0] N=1 ages=[0.0]" + "\n"
                    + "t A=OFF B=[5.0,5.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_B2_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "A0" -> "HX_A0_p G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[0.0,0.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_A0_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "MAK" -> "HX_MAK_p G=[0.0,20.0] N=1 ages=[0.0]" + "\n"
                    + "r G=[0.0,100.0] N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[1.0,2.0] MAK=true KO=false immediate=false" + "\n"
                    + "HX_MAK_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "KO" -> "HX_KO_r G=OFF N=0 ages=[]" + "\n"
                    + "t A=OFF B=[1.0,1.0] MAK=false KO=true immediate=false" + "\n"
                    + "t -> HX_KO_r NORMAL 1";
            case "R1" -> "HX_R1_p G=[0.0,20.0] N=1 ages=[0.0]" + "\n"
                    + "t A=[1.0,1.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_R1_p -> t READARC 1" + "\n"
                    + "t -> HX_R1_p READARC 1";
            case "R2b" -> "HX_R2b_p G=[0.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "z G=[1.0,100.0] N=1 ages=[0.0]" + "\n"
                    + "t A=OFF B=OFF MAK=false KO=false immediate=true" + "\n"
                    + "HX_R2b_p -> t READARC 1" + "\n"
                    + "t -> HX_R2b_p READARC 1";
            case "R3" -> "HX_R3_p G=[0.0,10.0] N=1 ages=[0.0]" + "\n"
                    + "t A=OFF B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_R3_p -> t READARC 1" + "\n"
                    + "t -> HX_R3_p READARC 1";
            case "CL" -> "HX_CL_p G=OFF N=1 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=OFF B=OFF MAK=false KO=false immediate=true" + "\n"
                    + "HX_CL_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "S5" -> "HX_S5_p G=OFF N=1 ages=[]" + "\n"
                    + "t A=[2.0,2.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_S5_p -> t NORMAL 2";
            case "S8" -> "HX_S8_r G=OFF N=0 ages=[]" + "\n"
                    + "t A=OFF B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "t -> HX_S8_r NORMAL 1";
            case "S11" -> "HX_S11_r G=OFF N=0 ages=[]" + "\n"
                    + "t A=OFF B=[10.0,10.0] MAK=false KO=false immediate=false" + "\n"
                    + "t -> HX_S11_r NORMAL 1";
            case "Z01" -> "HX_Z01_p G=[2.0,5.0] N=3 ages=[4.0, 2.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z01_p -> t NORMAL 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z02" -> "HX_Z02_p G=[20.0,50.0] N=3 ages=[40.0, 20.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[10.0,10.0] B=[20.0,20.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z02_p -> t NORMAL 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z03" -> "HX_Z03_p G=[0.0,2.0] N=1 ages=[0.0]" + "\n"
                    + "s G=OFF N=1 ages=[]" + "\n"
                    + "q G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "u A=[2.0,2.0] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[0.0,0.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z03_p -> t NORMAL 1" + "\n"
                    + "q -> t NORMAL 1" + "\n"
                    + "s -> u NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "u -> q NORMAL 1";
            case "Z04" -> "HX_Z04_p G=[0.0,2.0] N=1 ages=[0.0]" + "\n"
                    + "s G=OFF N=1 ages=[]" + "\n"
                    + "q G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "u A=[2.001,2.001] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[0.0,0.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z04_p -> t NORMAL 1" + "\n"
                    + "q -> t NORMAL 1" + "\n"
                    + "s -> u NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "u -> q NORMAL 1";
            case "Z05" -> "HX_Z05_p G=[0.0,5.0] N=1 ages=[0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "c G=OFF N=1 ages=[]" + "\n"
                    + "s A=[4.75,4.75] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[7.0,7.0] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "v A=OFF B=[9.0,9.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z05_p -> t NORMAL 1" + "\n"
                    + "c -> s NORMAL 1" + "\n"
                    + "s -> HX_Z05_p NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "v -> HX_Z05_p NORMAL 1";
            case "Z06" -> "HX_Z06_p G=[0.0,5.0] N=1 ages=[0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "c G=OFF N=1 ages=[]" + "\n"
                    + "s A=[5.0,5.0] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[7.0,7.0] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "v A=OFF B=[9.0,9.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z06_p -> t NORMAL 1" + "\n"
                    + "c -> s NORMAL 1" + "\n"
                    + "s -> HX_Z06_p NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "v -> HX_Z06_p NORMAL 1";
            case "Z07" -> "HX_Z07_p G=[0.0,5.0] N=1 ages=[0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "c G=OFF N=1 ages=[]" + "\n"
                    + "s A=[5.25,5.25] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[7.0,7.0] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "v A=OFF B=[9.0,9.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z07_p -> t NORMAL 1" + "\n"
                    + "c -> s NORMAL 1" + "\n"
                    + "s -> HX_Z07_p NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "v -> HX_Z07_p NORMAL 1";
            case "Z08" -> "HX_Z08_p G=[2.0,4.0] N=2 ages=[2.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[3.0,3.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z08_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z09" -> "HX_Z09_p G=OFF N=1 ages=[]" + "\n"
                    + "b G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[2.0,2.0] B=[5.0,5.0] MAK=false KO=false immediate=false" + "\n"
                    + "s A=OFF B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z09_p -> t NORMAL 1" + "\n"
                    + "b -> t INHIBITOR 1" + "\n"
                    + "s -> b NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z10" -> "HX_Z10_p G=OFF N=1 ages=[]" + "\n"
                    + "b G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[2.0,2.0] B=[5.0,5.0] MAK=false KO=false immediate=false" + "\n"
                    + "s A=OFF B=[4.0,4.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z10_p -> t NORMAL 1" + "\n"
                    + "b -> t INHIBITOR 1" + "\n"
                    + "s -> b NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z11" -> "HX_Z11_p G=[0.0,6.0] N=2 ages=[3.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z11_p -> t READARC 2" + "\n"
                    + "t -> HX_Z11_p READARC 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z12" -> "HX_Z12_p G=[0.0,6.0] N=2 ages=[3.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z12_p -> t READARC 2" + "\n"
                    + "t -> HX_Z12_p READARC 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z13" -> "HX_Z13_p G=[0.0,6.0] N=2 ages=[3.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z13_p -> t READARC 2" + "\n"
                    + "t -> HX_Z13_p READARC 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z14" -> "HX_Z14_p G=OFF N=3 ages=[]" + "\n"
                    + "a G=OFF N=1 ages=[]" + "\n"
                    + "b G=OFF N=1 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "w G=OFF N=0 ages=[]" + "\n"
                    + "x A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "y A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z14_p -> x NORMAL 2" + "\n"
                    + "HX_Z14_p -> y NORMAL 2" + "\n"
                    + "a -> x NORMAL 1" + "\n"
                    + "b -> y NORMAL 1" + "\n"
                    + "x -> r NORMAL 1" + "\n"
                    + "y -> w NORMAL 1";
            case "Z15" -> "HX_Z15_p G=OFF N=1 ages=[]" + "\n"
                    + "q G=OFF N=1 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "x A=[1.0,1.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "y A=[2.0,2.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z15_p -> x NORMAL 1" + "\n"
                    + "q -> y NORMAL 1" + "\n"
                    + "x -> r NORMAL 2" + "\n"
                    + "y -> r NORMAL 3";
            case "Z16" -> "HX_Z16_p G=OFF N=1 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[3.0,3.0] B=[0.0,0.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z16_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z17" -> "HX_Z17_p G=OFF N=1 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[3.0,3.0] B=[0.0,0.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z17_p -> t NORMAL 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z18" -> "HX_Z18_r G=OFF N=0 ages=[]" + "\n"
                    + "s A=OFF B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "s -> HX_Z18_r NORMAL 1";
            case "Z19" -> "HX_Z19_r G=OFF N=0 ages=[]" + "\n"
                    + "s A=OFF B=[2.0,4.0] MAK=false KO=false immediate=false" + "\n"
                    + "s -> HX_Z19_r NORMAL 1";
            case "Z20" -> "HX_Z20_p G=[0.0,0.3] N=1 ages=[0.0]" + "\n"
                    + "s G=OFF N=1 ages=[]" + "\n"
                    + "q G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "u A=[0.1,0.1] B=OFF MAK=false KO=false immediate=false" + "\n"
                    + "t A=[0.2,0.2] B=[0.1,0.1] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z20_p -> t NORMAL 1" + "\n"
                    + "q -> t NORMAL 1" + "\n"
                    + "s -> u NORMAL 1" + "\n"
                    + "t -> r NORMAL 1" + "\n"
                    + "u -> q NORMAL 1";
            case "Z21" -> "HX_Z21_p G=[0.0,5.0] N=1 ages=[2.0]" + "\n"
                    + "q G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "u A=[0.0,0.0] B=[1.0,1.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z21_p -> t READARC 1" + "\n"
                    + "HX_Z21_p -> u NORMAL 1" + "\n"
                    + "q -> u NORMAL 1" + "\n"
                    + "t -> HX_Z21_p READARC 1" + "\n"
                    + "t -> q NORMAL 1" + "\n"
                    + "u -> r NORMAL 1";
            case "Z22" -> "HX_Z22_p G=[0.0,6.0] N=2 ages=[3.0, 0.0]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z22_p -> t READARC 2" + "\n"
                    + "t -> HX_Z22_p READARC 2" + "\n"
                    + "t -> r NORMAL 1";
            case "Z23" -> "HX_Z23_p G=OFF N=4 ages=[]" + "\n"
                    + "b G=OFF N=0 ages=[]" + "\n"
                    + "r G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[6.0,8.0] MAK=true KO=false immediate=false" + "\n"
                    + "HX_Z23_p -> t NORMAL 2" + "\n"
                    + "b -> t INHIBITOR 1" + "\n"
                    + "t -> r NORMAL 1";
            case "Z24" -> "HX_Z24_p G=OFF N=1 ages=[]" + "\n"
                    + "q G=OFF N=0 ages=[]" + "\n"
                    + "t A=[1.0,1.0] B=[2.0,2.0] MAK=false KO=false immediate=false" + "\n"
                    + "u A=[2.0,2.0] B=[3.0,3.0] MAK=false KO=false immediate=false" + "\n"
                    + "HX_Z24_p -> t NORMAL 1" + "\n"
                    + "q -> u NORMAL 1" + "\n"
                    + "t -> q NORMAL 1" + "\n"
                    + "u -> HX_Z24_p NORMAL 1";
            default -> null;
        };
    }
}

