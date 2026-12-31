package holmes.windows.xtpn;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.dockwindows.XTPNTimeFormatter;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.darkgui.StateAccess;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.utilities.Tools;
import holmes.windows.xtpn.managers.HolmesStatesEditorXTPN;

import javax.swing.*;
import javax.swing.text.DefaultFormatterFactory;
import java.awt.*;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collections;

/**
 * Klasa okna dodawania i usuwania tokenów. Działa dla głównego okna oraz managera stanów XTPN.
 * UWAGA!!! Gdy miejsce jest klasyczne (GAMMA = OFF), to jego multizbiór K jest pusty, a liczba tokenów jest
 * przechowywana w tokensNumber jak dla klasycznych miejsc. ALE JEST WYJĄTEK: dla managera stanów, jeśli
 * miejsce jest przechowywane jako klasyczne, wtedy liczba tokenów to jedyna, pierwsza wartość w multizbiorze K. Np.
 * dla takiego miejsca gdy multizbiór zawiera element 8.0, to znaczy, że miejsca ma 8 klasycznych tokenów.
 */
public class HolmesXTPNtokens extends JDialog {
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private final PetriNet project;
    private final PlaceXTPN place;
    private final boolean stored;
    private final boolean isGammaPlace;
    private final ArrayList<Double> multisetK;
    private boolean refreshing;
    private JComboBox<Integer> tokensComboBox;
    private JLabel tokensNoLabel; //liczba tokenów
    private JLabel idTokenLabel; //ID tokenu
    private JFormattedTextField tokenValueTextField; //pole z aktualną wartością tokeny
    private HolmesRoundedButton changeTokenValueButton; //zatwierdzenie zmiany wartości
    private HolmesRoundedButton removeTokenValueButton; //usunięcie wartości
    private JFormattedTextField addNewTextField; //nowa wartość możliwa do dodania jako token
    private HolmesRoundedButton addNewTokenButton;
    private HolmesRoundedButton addMultipleTokensButton;
    private HolmesRoundedButton clearAllButton; //czyszczenie multizbioru

    /** Zachowuje dotychczasową sygnaturę dla panelu i okna informacji o węźle. */
    public HolmesXTPNtokens(PlaceXTPN placeObj, JFrame parent, ArrayList<Double> multK, boolean isGammaPlace) {
        this(placeObj, (Window) parent, multK, isGammaPlace);
    }

