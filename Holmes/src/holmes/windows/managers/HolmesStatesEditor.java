package holmes.windows.managers;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Insets;
import java.io.Serial;
import java.text.ParseException;
import java.util.ArrayList;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.DefaultTableCellRenderer;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.StatePlacesVector;
import holmes.petrinet.elements.Place;
import holmes.tables.RXTable;
import holmes.tables.managers.StatesPlacesEditorTableModel;
import holmes.tables.managers.TokenCountEditor;
import holmes.utilities.Tools;

public class HolmesStatesEditor extends JDialog {
	@Serial
	private static final long serialVersionUID = -2088768019289555918L;
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private final HolmesStatesManager parentWindow;
	private StatesPlacesEditorTableModel tableModel;
	private RXTable table;
	private final StatePlacesVector stateVector;
	private final int stateIndex;
	private final ArrayList<Place> places;
	
	private int globalTokensNumber;
	
	/**
	 * Główny konstruktor okna edycji stanu sieci.
	 * @param parent HolmesStatesManager - okno wywołujące
	 * @param stateVector StatePlacesVector - wektor SSA
	 * @param stateIndex int - indeks powyższego wektora w tablicy
	 */
	public HolmesStatesEditor(HolmesStatesManager parent, StatePlacesVector stateVector, int stateIndex) {
		super(parent, ModalityType.APPLICATION_MODAL);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setTitle(lang.getText("HSEwin_entry001title"));
    	try {
    		setIconImage(Tools.getImageFromIcon("/icons/holmesicon.png"));
		} catch (Exception ex) {
			overlord.log(lang.getText("LOGentry00529exception")+"\n"+ex.getMessage(), "error", true);
		}
		PetriNet pn = overlord.getWorkspace().getProject();
    	this.parentWindow = parent;
    	this.stateVector = stateVector;
    	this.stateIndex = stateIndex;
    	this.places = pn.getPlaces();
    	
    	initalizeComponents();
		HolmesStatesManager.commitOnClose(this, table);
    	fillTable();
		if (canEdit())
			setVisible(true);
	}

	private boolean canEdit() {
		PetriNet project = overlord.getWorkspace().getProject();
		return parentWindow.canEdit(false) && stateVector != null && stateVector.getSize() == places.size()
				&& project.accessStatesManager().getStatePN(stateIndex) == stateVector && project.getPlaces().equals(places);
	}
	
	/**
	 * Wypełnianie tabeli nowymi danymi - tj. odświeżanie.
	 */
	private void fillTable() {
		tableModel.clearModel();
		if (!canEdit())
			return;
		int size = stateVector.getSize();
		for (int p = 0; p < size; p++)
			tableModel.addNew(p, places.get(p).getName(), stateVector.accessVector().get(p));
		tableModel.fireTableDataChanged();
	}
	
	/**
	 * Główna metoda tworząca panele okna.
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
	 * @return JPanel - panel
	 */
	private JPanel getTopPanel() {
		JPanel result = new JPanel(new BorderLayout());
		result.setLocation(0, 0);
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSEwin_entry002"))); //State vector data
		result.setPreferredSize(new Dimension(500, 100));
		
		JPanel filler = new JPanel(null);

		int posX = 5;
		int posY = 0;
		
		JLabel label0 = new JLabel(lang.getText("HSEwin_entry003")); //State vector ID
		label0.setBounds(posX, posY, 160, 20);
		filler.add(label0);
		
		JLabel labelID = new JLabel(Integer.toString(stateIndex + 1));
		labelID.setBounds(posX+170, posY, 100, 20);
		filler.add(labelID);

		JTextArea vectorDescrTextArea = new JTextArea(parentWindow.descriptionDocument());
		vectorDescrTextArea.setLineWrap(true);
		
        JPanel CreationPanel = new JPanel();
        CreationPanel.setLayout(new BorderLayout());
        CreationPanel.add(new JScrollPane(vectorDescrTextArea), BorderLayout.CENTER);
        CreationPanel.setBounds(posX, posY+=20, 600, 50);
        filler.add(CreationPanel);

		JLabel locLabel = new JLabel(lang.getText("HSEwin_entry005"), JLabel.LEFT); //New tokens number
		locLabel.setBounds(posX+620, posY-10, 150, 20);
		filler.add(locLabel);

		SpinnerModel tokensSpinnerModel = new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1);
		JSpinner tokensSpinner = new JSpinner(tokensSpinnerModel);
		TokenCountEditor.configure(tokensSpinner);
		tokensSpinner.setBounds(posX+620, posY+10, 60, 20);
		filler.add(tokensSpinner);
        
