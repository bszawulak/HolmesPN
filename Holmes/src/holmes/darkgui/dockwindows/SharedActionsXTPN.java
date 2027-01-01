package holmes.darkgui.dockwindows;

import holmes.darkgui.GUIManager;
import holmes.darkgui.StateAccess;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.petrinet.elements.TransitionXTPN.Interval;
import holmes.petrinet.elements.TransitionXTPN.Timing;
import holmes.workspace.WorkspaceSheet;

import javax.swing.*;
import java.awt.Color;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.ActionEvent;
import java.util.List;
import java.util.function.Predicate;

@SuppressWarnings({"unused", "UnusedReturnValue"})
public class SharedActionsXTPN {
    private static final SharedActionsXTPN singleton = new SharedActionsXTPN();
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private SharedActionsXTPN() {
    }

    /**
     * Metoda dostępu do kontrolera.
     * @return (<b>GUIController</b>) obiekt kontrolera.
     */
    public static SharedActionsXTPN access() {
        return singleton;
    }

    public enum ModeSwitch { ALPHA, BETA, CLASSICAL }

    /** Toggle flags only. Never infer a mode from bounds or replace saved times. */
    public boolean switchTimingMode(TransitionXTPN t, ElementLocation location, ModeSwitch mode, Component parent) {
        if (!canEditTransition(t, location, parent))
            return false;
        Timing before = t.timing();
        Interval a = before.alpha(), b = before.beta();
        switch (mode) {
            case ALPHA -> a = a.withMode(!a.enabled());
            case BETA -> b = b.withMode(!b.enabled());
            case CLASSICAL -> {
                if (!before.classical()) {
                    String[] options = {lang.getText("confirm"), lang.getText("cancel")};
                    if (JOptionPane.showOptionDialog(parent, lang.getText("SM8_disableBoth"),
                            lang.getText("SAXTPN_entry003t"), JOptionPane.YES_NO_OPTION,
                            JOptionPane.QUESTION_MESSAGE, null, options, options[1]) != 0)
                        return false;
                }
                a = a.withMode(before.classical());
                b = b.withMode(before.classical());
            }
        }
        if (!commitTiming(t, location, before, new Timing(a, b), parent))
            return false;

        // Do not leave the mouse wheel attached to a label that just disappeared.
        if (overlord.getNameLocChangeNode() == t) {
            var moving = overlord.getNameLocChangeMode();
            if ((moving == GUIManager.locationMoveType.ALPHA && !a.enabled())
                    || (moving == GUIManager.locationMoveType.BETA && !b.enabled())
                    || (moving == GUIManager.locationMoveType.TAU && !a.enabled() && !b.enabled()))
                overlord.setNameLocationChangeMode(null, null, GUIManager.locationMoveType.NONE);
        }

        // Both editors use the same panel refresh, including on secondary sheets.
        reselect(location);
        return true;
    }

    private void reselect(ElementLocation location) {
        int sheet = overlord.IDtoIndex(location.getSheetID());
        overlord.getWorkspace().getSheets().get(sheet).getGraphPanel()
                .getSelectionManager().selectOneElementLocation(location);
    }

    /** Kolor OFF zależy od widoku. W trybie ON wracamy do kolorów bieżącego motywu. */
    public enum TimeView {
        PANEL(0xB77E1D, 0x191207),
        DETAILS(0xFFF2D5, 0x5C3607);

        private final Color background, foreground;

        TimeView(int background, int foreground) {
            this.background = new Color(background);
            this.foreground = new Color(foreground);
        }

        public void transition(XTPNTimeSpinner lower, XTPNTimeSpinner upper, boolean active) {
            // Także przy OFF użytkownik może przygotować granice na później.
            String hint = lang.getText(active ? "SM8_onTip" : "SM8_offTip");
            for (XTPNTimeSpinner spinner : new XTPNTimeSpinner[] {lower, upper}) {
                spinner.field().setToolTipText(hint);
                style(spinner.field(), active);
            }
        }

        public void place(XTPNTimeSpinner lower, XTPNTimeSpinner upper, boolean active) {
            for (XTPNTimeSpinner spinner : new XTPNTimeSpinner[] {lower, upper}) {
                spinner.setEnabled(active);
                style(spinner.field(), active);
            }
        }