    /**
     * Konstruktor okna dodawania i edycji tokenów XTPN.
     * @param placeObj (<b>PlaceXTPN</b>) obiekt miejsca.
     * @param parent okno edytora p-stanu, okno informacji o miejscu lub null dla głównego okna
     */
    public HolmesXTPNtokens(PlaceXTPN placeObj, Window parent, ArrayList<Double> multK, boolean isGammaPlace) {
        super(parent == null ? overlord.getFrame() : parent, ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        project = overlord.getWorkspace().getProject();
        stored = parent instanceof HolmesStatesEditorXTPN;
        place = placeObj;
        multisetK = multK;
        this.isGammaPlace = isGammaPlace;
        if (!canWrite(getOwner()))
            return;

        setTitle(lang.getText("HXTwin_entry001title")); //XTPN-place tokens options
        try {
            setIconImage(Tools.getImageFromIcon("/icons/holmesicon.png"));
        } catch (Exception ex) {
            overlord.log(lang.getText("LOGentry00615exception")+"\n"+ex.getMessage(), "error", true);
        }

        initializeComponents();
        if (parent == null)
            setLocation(480, 220);
        else
            setLocationRelativeTo(parent);
        setVisible(true);
    }

    private boolean canWrite(Component owner) {
        if (!StateAccess.allow(project, true, owner) || place == null || multisetK == null)
            return false;
        var places = project.getPlaces();
        int index = places.indexOf(place);
        if (index < 0)
            return false;
        if (stored) {
            // Wiersz mógł zostać zastąpiony podczas potwierdzenia. Porównuj obiekty list, nie ich zawartość.
            if (multisetK == place.accessMultiset())
                return false;
            for (var state : project.accessStatesManager().accessStateMatrixXTPN()) {
                if (state != null && state.accessMultiset_K(index) == multisetK)
                    return state.hasDimensions(places.size()) && state.hasValidCell(index)
                            && state.isPlaceStoredAsGammaActive(index) == isGammaPlace;
            }
            return false;
        }
        return place.isGammaModeActive() == isGammaPlace && place.accessMultiset() == multisetK
                && (isGammaPlace ? place.getTokensNumber() == multisetK.size() && !multisetK.contains(null)
                                 : place.getTokensNumber() >= 0 && multisetK.isEmpty());
    }

    /**
     * Metoda tworząca główne sekcje okna.
     */
    private void initializeComponents() {
        this.setLocation(20, 20);

        setLayout(new BorderLayout());
        setSize(new Dimension(380, 180));
        setLocation(50, 50);
        setResizable(false);

        //komponenty:
        JPanel mainPanel = new JPanel();
        mainPanel.setLayout(null);
        mainPanel.setBounds(0, 0, 380, 180);
        mainPanel.setLocation(0, 0);
        mainPanel.add(createMainPanel());
        mainPanel.setBackground(Color.WHITE);
        add(mainPanel, BorderLayout.CENTER);
    }

    private JPanel createMainPanel() {
        JPanel comboPanel = new JPanel();
        comboPanel.setLayout(null);
        comboPanel.setBounds(2, 0, 364, 143);
        //comboPanel.setLocation(0, 0);
        comboPanel.setBorder(BorderFactory.createTitledBorder("Tokens:"));
        comboPanel.setBackground(Color.WHITE);

        int comboPanelX = 0;
        int comboPanelY = 0;

        tokensComboBox = new JComboBox<>();
        tokensComboBox.setPrototypeDisplayValue(0);
        XTPNTimeFormatter display = new XTPNTimeFormatter(Double.MAX_VALUE);
        tokensComboBox.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                     boolean selected, boolean focus) {
                String label = "";
                if (isGammaPlace && value instanceof Integer id && id >= 0 && id < multisetK.size()) {
                    double age = multisetK.get(id);
                    label = (P_StateManager.validAge(age, place) ? "" : "! ") + "(κ" + id + ")  "
                            + display.valueToString(age);
                }
                return super.getListCellRendererComponent(list, label, index, selected, focus);
            }
        });
        tokensComboBox.setLocation(comboPanelX +10, comboPanelY+=20);
        tokensComboBox.setSize(180, 20);
        tokensComboBox.setMaximumRowCount(10);
        tokensComboBox.setBackground(Color.WHITE);
        tokensComboBox.addActionListener(e -> {
            if (!refreshing)
                showToken();
        });
        comboPanel.add(tokensComboBox);

        tokensNoLabel = new JLabel();
        tokensNoLabel.setLocation(comboPanelX +200, comboPanelY);
        tokensNoLabel.setSize(90, 20);
        comboPanel.add(tokensNoLabel);

        //ID tokenu
        idTokenLabel = new JLabel(lang.getText("HXTwin_entry006")+" "+tokensComboBox.getSelectedIndex(), JLabel.LEFT); //ID:
        idTokenLabel.setLocation(comboPanelX+10, comboPanelY+=30);
        idTokenLabel.setSize(50, 20);
        comboPanel.add(idTokenLabel);

        // pole wartości tokenu
        tokenValueTextField = timeField(0.0);
        tokenValueTextField.setBounds(comboPanelX+50, comboPanelY, 100, 20);
        comboPanel.add(tokenValueTextField);

        //potwierdzenie zmiany wartości tokenu
        changeTokenValueButton = new HolmesRoundedButton(lang.getText("HXTwin_entry007") //Change value
                , "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        changeTokenValueButton.setMargin(new Insets(0, 0, 0, 0));
        changeTokenValueButton.setBounds(comboPanelX+150, comboPanelY-5, 100, 30);
        changeTokenValueButton.setFocusPainted(false);
        changeTokenValueButton.addActionListener(e -> {
            int selected = tokensComboBox.getSelectedIndex();
            if (!canWrite(this) || !isGammaPlace || selected < 0 || selected >= multisetK.size())
                return;
            try {
                double val = age(tokenValueTextField);
                if (multisetK.get(selected) == val)
                    return;
                if (stored) {
                    multisetK.set(selected, val);
                    multisetK.sort(Collections.reverseOrder());
                } else {
                    place.updateToken_XTPN(selected, val);
                }
                changed(multisetK.indexOf(val));
            } catch (ParseException ex) {
                invalidAge(tokenValueTextField);
            }
        });
        comboPanel.add(changeTokenValueButton);

        //usunięcie tokenu
        removeTokenValueButton = new HolmesRoundedButton(lang.getText("HXTwin_entry009") //Remove
                , "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        removeTokenValueButton.setMargin(new Insets(0, 0, 0, 0));
        removeTokenValueButton.setBounds(comboPanelX+250, comboPanelY-5, 100, 30);
        removeTokenValueButton.setFocusPainted(false);
        removeTokenValueButton.addActionListener(e -> {
            if (!canWrite(this) || count() <= 0)
                return;
            int selected = tokensComboBox.getSelectedIndex();
            if (isGammaPlace) {
                if (selected < 0 || selected >= multisetK.size())
                    return;
                if (stored)
                    multisetK.remove(selected);
                else
                    place.removeTokenByID_XTPN(selected);
            } else if (stored) {
                multisetK.set(0, multisetK.get(0) - 1);
            } else {
                place.addTokensNumber(-1);
            }
            changed(0);
        });
        comboPanel.add(removeTokenValueButton);

        JLabel addNewLabel = new JLabel(lang.getText("HXTwin_entry013"), JLabel.LEFT); //New:
        addNewLabel.setBounds(comboPanelX+10, comboPanelY+=30, 50, 20);
        comboPanel.add(addNewLabel);

        // pole dodawania nowego tokenu
        addNewTextField = timeField(isGammaPlace ? 0.0 : 1.0);
        addNewTextField.setBounds(comboPanelX+50, comboPanelY, 100, 20);
        comboPanel.add(addNewTextField);

        //potwierdzenie dodania nowego tokenu
        //przycisk dodania tokeny z nową wartością
        addNewTokenButton = new HolmesRoundedButton(lang.getText("HXTwin_entry014") //Add new token
                , "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        addNewTokenButton.setBounds(comboPanelX+150, comboPanelY-5, 100, 30);
        addNewTokenButton.setMargin(new Insets(0, 0, 0, 0));
        addNewTokenButton.setFocusPainted(false);
        addNewTokenButton.setToolTipText(lang.getText(isGammaPlace ? "SM2_tokenAddOne" : "SM2_classicalAddOne"));
        addNewTokenButton.addActionListener(e -> {
            if (!canWrite(this))
                return;
            try {
                addTokens(1, isGammaPlace ? age(addNewTextField) : 0.0);
            } catch (ParseException ex) {
                invalidAge(addNewTextField);
            }
        });
        comboPanel.add(addNewTokenButton);

        clearAllButton = new HolmesRoundedButton(lang.getText("HXTwin_entry016") //Clear all
                , "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        clearAllButton.setMargin(new Insets(0, 0, 0, 0));
        clearAllButton.setBounds(comboPanelX+10, comboPanelY+25, 120, 30);
        clearAllButton.addActionListener(e -> {
            if (!canWrite(this) || count() == 0)
                return;
            int answer = JOptionPane.showConfirmDialog(this, lang.getText("HXTwin_entry017"),
                    lang.getText("warning"), JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION || !canWrite(this))
                return;
            if (isGammaPlace)
                multisetK.clear();
            else if (stored)
                multisetK.set(0, 0.0);
            if (!stored)
                place.setTokensNumber(0);
            changed(0);
        });
        comboPanel.add(clearAllButton);

        addMultipleTokensButton = new HolmesRoundedButton(lang.getText("HXTwin_entry018") //Add #[New] tokens
                , "pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
        addMultipleTokensButton.setBounds(comboPanelX+130, comboPanelY+25, 120, 30);
        addMultipleTokensButton.setMargin(new Insets(0, 0, 0, 0));
        addMultipleTokensButton.setFocusPainted(false);
        addMultipleTokensButton.setToolTipText(lang.getText(isGammaPlace ? "SM2_tokenAddMany" : "SM2_classicalAddMany"));
        addMultipleTokensButton.addActionListener(e -> {
            if (!canWrite(this))
                return;
            try {
                addNewTextField.commitEdit();
                double amount = ((Number) addNewTextField.getValue()).doubleValue();
                if (!P_StateManager.validCount(amount))
                    throw new ParseException(addNewTextField.getText(), 0);
                addTokens((int) amount, 0.0);
            } catch (ParseException ex) {
                invalidCount();
            }
        });
        comboPanel.add(addMultipleTokensButton);

        refresh(0);
        return comboPanel;
    }

    private JFormattedTextField timeField(double initial) {
        JFormattedTextField field = new JFormattedTextField(initial);
        field.setFormatterFactory(new DefaultFormatterFactory(new XTPNTimeFormatter(Double.MAX_VALUE)));
        field.setFocusLostBehavior(JFormattedTextField.PERSIST);
        return field;
    }

    private double age(JFormattedTextField field) throws ParseException {
        field.commitEdit();
        double value = ((Number) field.getValue()).doubleValue();
        if (!P_StateManager.validAge(value, place))
            throw new ParseException(field.getText(), 0);
        return value;
    }

    private void invalidAge(JFormattedTextField field) {
        invalidNumber(String.format(lang.getText("SM2_tokenAge"), place.getGammaMaxValue()), field);
    }

    private void invalidCount() {
        invalidNumber(String.format(lang.getText("SM2_tokenCount"), 1, Integer.MAX_VALUE - count()), addNewTextField);
    }

    private void invalidNumber(String message, JFormattedTextField field) {
        JOptionPane.showMessageDialog(this, message, lang.getText("SM2_tokenInput"), JOptionPane.ERROR_MESSAGE);
        field.requestFocusInWindow();
        field.selectAll();
    }

    private void addTokens(int amount, double age) {
        if (amount < 1 || amount > Integer.MAX_VALUE - count()) {
            invalidCount();
            return;
        }
        if (isGammaPlace) {
            if (!P_StateManager.validAge(age, place)) {
                invalidAge(addNewTextField);
                return;
            }
            if (!StateAccess.roomForAges(count() + amount)) {
                invalidNumber(lang.getText("SM2_noTokenMemory"), addNewTextField);
                return;
            }
        }
        if (!stored) {
            place.addTokens_XTPN(amount, age);
        } else if (!isGammaPlace) {
            multisetK.set(0, multisetK.get(0) + amount);
        } else {
            for (int i = 0; i < amount; i++)
                multisetK.add(age);
            if (age > 0)
                multisetK.sort(Collections.reverseOrder());
        }
        changed(0);
    }

    private int count() {
        if (isGammaPlace)
            return multisetK.size();
        return stored ? multisetK.get(0).intValue() : place.getTokensNumber();
    }

    private void changed(int selected) {
        overlord.markNetChange();
        if (!stored) {
            project.invalidateXTPNContinuation();
            project.repaintAllGraphPanels();
            if (getOwner() instanceof HolmesNodeInfoXTPN info)
                info.printTokenNumber();
        }
        refresh(selected);
    }

    /** Tylko indeksy. Napisy powstają na żądanie, bez dodawania każdego tokenu osobno do modelu Swing. */
    private final class TokenList extends AbstractListModel<Integer> implements ComboBoxModel<Integer> {
        private Integer selected;
        @Override public int getSize() { return isGammaPlace ? multisetK.size() : 0; }
        @Override public Integer getElementAt(int index) { return index; }
        @Override public Integer getSelectedItem() { return selected; }
        @Override public void setSelectedItem(Object item) {
            selected = (Integer) item;
            fireContentsChanged(this, -1, -1);
        }
    }

    private void refresh(int selected) {
        refreshing = true;
        try {
            tokensComboBox.setModel(new TokenList());
            if (isGammaPlace && !multisetK.isEmpty())
                tokensComboBox.setSelectedIndex(Math.max(0, Math.min(selected, multisetK.size() - 1)));
        } finally {
            refreshing = false;
        }
        showToken();
        int tokens = count();
        tokensNoLabel.setText(lang.getText("HXTwin_entry020") + " " + tokens);
        tokensComboBox.setEnabled(isGammaPlace);
        tokenValueTextField.setEnabled(isGammaPlace && tokens > 0);
        changeTokenValueButton.setEnabled(isGammaPlace && tokens > 0);
        clearAllButton.setEnabled(tokens > 0);
        removeTokenValueButton.setEnabled(tokens > 0);
        addNewTokenButton.setEnabled(tokens < Integer.MAX_VALUE);
        addMultipleTokensButton.setEnabled(tokens < Integer.MAX_VALUE);
    }

    private void showToken() {
        int selected = tokensComboBox.getSelectedIndex();
        idTokenLabel.setText(lang.getText("HXTwin_entry003") + " " + (selected < 0 ? "-" : selected));
        tokenValueTextField.setValue(selected < 0 ? 0.0 : multisetK.get(selected));
    }
}
