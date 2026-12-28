package holmes.petrinet.simulators.xtpn;

import holmes.darkgui.GUIController;
import holmes.darkgui.GUIManager;
import holmes.files.io.ProjectReader;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.simulators.GraphicalSimulator;
import holmes.utilities.Tools;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * Uruchamia próby HX/1 z katalogu. Współdzieli z checkboxem XTPNStateTests
 * i rzeczywistą sieć Holmesa. Nie otwiera okna State ani okien wyników.
 * Wszystkie operacje na obiektach GUI i ładowanie projektu wykonuje EDT.
 * Symulację, wybór plików z katalogu i zapis wykonuje jeden SwingWorker.
 */
public final class XTPNBatchTests {
    private static final String TITLE = "Testy xTPN • HX";
    private static boolean busy; // tylko EDT

    private XTPNBatchTests() { }

    public static JButton button(GUIManager gui) {
        JButton b = new JButton("", Tools.getResIcon48("/icons/toolbar/test01.png"));
        b.setPreferredSize(new Dimension(50, 50));
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.getAccessibleContext().setAccessibleName("Testy");
        b.setToolTipText("Testy • uruchom serię xTPN z katalogu");
        b.addActionListener(event -> choose(gui));
        return b;
    }

    private static void choose(GUIManager gui) {
        if (busy) return;
        busy = true;
        try {
            checkReady(gui, true);
            JFileChooser chooser = new JFileChooser(gui.getLastPath());
            chooser.setDialogTitle("Testy HX • wybierz katalog z plikami .project");
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setAcceptAllFileFilterUsed(false);
            if (chooser.showDialog(gui.getFrame(), "Rozpocznij testy") != JFileChooser.APPROVE_OPTION) return;
            checkReady(gui, true);
            showProgress(gui, chooser.getSelectedFile().toPath().toAbsolutePath());
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(gui.getFrame(), message(ex), TITLE, JOptionPane.WARNING_MESSAGE);
        } finally {
            busy = false;
        }
    }

    private static void checkReady(GUIManager gui, boolean requireEmpty) {
        var net = gui.getWorkspace().getProject();
        var pn = net.getSimulator();
        var xtpn = net.getSimulatorXTPN();
        var state = gui.accessStateSimulatorWindow();
        var stateX = gui.accessStateSimulatorXTPNWindow();
        if (net.isSimulationActive()
                || (pn != null && pn.getSimulatorStatus() != GraphicalSimulator.SimulatorMode.STOPPED)
                || (xtpn != null && xtpn.getsimulatorStatusXTPN() != GraphicalSimulatorXTPN.SimulatorModeXTPN.STOPPED)
                || (state != null && (state.isWorkInProgress() || state.isVisible()))
                || (stateX != null && (stateX.isWorkInProgress() || stateX.isVisible()))) {
            throw new IllegalStateException("Zatrzymaj symulacje i zamknij okna State Simulator.");
        }
        if (gui.getNetChangeStatus() || (requireEmpty && (!net.getNodes().isEmpty()
                || !net.getArcs().isEmpty() || (net.getFileName() != null && !net.getFileName().isBlank())))) {
            throw new IllegalStateException("Testy wymagają pustego projektu bez zmian.\n"
                    + "Zapisz swoją pracę, wybierz Nowy projekt i ponownie kliknij Testy.");
        }
        if ("1".equals(gui.getSettingsManager().getValue("simXTPNmassAction"))) {
            throw new IllegalStateException("Wyłącz globalny MAK. Próba MAK włącza go lokalnie.");
        }
    }

    private record Progress(int done, int total, String activity, String detail) { }

    private static void showProgress(GUIManager gui, Path directory) {
        JDialog dialog = new JDialog(gui.getFrame(), TITLE, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel body = new JPanel(new BorderLayout(8, 10));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        JLabel stage = new JLabel("Wyszukiwanie plików .project…");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        bar.setStringPainted(true);
        JTextArea detail = new JTextArea(5, 58);
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setText(directory.toString());
        JPanel header = new JPanel(new GridLayout(2, 1, 0, 6));
        header.add(stage);
        header.add(bar);
        body.add(header, BorderLayout.NORTH);
        body.add(new JScrollPane(detail), BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        JButton close = new JButton("Zatrzymaj po tym pliku");
        footer.add(close);
        body.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(body);
        dialog.pack();
        dialog.setLocationRelativeTo(gui.getFrame());

        Batch batch = new Batch(gui, directory, p -> {
            bar.setIndeterminate(false);
            bar.setMaximum(Math.max(1, p.total()));
            bar.setValue(p.done());
            bar.setString(p.done() + " / " + p.total());
            stage.setText(p.activity());
            detail.setText(p.detail());
            detail.setCaretPosition(0);
        });
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override protected String doInBackground() throws Exception {
                return batch.run();
            }

            @Override protected void done() {
                bar.setIndeterminate(false);
                try {
                    stage.setText(get());
                    detail.setText(batch.summary() + batch.location());
                } catch (Exception ex) {
                    if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                    stage.setText("Seria przerwana • sprawdź raport i stan projektu");
                    detail.setText(message(ex) + "\n" + batch.summary() + batch.location());
                } finally {
                    detail.setCaretPosition(0);
                    close.setText("Zamknij");
                    close.setEnabled(true);
                    dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
                }
            }
        };
        close.addActionListener(event -> {
            if (dialog.getDefaultCloseOperation() == WindowConstants.DISPOSE_ON_CLOSE) {
                dialog.dispose();
            } else {
                batch.stop = true;
                close.setEnabled(false);
                close.setText("Kończenie próby…");
            }
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) { worker.execute(); }
            @Override public void windowClosing(WindowEvent e) {
                if (dialog.getDefaultCloseOperation() == WindowConstants.DO_NOTHING_ON_CLOSE) close.doClick(0);
            }
        });
        dialog.setVisible(true);
    }

