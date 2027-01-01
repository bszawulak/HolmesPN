package holmes;

import javax.swing.*;

import holmes.darkgui.GUIManager;

/**
 * Główna klasa programu. Jedna metoda, odpowiedzialna za tworzenie środowiska graficznego Holmes. I całej reszty.
 * Przy okazji jedyna zrozumiała. Garść sucharów poniżej, wszędzie dalej w kodzie jest już tylko gorzej.
 *
 * [2022-06-21] Wrócilem. MR.
 * [2022-07-01] Jak sie nazywa szersza langusta? wangusta!
 * "Czy położyłby się Pan pod kroplówką obsługiwaną przez ten algorytm? -A co by w niej było? -Denaturat." A.D. circa 2001
 * [2024-02-06] rozwój trwa, tym razem z copilotem
 * [2026-02-25] Tu był złośliwy komentarz o wersjonowaniu i Mavenie. Opisze swoje opinię grzeczniej, znanym żartem:
 * "Każda modlitwa jest wysłuchiwana. Odpowiedź niemal zawsze brzmi: 'Nie'."
 * [2026-12-30 - 2027-styczeń aż powstanie Holmes 3.0]:
 *    Moira: Pierwotnie miał to być audyt jednego okna
 *    Sigma: A co się stało?
 *    Moira: Otworzyliśmy je.
 */
public class Main {
    public static GUIManager guiManager;

    /** IDE entry. The distributed JAR starts with the independent Java 8 launcher. */
    public static void main(String[] args) {
        try {
            launch(step -> System.err.println("Holmes startup: " + step));
        } catch (Throwable problem) {
            // The IDE has a console. Never lose the cause in a message-only catch.
            problem.printStackTrace(System.err);
            System.exit(1);
        }
    }

    /** Called reflectively by HolmesLauncher. Keep the signature independent of both modules. */
    public static void launch(java.util.function.Consumer<String> progress) throws Throwable {
        var trace = holmes.utilities.DiagnosticLog.start("app.start", "java=" + Runtime.version().feature());
        try {
            progress.accept("SWING_DISPATCH");
            Runnable fiatLux = () -> {
                progress.accept("SWING_EDT");
                progress.accept("MAIN_FRAME");
                JFrame frame = new JFrame("Holmes");
                progress.accept("GUI_MANAGER");
                guiManager = new GUIManager(frame, progress); // and pray
                if (!frame.isShowing()) throw new IllegalStateException("Main window is not visible");
                progress.accept("WINDOW_READY");
            };
            // Propagate the original failure to the launcher before reporting success.
            if (SwingUtilities.isEventDispatchThread()) fiatLux.run();
            else SwingUtilities.invokeAndWait(fiatLux);
            trace.success("window=ready");
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException && failure.getCause() != null
                    ? failure.getCause() : failure;
            trace.fail(cause);
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            throw cause;
        }
    }
}
