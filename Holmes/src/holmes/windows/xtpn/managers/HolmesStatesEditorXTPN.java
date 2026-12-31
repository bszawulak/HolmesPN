package holmes.windows.xtpn.managers;

import java.awt.BorderLayout;
import java.awt.Dimension;

import java.io.Serial;
import java.util.ArrayList;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.DefaultTableCellRenderer;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.tables.RXTable;
import holmes.tables.managers.StatesPlacesEditorTableModelXTPN;
import holmes.utilities.Tools;
import holmes.windows.managers.HolmesStatesManager;
import holmes.windows.xtpn.HolmesXTPNtokens;

public class HolmesStatesEditorXTPN extends JDialog {
    @Serial
    private static final long serialVersionUID = 3176765993380657329L;
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private HolmesStatesManager parentWindow;
    private RXTable multisetsTable;
    private StatesPlacesEditorTableModelXTPN tableModel;
    private MultisetM multisetM;
    private int stateIndex;
    private ArrayList<Place> places;
    private boolean editingTokens;

    /**
     * Główny konstruktor okna edycji stanu sieci.
     * @param parent <b>HolmesStatesManager</b> - okno wywołujące
     * @param stateVector <b>StatePlacesVector</b> - wektor SSA
     * @param stateIndex <b>int</b> - indeks powyższego wektora w tablicy
     */
    public HolmesStatesEditorXTPN(HolmesStatesManager parent, MultisetM stateVector, int stateIndex) {
        super(parent, ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setTitle(lang.getText("HSEXwin_entry001title"));
        try {
            setIconImage(Tools.getImageFromIcon("/icons/holmesicon.png"));
        } catch (Exception ex) {
            overlord.log(lang.getText("LOGentry00533exception")+" "+ex.getMessage(), "error", true);
        }
        PetriNet pn = overlord.getWorkspace().getProject();
        this.parentWindow = parent;
        this.multisetM = stateVector;
        this.stateIndex = stateIndex;
        this.places = pn.getPlaces();

        initalizeComponents();
        fillTable();
        if (parentWindow.canEdit(true))
            setVisible(true);
    }

    /**
     * Wypełnianie tabeli tokenami.
     */
    public void fillTable() {
        tableModel.clearModel();
        int size = multisetM.getMultiset_M_Size();
        if(size != places.size()) {
            String strB = "err.";
            try {
                strB = String.format(lang.getText("HSEXwin_entry002"), size, places.size());
            } catch (Exception e) {
                overlord.log(lang.getText("LOGentryLNGexc")+" "+"HSEXwin_entry002", "error", true);
            }
            overlord.log(strB,"error", true);
            return;
        }
        for(int placeIndex=0; placeIndex<size; placeIndex++) {
            ArrayList<Double> multisetK = multisetM.accessMultiset_K(placeIndex);
            boolean isXTPNplace = multisetM.isPlaceStoredAsGammaActive(placeIndex);
            StringBuilder line = new StringBuilder();
            if (multisetK == null) {
                line.append("! ?");
            } else if (isXTPNplace) {
                if (multisetK.isEmpty())
                    line.append(" <empty> ");
                PlaceXTPN place = (PlaceXTPN) places.get(placeIndex);
                boolean invalid = false;
                for (Double age : multisetK) {
                    if (age == null || !P_StateManager.validAge(age, place))
                        invalid = true;
                    line.append(age).append(" | ");
                }
                if (invalid)
                    line.insert(0, "! ");
            } else {
                if (multisetK.size() == 1 && multisetK.get(0) != null && P_StateManager.validCount(multisetK.get(0)))
                    line.append(multisetK.get(0).intValue());
                else
                    line.append("! ").append(multisetK);
                line.append(" <ClassicalPlace> ");
            }
            tableModel.addNew(placeIndex, places.get(placeIndex).getName(), line.toString());
        }
        tableModel.fireTableDataChanged();
    }

    /**
     * Główna metoda tworząca wygląd okna.
     */
    private void initalizeComponents() {
        setLayout(new BorderLayout());
        setSize(new Dimension(900, 650));
        setLocation(50, 50);
        setResizable(true);
        setLayout(new BorderLayout());

        JPanel tablePanel = getMainTablePanel();
        add(getTopPanel(), BorderLayout.NORTH);
        add(tablePanel, BorderLayout.CENTER);
    }

    /**
     * Buduje i zwraca panel górny okna.
     * @return (<b>JPanel</b>) - panel górny.
     */
    private JPanel getTopPanel() {
        JPanel result = new JPanel(new BorderLayout());
        result.setLocation(0, 0);
        result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSEXwin_entry003"))); //State vector data
        result.setPreferredSize(new Dimension(500, 100));

        JPanel filler = new JPanel(null);

        int posX = 5;
        int posY = 0;

        JLabel label0 = new JLabel(lang.getText("HSEXwin_entry004")); //State vector ID:
        label0.setBounds(posX, posY, 100, 20);
        filler.add(label0);

        JLabel labelID = new JLabel(Integer.toString(stateIndex + 1));
        labelID.setBounds(posX+110, posY, 100, 20);
        filler.add(labelID);

        JTextArea vectorDescrTextArea = new JTextArea(parentWindow.descriptionDocument());
        vectorDescrTextArea.setLineWrap(true);

        JPanel CreationPanel = new JPanel();
        CreationPanel.setLayout(new BorderLayout());
        CreationPanel.add(new JScrollPane(vectorDescrTextArea), BorderLayout.CENTER);
        CreationPanel.setBounds(posX, posY+20, 600, 50);
        filler.add(CreationPanel);

        result.add(filler, BorderLayout.CENTER);
        return result;
    }

    /**
     * Tworzy panel główny tablicy stanu sieci.
     * @return (<b>JPanel</b>) - panel główny okna.
     */
    public JPanel getMainTablePanel() {
        JPanel result = new JPanel(new BorderLayout());
        result.setLocation(0, 0);
        result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSEXwin_entry005"))); //XTPN p-state vector table
        result.setPreferredSize(new Dimension(500, 500));

        tableModel = new StatesPlacesEditorTableModelXTPN(this, stateIndex);
        multisetsTable = new RXTable(tableModel);
        multisetsTable.setSelectAllForEdit(false);

        multisetsTable.getColumnModel().getColumn(0).setHeaderValue("ID");
        multisetsTable.getColumnModel().getColumn(0).setPreferredWidth(30);
        multisetsTable.getColumnModel().getColumn(0).setMinWidth(30);
        multisetsTable.getColumnModel().getColumn(0).setMaxWidth(30);
        multisetsTable.getColumnModel().getColumn(1).setHeaderValue("Place name");
        multisetsTable.getColumnModel().getColumn(1).setPreferredWidth(200);
        multisetsTable.getColumnModel().getColumn(1).setMinWidth(100);
        multisetsTable.getColumnModel().getColumn(2).setHeaderValue("Tokens");
        multisetsTable.getColumnModel().getColumn(2).setPreferredWidth(500);
        multisetsTable.getColumnModel().getColumn(2).setMinWidth(50);

        multisetsTable.setName("p-stateVectorTable");
        multisetsTable.setFillsViewportHeight(true); // tabela zajmująca tyle miejsca, ale jest w panelu - związane ze scrollbar
        DefaultTableCellRenderer tableRenderer = new DefaultTableCellRenderer();
        multisetsTable.setDefaultRenderer(Integer.class, tableRenderer);
        multisetsTable.setDefaultRenderer(String.class, tableRenderer);

        multisetsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        multisetsTable.getSelectionModel().addListSelectionListener(event -> {
            if (!editingTokens && !event.getValueIsAdjusting() && multisetsTable.getSelectedRow() >= 0)
                cellClickAction();
        });
        multisetsTable.setRowSelectionAllowed(true);
        multisetsTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        JScrollPane tableScrollPane = new JScrollPane(multisetsTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        result.add(tableScrollPane, BorderLayout.CENTER);
        return result;
    }

    /**
     * Metoda obsługująca kliknięcie dowolnej komórki w edytorze stanów. Powoduje wywołanie okna
     * edycji tokenów, do którego przesyła obiekt miejsca, obiekt wywołujący (to okno), multizbiór K miejsca
     * oraz informację, czy w przechowywanym stanie (multizbiorze M) miejsce jest oznaczone jako czasowe czy nie.
     */
    protected void cellClickAction() {
        int selectedPlace = multisetsTable.getSelectedRow();
        if (selectedPlace < 0 || selectedPlace >= places.size() || editingTokens || !parentWindow.canEdit(true))
            return;

        editingTokens = true;
        try {
            new HolmesXTPNtokens((PlaceXTPN) places.get(selectedPlace), this,
                    multisetM.accessMultiset_K(selectedPlace), multisetM.isPlaceStoredAsGammaActive(selectedPlace));
        } catch (Exception ex) {
            overlord.log(lang.getText("LOGentry00534exception")+ " "+ex.getMessage(), "error", true);
        } finally {
            try {
                fillTable();
            } finally {
                editingTokens = false;
            }
        }
    }

}