    private static String message(Throwable t) {
        if (t instanceof ExecutionException && t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    // Żadnego czekania na worker z EDT. Publikacja postępu i odczyt modelu są uporządkowane.
    private static <T> T onEdt(Callable<T> code) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return code.call();
        FutureTask<T> call = new FutureTask<>(code);
        SwingUtilities.invokeAndWait(call);
        try {
            return call.get();
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof Exception cause) throw cause;
            throw ex;
        }
    }

    private static final class Batch {
        private final GUIManager gui;
        private final Path directory;
        private final Consumer<Progress> progress;
        private final List<Component> hidden = new ArrayList<>();
        private final LinkedHashSet<String> ids = new LinkedHashSet<>();
        private final List<String> differences = new ArrayList<>();
        private volatile boolean stop;
        private boolean usedProject;
        private Path output;
        private int total, done, ok, diff, review, skipped, errors;

        Batch(GUIManager gui, Path directory, Consumer<Progress> progress) {
            this.gui = gui;
            this.directory = directory;
            this.progress = progress;
        }

        private String summary() {
            return "OK " + ok + "    DIFF " + diff + "    Do porównania " + review
                    + "    Pominięte " + skipped + "    Błędy " + errors
                    + "\nPliki " + done + "/" + total + "    Różne próby HX " + ids.size()
                    + (differences.isEmpty() ? "" : "\nDIFF   " + String.join(", ", differences));
        }

        private String location() {
            return output == null ? "" : "\nRaport UTF-8\n" + output;
        }

        private void show(String status, String description) throws Exception {
            Progress p = new Progress(done, total, status, description);
            onEdt(() -> { progress.accept(p); return null; });
        }

        String run() throws Exception {
            List<Path> projects;
            try (var files = Files.list(directory)) {
                var byName = Comparator.comparing((Path f) -> f.getFileName().toString(),
                        String.CASE_INSENSITIVE_ORDER).thenComparing(Path::toString);
                projects = files.filter(f -> f.getFileName().toString()
                                .toLowerCase(Locale.ROOT).endsWith(".project"))
                        .filter(f -> Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS))
                        .sorted(byName).toList();
            }
            total = projects.size();
            if (total == 0) {
                show("Brak plików .project", directory.toString());
                return "Brak plików .project w wybranym katalogu";
            }
            return runFiles(projects);
        }

        private String runFiles(List<Path> files) throws Exception {
            LocalDateTime start = LocalDateTime.now();
            String stamp = start.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            output = Files.createTempFile(directory, "Holmes_HX_" + stamp + "_", ".txt");
            try (BufferedWriter out = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
                out.write("HOLMES HX BATCH/1  start=" + start + "  files=" + total + "\n"
                        + "base in HX/1 identifies the original test suite, not the current build.\n");
                out.flush();
                try {
                    try {
                        for (Path file : files) {
                            if (stop) break;
                            String name = file.getFileName().toString();
                            show("Plik " + (done + 1) + " z " + total + "  •  " + name, summary() + location());
                            if (stop) break;
                            out.write("\n=== FILE " + (done + 1) + "  " + name + " ===\n");
                            out.flush();
                            String result = runFile(file);
                            out.write(result);
                            out.write("\n=== END FILE ===\n");
                            out.flush();
                            done++;
                        }
                    } finally {
                        onEdt(() -> { cleanup(); return null; });
                    }
                } catch (Exception ex) {
                    out.write("\nABORT " + message(ex) + "\n" + summary() + "\n");
                    throw ex;
                }
                boolean cancelled = done < total;
                String status = cancelled ? "Zatrzymano serię" : errors > 0 ? "Zakończono z błędami"
                        : skipped > 0 ? "Zakończono z pominięciami" : "Zakończono serię";
                out.write("\n=== SUMMARY ===\n" + summary() + "\nHX   " + String.join(", ", ids)
                        + "\nEND BATCH " + (cancelled ? "STOPPED" : "FINISHED") + "  " + LocalDateTime.now() + "\n");
                out.flush();
                show(status, summary() + location());
                return status;
            }
        }