        private void style(JFormattedTextField field, boolean active) {
            // Nimbus maluje nieaktywną γ na szaro pomimo setBackground. Tylko dla tych dwóch pól
            // zastępujemy malowanie wyłączonego edytora, bez zmiany globalnego motywu.
            if (!field.isEnabled() && UIManager.getLookAndFeel() instanceof javax.swing.plaf.nimbus.NimbusLookAndFeel
                    && field.getClientProperty("Nimbus.Overrides") == null) {
                UIDefaults colors = new UIDefaults();
                Painter<JComponent> fill = (g, c, w, h) -> {
                    g.setColor(c.getBackground());
                    g.fillRect(0, 0, w, h);
                };
                colors.put("Spinner:Panel:\"Spinner.formattedTextField\"[Disabled].backgroundPainter", fill);
                field.putClientProperty("Nimbus.Overrides", colors);
            }
            field.setBackground(active ? UIManager.getColor("FormattedTextField.background") : background);
            field.setForeground(active ? UIManager.getColor("FormattedTextField.foreground") : foreground);
            field.setDisabledTextColor(active ? UIManager.getColor("FormattedTextField.inactiveForeground") : foreground);
        }
    }

    /**
     * Metoda przełącza status trybu Gamma dla miejsca. Używana przez okno główne oraz okno informacji o tranzycji.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param place (<b>PlaceXTPN</b>) obiekt miejsca.
     * @param caller (<b>JFrame</b>) obiekt okna wywołującego (null dla głównego okna programu).
     * @param gammaVisibilityButton (<b>HolmesRoundedButton</b>) obiekt przycisku widoczności zakresu gamma.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego miejsca.
     */
    public void buttonGammaSwitchMode(ActionEvent e, PlaceXTPN place, JFrame caller, HolmesRoundedButton gammaVisibilityButton, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        int tokensNum = place.getTokensNumber();
        if (!StateAccess.allowGammaChange(place, place.isGammaModeActive(), tokensNum, button))
            return;
        if (place.isGammaModeActive()) {
            //zapytać czy wyłączyć, konwersja kasowanie arrayListy
            String[] options = {lang.getText("SAXTPN_entry004opt1"), lang.getText("SAXTPN_entry004opt2")};
            //int answer = JOptionPane.showOptionDialog(null, "Turning \u03B3-mode off will clear " +
            //                "all times of tokens ("+tokensNum+") and \nas a result place will have classical PN features."  +
            //                "\nTransform XTPN place into classical place?",
            //        "Transformation into classical place",
            //        JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            int answer = JOptionPane.showOptionDialog(null,
                    lang.getText("SAXTPN_entry004_1")+tokensNum+lang.getText("SAXTPN_entry004_2"),
                    lang.getText("SAXTPN_entry004t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            //cancel
            if (answer == 0 && StateAccess.allowGammaChange(place, true, tokensNum, button)) { //redukcja do klasycznego miejsca
                button.setNewText("<html><center>Gamma<br>OFF</center></html>");
                button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");

                place.transformXTPNintoPNpace();

                overlord.getWorkspace().getProject().invalidateXTPNContinuation();
                overlord.markNetChange();
                overlord.getWorkspace().getProject().repaintAllGraphPanels();
                button.setFocusPainted(false);
                WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(elementLocation.getSheetID()));
                ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);

                gammaVisibilityButton.setEnabled(false);
            }
        } else {
            //zapytać czy wyłączyć, konwersja kasowanie arrayListy
            String[] options = {lang.getText("SAXTPN_entry005opt1"), lang.getText("SAXTPN_entry005opt2")};
            int answer = JOptionPane.showOptionDialog(null,
                    lang.getText("SAXTPN_entry005_1")+tokensNum+lang.getText("SAXTPN_entry005_2"),
                    lang.getText("SAXTPN_entry005t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            //cancel
            if (answer == 0 && StateAccess.allowGammaChange(place, false, tokensNum, button)) { //transformacja PN -> XTPN
                button.setNewText("<html><center>Gamma<br>ON</center></html>");
                button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");

                place.transformIntoXTPNplace();

                overlord.getWorkspace().getProject().invalidateXTPNContinuation();
                overlord.markNetChange();
                overlord.getWorkspace().getProject().repaintAllGraphPanels();
                button.setFocusPainted(false);
                WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(elementLocation.getSheetID()));
                ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);

                gammaVisibilityButton.setEnabled(true);
            }
        }
    }

    /**
     * Obsługa przełącznika widoczności zakresu alfa nad tranzycją.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param alphaLocChangeButton (<b>HolmesRoundedButton</b>) przycisk zmiany lokalizacji zakresów alfa.
     * @param alphaLocChangeMode (<b>boolean</b>) jeśli true, to znaczy, że kliknięto tryb zmiany lokalizacji w oknie głównym.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     * @return (<b>boolean</b>) alphaLocChangeMode
     */
    public boolean alphaVisButtonAction(ActionEvent e, TransitionXTPN transition, HolmesRoundedButton alphaLocChangeButton
            , boolean alphaLocChangeMode, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (transition.isAlphaRangeVisible()) { //wyłączamy
            transition.setAlphaRangeVisibility(false);
            button.setNewText("<html>\u03B1:hidden<html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");

            alphaLocChangeButton.setEnabled(false);
        } else { // włączamy
            transition.setAlphaRangeVisibility(true);
            button.setNewText("<html>\u03B1:visible<html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");
            alphaLocChangeMode = false;
            overlord.setNameLocationChangeMode(null, null, GUIManager.locationMoveType.NONE);
        }
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        reselect(elementLocation);

        return alphaLocChangeMode;
    }

    /**
     * Obsługa przełącznika widoczności zakresu beta nad tranzycją.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param betaLocChangeButton (<b>HolmesRoundedButton</b>) przycisk zmiany lokalizacji zakresów beta.
     * @param betaLocChangeMode (<b>boolean</b>) jeśli true, to znaczy, że kliknięto tryb zmiany lokalizacji w oknie głównym.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     * @return (<b>boolean</b>) alphaLocChangeMode
     */
    public boolean betaVisButtonAction(ActionEvent e, TransitionXTPN transition, HolmesRoundedButton betaLocChangeButton
            , boolean betaLocChangeMode, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (transition.isBetaRangeVisible()) { //wyłączamy
            transition.setBetaRangeVisibility(false);
            button.setNewText("<html>\u03B2:hidden<html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");

            betaLocChangeButton.setEnabled(false);
        } else { //włączamy
            transition.setBetaRangeVisibility(true);
            button.setNewText("<html>\u03B2:visible<html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");

            betaLocChangeMode = false;
            overlord.setNameLocationChangeMode(null, null, GUIManager.locationMoveType.NONE);
        }
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        reselect(elementLocation);

        return betaLocChangeMode;
    }

    /**
     * Obsługa przełącznika widoczności czasów tau nad tranzycją.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param tauLocChangeButton (<b>HolmesRoundedButton</b>) przycisk zmiany lokalizacji czasów tau.
     * @param tauLocChangeMode (<b>boolean</b>) jeśli true, to znaczy, że kliknięto tryb zmiany lokalizacji w oknie głównym.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     * @return (<b>boolean</b>) alphaLocChangeMode
     */
    public boolean tauVisButtonAction(ActionEvent e, TransitionXTPN transition, HolmesRoundedButton tauLocChangeButton
            , boolean tauLocChangeMode, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (transition.isTauTimerVisible()) { //wyłączamy
            transition.setTauTimersVisibility(false);
            button.setNewText("<html>\u03C4:hidden<html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");
            tauLocChangeButton.setEnabled(false);
        } else { //włączamy
            transition.setTauTimersVisibility(true);
            button.setNewText("<html>\u03C4:visible<html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");
            tauLocChangeMode = false;
            overlord.setNameLocationChangeMode(null, null, GUIManager.locationMoveType.NONE);
        }
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        reselect(elementLocation);

        return tauLocChangeMode;
    }

    private boolean canEditTransition(TransitionXTPN t, ElementLocation location, Component parent) {
        var project = overlord.getWorkspace().getProject();
        return t.getElementLocations().contains(location) && project.getTransitions().contains(t)
                && StateAccess.allow(project, true, parent);
    }

    public boolean setAlfaMinTime(double value, TransitionXTPN t, ElementLocation location) {
        return editBound(t, location, true, true, value);
    }

    public boolean setAlfaMaxTime(double value, TransitionXTPN t, ElementLocation location) {
        return editBound(t, location, true, false, value);
    }

    public boolean setBetaMinTime(double value, TransitionXTPN t, ElementLocation location) {
        return editBound(t, location, false, true, value);
    }

    public boolean setBetaMaxTime(double value, TransitionXTPN t, ElementLocation location) {
        return editBound(t, location, false, false, value);
    }

    private boolean editBound(TransitionXTPN t, ElementLocation location, boolean alpha, boolean lower, double value) {
        if (!Double.isFinite(value) || value < 0)
            return false;
        Timing before = t.timing();
        Interval old = alpha ? before.alpha() : before.beta();
        if (value == (lower ? old.min() : old.max()))
            return true;
        Component parent = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (!canEditTransition(t, location, parent))
            return false;

        double min = lower ? value : old.min();
        double max = lower ? old.max() : value;
        if (min > max || min < 0) {
            // A disabled interval in an old project can still contain a negative sentinel.
            // Offer an explicit repair. Never copy a negative bound to the other field.
            String symbol = alpha ? "α" : "β";
            var format = new XTPNTimeFormatter(Double.MAX_VALUE);
            String lo = format.valueToString(min), hi = format.valueToString(max);
            String[] options = {lang.getText("SM8_raise").formatted(symbol, lo),
                    lang.getText("SM8_lower").formatted(symbol, hi), lang.getText("cancel")};
            int choice;
            if (min < 0 || max < 0) {
                String[] repair = {lang.getText("SM8_pair").formatted(format.valueToString(value)), options[2]};
                int answer = JOptionPane.showOptionDialog(parent, lang.getText("SM8_invalid").formatted(symbol),
                        lang.getText("SM8_conflict"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                        null, repair, repair[1]);
                if (answer != 0)
                    return false;
                choice = lower ? 0 : 1;
            } else {
                choice = JOptionPane.showOptionDialog(parent, lang.getText("SM8_order").formatted(symbol, lo, hi),
                        lang.getText("SM8_conflict"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
                        null, options, options[lower ? 0 : 1]);
            }
            if (choice == 0)
                max = min;
            else if (choice == 1)
                min = max;
            else
                return false;
        }
        Interval range = new Interval(old.enabled(), min, max);
        Timing after = alpha ? new Timing(range, before.beta()) : new Timing(before.alpha(), range);
        return commitTiming(t, location, before, after, parent);
    }

    private boolean commitTiming(TransitionXTPN t, ElementLocation location, Timing before, Timing after, Component parent) {
        // A modal dialog runs a nested event loop. Recheck ownership, simulation and data.
        if (!canEditTransition(t, location, parent) || !before.equals(t.timing()))
            return false;
        if (after.equals(before))
            return true;
        if (!after.alpha().validForProject() || !after.beta().validForProject()) {
            String symbol = !after.alpha().validForProject() ? "α" : "β";
            StateAccess.showProblem(parent, lang.getText("SM8_invalid").formatted(symbol));
            return false;
        }

        // Test the final pair, including a proposed repair of an inverted interval.
        // Changes to dormant bounds alone do not introduce a new immediate cycle.
        boolean affectsTiming = after.alpha().affectsTimingComparedTo(before.alpha())
                || after.beta().affectsTimingComparedTo(before.beta());
        if (affectsTiming && (t.isInputTransition() || t.isOutputTransition())
                && after.immediateAt(overlord.simSettings.getCalculationsAccuracy())) {
            StateAccess.showProblem(parent, lang.getText("SM8_boundary"));
            return false;
        }
        t.applyTiming(after);
        var project = overlord.getWorkspace().getProject();
        project.invalidateXTPNContinuation();
        overlord.markNetChange();
        project.repaintAllGraphPanels();
        return true;
    }

    public boolean setGammaMinTime(double value, PlaceXTPN place, ElementLocation location) {
        return setGammaMinTime(value, place, location, null);
    }

    public boolean setGammaMaxTime(double value, PlaceXTPN place, ElementLocation location) {
        return setGammaMaxTime(value, place, location, null);
    }

    public boolean setGammaMinTime(double value, PlaceXTPN place, ElementLocation location, Component parent) {
        return editGamma(value, true, place, location, parent);
    }

    public boolean setGammaMaxTime(double value, PlaceXTPN place, ElementLocation location, Component parent) {
        return editGamma(value, false, place, location, parent);
    }

    /** Najpierw rozstrzygnij oba możliwe konflikty. Do tej chwili nie zmieniaj nawet dolnej granicy. */
    private boolean editGamma(double value, boolean lower, PlaceXTPN place, ElementLocation location, Component parent) {
        var project = overlord.getWorkspace().getProject();
        if (!Double.isFinite(value) || value < 0 || value > Integer.MAX_VALUE
                || !StateAccess.allow(project, true, parent) || !place.isGammaModeActive()
                || !place.getElementLocations().contains(location))
            return false;
        int index = project.getPlaces().indexOf(place);
        if (index < 0)
            return false;

        double oldMin = place.getGammaMinValue(), oldMax = place.getGammaMaxValue();
        double min = lower ? value : oldMin, max = lower ? oldMax : value;
        if (min == oldMin && max == oldMax)
            return true;

        if (place.accessMultiset() == null || place.accessMultiset().size() != place.getTokensNumber()) {
            StateAccess.showProblem(parent, lang.getText("SM2_inconsistent").formatted(index));
            return false;
        }

        // Migawka jest potrzebna tylko przy dialogu. Sprawdź ją po każdym oknie modalnym.
        Predicate<List<Double>> unchanged = ages -> StateAccess.allow(project, true, parent)
                && project.getPlaces().indexOf(place) == index && place.isGammaModeActive()
                && place.getElementLocations().contains(location)
                && place.getGammaMinValue() == oldMin && place.getGammaMaxValue() == oldMax
                && ages.size() == place.getTokensNumber() && ages.equals(place.accessMultiset());
        var snapshot = min > max ? place.copyMultiset() : null;
        if (min > max) {
            var format = new XTPNTimeFormatter(Integer.MAX_VALUE);
            String key = lower ? "SAXTPN_entry010" : "SAXTPN_entry011";
            String[] options = {lang.getText(key + "op1") + format.valueToString(min),
                    lang.getText(key + "op2") + format.valueToString(max), lang.getText(key + "op3")};
            String message = lang.getText(key + "_1") + format.valueToString(value) + " "
                    + lang.getText(key + "_2") + format.valueToString(lower ? oldMax : oldMin)
                    + "\n" + lang.getText(key + "_3");
            int answer = JOptionPane.showOptionDialog(parent, message, lang.getText(key + "t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[lower ? 0 : 1]);
            if (answer == 0)
                max = min;
            else if (answer == 1)
                min = max;
            else
                return false;
            if (!unchanged.test(snapshot))
                return false;
        }

        int expired = 0;
        double oldest = 0;
        if (max != oldMax) {
            for (Double age : place.accessMultiset()) {
                if (age == null || !Double.isFinite(age) || age < 0 || age > Integer.MAX_VALUE) {
                    StateAccess.showProblem(parent, lang.getText("SM2_inconsistent").formatted(index));
                    return false;
                }
                if (age > max) {
                    expired++;
                    oldest = Math.max(oldest, age);
                }
            }
        }
        if (expired > 0) {
            if (snapshot == null)
                snapshot = place.copyMultiset();
            var format = new XTPNTimeFormatter(Integer.MAX_VALUE);
            // Granica jest domknięta. W skrajnym przypadku MAX_VALUE również zachowuje najstarszy token.
            int raised = (int) Math.min(Integer.MAX_VALUE, Math.floor(oldest) + 1);
            String upper = format.valueToString(max);
            String message = lang.getText("SM3_gammaMessage").formatted(upper, index, expired,
                    format.valueToString(oldest), raised, upper);
            String[] options = {lang.getText("SM3_gammaRaise").formatted(raised),
                    expired == 1 ? lang.getText("SM3_gammaRemoveOne") : lang.getText("SM3_gammaRemove").formatted(expired),
                    lang.getText("cancel")};
            int answer = JOptionPane.showOptionDialog(parent, message, lang.getText("SM3_gammaLifetime"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[2]);
            if ((answer != 0 && answer != 1) || !unchanged.test(snapshot))
                return false;
            if (answer == 0) {
                max = raised;
            } else {
                double limit = max;
                snapshot.removeIf(age -> age > limit);
                snapshot.sort(java.util.Collections.reverseOrder());
                place.replaceMultiset(snapshot);
                place.setTokensNumber(snapshot.size());
                place.freeReservedTokens();
            }
        }

        if (min == oldMin && max == oldMax)
            return true;

        place.setGammaMinValue(min, true);
        place.setGammaMaxValue(max, true);
        project.invalidateXTPNContinuation();
        overlord.markNetChange();
        project.repaintAllGraphPanels();
        return true;
    }
}