        JButton changeAllButton = new JButton(lang.getText("HSEwin_entry004")); //Set tokens in all places
        changeAllButton.setBounds(posX+690, posY+10, 120, 40);
        changeAllButton.setMargin(new Insets(0, 0, 0, 0));
		changeAllButton.setFocusPainted(false);
		changeAllButton.setToolTipText(lang.getText("HSEwin_entry004t"));
		changeAllButton.setIcon(Tools.getResIcon16("/icons/stateManager/changeAll.png"));
		changeAllButton.addActionListener(actionEvent -> {
			if (places.isEmpty() || !canEdit())
				return;
			if (table.isEditing() && !table.getCellEditor().stopCellEditing())
				return;
			try {
				tokensSpinner.commitEdit();
			} catch (ParseException ex) {
				JOptionPane.showMessageDialog(this, ex.getMessage(), lang.getText("SM2_tokenInput"), JOptionPane.ERROR_MESSAGE);
				JFormattedTextField text = ((JSpinner.DefaultEditor) tokensSpinner.getEditor()).getTextField();
				text.requestFocusInWindow();
				text.selectAll();
				return;
			}
			globalTokensNumber = ((Number) tokensSpinner.getValue()).intValue();
			changeGlobalTokensNumber();
		});
		filler.add(changeAllButton);

		
        result.add(filler, BorderLayout.CENTER);
		return result;
	}
	
	/**
	 * Metoda zmienia liczbę tokenów w wektorze na podaną w oknie.
	 */
	protected void changeGlobalTokensNumber() {
		Object[] options = {lang.getText("HSEwin_entry006op1"), lang.getText("HSEwin_entry006op2"),}; //Change all, Cancel
		int n = JOptionPane.showOptionDialog(this,
						lang.getText("HSEwin_entry006")+" "+globalTokensNumber+"?",
						lang.getText("HSEwin_entry006t"), JOptionPane.YES_NO_OPTION,
						JOptionPane.WARNING_MESSAGE, null, options, options[1]);
		if (n == JOptionPane.YES_OPTION && canEdit()) {
			boolean changed = false;
			int size = stateVector.getSize();
			for(int p=0; p<size; p++) {
				changed |= stateVector.accessVector().get(p) == null || stateVector.getTokens(p) != globalTokensNumber;
				stateVector.setTokens(p, globalTokensNumber);
				tableModel.setQuietlyValueAt(globalTokensNumber, p, 2);
				parentWindow.changeTableCell(stateIndex, p+2, globalTokensNumber, ( p == size - 1 ) );
			}
			tableModel.fireTableDataChanged();
			if (changed)
				overlord.markNetChange();
		}
	}

	/**
	 * Tworzy panel główny tablicy stanu sieci.
	 * @return JPanel - panel
	 */
	public JPanel getMainTablePanel() {
		JPanel result = new JPanel(new BorderLayout());
		result.setLocation(0, 0);
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSEwin_entry007"))); //State vector table
		result.setPreferredSize(new Dimension(500, 500));
		
		tableModel = new StatesPlacesEditorTableModel(this, stateIndex);
		table = new RXTable(tableModel);
		table.setSelectAllForEdit(true);
		
		table.getColumnModel().getColumn(0).setHeaderValue("ID");
		table.getColumnModel().getColumn(0).setPreferredWidth(30);
		table.getColumnModel().getColumn(0).setMinWidth(30);
		table.getColumnModel().getColumn(0).setMaxWidth(30);
		table.getColumnModel().getColumn(1).setHeaderValue("Place name");
		table.getColumnModel().getColumn(1).setPreferredWidth(600);
		table.getColumnModel().getColumn(1).setMinWidth(100);
		table.getColumnModel().getColumn(2).setHeaderValue("Tokens");
		table.getColumnModel().getColumn(2).setPreferredWidth(100);
		table.getColumnModel().getColumn(2).setMinWidth(50);
        
		table.setName("SSAplacesTable");
		table.setFillsViewportHeight(true); // tabela zajmująca tyle miejsca, ale jest w panelu - związane ze scrollbar
		DefaultTableCellRenderer tableRenderer = new DefaultTableCellRenderer();
		table.setDefaultRenderer(Object.class, tableRenderer);
		table.setDefaultRenderer(Double.class, tableRenderer);
		table.setDefaultEditor(Double.class, new TokenCountEditor());

		table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    	
		table.setRowSelectionAllowed(false);
    	
		table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
		JScrollPane tableScrollPane = new JScrollPane(table, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		result.add(tableScrollPane, BorderLayout.CENTER);
			
	    return result;
	}
	
	/**
	 * Metoda ustawia nową wartość dla miejsca w wektorze stanu, wywoływana przez metodę TableModel która odpowiada za zmianę
	 * wartości pola value.
	 * @param index int - indeks wektora
	 * @param placeID int - indeks miejsca
	 * @param newValue double - nowa wartość tokenów
	 */
	public void changeRealValue(int index, int placeID, double newValue) {
		if (index != stateIndex || placeID < 0 || placeID >= stateVector.getSize())
			return;
		if (!canEdit() || !P_StateManager.validCount(newValue))
			return;
		if (stateVector.accessVector().get(placeID) == null || stateVector.getTokens(placeID) != newValue) {
			stateVector.setTokens(placeID, newValue);
			tableModel.setQuietlyValueAt(newValue, placeID, 2);
			tableModel.fireTableCellUpdated(placeID, 2);
			parentWindow.changeTableCell(index, placeID+2, newValue, true);
			overlord.markNetChange();
		}
	}
	
}
