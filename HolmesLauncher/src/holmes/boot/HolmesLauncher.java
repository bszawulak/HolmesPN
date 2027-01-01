package holmes.boot;

import java.awt.GraphicsEnvironment;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.function.Consumer;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Entry point of the distributed JAR. Keep this module independent of Holmes
 * and compatible with Java 8, including every class resolved before preflight.
 */
public final class HolmesLauncher {
    private static final String LOG = "Holmes-startup.log";
    private static final int MIN_JAVA = 16;
    private static final int LOG_LIMIT = 512 * 1024;
    private final String run = Long.toHexString(System.currentTimeMillis()) + "-" + Long.toHexString(System.nanoTime());
    private volatile String stage = "LAUNCHER";
    private Path file;
    private boolean firstLine = true;
    private boolean temporary;
    private boolean consoleOnly;
    private String advice = "See the startup report for the failed step.";

    public static void main(String[] args) {
        HolmesLauncher boot = new HolmesLauncher();
        boolean check = args.length == 1 && "--diagnose".equals(args[0]);
        try {
            boot.start(check);
        } catch (Throwable problem) {
            boot.failure(problem, check);
            // A partially built Swing application can leave the AWT thread alive.
            System.exit(1);
        }
    }

    private void start(boolean check) throws Exception {
        File source = null;
        try {
            source = new File(HolmesLauncher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (source.isFile()) file = source.toPath().resolveSibling(LOG);
        } catch (Exception ignored) {
            // A custom loader may not supply a file location.
        }
        if (file == null) {
            try { file = Paths.get(LOG).toAbsolutePath(); }
            catch (RuntimeException ignored) { /* Fall back to a private temporary file. */ }
        }
        write("BEGIN mode=" + (check ? "diagnose" : "normal") + " source=" + source);
        mark("LAUNCHER");
        write("os=" + property("os.name") + " " + property("os.version") + " arch=" + property("os.arch"));
        write("java.version=" + property("java.version") + " vendor=" + property("java.vendor")
                + " vm=" + property("java.vm.name") + " java.home=" + property("java.home"));
        write("working.directory=" + property("user.dir") + " maxHeapMiB=" + (Runtime.getRuntime().maxMemory() / 1048576));
        mark("JAVA_COMPATIBILITY");
        String spec = property("java.specification.version");
        int runtime = feature(spec);
        int required = Math.max(MIN_JAVA, mainFeature());
        write("runtime=" + runtime + " required=" + required);
        if (runtime < required) {
            advice = "This copy needs Java " + required + " or later. Detected Java " + spec
                    + ". Check which Java opens .jar files.";
            throw new IllegalStateException(advice);
        }
        mark("GRAPHICS");
        boolean headless = GraphicsEnvironment.isHeadless();
        write("headless=" + headless);
        if (headless) {
            advice = "No graphical desktop is available. Check the display and java.awt.headless.";
            if (check) System.out.println("WARNING: " + advice);
            // In normal mode the frame constructor provides the real HeadlessException.
        }
        mark("APPLICATION_CLASSES");
        ClassLoader loader = HolmesLauncher.class.getClassLoader();
        Class<?> entry = Class.forName("holmes.Main", false, loader);
        Class.forName("holmes.darkgui.GUIManager", false, loader);
        java.lang.reflect.Method launch = entry.getMethod("launch", Consumer.class);
        if (check) {
            write("CHECK_OK GUI not started");
            System.out.println("Holmes preflight OK. GUI not started. Report: " + location());
            return;
        }

        mark("HANDOFF");
        launch.invoke(null, (Consumer<String>) this::mark);
        write("READY");
    }

    // Read the class header without asking an older VM to define holmes.Main.
    private int mainFeature() throws IOException {
        InputStream input = HolmesLauncher.class.getResourceAsStream("/holmes/Main.class");
        if (input == null) throw new IOException("Missing holmes/Main.class in application");
        try (DataInputStream data = new DataInputStream(input)) {
            if (data.readInt() != 0xcafebabe) throw new IOException("Invalid holmes/Main.class header");
            data.readUnsignedShort();
            return data.readUnsignedShort() - 44;
        }
    }

    static int feature(String version) {
        String value = version.startsWith("1.") ? version.substring(2) : version;
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) end++;
        return Integer.parseInt(value.substring(0, end));
    }

    private static String property(String key) {
        try { return System.getProperty(key, "unknown"); }
        catch (SecurityException ignored) { return "restricted"; }
    }

    private void mark(String step) {
        stage = step;
        write("STAGE " + step);
    }

    private String location() {
        return file == null ? "console only (try Holmes-Diagnose.cmd)" : file.toString();
    }

    private void failure(Throwable thrown, boolean check) {
        Throwable root = thrown;
        while (root instanceof InvocationTargetException && root.getCause() != null) root = root.getCause();
        if ("GRAPHICS".equals(stage))
            advice = "Check your desktop and install a complete Java runtime with java.desktop (AWT and Swing).";
        else if (root instanceof UnsupportedClassVersionError)
            advice = "A component needs a newer Java runtime. Check the Java used for this JAR.";
        else if (root instanceof ClassNotFoundException || root instanceof NoClassDefFoundError
                || root instanceof NoSuchMethodException || (root instanceof IOException && stage.equals("JAVA_COMPATIBILITY")))
            advice = "Check that the JAR is complete and its libraries are present.";
        final String summary = "Holmes could not start.\nStep: " + stage + "\n"
                + root.getClass().getName() + "\n" + advice;
        write("FAILED stage=" + stage + " cause=" + root.getClass().getName() + " advice=" + advice);
        try {
            StringWriter buffer = new StringWriter();
            thrown.printStackTrace(new PrintWriter(buffer));
            write(buffer.toString());
        } catch (Throwable ignored) {
            // Preserve the short record even if the VM cannot allocate a full trace.
        }
        String message = summary + "\nReport: " + location();
        System.err.println(message);
        thrown.printStackTrace(System.err);
        if (check) return;
        try {
            if (!GraphicsEnvironment.isHeadless()) {
                SwingUtilities.invokeAndWait(() -> JOptionPane.showMessageDialog(null,
                        message, "Holmes - startup error", JOptionPane.ERROR_MESSAGE));
            }
        } catch (Throwable ignored) {
            // AWT itself may be the source of the failure. The report is already on disk.
        }
    }

    private synchronized void write(String text) {
        String line = Instant.now() + " run=" + run + " " + text + System.lineSeparator();
        if (!consoleOnly) {
            try {
                if (file == null) throw new IOException("No application directory");
                append(line);
                firstLine = false;
                return;
            } catch (IOException | RuntimeException error) {
                if (!temporary) {
                    temporary = true;
                    try {
                        firstLine = false;
                        file = Files.createTempFile("Holmes-startup-", ".log").toAbsolutePath();
                        append("Startup report redirected (" + error.getClass().getSimpleName() + ")"
                                + System.lineSeparator() + line);
                        return;
                    } catch (IOException | RuntimeException ignored) {
                        // A read-only filesystem must never prevent startup.
                    }
                }
                file = null;
                consoleOnly = true;
            }
        }
        System.err.print(line);
    }

    private void append(String line) throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not a regular file");
            if (firstLine && Files.size(file) >= LOG_LIMIT) {
                Path previous = file.resolveSibling(LOG + ".1");
                if (Files.exists(previous, LinkOption.NOFOLLOW_LINKS)
                        && !Files.isRegularFile(previous, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Cannot rotate the report");
                Files.move(file, previous, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.write(file, line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    }
}
