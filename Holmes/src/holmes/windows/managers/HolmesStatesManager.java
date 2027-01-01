package holmes.windows.managers;

import java.awt.*;
import java.awt.event.*;
import java.io.Serial;
import java.util.ArrayList;
import java.util.function.Supplier;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.Document;

import holmes.darkgui.StateAccess;
import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.holmesInterface.HolmesRoundedButton;
import holmes.darkgui.GUIController;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.StatePlacesVector;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.elements.Place;
import holmes.tables.RXTable;
import holmes.tables.managers.StatesPlacesTableModel;
import holmes.tables.managers.StatesPlacesTableModelXTPN;
import holmes.tables.managers.StatesPlacesTableRenderer;
import holmes.tables.managers.StatesPlacesTableRendererXTPN;
import holmes.tables.managers.StatesPlacesTableModelXTPN.NetPreview;
import holmes.tables.managers.StatesPlacesTableRendererXTPN.Tone;
import holmes.utilities.DiagnosticLog;
import holmes.utilities.Tools;
import holmes.windows.xtpn.managers.HolmesStatesEditorXTPN;

/**
 * Klasa tworząca okno managera stanów początkowych (m0) sieci.
 */
public class HolmesStatesManager extends JDialog {
	@Serial
	private static final long serialVersionUID = -4590055483268695118L;
	private static HolmesStatesManager current;
	private static Rectangle sessionBounds;
	private static final int SCREEN_MARGIN = 20;
	private final boolean xtpn;
	private boolean loadingDescription;
	private JTabbedPane tabbedPane;
	private TransitionProfilesPanel profilePanel;
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private StatesPlacesTableModel tableModelPN;
	private StatesPlacesTableModelXTPN tableModelXTPN;
	private JTable statesTablePN;
	private JTable statesTableXTPN;
	private NetPreview previewModel;
	private JTable netPreview;
	private JLabel selectionInfo;
	private JTextArea selectionHint;
	private HolmesRoundedButton storeEntry, emptyEntry, restoreEntry, overwriteEntry, editEntry, deleteEntry;
	private JLabel previewReference, previewMatching, previewDifferent, previewConflicts;
	private JTextArea stateDescrTextAreaPN;
	private JTextArea stateDescrTextAreaXTPN;
	private final ArrayList<Place> places;
	private final PetriNet pn;
	private final P_StateManager statesManager;
	private final int cellWidth;
	
	/** Jedno okno modalne także przy wejściu z symulatora stanów. Nie zmieniamy ręcznie stanu okien właścicieli. */
	public static void open(Window owner) {
		open(owner, false);
	}

	public static void openProfiles(Window owner) {
		open(owner, true);
	}

