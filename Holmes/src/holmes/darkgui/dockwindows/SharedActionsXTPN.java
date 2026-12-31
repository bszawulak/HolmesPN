package holmes.darkgui.dockwindows;

import holmes.darkgui.GUIManager;
import holmes.darkgui.StateAccess;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.graphpanel.GraphPanel;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.workspace.WorkspaceSheet;

import javax.swing.*;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.util.List;
import java.util.function.BooleanSupplier;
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

    /**
     * Metoda przełącza status trybu Alfa dla tranzycji. Używana przez okno główne oraz okno informacji o tranzycji.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji.
     * @param caller (<b>JFrame</b>) obiekt okna wywołującego (null dla głównego okna programu).
     * @param tauVisibilityButton (<b>HolmesRoundedButton</b>) obiekt przycisku tau.
     * @param buttonClassicMode (<b>HolmesRoundedButton</b>) obiekt przycisku przełączania trybu klasczynego/XTPN.
     * @param alphaMaxTextField (<b>JFormattedTextField</b>) obiekt pola tekstowego wartości alpha-minimum.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     */
    public void buttonAlphaSwitchMode(ActionEvent e, TransitionXTPN transition, JFrame caller
            , HolmesRoundedButton tauVisibilityButton, HolmesRoundedButton buttonClassicMode
            , JFormattedTextField alphaMaxTextField, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (!canEditTransition(transition, elementLocation, button))
            return;
        if (transition.isAlphaModeActive()) {
            if(transition.isBetaModeActive() && transition.getBetaMinValue() < overlord.simSettings.getCalculationsAccuracy()
                    && transition.getBetaMaxValue() < overlord.simSettings.getCalculationsAccuracy() ) {
                //czyli jeśli BETA=ON, ale bety są ustawione na zero
                if(transition.isInputTransition() || transition.isOutputTransition()) {
                    JOptionPane.showMessageDialog(null,
                            lang.getText("SAXTPN_entry001"), lang.getText("SAXTPN_entry001t"), JOptionPane.ERROR_MESSAGE);
                    return;
                }
            }

            transition.setAlphaModeStatus(false);
            button.setNewText("<html>Alpha: OFF</html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");

            if(!transition.isBetaModeActive()) {
                //jeśli jesteśmy w trybie XTPN, tutaj przechodzimy na klasyczną tranzycję
                buttonClassicMode.setNewText("<html>Classical<html>");
                buttonClassicMode.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");
                tauVisibilityButton.setEnabled(false);

                transition.setTauTimersVisibility(false);
            }
        } else {
            transition.setAlphaModeStatus(true);
            button.setNewText("<html>Alpha: ON</html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");

            //jeśli obie wartości są na zerze i włączamy tryb Alfa, przywróć zakres [0,1]
            if(transition.getAlphaMinValue() < overlord.simSettings.getCalculationsAccuracy()
                    && transition.getAlphaMaxValue() < overlord.simSettings.getCalculationsAccuracy()) {
                transition.setAlphaMaxValue(1.0, false);
                alphaMaxTextField.setValue(transition.getAlphaMaxValue());
            }

            if(!transition.isBetaModeActive()) { //jeśli był tryb klasyczny
                buttonClassicMode.setNewText("<html>XTPN<html>");
                buttonClassicMode.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");
                tauVisibilityButton.setEnabled(true);
                transition.setTauTimersVisibility(true);
            }
        }
        overlord.getWorkspace().getProject().invalidateXTPNContinuation();
        overlord.markNetChange();
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(elementLocation.getSheetID()));
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);
    }

    /**
     * Metoda przełącza status trybu Beta dla tranzycji. Używana przez okno główne oraz okno informacji o tranzycji.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji.
     * @param caller (<b>JFrame</b>) obiekt okna wywołującego (null dla głównego okna programu).
     * @param tauVisibilityButton (<b>HolmesRoundedButton</b>) obiekt przycisku tau.
     * @param buttonClassicMode (<b>HolmesRoundedButton</b>) obiekt przycisku przełączania trybu klasczynego/XTPN.
     * @param betaMaxTextField (<b>JFormattedTextField</b>) obiekt pola tekstowego wartości beta-maximum.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     */
    public void buttonBetaSwitchMode(ActionEvent e, TransitionXTPN transition, JFrame caller
            , HolmesRoundedButton tauVisibilityButton, HolmesRoundedButton buttonClassicMode
            , JFormattedTextField betaMaxTextField, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (!canEditTransition(transition, elementLocation, button))
            return;
        if (transition.isBetaModeActive()) {
            double accuracy = overlord.simSettings.getCalculationsAccuracy();
            if(transition.isAlphaModeActive() && transition.getAlphaMinValue() < accuracy
                    && transition.getAlphaMaxValue() < accuracy ) {
                //czyli jeśli ALFA=ON, ale alfy są ustawione na zero
                if(transition.isInputTransition() || transition.isOutputTransition()) {
                    JOptionPane.showMessageDialog(null,
                            lang.getText("SAXTPN_entry002"), lang.getText("SAXTPN_entry002t"), JOptionPane.ERROR_MESSAGE);
                    return;
                }
            }
            transition.setBetaModeStatus(false);
            button.setNewText("<html>Beta: OFF</html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");

            if(!transition.isAlphaModeActive()) {
                //jeśli jesteśmy w trybie XTPN, tutaj przechodzimy na klasyczną tranzycję
                buttonClassicMode.setNewText("<html>Classical<html>");
                buttonClassicMode.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");
                tauVisibilityButton.setEnabled(false);
                transition.setTauTimersVisibility(false);
            }
        } else {
            transition.setBetaModeStatus(true);
            button.setNewText("<html>Beta: ON</html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");

            //jeśli obie wartości są na zerze i włączamy tryb Alfa, przywróć zakres [0,1]
            double accuracy = overlord.simSettings.getCalculationsAccuracy();
            if(transition.getBetaMinValue() < accuracy && transition.getBetaMaxValue() < accuracy) {
                transition.setBetaMaxValue(1.0, false);
                betaMaxTextField.setValue(transition.getBetaMaxValue());
            }

            if(!transition.isAlphaModeActive()) { //jeśli był tryb klasyczny
                buttonClassicMode.setNewText("<html>XTPN<html>");
                buttonClassicMode.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");
                tauVisibilityButton.setEnabled(true);
                transition.setTauTimersVisibility(true);
            }
        }
        overlord.getWorkspace().getProject().invalidateXTPNContinuation();
        overlord.markNetChange();
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(elementLocation.getSheetID()));
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);
    }

    /**
     * Metoda przełącza status trybu klasycznego/XTPN dla tranzycji. Używana przez okno główne oraz okno informacji o tranzycji.
     * @param e (<b>ActionEvent</b>) obiekt zdarzenia wywołującego.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji.
     * @param caller (<b>JFrame</b>) obiekt okna wywołującego (null dla głównego okna programu).
     * @param alphaMaxTextField (<b>JFormattedTextField</b>) obiekt pola tekstowego wartości alpha-maximum.
     * @param betaMaxTextField (<b>JFormattedTextField</b>) obiekt pola tekstowego wartości beta-maximum.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętej tranzycji.
     */
    public void buttonTransitionToXTPN_classicSwitchMode(ActionEvent e, TransitionXTPN transition, JFrame caller
            , JFormattedTextField alphaMaxTextField, JFormattedTextField betaMaxTextField, ElementLocation elementLocation) {
        HolmesRoundedButton button = (HolmesRoundedButton) e.getSource();
        if (!canEditTransition(transition, elementLocation, button))
            return;
        if (transition.isAlphaModeActive() || transition.isBetaModeActive()) {

            Object[] options = {lang.getText("confirm"), lang.getText("cancel"),};
            int n = JOptionPane.showOptionDialog(null,
                    lang.getText("SAXTPN_entry003"), lang.getText("SAXTPN_entry003t"), JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            if (n != 0 || !canEditTransition(transition, elementLocation, button)) {
                return;
            }

            //jeśli jesteśmy w trybie XTPN, tutaj przechodzimy na klasyczną tranzycję
            transition.setAlphaModeStatus(false);
            transition.setBetaModeStatus(false);
            transition.setTauTimersVisibility(false);

            button.setNewText("<html>Classical<html>");
            button.repaintBackground("amber_bH1_neutr.png", "jade_bH2_hover.png", "jade_bH3_press.png");
            //button.setBackground(Color.RED);
        } else { //wychodzimy z trybu klasycznego
            transition.setAlphaModeStatus(true);
            transition.setBetaModeStatus(true);
            transition.setTauTimersVisibility(true);

            button.setNewText("<html>XTPN<html>");
            button.repaintBackground("jade_bH1_neutr.png", "amber_bH2_hover.png", "amber_bH3_press.png");
            //button.setBackground(Color.GREEN);

            //jeśli obie wartości są na zerze i włączamy tryb Alfa, przywróć zakres [0,1]
            double accuracy = overlord.simSettings.getCalculationsAccuracy();
            if(transition.getAlphaMinValue() < accuracy && transition.getAlphaMaxValue() < accuracy) {
                transition.setAlphaMaxValue(1.0, false);
                alphaMaxTextField.setValue(transition.getAlphaMaxValue());
            }
            //jeśli obie wartości są na zerze i włączamy tryb Alfa, przywróć zakres [0,1]
            if(transition.getBetaMinValue() < accuracy && transition.getBetaMaxValue() < accuracy) {
                transition.setBetaMaxValue(1.0, false);
                betaMaxTextField.setValue(transition.getBetaMaxValue());
            }
        }
        overlord.getWorkspace().getProject().invalidateXTPNContinuation();
        overlord.markNetChange();
        overlord.getWorkspace().getProject().repaintAllGraphPanels();
        button.setFocusPainted(false);
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(elementLocation.getSheetID()));
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);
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
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(0);
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);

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
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(0);
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);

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
        WorkspaceSheet ws = overlord.getWorkspace().getSheets().get(0);
        ws.getGraphPanel().getSelectionManager().selectOneElementLocation(elementLocation);

        return tauLocChangeMode;
    }

    /** Ponowne zatwierdzenie tej samej wartości nie unieważnia stanu zatrzymanego symulatora. */
    private boolean editTransition(TransitionXTPN t, ElementLocation location, BooleanSupplier edit) {
        if (!canEditTransition(t, location, null))
            return false;
        double al = t.getAlphaMinValue(), au = t.getAlphaMaxValue();
        double bl = t.getBetaMinValue(), bu = t.getBetaMaxValue();
        boolean alpha = t.isAlphaModeActive(), beta = t.isBetaModeActive();
        if (!edit.getAsBoolean())
            return false;
        if (al != t.getAlphaMinValue() || au != t.getAlphaMaxValue()
                || bl != t.getBetaMinValue() || bu != t.getBetaMaxValue()
                || alpha != t.isAlphaModeActive() || beta != t.isBetaModeActive()) {
            overlord.getWorkspace().getProject().invalidateXTPNContinuation();
            overlord.markNetChange();
        }
        return true;
    }

    private boolean canEditTransition(TransitionXTPN t, ElementLocation location, Component parent) {
        var project = overlord.getWorkspace().getProject();
        return t.getElementLocations().contains(location) && project.getTransitions().contains(t)
                && StateAccess.allow(project, true, parent);
    }

    /**
     * Metoda ustawia nową wartość czasu alfaMinimum dla tranzycji XTPN.
     * @param newAlphaMin (<b>double</b>>) nowa wartość alfaMinimum.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego węzła tranzycji.
     * @return (<b>boolean</b>) - true, jeżeli zmiana wartości się udała.
     */
    public boolean setAlfaMinTime(double newAlphaMin, TransitionXTPN transition, ElementLocation elementLocation) {
        return newAlphaMin == transition.getAlphaMinValue()
                || editTransition(transition, elementLocation,
                        () -> applyAlfaMinTime(newAlphaMin, transition, elementLocation));
    }

    private boolean applyAlfaMinTime(double newAlphaMin, TransitionXTPN transition, ElementLocation elementLocation) {
        double alfaMax = transition.getAlphaMaxValue();
        if(newAlphaMin > alfaMax) {
            //String[] options = {"Increase \u03B1(max) to \u03B1(min)", "Decrease \u03B1(min) to \u03B1(max)", "Cancel"};
            /*
            String[] options = {"\u25B2 Increase \u03B1-max to "+newAlphaMin, "\u25BC Decrease \u03B1-min to "+alfaMax, "\u274C Cancel"};
            int answer = JOptionPane.showOptionDialog(null, "Proposed value \u03B1-min = " +
                            newAlphaMin + " cannot be higher than current \u03B1-max = " + alfaMax +
                            "\nIncrease old alphaMaximum (default action) or decrease new alphaMinimum?",
                    "Alpha range problem: \u03B1-min too high",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
             */
            String[] options = {lang.getText("SAXTPN_entry006opt1")+newAlphaMin, lang.getText("SAXTPN_entry006opt1b")+alfaMax+" ", lang.getText("SAXTPN_entry006opt2")};
            int answer = JOptionPane.showOptionDialog(null, lang.getText("SAXTPN_entry006_1") +
                            newAlphaMin + lang.getText("SAXTPN_entry006_2") + alfaMax +
                            lang.getText("SAXTPN_entry006_3"),
                    lang.getText("SAXTPN_entry006t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
            if ((answer == 0 || answer == 1) && !canEditTransition(transition, elementLocation, null))
                return false;
            switch(answer) {
                case 0: //powiększenie alphaMax do nowego alphaMin
                    transition.setAlphaMaxValue(newAlphaMin, true);
                    transition.setAlphaMinValue(newAlphaMin, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                case 1: //redukcja nowego alphaMin do aktualnego alphaMax
                    transition.setAlphaMinValue(alfaMax, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                default: //cancel
                    return false;
            }
        }
        transition.setAlphaMinValue(newAlphaMin, false);
        repaintGraphPanel(elementLocation);

        return true;
    }

    /**
     * Metoda ustawia nową wartość czasu alfaMaximum dla tranzycji XTPN.
     * @param newAlphaMax (<b>double</b>) nowa wartość alfaMaximum.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego węzła tranzycji.
     * @return (<b>boolean</b>) - true, jeżeli zmiana wartości się udała.
     */
    public boolean setAlfaMaxTime(double newAlphaMax, TransitionXTPN transition, ElementLocation elementLocation) {
        return newAlphaMax == transition.getAlphaMaxValue()
                || editTransition(transition, elementLocation,
                        () -> applyAlfaMaxTime(newAlphaMax, transition, elementLocation));
    }

    private boolean applyAlfaMaxTime(double newAlphaMax, TransitionXTPN transition, ElementLocation elementLocation) {
        double alfaMin = transition.getAlphaMinValue();

        //tranzycje wejściowe i wyjściowe nie mogą być XTPN z zerami, tylko klasycznymi
        double accuracy = overlord.simSettings.getCalculationsAccuracy();
        if(alfaMin < accuracy && newAlphaMax < accuracy &&
                ( ( transition.getBetaMinValue() < accuracy && transition.getBetaMaxValue() < accuracy )
                        || !transition.isBetaModeActive() ) ) { //albo bety są na zera, albo w ogóle tryb beta wyłączony
            if(transition.isInputTransition() || transition.isOutputTransition()) {
                JOptionPane.showMessageDialog(null,
                        lang.getText("SAXTPN_entry007"),
                        lang.getText("SAXTPN_entry007t"), JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }

        //jeśli alfaMax=alfaMin=0, to Alfa=OFF
        if(alfaMin < accuracy && newAlphaMax < accuracy) { //jeśli zero
            transition.setAlphaMaxValue(0.0, false);
            transition.setAlphaModeStatus(false);
            repaintGraphPanel(elementLocation);
            return true;
        }

        if(newAlphaMax < alfaMin) {
            //String[] options = {"Increase \u03B1(max) to \u03B1(min)", "Decrease \u03B1(min) to \u03B1(max)", "Cancel"};
            String[] options = {lang.getText("SAXTPN_entry007op1") + alfaMin, lang.getText("SAXTPN_entry007op2") + newAlphaMax, lang.getText("SAXTPN_entry007op3")};
            int answer = JOptionPane.showOptionDialog(null, lang.getText("SAXTPN_entry007_1") +
                            newAlphaMax + " " + lang.getText("SAXTPN_entry007_1b") + alfaMin + lang.getText("SAXTPN_entry007_1c"), 
                    lang.getText("SAXTPN_entry007t2"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            if ((answer == 0 || answer == 1) && !canEditTransition(transition, elementLocation, null))
                return false;
            switch(answer) {
                case 0: //powiększenie nowego alphaMax do starej wartości alphaMin
                    transition.setAlphaMaxValue(alfaMin, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                case 1: //zmniejszenie starego alphaMin do nowego alphaMax
                    transition.setAlphaMinValue(newAlphaMax, true);
                    transition.setAlphaMaxValue(newAlphaMax, false);
                    repaintGraphPanel(elementLocation);
                    return true;
                default: //cancel
                    return false;
            }
        }
        transition.setAlphaMaxValue(newAlphaMax, false);
        repaintGraphPanel(elementLocation);
        return true;
    }

    /**
     * Metoda ustawia nową wartość czasu betaMinimum dla tranzycji XTPN.
     * @param newBetaMin (<b>double</b>) nowa wartość betaMinimum.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego węzła tranzycji.
     * @return (<b>boolean</b>) - true, jeżeli zmiana wartości się udała.
     */
    public boolean setBetaMinTime(double newBetaMin, TransitionXTPN transition, ElementLocation elementLocation) {
        return newBetaMin == transition.getBetaMinValue()
                || editTransition(transition, elementLocation,
                        () -> applyBetaMinTime(newBetaMin, transition, elementLocation));
    }

    private boolean applyBetaMinTime(double newBetaMin, TransitionXTPN transition, ElementLocation elementLocation) {
        double betaMax = transition.getBetaMaxValue();
        if(newBetaMin > betaMax) {
            //String[] options = {"Increase \u03B2(max) to \u03B2(min)", "Decrease \u03B2(min) to \u03B2(max)", "Cancel"};
            String[] options = {lang.getText("SAXTPN_entry008opt1")+newBetaMin, lang.getText("SAXTPN_entry008opt2")+betaMax, lang.getText("SAXTPN_entry008opt3")};
            int answer = JOptionPane.showOptionDialog(null, lang.getText("SAXTPN_entry008_1") +
                            newBetaMin + " "  +lang.getText("SAXTPN_entry008_2") + betaMax + "\n" +
                            lang.getText("SAXTPN_entry008_3"),
                    lang.getText("SAXTPN_entry008t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
            if ((answer == 0 || answer == 1) && !canEditTransition(transition, elementLocation, null))
                return false;
            switch(answer) {
                case 0: //powiększenie betaMax do nowego betaMin
                    transition.setBetaMaxValue(newBetaMin, true);
                    transition.setBetaMinValue(newBetaMin, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                case 1: //redukcja nowego betaMin do aktualnego betaMax
                    transition.setBetaMinValue(betaMax, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                default: //cancel
                    return false;
            }
        }
        transition.setBetaMinValue(newBetaMin, false);
        repaintGraphPanel(elementLocation);
        return true;
    }

    /**
     * Metoda ustawia nową wartość czasu betaMaximum dla tranzycji XTPN.
     * @param newBetaMax (<b>double</b>) nowa wartość betaMaximum.
     * @param transition (<b>TransitionXTPN</b>) obiekt tranzycji XTPN.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego węzła tranzycji.
     * @return (<b>boolean</b>) - true, jeżeli zmiana wartości się udała.
     */
    public boolean setBetaMaxTime(double newBetaMax, TransitionXTPN transition, ElementLocation elementLocation) {
        return newBetaMax == transition.getBetaMaxValue()
                || editTransition(transition, elementLocation,
                        () -> applyBetaMaxTime(newBetaMax, transition, elementLocation));
    }

    private boolean applyBetaMaxTime(double newBetaMax, TransitionXTPN transition, ElementLocation elementLocation) {
        double betaMin = transition.getBetaMinValue();

        double accuracy = overlord.simSettings.getCalculationsAccuracy();
        if(betaMin < accuracy && newBetaMax < accuracy &&
                ( ( transition.getAlphaMinValue() < accuracy && transition.getAlphaMaxValue() < accuracy)
                        || !transition.isAlphaModeActive() ) ) { //albo alfy są na zero, albo cały tryb alfa jest wyłączony
            boolean input = transition.isInputTransition();
            boolean output = transition.isOutputTransition();
            if( input || output ) {
                JOptionPane.showMessageDialog(null,
                        lang.getText("SAXTPN_entry009"), lang.getText("SAXTPN_entry009t"), JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }

        //jeśli betaMax=betaMin=0, to Beta=OFF
        if(betaMin < accuracy && newBetaMax < accuracy) { //jeśli zero
            transition.setBetaMaxValue(0.0, false);
            transition.setBetaModeStatus(false);
            repaintGraphPanel(elementLocation);
            return true;
        }

        if(newBetaMax < betaMin) {
            //String[] options = {"Increase \u03B2(max) to \u03B2(min)", "Decrease \u03B2(min) to \u03B2(max)", "Cancel"};
            String[] options = {lang.getText("SAXTPN_entry009op1")+betaMin, lang.getText("SAXTPN_entry009op2")+newBetaMax, lang.getText("SAXTPN_entry009op3")};
            int answer = JOptionPane.showOptionDialog(null, lang.getText("SAXTPN_entry009_1") +
                            newBetaMax + " " + lang.getText("SAXTPN_entry009_1b") + betaMin + "\n" + lang.getText("SAXTPN_entry009_1c"),
                    lang.getText("SAXTPN_entry009t"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            if ((answer == 0 || answer == 1) && !canEditTransition(transition, elementLocation, null))
                return false;
            switch(answer) {
                case 0: //powiększenie nowego betaMax do starej wartości betaMin
                    transition.setBetaMaxValue(betaMin, true);
                    repaintGraphPanel(elementLocation);
                    return true;
                case 1: //zmniejszenie starego betaMin do nowego betaMax
                    transition.setBetaMinValue(newBetaMax, true);
                    transition.setBetaMaxValue(newBetaMax, false);
                    repaintGraphPanel(elementLocation);
                    return true;
                default: //cancel
                    return false;
            }
        }
        transition.setBetaMaxValue(newBetaMax, false);
        repaintGraphPanel(elementLocation);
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

    /**
     * Metoda odpowiedzialna za przerysowanie grafu obrazu w arkuszu sieci.
     * @param elementLocation (<b>ElementLocation</b>) lokalizacja klikniętego obiektu sieci.
     */
    private void repaintGraphPanel(ElementLocation elementLocation) {
        int sheetIndex = overlord.IDtoIndex(elementLocation.getSheetID());
        GraphPanel graphPanel = overlord.getWorkspace().getSheets().get(sheetIndex).getGraphPanel();
        graphPanel.repaint();
    }
}