        // Tu można podłączyć kolejny zestaw prób. Identyfikator pochodzi z modelu, nie z nazwy pliku.
        private String runFile(Path file) throws Exception {
            try {
                if (!isHX(file)) {
                    skipped++;
                    return "SKIP  Brak nagłówka sieci xTPN lub miejsca HX_ w formacie pakietu.";
                }
                XTPNStateTests test = onEdt(() -> load(file));
                show("Symulacja  •  " + file.getFileName(), summary() + location());
                JProgressBar sink = onEdt(() -> new JProgressBar() {
                    @Override public Graphics getGraphics() { return null; }
                    @Override public void update(Graphics g) { }
                    @Override public void setValue(int n) { }
                    @Override public void setMaximum(int n) { }
                });
                String report = test.executeTest(sink);
                String id = report.split("\\s+", 3)[1];
                String check = report.lines().filter(line -> line.startsWith("CHECK ")).findFirst().orElse("");
                if (!report.contains("\nmodelRestored=true\n")) {
                    errors++;
                    stop = true;
                    return report + "\nERROR Nie przywrócono modelu. Wstrzymano kolejne testy.";
                }
                if (report.contains("\nERROR ") || check.isEmpty() || !report.endsWith("END HX " + id + "\n")) {
                    errors++;
                } else {
                    ids.add(id);
                    if (check.equals("CHECK OK")) ok++;
                    else if (check.equals("CHECK DIFF")) {
                        diff++;
                        differences.add(id);
                    } else review++;
                }
                return report;
            } catch (IOException | IllegalArgumentException ex) {
                errors++;
                return "ERROR " + ex;
            } catch (RuntimeException ex) {
                errors++;
                stop = true;
                return "ERROR " + ex + "\nWstrzymano serię. Sprawdź stan projektu.";
            }
        }

        // Wstępny filtr poza EDT. Pełną kontrolę struktury przeprowadza XTPNStateTests.
        private static boolean isHX(Path file) throws IOException {
            try (var in = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) {
                boolean xtpn = false;
                String line;
                while ((line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.equals("Net type: XTPN")) xtpn = true;
                    if (line.startsWith("<Place name:")) return xtpn && line.startsWith("<Place name:HX_");
                }
                return false;
            }
        }

        private XTPNStateTests load(Path file) {
            checkReady(gui, !usedProject);
            usedProject = true;
            GUIController controller = GUIController.access();
            boolean refresh = controller.canRefresh();
            try {
                controller.setRefresh(false);
                // readProject sam wywołuje newProjectInitiated(). Nie podmieniamy instancji PetriNet.
                if (!new ProjectReader().readProject(file.toString()))
                    throw new IllegalArgumentException("ProjectReader nie wczytał pliku. Zobacz dziennik Holmesa.");
                var net = gui.getWorkspace().getProject();
                var test = new XTPNStateTests(gui);
                // HX ma jeden stan. Odrzuć plik, jeśli zapisane M0 różni się od
                // bieżącego znakowania, z którego State tworzy własną kopię.
                var initial = net.accessStatesManager().getMultiset_M(0);
                var places = net.getPlaces();
                if (initial == null || initial.getMultiset_M_Size() != places.size())
                    throw new IllegalArgumentException("Niepoprawny rozmiar M0.");
                for (int i = 0; i < places.size(); i++) {
                    var p = (PlaceXTPN) places.get(i);
                    var current = p.isGammaModeActive() ? p.accessMultiset() : List.of((double) p.getTokensNumber());
                    if (p.isGammaModeActive() != initial.isPlaceStoredAsGammaActive(i)
                            || !current.equals(initial.accessMultiset_K(i)))
                        throw new IllegalArgumentException("Niezgodne M0 dla " + p.getName());
                }
                // Rysowanie na EDT nie powinno czytać multizbioru zmienianego przez symulator.
                for (var panel : net.getGraphPanels()) {
                    if (panel.isVisible()) {
                        hidden.add(panel);
                        panel.setVisible(false);
                    }
                }
                return test;
            } finally {
                controller.setRefresh(refresh);
            }
        }

        private void cleanup() {
            if (!usedProject) return;
            try {
                if (gui.getNetChangeStatus() || !gui.reset.newProjectInitiated())
                    throw new IllegalStateException("Nie udało się wrócić do pustego projektu.");
            } finally {
                for (Component panel : hidden) panel.setVisible(true);
                hidden.clear();
                gui.getWorkspace().getProject().repaintAllGraphPanels();
            }
        }
    }
}