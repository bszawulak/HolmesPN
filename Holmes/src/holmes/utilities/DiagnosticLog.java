package holmes.utilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Local development trace. Disable with -Dholmes.diagnostics=false before starting Holmes.
 * Supply fixed labels, counts and flags only. Never pass paths, names, descriptions or model contents.
 * Start one operation outside the computation and complete it once, possibly on a different thread.
 */
public final class DiagnosticLog {
    private static final long LIMIT = 1024 * 1024;
    private static final Operation NOOP = new Operation(0, "");
    private static final boolean ENABLED = enabled();
    private static final String SESSION = Long.toHexString(System.currentTimeMillis()) + "-" +
            Long.toHexString(System.nanoTime());
    private static long next;
    private static boolean opened, closed;
    private static Path file;

    private DiagnosticLog() {}

    private static boolean enabled() {
        try {
            return Boolean.parseBoolean(System.getProperty("holmes.diagnostics", "true"));
        } catch (SecurityException denied) {
            return false;
        }
    }

    public static boolean isEnabled() {
        return ENABLED;
    }

    /** Also initialized lazily for callers using an alternative entry point. */
    public static synchronized void beginSession() {
        if (!ENABLED || opened || closed) return;
        try {
            file = Path.of("log", "diagnostic.log").toAbsolutePath();
            Files.createDirectories(file.getParent());
            if (!append("SESSION_START java=" + Runtime.version().feature())) return;
            opened = true;
            Runtime.getRuntime().addShutdownHook(new Thread(DiagnosticLog::endSession, "Holmes-diagnostic-close"));
        } catch (IOException | RuntimeException ignored) {
            // Diagnostics must not depend on Swing or on the regular Holmes console.
        }
    }

    private static synchronized void endSession() {
        if (opened && !closed) {
            closed = true;
            append("SESSION_END");
        }
    }

    public static synchronized Operation start(String operation, String details) {
        if (!ENABLED || closed) return NOOP;
        if (!opened) beginSession();
        if (!opened) return NOOP;
        Operation op = new Operation(++next, clean(operation));
        return append(op.header + "START" + fields(details)) ? op : NOOP;
    }

    public static final class Operation {
        private final String header;
        private final long started = System.nanoTime();
        private boolean done;

        private Operation(long id, String label) {
            header = "id=" + id + " op=" + label + " ";
        }

        public void success(String details) { finish("OK", details); }
        public void cancel(String details)  { finish("CANCEL", details); }
        public void stop(String details)    { finish("STOP", details); }
        public void fail(String reason)     { finish("ERROR", reason); }
        public void fail(Throwable ex)      { fail("", ex); }

        public void fail(String details, Throwable ex) {
            if (this == NOOP) return;
            // Exception messages often include absolute paths or fragments of project data.
            String cause = ex == null ? "unknown" : ex.getClass().getName();
            if (ex != null) {
                try {
                    for (StackTraceElement frame : ex.getStackTrace()) {
                        if (frame.getClassName().startsWith("holmes.")) {
                            cause += " at=" + frame.getClassName() + "." + frame.getMethodName()
                                    + ":" + frame.getLineNumber();
                            break;
                        }
                    }
                } catch (RuntimeException ignored) {
                    // The exception class alone is still useful.
                }
            }
            finish("ERROR", clean(details) + " cause=" + cause);
        }

        private void finish(String result, String details) {
            if (this == NOOP) return;
            synchronized (DiagnosticLog.class) {
                if (done || closed) return;
                done = true;
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                append(header + result + " ms=" + ms + fields(details));
            }
        }
    }

    private static String fields(String text) {
        String value = clean(text);
        return value.isEmpty() ? "" : " " + value;
    }

    private static String clean(String value) {
        if (value == null) return "";
        String shortValue = value.length() > 512 ? value.substring(0, 509) + "..." : value;
        return shortValue.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ')
                .replace('\u2028', ' ').replace('\u2029', ' ').trim();
    }

    // Only called under DiagnosticLog.class. No open file handles between entries.
    private static boolean append(String event) {
        try {
            byte[] line = (Instant.now() + " session=" + SESSION + " " + event + System.lineSeparator())
                    .getBytes(StandardCharsets.UTF_8);
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return false;
                if (Files.size(file) + line.length > LIMIT) {
                    Path last = file.resolveSibling("diagnostic.log.1");
                    Path older = file.resolveSibling("diagnostic.log.2");
                    if (Files.exists(last, LinkOption.NOFOLLOW_LINKS)) {
                        if (!Files.isRegularFile(last, LinkOption.NOFOLLOW_LINKS)
                                || Files.isDirectory(older, LinkOption.NOFOLLOW_LINKS)) return false;
                        Files.move(last, older, StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(file, last);
                }
            }
            Files.write(file, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
            return true;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }
}