	private static void open(Window owner, boolean profiles) {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(() -> open(owner, profiles));
			return;
		}
		if (current != null) {
			if (profiles && current.canEdit(true)) current.tabbedPane.setSelectedIndex(2);
			current.toFront();
			return;
		}
		Window parent = owner == null ? overlord.getFrame() : owner;
		PetriNet net = overlord.getWorkspace().getProject();
		boolean xtpn = GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN;
		runAction("state.manager.open", () -> "family=" + (xtpn ? "xtpn" : "pn") + " profiles=" + profiles,
				() -> showManager(parent, net, xtpn, profiles));
	}

	private static Result showManager(Window parent, PetriNet net, boolean xtpn, boolean profiles) {
		if (profiles && !xtpn) return Result.BLOCKED;
		if (!net.acceptsSimulatorFamily(xtpn)) {
			JOptionPane.showMessageDialog(parent, lang.getText(xtpn ? "HSMwin_entry004" : "HSMwin_entry005"),
					lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
			return Result.BLOCKED;
		}

		if (!StateAccess.allow(net, xtpn, parent))
			return Result.BLOCKED;
		HolmesStatesManager manager = new HolmesStatesManager(parent, net, xtpn);
		current = manager;
		try {
			if (profiles) manager.tabbedPane.setSelectedIndex(2);
			manager.setVisible(true);
			// Okno modalne wraca tu po zamknięciu. Zapamiętujemy również ręczną zmianę rozmiaru.
			sessionBounds = manager.getBounds();
			return Result.OK;
		} finally {
			current = null;
			manager.dispose();
		}
	}

	private HolmesStatesManager(Window owner, PetriNet net, boolean xtpn) {
		super(owner, ModalityType.APPLICATION_MODAL);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		this.xtpn = xtpn;
		setTitle(lang.getText("HSMwin_entry001title"));
    	try {
    		setIconImage(Tools.getImageFromIcon("/icons/holmesicon.png"));
		} catch (Exception ex) {
			overlord.log(lang.getText("LOGentry00530exception")+"\n"+ex.getMessage(), "error", true);
		}
		pn = net;
		places = pn.getPlaces();
		statesManager = pn.accessStatesManager();
		cellWidth = 50;
		initalizeComponents();

		JTable table = xtpn ? statesTableXTPN : statesTablePN;
		JTextArea description = xtpn ? stateDescrTextAreaXTPN : stateDescrTextAreaPN;
		bindDescription(table, description);
		if (!xtpn)
			commitOnClose(this, table);
		reload(xtpn ? statesManager.selectedStateXTPN : statesManager.selectedStatePN);
	}

	/** Ponowna kontrola przed zapisem, także po powrocie z okna potwierdzenia. */
	public boolean canEdit(boolean forXTPN) {
		return xtpn == forXTPN && overlord.getWorkspace().getProject() == pn
				&& pn.accessStatesManager() == statesManager
				&& (GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) == forXTPN
				&& pn.acceptsSimulatorFamily(forXTPN) && !StateAccess.busy();
	}

	private boolean beginAction(boolean forXTPN) {
		if (!canEdit(forXTPN))
			return false;
		if (places.isEmpty()) {
			JOptionPane.showMessageDialog(this, lang.getText(xtpn ? "HSMwin_entry043" : "HSMwin_entry021"),
					lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
			return false;
		}
		return xtpn || finishCellEdit(statesTablePN);
	}

	/** Kliknięcie X nie musi najpierw przenieść fokusu na inny komponent tabeli. */
	static void commitOnClose(JDialog dialog, JTable table) {
		dialog.setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
		dialog.addWindowListener(new WindowAdapter() {
			@Override public void windowClosing(WindowEvent event) {
				if (finishCellEdit(table))
					dialog.dispose();
			}
		});
	}

	private static boolean finishCellEdit(JTable table) {
		if (!table.isEditing() || table.getCellEditor().stopCellEditing())
			return true;
		if (table.getEditorComponent() != null)
			table.getEditorComponent().requestFocusInWindow();
		return false;
	}

	/** The ellipsis belongs to the command opening a dialog, not to the final confirmation. */
	static String confirmationLabel(String caption) {
		return caption.replaceFirst("(?:…|\\.\\.\\.)\\s*$", "").stripTrailing();
	}

	enum Result { OK, EDITOR_CLOSED, UNCHANGED, CANCELLED, BLOCKED, STALE, REJECTED }

	/** One pair per command. Snapshot only numeric IDs, never user descriptions or cell contents. */
	static void runAction(String operation, Supplier<String> context, Supplier<Result> action) {
		if (!DiagnosticLog.isEnabled()) {
			action.get();
			return;
		}
		var log = DiagnosticLog.start(operation, context.get());
		try {
			Result result = action.get();
			switch (result) {
				case CANCELLED -> log.cancel("reason=dialog");
				case BLOCKED -> log.cancel("reason=blocked");
				case STALE -> log.cancel("reason=stale");
				case REJECTED -> log.fail("reason=rejected");
				case OK, EDITOR_CLOSED, UNCHANGED -> log.success("result=" + result + " " + context.get());
			}
		} catch (RuntimeException | Error ex) {
			log.fail(ex);
			throw ex;
		}
	}

	private String stateContext() {
		int row = (xtpn ? statesTableXTPN : statesTablePN).getSelectedRow();
		int reset = xtpn ? statesManager.selectedStateXTPN : statesManager.selectedStatePN;
		return "row=" + (row + 1) + " X=" + (reset + 1);
	}

	private ActionListener stateAction(boolean forXTPN, String name, Supplier<Result> action) {
		return event -> runAction((xtpn ? "xtpn.state." : "pn.state.") + name, this::stateContext,
				() -> beginAction(forXTPN) ? action.get() : Result.BLOCKED);
	}

	private Result confirmed(int answer, boolean forXTPN) {
		if (answer != JOptionPane.YES_OPTION) return Result.CANCELLED;
		return canEdit(forXTPN) ? Result.OK : Result.STALE;
	}

	private boolean validRow(int row) {
		return row >= 0 && row < (xtpn ? statesManager.accessStateMatrixXTPN().size() : statesManager.accessStateMatrix().size());
	}

	private boolean saved(boolean success) {
		if (!success)
			StateAccess.showProblem(this, statesManager.captureProblem(xtpn));
		return success;
	}

	private boolean canApply(int row) {
		String problem = statesManager.validationProblem(row, xtpn);
		if (problem.isEmpty())
			return true;
		StateAccess.showProblem(this, problem);
		return false;
	}

	/** Edycja umożliwia poprawienie wieku po obniżeniu γU. */
	private boolean checkState(int row) {
		if (!validRow(row))
			return false;
		if (xtpn ? StateAccess.readable(statesManager.getMultiset_M(row), places.size())
				: statesManager.getStatePN(row) != null && statesManager.getStatePN(row).getSize() == places.size())
			return true;
		JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry031"), lang.getText("error"), JOptionPane.ERROR_MESSAGE);
		return false;
	}

	/** Wiersz oglądany w tabeli jest niezależny od oznaczenia X w modelu. */
	private void reload(int row) {
		if (xtpn)
			fillTableXTPN();
		else
			fillTable();
		JTable table = xtpn ? statesTableXTPN : statesTablePN;
		if (table.getRowCount() > 0) {
			int target = validRow(row) ? row : 0;
			table.setRowSelectionInterval(target, target);
			table.scrollRectToVisible(table.getCellRect(target, 0, true));
		} else if (xtpn) {
			updateActions();
		}
	}

	/** Okno edycji i manager pracują na jednym dokumencie wybranego wiersza. */
	public Document descriptionDocument() {
		return (xtpn ? stateDescrTextAreaXTPN : stateDescrTextAreaPN).getDocument();
	}

	private void bindDescription(JTable table, JTextArea field) {
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.setRowSelectionAllowed(true);
		table.setSelectionForeground(table.getForeground());
		table.getTableHeader().setReorderingAllowed(false);
		field.setEditable(false);

		table.getSelectionModel().addListSelectionListener(event -> {
			if (event.getValueIsAdjusting())
				return;
			int row = table.getSelectedRow();
			loadingDescription = true;
			try {
				field.setEditable(validRow(row));
				field.setText(!validRow(row) ? "" : xtpn
						? statesManager.getMultiset_M_Description(row) : statesManager.getStateDescriptionPN(row));
				field.setCaretPosition(0);
			} finally {
				loadingDescription = false;
			}
			if (xtpn) updateActions();
		});

		field.getDocument().addDocumentListener(new DocumentListener() {
			private void save() {
				int row = table.getSelectedRow();
				if (loadingDescription || !validRow(row) || !canEdit(xtpn))
					return;
				String value = field.getText();
				String old = xtpn ? statesManager.getMultiset_M_Description(row) : statesManager.getStateDescriptionPN(row);
				if (value.equals(old))
					return;
				if (xtpn)
					statesManager.setMultiset_M_Description(row, value);
				else
					statesManager.setStateDescriptionPN(row, value);
				overlord.markNetChange();
			}
			public void insertUpdate(DocumentEvent e) { save(); }
			public void removeUpdate(DocumentEvent e) { save(); }
			public void changedUpdate(DocumentEvent e) { save(); }
		});
	}

	private Rectangle workArea() {
		GraphicsConfiguration gc = getGraphicsConfiguration();
		Rectangle area = new Rectangle(gc.getBounds());
		Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
		area.x += insets.left;
		area.y += insets.top;
		area.width -= insets.left + insets.right;
		area.height -= insets.top + insets.bottom;
		return area;
	}

	private void restoreWindowBounds() {
		Rectangle area = workArea();
		// Inny monitor lub zmieniona skala systemu po zamknięciu poprzedniego okna.
		Rectangle saved = sessionBounds == null
				? new Rectangle(area.x + 50, area.y + 50, xtpn ? 960 : 900, 660)
				: new Rectangle(sessionBounds);
		setMinimumSize(new Dimension(Math.min(660, Math.max(1, area.width - 2 * SCREEN_MARGIN)),
				Math.min(540, area.height)));
		saved.width = Math.max(getMinimumSize().width, Math.min(saved.width, area.width));
		saved.height = Math.max(getMinimumSize().height, Math.min(saved.height, area.height));
		saved.x = Math.max(area.x, Math.min(saved.x, area.x + area.width - saved.width));
		saved.y = Math.max(area.y, Math.min(saved.y, area.y + area.height - saved.height));
		setBounds(saved);
	}

	private void fitWidth() {
		JTable table = xtpn ? statesTableXTPN : statesTablePN;
		if (profilePanel != null && tabbedPane.getSelectedIndex() == 2)
			table = profilePanel.detailsTable();
		JViewport viewport = (JViewport) table.getParent();
		Rectangle area = workArea();
		int limit = Math.max(1, area.width - 2 * SCREEN_MARGIN);
		if (getMinimumSize().width > limit)
			setMinimumSize(new Dimension(limit, getMinimumSize().height));
		// Różnica uwzględnia ramkę okna, panel przycisków i ewentualny pionowy pasek przewijania.
		int missing = table.getColumnModel().getTotalColumnWidth() - viewport.getExtentSize().width;
		int width = Math.min(limit, getWidth() + Math.max(0, missing));
		setBounds(area.x + SCREEN_MARGIN, getY(), width, getHeight());
		viewport.setViewPosition(new Point(0, viewport.getViewPosition().y));
	}

	JButton fitWidthButton() {
		String name = lang.getText("SM7_fitWidth");
		JButton button = xtpn ? pearlButton(name) : new JButton(name);
		button.setName("States.fitWidth");
		button.setPreferredSize(new Dimension(118, 32));
		button.setRequestFocusEnabled(false);
		button.setToolTipText(lang.getText("SM7_fitWidthTip"));
		button.addActionListener(event -> fitWidth());
		return button;
	}

	/**
	 * Główna metoda tworząca panele okna.
	 */
	private void initalizeComponents() {
		setLayout(new BorderLayout());
		restoreWindowBounds();
		setResizable(true);
		
		JPanel main = new JPanel(new BorderLayout());
		JPanel submain = new JPanel(new BorderLayout());
		submain.add(xtpn ? getMainTablePanelXTPN() : getMainTablePanel(), BorderLayout.CENTER);
		submain.add(xtpn ? getBottomPanelXTPN() : getBottomPanel(), BorderLayout.SOUTH);
		main.add(submain, BorderLayout.CENTER);
		JPanel side = new JPanel(new BorderLayout());
		side.add(xtpn ? getButtonsPanelXTPN() : getButtonsPanel(), BorderLayout.CENTER);
		JPanel sizing = new JPanel();
		sizing.add(fitWidthButton());
		side.add(sizing, BorderLayout.SOUTH);
		main.add(side, BorderLayout.EAST);

		tabbedPane = new JTabbedPane();
		tabbedPane.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI() {
			@Override protected int calculateTabHeight(int tabPlacement, int tabIndex, int fontHeight) {
				return 32;
			}
		});
		tabbedPane.addTab(lang.getText("HSMwin_entry002"), Tools.getResIcon22("/icons/stateManager/PNtab.png"),
				xtpn ? new JPanel() : main, lang.getText("HSMwin_entry002t"));
		tabbedPane.addTab(lang.getText("HSMwin_entry003"), Tools.getResIcon22("/icons/stateManager/XTPNtab.png"),
				xtpn ? main : new JPanel(), lang.getText("HSMwin_entry003t"));
		JPanel profiles = new JPanel(new BorderLayout());
		tabbedPane.addTab(lang.getText("SM9_tab"), Tools.getResIcon22("/icons/stateManager/XTPNtab.png"),
				profiles, lang.getText("SM9_tabTip"));
		tabbedPane.setEnabledAt(2, xtpn);
		tabbedPane.setEnabledAt(0, !xtpn);
		tabbedPane.setEnabledAt(1, xtpn);
		tabbedPane.setSelectedIndex(xtpn ? 1 : 0);
		tabbedPane.setMnemonicAt(xtpn ? 1 : 0, xtpn ? KeyEvent.VK_2 : KeyEvent.VK_1);
		if (xtpn) {
			tabbedPane.setMnemonicAt(2, KeyEvent.VK_3);
			// Defer the per-transition tables until the profile tab is actually requested.
			tabbedPane.addChangeListener(e -> {
				if (tabbedPane.getSelectedIndex() == 2) {
					if (profilePanel == null && canEdit(true)) {
						profilePanel = new TransitionProfilesPanel(this, pn);
						profiles.add(profilePanel, BorderLayout.CENTER);
						profiles.revalidate();
					}
				} else if (profilePanel != null && !profilePanel.finishEditing()) {
					tabbedPane.setSelectedIndex(2);
				}
			});
			setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
			addWindowListener(new WindowAdapter() {
				@Override public void windowClosing(WindowEvent e) {
					if (profilePanel == null || profilePanel.finishEditing()) dispose();
				}
			});
		}
		add(tabbedPane, BorderLayout.CENTER);
	}
	
	/**
	 * Tworzy panel główny tablicy.
	 * @return JPanel - panel
	 */
	public JPanel getMainTablePanel() {
		JPanel result = new JPanel(new BorderLayout());
		result.setLocation(0, 0);
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSMwin_entry006"))); //p-states table
		result.setPreferredSize(new Dimension(500, 500));
		
		tableModelPN = new StatesPlacesTableModel(places.size(), this);
		//statesTable.setModel(tableModel);
		statesTablePN = new RXTable(tableModelPN);
		((RXTable) statesTablePN).setSelectAllForEdit(true);
		
		statesTablePN.getColumnModel().getColumn(0).setHeaderValue("Sel:");
		statesTablePN.getColumnModel().getColumn(0).setPreferredWidth(30);
		statesTablePN.getColumnModel().getColumn(0).setMinWidth(30);
		statesTablePN.getColumnModel().getColumn(0).setMaxWidth(30);
		statesTablePN.getColumnModel().getColumn(1).setHeaderValue("State ID");
		statesTablePN.getColumnModel().getColumn(1).setPreferredWidth(50);
		statesTablePN.getColumnModel().getColumn(1).setMinWidth(50);
		statesTablePN.getColumnModel().getColumn(1).setMaxWidth(50);
		for(int i=0; i<places.size(); i++) {
			statesTablePN.getColumnModel().getColumn(i+2).setHeaderValue("p"+i);
			statesTablePN.getColumnModel().getColumn(i+2).setPreferredWidth(cellWidth);
			statesTablePN.getColumnModel().getColumn(i+2).setMinWidth(cellWidth);
			statesTablePN.getColumnModel().getColumn(i+2).setMaxWidth(cellWidth);
        }
		
		//TableRowSorter<TableModel> sorter  = new TableRowSorter<TableModel>(statesTable.getModel());
		//statesTable.setRowSorter(sorter);
        
		statesTablePN.setName("StatesTable");
		statesTablePN.setFillsViewportHeight(true); // tabela zajmująca tyle miejsca, ale jest w panelu - związane ze scrollbar
		StatesPlacesTableRenderer tableRendererPN = new StatesPlacesTableRenderer(statesTablePN);
		statesTablePN.setDefaultRenderer(Object.class, tableRendererPN);
		statesTablePN.setDefaultRenderer(Double.class, tableRendererPN);
		statesTablePN.setDefaultEditor(Double.class, new holmes.tables.managers.TokenCountEditor());
		
		statesTablePN.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
    	statesTablePN.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		JScrollPane tableScrollPane = new JScrollPane(statesTablePN, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		result.add(tableScrollPane, BorderLayout.CENTER);
			
	    return result;
	}
	
	/**
	 * Tworzy panel przycisków bocznych.
	 * @return JPanel - panel
	 */
	@SuppressWarnings("UnusedAssignment")
	public JPanel getButtonsPanel() {
		JPanel result = new JPanel(null);
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSMwin_entry007"))); //Buttons
		result.setPreferredSize(new Dimension(150, 500));

		int posXda = 10;
		int posYda = 25;

		JButton selectStateButton = new JButton(lang.getText("HSMwin_entry008")); //Set net state
		selectStateButton.setBounds(posXda, posYda, 130, 50);
		selectStateButton.setMargin(new Insets(0, 0, 0, 0));
		selectStateButton.setFocusPainted(false);
		selectStateButton.setToolTipText(lang.getText("HSMwin_entry008t"));
		selectStateButton.setIcon(Tools.getResIcon16("/icons/stateManager/selectStateIcon.png"));
		selectStateButton.addActionListener(stateAction(false, "restore", () -> {
			int selected = statesTablePN.getSelectedRow();
			if(!validRow(selected)) {
				JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry009")
						, lang.getText("problem"), JOptionPane.INFORMATION_MESSAGE);
				return Result.BLOCKED;
			}

			Object[] options = {lang.getText("HSMwin_entry010op1"), lang.getText("HSMwin_entry010op2"),}; //Set new state, Keep current state
			String strB = "err.";
			try {
				strB = String.format(lang.getText("HSMwin_entry010"), (selected+1));
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentryLNGexc")+" "+"HSMwin_entry010", "error", true);
			}
			if (!canApply(selected))
				return Result.BLOCKED;
			int n = JOptionPane.showOptionDialog(this,
					strB, lang.getText("HSMwin_entry010t"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
			Result answer = confirmed(n, false);
			if (answer != Result.OK) return answer;
			if (statesManager.setNetworkStatePN(selected)) {
				tableModelPN.setSelected(selected);
				pn.repaintAllGraphPanels();
				tableModelPN.fireTableRowsUpdated(0, tableModelPN.getRowCount() - 1);
				overlord.markNetChange();
				return Result.OK;
			}
			return Result.REJECTED;
		}));
		result.add(selectStateButton);
		
		JButton addNewStateButton = new JButton(lang.getText("HSMwin_entry011")); //Add new state
		addNewStateButton.setBounds(posXda, posYda+=60, 130, 50);
		addNewStateButton.setMargin(new Insets(0, 0, 0, 0));
		addNewStateButton.setFocusPainted(false);
		addNewStateButton.setToolTipText(lang.getText("HSMwin_entry011t"));
		addNewStateButton.setIcon(Tools.getResIcon16("/icons/stateManager/addStateIcon.png"));
		addNewStateButton.addActionListener(stateAction(false, "store", () -> {
			Object[] options = {lang.getText("HSMwin_entry012op1"), lang.getText("HSMwin_entry012op2"),}; //Add new state, Cancel
			int n = JOptionPane.showOptionDialog(this,
							lang.getText("HSMwin_entry012"),
							lang.getText("HSMwin_entry012t"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
			Result answer = confirmed(n, false);
			if (answer != Result.OK) return answer;
			if (saved(statesManager.addCurrentStatePN())) {
				reload(statesManager.accessStateMatrix().size() - 1);
				overlord.markNetChange();
				return Result.OK;
			}
			return Result.REJECTED;
		}));
		result.add(addNewStateButton);
		
		JButton addNewCleanStateButton = new JButton(lang.getText("HSMwin_entry013")); //Create new state vector
		addNewCleanStateButton.setBounds(posXda, posYda+=60, 130, 50);
		addNewCleanStateButton.setMargin(new Insets(0, 0, 0, 0));
		addNewCleanStateButton.setFocusPainted(false);
		addNewCleanStateButton.setToolTipText(lang.getText("HSMwin_entry013t"));
		addNewCleanStateButton.setIcon(Tools.getResIcon16("/icons/stateManager/addCleanState.png"));
		addNewCleanStateButton.addActionListener(stateAction(false, "empty", () -> {
			Object[] options = {lang.getText("HSMwin_entry014op1"), lang.getText("HSMwin_entry014op2"),}; //Add new state, Cancel
			int n = JOptionPane.showOptionDialog(this,
							lang.getText("HSMwin_entry014"),
							lang.getText("HSMwin_entry014t"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
			Result answer = confirmed(n, false);
			if (answer != Result.OK) return answer;
			if (saved(statesManager.addNewCleanStatePN())) {
				reload(statesManager.accessStateMatrix().size() - 1);
				overlord.markNetChange();
				return Result.OK;
			}
			return Result.REJECTED;
		}));
		result.add(addNewCleanStateButton);
		
		JButton replaceStateButton = new JButton(lang.getText("HSMwin_entry015")); //Replace state
		replaceStateButton.setBounds(posXda, posYda+=60, 130, 50);
		replaceStateButton.setMargin(new Insets(0, 0, 0, 0));
		replaceStateButton.setFocusPainted(false);
		replaceStateButton.setToolTipText(lang.getText("HSMwin_entry015t"));
		replaceStateButton.setIcon(Tools.getResIcon16("/icons/stateManager/replaceStateIcon.png"));
		replaceStateButton.addActionListener(stateAction(false, "overwrite", () -> {
			int selected = statesTablePN.getSelectedRow();
			if(!validRow(selected)) {
				JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry016"), lang.getText("problem"),
						JOptionPane.INFORMATION_MESSAGE);
				return Result.BLOCKED;
			}
			return replaceStateAction();
		}));
		result.add(replaceStateButton);
		
		JButton removeStateButton = new JButton(lang.getText("HSMwin_entry017")); //Remove state
		removeStateButton.setBounds(posXda, posYda+=60, 130, 50);
		removeStateButton.setMargin(new Insets(0, 0, 0, 0));
		removeStateButton.setFocusPainted(false);
		removeStateButton.setToolTipText(lang.getText("HSMwin_entry017t"));
		removeStateButton.setIcon(Tools.getResIcon16("/icons/stateManager/removeStateIcon.png"));
		removeStateButton.addActionListener(stateAction(false, "delete", () -> {
			int selected = statesTablePN.getSelectedRow();
			if(!validRow(selected)) {
				JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry018"), lang.getText("problem"),
						JOptionPane.INFORMATION_MESSAGE);
				return Result.BLOCKED;
			}
			return removeStateAction();
		}));
		result.add(removeStateButton);
		
		JButton editStateButton = new JButton(lang.getText("HSMwin_entry019")); //Edit state
		editStateButton.setBounds(posXda, posYda+=60, 130, 50);
		editStateButton.setMargin(new Insets(0, 0, 0, 0));
		editStateButton.setFocusPainted(false);
		editStateButton.setIcon(Tools.getResIcon32("/icons/stateManager/stateEdit.png"));
		editStateButton.addActionListener(stateAction(false, "edit", () -> {
			int selected = statesTablePN.getSelectedRow();
			if(validRow(selected)) {
				if (!checkState(selected)) return Result.BLOCKED;
				new HolmesStatesEditor(this, statesManager.getStatePN(selected), selected);
				return Result.EDITOR_CLOSED;
			} else {
				JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry020"), lang.getText("problem"),
						JOptionPane.INFORMATION_MESSAGE);
				return Result.BLOCKED;
			}
		}));
		result.add(editStateButton);
		
	    return result;
	}

	/**
	 * Obsługa usuwania stanu sieci.
	 */
	private Result removeStateAction() {
		int selected = statesTablePN.getSelectedRow();
		int states = statesManager.accessStateMatrix().size();
		if(states == 1) {
			JOptionPane.showMessageDialog(this, lang.getText("HSMwin_entry022"),
					lang.getText("warning"),JOptionPane.WARNING_MESSAGE);
			return Result.BLOCKED;
		}
		
		Object[] options = {lang.getText("HSMwin_entry023op1"), lang.getText("HSMwin_entry023op2"),}; //Remove state, Cancel
		String strB = "err.";
		try {
			strB = String.format(lang.getText("HSMwin_entry023"), (selected+1));
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentryLNGexc")+" "+"HSMwin_entry023", "error", true);
		}
		int n = JOptionPane.showOptionDialog(this,
				strB, lang.getText("HSMwin_entry023t"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
		Result answer = confirmed(n, false);
		if (answer != Result.OK) return answer;
		if (!validRow(selected)) return Result.STALE;

		if (!statesManager.removeStatePN(selected))
			return Result.REJECTED;
		reload(statesManager.selectedStatePN);
		overlord.markNetChange();
		return Result.OK;
	}
	
	/**
	 * Zastępowanie stanu z tabeli, aktualnym stanem sieci.
	 */
	private Result replaceStateAction() {
		int selected = statesTablePN.getSelectedRow();
		Object[] options = {lang.getText("HSMwin_entry024op1"), lang.getText("HSMwin_entry024op2"),}; //Replace state, Cancel
		String strB = "err.";
		try {
			strB = String.format(lang.getText("HSMwin_entry024"), (selected+1));
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentryLNGexc")+" "+"HSMwin_entry024", "error", true);
		}
		int n = JOptionPane.showOptionDialog(this,
				strB, lang.getText("HSMwin_entry024t"), JOptionPane.YES_NO_OPTION,
						JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
		Result answer = confirmed(n, false);
		if (answer != Result.OK) return answer;
		if (!validRow(selected)) return Result.STALE;
		if (!saved(statesManager.replaceStoredStateWithNetStatePN(selected)))
			return Result.REJECTED;

		reload(selected);
		overlord.markNetChange();
		return Result.OK;
	}
	
	/**
	 * Zmienia komórkę tabeli, wywoływane z poziomu okna edytora stanów.
	 * @param index int - nr wiersza
	 * @param placeID int - nr kolumny
	 * @param newValue double - liczba tokenów
	 * @param update boolean - jeśli true, odświeża tablicę
	 */
	public void changeTableCell(int index, int placeID, double newValue, boolean update) {
		tableModelPN.setQuietlyValueAt(newValue, index, placeID);
		if(update)
			tableModelPN.fireTableRowsUpdated(index, index);
	}

	/**
	 * Wypełnianie tabeli nowymi danymi - tj. odświeżanie.
	 */
	private void fillTable() {
		tableModelPN.clearModel(places.size());
    	for(int row=0; row<statesManager.accessStateMatrix().size(); row++) {
    		ArrayList<String> rowVector = new ArrayList<>();
    		
    		if(statesManager.selectedStatePN == row)
    			rowVector.add("X");
    		else
    			rowVector.add("");
    		
    		StatePlacesVector psVector = statesManager.getStatePN(row);
    		rowVector.add("m0("+(row+1)+")");
    		
			for (int p = 0; p < places.size(); p++)
				rowVector.add(psVector == null || p >= psVector.getSize() ? null : String.valueOf(psVector.accessVector().get(p)));
    		tableModelPN.addNew(rowVector);
    	}
    	
		tableModelPN.fireTableDataChanged();
	}
	
	/**
	 * Tworzy panel dolny z informacjami o stanie.
	 * @return (<b>JPanel</b>) panel.
	 */
	public JPanel getBottomPanel() {
		JPanel result = new JPanel(new BorderLayout());
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSMwin_entry025"))); //State description:
		result.setPreferredSize(new Dimension(900, 150));

		int posXda = 10;
		int posYda = 15;
		
		//JLabel label0 = new JLabel("State description:");
		//label0.setBounds(posXda, posYda, 140, 20);
		//result.add(label0);
		
		stateDescrTextAreaPN = new JTextArea();
		stateDescrTextAreaPN.setLineWrap(true);

        JPanel CreationPanel = new JPanel();
        CreationPanel.setLayout(new BorderLayout());
        CreationPanel.add(new JScrollPane(stateDescrTextAreaPN), BorderLayout.CENTER);
        CreationPanel.setBounds(posXda, posYda+25, 600, 100);
        result.add(CreationPanel, BorderLayout.CENTER);
	    return result;
	}
	
	/**
	 * Metoda wywoływana przez akcję renderera tablicy, gdy następuje zmiana w komórce.
	 * @param row (<b>int</b>) nr wiersza tablicy.
	 * @param column (<b>int</b>) nr kolumny tablicy.
	 * @param value (<b>double</b>) - nowa wartość.
	 */
	public void changeState(int row, int column, double value) {
		if (!canEdit(false) || !validRow(row) || column < 2 || column >= places.size() + 2)
			return;
		StatePlacesVector state = statesManager.getStatePN(row);
		if (state == null || column - 2 >= state.getSize() || !P_StateManager.validCount(value))
			return;
		if (state.accessVector().get(column - 2) == null || state.getTokens(column - 2) != value) {
			runAction("pn.state.editCell", () -> "row=" + (row + 1) + " place=" + (column - 2), () -> {
				state.setTokens(column - 2, value);
				overlord.markNetChange();
				return Result.OK;
			});
		}
		changeTableCell(row, column, state.getTokens(column - 2), true);
	}

	//******************************************************************************
	//******************************************************************************
	//********************************    XTPN    **********************************
	//******************************************************************************
	//******************************************************************************

	/**
	 * Tworzy panel główny tablicy stanów XTPN.
	 * @return (<b>Panel</b>) - panel.
	 */
	public JPanel getMainTablePanelXTPN() {
		JPanel result = new JPanel(new BorderLayout());
		result.setLocation(0, 0);
		result.setBorder(BorderFactory.createTitledBorder(lang.getText("HSMwin_entry026title")));
		result.setPreferredSize(new Dimension(500, 500));

		tableModelXTPN = new StatesPlacesTableModelXTPN(places.size(), this);
		previewModel = new NetPreview(places);
		statesTableXTPN = new RXTable(tableModelXTPN) {
			@Override public String getToolTipText(MouseEvent event) {
				int row = rowAtPoint(event.getPoint());
				int col = columnAtPoint(event.getPoint());
				if (row < 0 || col < 0)
					return null;
				return previewModel.storedTip(statesManager.getMultiset_M(convertRowIndexToModel(row)),
						convertColumnIndexToModel(col));
			}
		};
		statesTableXTPN.setName("XTPNStatesTable");
		statesTableXTPN.setFillsViewportHeight(true);
		statesTableXTPN.getTableHeader().setResizingAllowed(false);
		statesTableXTPN.getColumnModel().getColumn(0).setHeaderValue(lang.getText("SM35_reset"));
		statesTableXTPN.getColumnModel().getColumn(1).setHeaderValue("State ID");

		// Wspólne szerokości kolumn, oddzielne wiersze. Kliknięcie w Net nie zmienia celu operacji.
		netPreview = new JTable(previewModel, statesTableXTPN.getColumnModel()) {
			@Override public String getToolTipText(MouseEvent event) {
				int col = columnAtPoint(event.getPoint());
				return col < 0 ? null : previewModel.netTip(convertColumnIndexToModel(col));
			}

			@Override public void changeSelection(int row, int column, boolean toggle, boolean extend) {
				// Wiersz informacyjny.
			}
		};
		netPreview.setName("XTPNNetPreview");
		netPreview.setTableHeader(null);
		netPreview.setEnabled(false);
		netPreview.setFocusable(false);
		netPreview.setRowSelectionAllowed(false);
		netPreview.getAccessibleContext().setAccessibleName(lang.getText("SM35_netTip"));

		for (JTable table : new JTable[]{statesTableXTPN, netPreview}) {
			table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
			table.setRowHeight(Math.max(22, table.getFontMetrics(table.getFont()).getHeight() + 6));
			table.setGridColor(new Color(0xcfdce4));
			table.setDefaultRenderer(Object.class, new StatesPlacesTableRendererXTPN(table));
		}

		JPanel header = new JPanel(new BorderLayout());
		header.add(statesTableXTPN.getTableHeader(), BorderLayout.NORTH);
		header.add(netPreview, BorderLayout.CENTER);
		JScrollPane scroll = new JScrollPane(statesTableXTPN) {
			// JTable ponownie instaluje nagłówek przy addNotify i zmianie wyglądu Swinga.
			@Override public void setColumnHeaderView(Component view) {
				super.setColumnHeaderView(view == statesTableXTPN.getTableHeader() ? header : view);
			}
		};
		scroll.setViewportBorder(BorderFactory.createEmptyBorder());
		scroll.setColumnHeaderView(header);
		result.add(previewLegend(), BorderLayout.NORTH);
		result.add(scroll, BorderLayout.CENTER);
		return result;
	}

	private JPanel previewLegend() {
		JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 4)) {
			// BorderLayout ustala szerokość przed pobraniem wysokości. Uwzględnij zawijanie legendy.
			@Override public Dimension getPreferredSize() {
				Dimension size = super.getPreferredSize();
				if (getWidth() <= 0 || getWidth() >= size.width)
					return size;
				FlowLayout layout = (FlowLayout) getLayout();
				int available = getWidth() - 2 * layout.getHgap();
				int used = 0, line = 0, height = layout.getVgap();
				for (Component child : getComponents()) {
					Dimension item = child.getPreferredSize();
					if (used > 0 && used + item.width > available) {
						height += line + layout.getVgap();
						used = line = 0;
					}
					used += item.width + layout.getHgap();
					line = Math.max(line, item.height);
				}
				return new Dimension(size.width, height + line + layout.getVgap());
			}
		};
		previewReference = new JLabel();
		previewReference.setToolTipText(lang.getText("SM35_resetTip"));
		legend.add(previewReference);
		previewMatching = legendChip(legend, Tone.MATCH, "SM35_sameTip");
		previewDifferent = legendChip(legend, Tone.DIFFERENT, "SM35_diffTip");
		previewConflicts = legendChip(legend, Tone.CONFLICT, "SM35_conflictTip");
		return legend;
	}

	private JLabel legendChip(JPanel legend, Tone tone, String key) {
		JLabel label = new JLabel();
		label.setBorder(BorderFactory.createEmptyBorder(3, 7, 3, 7));
		tone.apply(label);
		label.setToolTipText(lang.getText(key));
		legend.add(label);
		return label;
	}

	private void refreshPreview() {
		previewModel.refresh(statesManager);
		previewReference.setText(previewModel.summary());
		previewMatching.setText(lang.getText("SM35_match").formatted(previewModel.matches(), places.size()));
		previewDifferent.setText(lang.getText("SM35_diff").formatted(previewModel.differences()));
		previewConflicts.setText(previewModel.conflicts() == 1 ? lang.getText("SM35_singleConflict")
				: lang.getText("SM35_conflict").formatted(previewModel.conflicts()));

		// Dobierz szerokość również do dużych liczności i znaczników trybu klasycznego.
		var font = netPreview.getFont().deriveFont(Font.BOLD);
		var metrics = netPreview.getFontMetrics(font);
		for (int col = 0; col < previewModel.getColumnCount(); col++) {
			var column = statesTableXTPN.getColumnModel().getColumn(col);
			int width = Math.max(cellWidth, metrics.stringWidth(column.getHeaderValue().toString()) + 16);
			width = Math.max(width, metrics.stringWidth(previewModel.getValueAt(0, col)) + 14);
			for (int row = 0; row < tableModelXTPN.getRowCount(); row++)
				width = Math.max(width, metrics.stringWidth(tableModelXTPN.getValueAt(row, col).toString()) + 14);
			column.setMinWidth(width);
			column.setMaxWidth(width);
			column.setPreferredWidth(width);
		}
	}


	/**
	 * Tworzy panel przycisków bocznych.
	 * @return JPanel - panel
	 */
	// X is the reset target. The highlighted row is only the operand of the next action.
	public JPanel getButtonsPanelXTPN() {
		JPanel panel = new JPanel(new GridLayout(3, 1, 0, 6));
		panel.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
		panel.add(actionGroup("SM6_newGroup",
				storeEntry = pearl("store", "SM6_store", () -> addEntry(false)),
				emptyEntry = pearl("empty", "SM6_empty", () -> addEntry(true))));
		panel.add(actionGroup("SM6_transferGroup",
				restoreEntry = pearl("restore", "SM6_restore", this::restoreEntry),
				overwriteEntry = pearl("overwrite", "SM6_overwrite", this::overwriteEntry)));
		panel.add(actionGroup("SM6_manageGroup",
				editEntry = pearl("edit", "SM6_edit", this::editEntry),
				deleteEntry = pearl("delete", "SM6_delete", this::deleteEntry)));

		JPanel side = new JPanel();
		side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
		// Przy niskim oknie grupy przycisków mogą się nieco zmniejszyć (m.in. Nimbus).
		panel.setMinimumSize(new Dimension(panel.getPreferredSize().width, 0));
		panel.setMaximumSize(panel.getPreferredSize());
		side.add(panel);
		side.add(Box.createVerticalGlue());
		return side;
	}

	private JPanel actionGroup(String title, JButton first, JButton second) {
		JPanel panel = new JPanel(new GridLayout(2, 1, 0, 5));
		panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(lang.getText(title)),
				BorderFactory.createEmptyBorder(3, 5, 6, 5)));
		panel.add(first);
		panel.add(second);
		return panel;
	}

	private HolmesRoundedButton pearlButton(String name) {
		HolmesRoundedButton button = new HolmesRoundedButton(name,
				"pearl_bH1_neutr.png", "pearl_bH2_hover.png", "pearl_bH3_press.png");
		button.setMargin(new Insets(0, 0, 0, 0));
		button.setFocusPainted(true);
		button.getAccessibleContext().setAccessibleName(name);
		return button;
	}

	private HolmesRoundedButton pearl(String id, String key, Supplier<Result> action) {
		HolmesRoundedButton button = pearlButton(lang.getText(key));
		button.setName("XTPN." + id);
		button.setPreferredSize(new Dimension(174, 45));
		button.setToolTipText(lang.getText(key + "Tip"));
		button.addActionListener(stateAction(true, id, action));
		return button;
	}

	private static String entry(int row) {
		return "m0(" + (row + 1) + ")";
	}

	private void transferCaption(HolmesRoundedButton button, String key, String direction) {
		String name = lang.getText(key);
		button.setNewText("<html><center>" + name + "<br>" + direction + "</center></html>");
		button.getAccessibleContext().setAccessibleName(name + "   " + direction);
	}

	private void updateActions() {
		int row = statesTableXTPN.getSelectedRow();
		boolean present = validRow(row);
		boolean ready = !places.isEmpty() && canEdit(true);
		String fromNet = ready ? statesManager.captureProblem(true) : "";
		String toNet = ready && present ? statesManager.validationProblem(row, true) : "";
		boolean readable = present && StateAccess.readable(statesManager.getMultiset_M(row), places.size());
		String target = present ? entry(row) : "—";

		transferCaption(restoreEntry, "SM6_restore", target + " → Net");
		transferCaption(overwriteEntry, "SM6_overwrite", "Net → " + target);
		storeEntry.setEnabled(ready && fromNet.isEmpty());
		emptyEntry.setEnabled(ready);
		restoreEntry.setEnabled(ready && present && toNet.isEmpty());
		overwriteEntry.setEnabled(ready && present && fromNet.isEmpty());
		editEntry.setEnabled(ready && readable);
		boolean last = statesManager.accessStateMatrixXTPN().size() <= 1;
		deleteEntry.setEnabled(ready && present && !last);
		deleteEntry.setToolTipText(lang.getText(last ? "HSMwin_entry044" : "SM6_deleteTip"));
		restoreEntry.setToolTipText(toNet.isEmpty() ? lang.getText("SM6_restoreTip") : toNet);
		storeEntry.setToolTipText(fromNet.isEmpty() ? lang.getText("SM6_storeTip") : fromNet);
		overwriteEntry.setToolTipText(fromNet.isEmpty() ? lang.getText("SM6_overwriteTip") : fromNet);
		stateDescrTextAreaXTPN.setEditable(ready && present);
		int reset = statesManager.selectedStateXTPN;
		selectionInfo.setText(lang.getText("SM6_selection").formatted(target, validRow(reset) ? entry(reset) : "—"));
		String hint;
		if (places.isEmpty()) hint = lang.getText("SM35_noPlaces");
		else if (!toNet.isEmpty()) hint = lang.getText("SM6_cannotRestore").formatted(toNet);
		else if (!fromNet.isEmpty()) hint = lang.getText("SM6_cannotSave").formatted(fromNet);
		else if (hasRun()) hint = lang.getText("SM6_runHint");
		else hint = lang.getText("SM6_selectionHint");
		selectionHint.setForeground(toNet.isEmpty() && fromNet.isEmpty() ? new Color(0x334a60) : new Color(0x9b2328));
		selectionHint.setText(hint);
		selectionHint.setCaretPosition(0);
		selectionHint.setToolTipText(hint);
	}

	private boolean hasRun() {
		var sim = pn.getSimulatorXTPN();
		return sim != null && sim.getStepsCounterXTPN() > 0;
	}

	private Object withDescription(String key, int row) {
		String template = lang.getText(key);
		String id = entry(row);
		String text = statesManager.getMultiset_M_Description(row);
		// Restore also uses the plain ID as its second argument.
		if (text == null || text.isBlank()) return template.formatted(id, id);
		Rectangle area = workArea();
		int maxWidth = Math.max(220, Math.min(560, area.width - 160));
		FontMetrics metrics = getFontMetrics(UIManager.getFont("Label.font"));
		final int columns = 76;
		if (text.length() <= columns && !text.contains("\n") && !text.contains("\r") && !text.contains("\t")) {
			String inline = template.formatted(id + "   “" + text + "”", id);
			if (inline.lines().allMatch(line -> line.length() <= columns && metrics.stringWidth(line) <= maxWidth))
				return inline;
		}

		// Scroll just the description. Keep the question, warnings and both IDs visible.
		JTextArea description = new JTextArea(text);
		description.setEditable(false);
		description.setLineWrap(true);
		description.setWrapStyleWord(true);
		description.setFont(new Font(Font.MONOSPACED, Font.PLAIN, metrics.getFont().getSize()));
		description.setTabSize(4);
		description.setCaretPosition(0);
		description.getAccessibleContext().setAccessibleName(id);
		FontMetrics font = description.getFontMetrics(description.getFont());
		description.setColumns(Math.min(columns, maxWidth / Math.max(1, font.charWidth('m'))));
		int height = font.getHeight();
		description.setSize(description.getPreferredScrollableViewportSize().width, Short.MAX_VALUE);
		Insets padding = description.getInsets();
		int contentHeight = description.getPreferredSize().height - padding.top - padding.bottom;
		int rows = (contentHeight + height - 1) / height;
		int maxRows = Math.max(3, Math.min(7, area.height / (6 * height)));
		description.setRows(Math.min(rows, maxRows));
		JScrollPane scroll = new JScrollPane(description, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
				JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		// Use a marker in the translated template only, never parse the user's text.
		String[] parts = template.formatted(id + '\0', id).split("\0", 2);
		return parts.length == 2 && !parts[1].isBlank()
				? new Object[]{parts[0], scroll, parts[1].stripLeading()} : new Object[]{parts[0], scroll};
	}

	// Recheck after the modal prompt. Never treat closing its window as confirmation.
	private Result confirmEntry(String key, Object message, int row) {
		var target = row < 0 ? null : statesManager.getMultiset_M(row);
		int reset = statesManager.selectedStateXTPN;
		int size = statesManager.accessStateMatrixXTPN().size();
		String action = confirmationLabel(lang.getText(key));
		Object[] options = {action, lang.getText("cancel")};
		int answer = JOptionPane.showOptionDialog(this, message, action, JOptionPane.YES_NO_OPTION,
				JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
		Result confirmation = confirmed(answer, true);
		if (confirmation != Result.OK) return confirmation;
		return reset == statesManager.selectedStateXTPN
				&& size == statesManager.accessStateMatrixXTPN().size()
				&& (row < 0 || (target != null && target == statesManager.getMultiset_M(row)
				&& row == statesTableXTPN.getSelectedRow())) ? Result.OK : Result.STALE;
	}

	private Result addEntry(boolean empty) {
		int next = statesManager.accessStateMatrixXTPN().size();
		String message = lang.getText(empty ? "SM6_emptyAsk" : "SM6_storeAsk").formatted(entry(next));
		Result answer = confirmEntry(empty ? "SM6_empty" : "SM6_store", message, -1);
		if (answer != Result.OK) return answer;
		if (saved(empty ? statesManager.addNewCleanMultiset_M() : statesManager.createNewMultiset_M_basedOnNet())) {
			reload(next);
			overlord.markNetChange();
			return Result.OK;
		}
		return Result.REJECTED;
	}

	private Result restoreEntry() {
		int row = statesTableXTPN.getSelectedRow();
		if (!validRow(row) || !canApply(row)) return Result.BLOCKED;
		int changes = statesManager.gammaModeDifferences(row);
		var message = new ArrayList<Object>();
		message.add(withDescription("SM6_restoreAsk", row));
		if (changes > 0) message.add(lang.getText("SM2_modes").formatted(changes));
		if (hasRun()) message.add(lang.getText("SM6_runWarn"));
		Result answer = confirmEntry("SM6_restore", message.toArray(), row);
		if (answer != Result.OK) return answer;
		if (statesManager.gammaModeDifferences(row) != changes) return Result.STALE;
		if (!statesManager.replaceNetStateWithSelectedMultiset_M(row)) {
			StateAccess.showProblem(this, statesManager.validationProblem(row, true));
			return Result.REJECTED;
		}
		tableModelXTPN.setSelected(row);
		refreshPreview();
		pn.repaintAllGraphPanels();
		StateAccess.refreshXTPNPlace(pn);
		tableModelXTPN.fireTableRowsUpdated(0, tableModelXTPN.getRowCount() - 1);
		updateActions();
		overlord.markNetChange();
		return Result.OK;
	}

	private Result overwriteEntry() {
		int row = statesTableXTPN.getSelectedRow();
		if (!validRow(row)) return Result.BLOCKED;
		Object message = withDescription("SM6_overwriteAsk", row);
		if (row == statesManager.selectedStateXTPN) message = new Object[]{message, lang.getText("SM6_overwriteX")};
		Result answer = confirmEntry("SM6_overwrite", message, row);
		if (answer != Result.OK) return answer;
		if (!saved(statesManager.replaceStoredMultiset_M_withCurrentNetState(row))) return Result.REJECTED;
		reload(row);
		overlord.markNetChange();
		return Result.OK;
	}

	private Result editEntry() {
		int row = statesTableXTPN.getSelectedRow();
		if (!checkState(row)) return Result.BLOCKED;
		new HolmesStatesEditorXTPN(this, statesManager.getMultiset_M(row), row);
		reload(row);
		return Result.EDITOR_CLOSED;
	}

	private Result deleteEntry() {
		int row = statesTableXTPN.getSelectedRow();
		if (!validRow(row) || statesManager.accessStateMatrixXTPN().size() <= 1) return Result.BLOCKED;
		int reset = statesManager.selectedStateXTPN;
		var message = new ArrayList<Object>();
		message.add(withDescription("SM6_deleteAsk", row));
		if (row == reset) {
			message.add(withDescription("SM6_deleteX", row == 0 ? 1 : 0));
		} else if (validRow(reset)) {
			message.add(lang.getText("SM6_keepX").formatted(entry(row < reset ? reset - 1 : reset)));
		}
		Result answer = confirmEntry("SM6_delete", message.toArray(), row);
		if (answer != Result.OK) return answer;
		if (!statesManager.removeMultiset_M(row)) return Result.REJECTED;
		reload(statesManager.selectedStateXTPN);
		overlord.markNetChange();
		return Result.OK;
	}


	/**
	 * Wypełnianie tabeli nowymi danymi - tj. odświeżanie.
	 */
	private void fillTableXTPN() {
		tableModelXTPN.clearModel(places.size());
		for(int row=0; row<statesManager.accessStateMatrixXTPN().size(); row++) {
			ArrayList<String> rowVector = new ArrayList<>();

			if(statesManager.selectedStateXTPN == row)
				rowVector.add("X");
			else
				rowVector.add("");

			MultisetM multisetM = statesManager.getMultiset_M(row);
			rowVector.add(entry(row));

			boolean valid = StateAccess.readable(multisetM, places.size());
			for (int p = 0; p < places.size(); p++) {
				if (!valid)
					rowVector.add("?");
				else if (multisetM.isPlaceStoredAsGammaActive(p)) {
					var ages = multisetM.accessMultiset_K(p);
					var place = (holmes.petrinet.elements.PlaceXTPN) places.get(p);
					boolean tooOld = ages.stream().anyMatch(age -> !P_StateManager.validAge(age, place));
					rowVector.add((tooOld ? "! " : "") + ages.size());
				} else
					rowVector.add(multisetM.accessMultiset_K(p).get(0).intValue() + " (C)");
			}
			tableModelXTPN.addNew(rowVector);
		}

		tableModelXTPN.fireTableDataChanged();
		refreshPreview();
	}

	/**
	 * Tworzy panel dolny z informacjami o stanie.
	 * @return JPanel - panel
	 */
	public JPanel getBottomPanelXTPN() {
		JPanel result = new JPanel(new BorderLayout(0, 5));
		result.setBorder(BorderFactory.createEmptyBorder(4, 6, 3, 5));

		JPanel banner = new JPanel(new BorderLayout(0, 3));
		banner.setBackground(new Color(0xe9f1fb));
		banner.setBorder(BorderFactory.createEmptyBorder(6, 10, 5, 10));
		selectionInfo = new JLabel();
		selectionInfo.setFont(selectionInfo.getFont().deriveFont(Font.BOLD));
		selectionInfo.setForeground(new Color(0x173e67));
		banner.add(selectionInfo, BorderLayout.NORTH);
		selectionHint = new JTextArea(2, 1);
		selectionHint.setEditable(false);
		selectionHint.setFocusable(false);
		selectionHint.setOpaque(false);
		selectionHint.setFont(selectionInfo.getFont().deriveFont(Font.PLAIN));
		selectionHint.setLineWrap(true);
		selectionHint.setBorder(null);
		selectionHint.setWrapStyleWord(true);
		banner.add(selectionHint, BorderLayout.CENTER);
		result.add(banner, BorderLayout.NORTH);

		stateDescrTextAreaXTPN = new JTextArea(4, 1);
		stateDescrTextAreaXTPN.setLineWrap(true);
		stateDescrTextAreaXTPN.setWrapStyleWord(true);
		JLabel label = new JLabel(lang.getText("SM6_description"));
		label.setLabelFor(stateDescrTextAreaXTPN);
		JPanel description = new JPanel(new BorderLayout(0, 3));
		description.add(label, BorderLayout.NORTH);
		description.add(new JScrollPane(stateDescrTextAreaXTPN), BorderLayout.CENTER);
		result.add(description, BorderLayout.CENTER);
		return result;
	}
}
