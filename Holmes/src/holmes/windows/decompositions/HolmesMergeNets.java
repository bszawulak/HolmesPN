package holmes.windows.decompositions;

import holmes.utilities.DiagnosticLog;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.ActionMap;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.InputMap;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTextArea;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.filechooser.FileFilter;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

import holmes.darkgui.GUIManager;
import holmes.darkgui.StateAccess;
import holmes.files.io.ProjectReader;
import holmes.files.io.snoopy.SnoopyReader;
import holmes.graphpanel.GraphPanel;
import holmes.petrinet.data.IdGenerator;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.ProjectAppend;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.Transition;
import holmes.tables.MergeNodesTableModel;
import holmes.utilities.Tools;
import holmes.workspace.ExtensionFileFilter;

/**
 * Okno łączenia sieci.
 * 
 * @author MR
 */
public class HolmesMergeNets extends JDialog {
	@Serial
	private static final long serialVersionUID = -1099324397672549971L;
	private GUIManager overlord;
	private PetriNet pn;
	private JDialog ego;
	private ArrayList<Transition> transitions;
	private ArrayList<Place> places;
	private ArrayList<Arc> arcs;
	private ArrayList<Node> nodes;
	
	private ArrayList<Transition> newTransitions;
	private ArrayList<Place> newPlaces;
	private ArrayList<Node> newNodes;
	private ArrayList<Arc> newArcs;
	
	private JTable projectTable;
	private JTable mergeTable;
	private JTable importTable;
	private MergeNodesTableModel projectTableModel;
	private MergeNodesTableModel mergeTableModel;
	private MergeNodesTableModel importTableModel;
	
	private boolean transitionView = true;
	
	private static class DataTuple{
		int n_org;
		int n_imp;
		public DataTuple(int x, int y) {
			n_org = x;
			n_imp = y;
		}
	}

	private final JButton merge = button("Merge nets", "mergeNet.png");
	private final JPanel body = new JPanel(new CardLayout());
	private ProjectMergePreview preview;
	private Source source;
	private record Source(Path path, byte[] bytes, PetriNet net, long revision) {}

	public HolmesMergeNets() {
		// Keep the editor and its other modeless tools out of the preview and confirmation.
		super(GUIManager.getDefaultGUIManager().getFrame(), "Merge nets", true);
		overlord = GUIManager.getDefaultGUIManager();
		pn = overlord.getWorkspace().getProject();
		ego = this;
		places = pn.getPlaces();
		transitions = pn.getTransitions();
		arcs = pn.getArcs();
		nodes = pn.getNodes();
		if (StateAccess.busy()) {
			StateAccess.warnBusy(overlord.getFrame());
			dispose();
			return;
		}

		preview = new ProjectMergePreview(pn);
		body.add(preview, "Holmes");
		body.add(getMainPanel(), "Snoopy");
		fillProjectTable();
		projectTableModel.fireTableDataChanged();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		JPanel content = new JPanel(new BorderLayout(0, 10));
		content.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
		content.add(toolbar(), BorderLayout.NORTH);
		content.add(body);
		setContentPane(content);
		getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		var screen = getGraphicsConfiguration();
		var bounds = screen.getBounds();
		var pad = getToolkit().getScreenInsets(screen);
		int width = Math.min(1040, bounds.width - pad.left - pad.right - 20);
		int height = Math.min(730, bounds.height - pad.top - pad.bottom - 20);
		setMinimumSize(new Dimension(Math.min(width, 800), Math.min(height, 520)));
		setSize(width, height);
		setLocationRelativeTo(getOwner());
		setVisible(true);
	}

	private static JButton button(String label, String icon) {
		return new JButton(label, Tools.getResIcon32("/icons/mergeWindow/" + icon));
	}

	private JPanel toolbar() {
		JPanel bar = new JPanel(new BorderLayout());
		JPanel inputs = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 0));
		JButton holmes = button("Load Holmes project", "importFromHolmes.png");
		holmes.addActionListener(e -> chooseProject());
		inputs.add(holmes);
		JButton snoopy = button("Load Snoopy file", "importFromSnoopy.png");
		snoopy.addActionListener(e -> {
			discardSource();
			handleSnoopyImport();
			if (newNodes != null && !newNodes.isEmpty() && newArcs != null && !newArcs.isEmpty()) {
				importTableModel.fireTableDataChanged();
				((CardLayout) body.getLayout()).show(body, "Snoopy");
				merge.setEnabled(true);
			}
		});
		inputs.add(snoopy);
		bar.add(inputs, BorderLayout.WEST);
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
		merge.setEnabled(false);
		merge.addActionListener(e -> {
			if (source != null) appendProject();
			else {
				mergeNets();
				if (newNodes.isEmpty()) dispose();
			}
		});
		actions.add(merge);
		JButton close = new JButton("Close");
		close.addActionListener(e -> dispose());
		actions.add(close);
		bar.add(actions, BorderLayout.EAST);
		return bar;
	}

	private void discardSource() {
		merge.setEnabled(false);
		source = null;
		newNodes = new ArrayList<>();
		newArcs = new ArrayList<>();
		newPlaces = new ArrayList<>();
		newTransitions = new ArrayList<>();
		mergeTableModel.clearModel();
		mergeTableModel.fireTableDataChanged();
		importTableModel.clearModel();
		importTableModel.fireTableDataChanged();
		preview.clearSource();
		((CardLayout) body.getLayout()).show(body, "Holmes");
	}

	private void checkTarget() {
		if (pn != overlord.getWorkspace().getProject() || nodes != pn.getNodes()
				|| !places.equals(pn.getPlaces()) || !transitions.equals(pn.getTransitions())
				|| (source != null && source.revision() != StateAccess.comparisonRevision()))
			throw new IllegalStateException("The active network changed. Close this window and start again.");
		if (StateAccess.busy() || (overlord.accessInvariantsWindow() != null
				&& overlord.accessInvariantsWindow().isGeneratorWorking)
				|| (overlord.accessMCSWindow() != null && overlord.accessMCSWindow().getGeneratorStatus()))
			throw new IllegalStateException("Stop simulations and analysis before merging.");
		if (pn.getGraphPanel(0) == null || overlord.getWorkspace().getSheets().size() != 1)
			throw new IllegalStateException("Use one sheet without subnets.");
		if (!pn.canInsertNode(false) || !pn.accessStatesManager().canChangePlaces())
			throw new IllegalStateException("Check the active project. Merge requires a classical PN with valid markings.");
	}

	private void chooseProject() {
		discardSource();
		var trace = DiagnosticLog.start("merge.preview", "placesA=" + places.size() + " transitionsA=" + transitions.size());
		String phase = "check_target";
		try {
			checkTarget();
			ProjectAppend.validateInput(pn);
			var chooser = new JFileChooser(overlord.getLastPath());
			chooser.setDialogTitle("Load Holmes project");
			chooser.setAcceptAllFileFilterUsed(false);
			chooser.setFileFilter(new FileNameExtensionFilter("Holmes project (*.project)", "project"));
			if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
				trace.cancel("reason=file_chooser");
				return;
			}
			phase = "read_source";
			Path path = chooser.getSelectedFile().toPath();
			if (!chooser.getFileFilter().accept(path.toFile()) || !Files.isRegularFile(path))
				throw new IOException("Choose a .project file.");
			checkTarget();
			byte[] bytes = Files.readAllBytes(path);
			PetriNet net = ProjectReader.readForMerge(bytes);
			phase = "validate";
			ProjectAppend.validate(pn, net);
			phase = "preview";
			preview.showSource(path.getFileName().toString(), net);
			source = new Source(path, bytes, net, StateAccess.comparisonRevision());
			merge.setEnabled(true);
			trace.success("placesB=" + net.getPlaces().size() + " transitionsB=" + net.getTransitions().size());
		} catch (IOException | RuntimeException ex) {
			trace.fail("phase=" + phase, ex);
			failed(ex);
		}
	}

	private void failed(Exception ex) {
		discardSource();
		var reason = new JTextArea(ex.getMessage() == null ? ex.toString() : ex.getMessage(), 5, 48);
		reason.setEditable(false);
		reason.setLineWrap(true);
		reason.setWrapStyleWord(true);
		reason.setCaretPosition(0);
		JOptionPane.showMessageDialog(this, new Object[]{"The current project was not changed.", new JScrollPane(reason)},
				"Cannot merge projects", JOptionPane.WARNING_MESSAGE);
	}

	private void appendProject() {
		boolean right = preview.toRight();
		var trace = DiagnosticLog.start("merge.append", "position=" + (right ? "right" : "below"));
		String message = "Add B " + (right ? "to the right of" : "below") + " A as a separate network?\n"
				+ preview.totals() + "\n\n"
				+ "The drawing keeps the tokens from both networks. X combines their selected markings.\n"
				+ "All nodes remain separate, even when their names match.\n\n"
				+ "Previous analysis results (invariants, MCT, MCS, clusters, Knockout) and simulation\n"
				+ "history will be cleared. Neither file will be written. Save the result under a new name.";
		if (JOptionPane.showOptionDialog(this, message, "Confirm merge", JOptionPane.DEFAULT_OPTION,
				JOptionPane.QUESTION_MESSAGE, null, new Object[]{"Merge nets", "Cancel"}, "Cancel") != 0) {
			trace.cancel("reason=confirmation");
			return;
		}

		Dimension size;
		String phase = "check_target";
		try {
			checkTarget();
			phase = "recheck_source";
			if (Files.size(source.path()) != source.bytes().length
					|| !Arrays.equals(source.bytes(), Files.readAllBytes(source.path())))
				throw new IOException("The second file changed. Load it again to review the new version.");
			phase = "append";
			size = ProjectAppend.append(pn, source.net(), right);
		} catch (IOException | RuntimeException ex) {
			trace.fail("phase=" + phase, ex);
			failed(ex);
			return;
		}

		// The model is committed. A display error must never offer to append B a second time.
		source = null;
		merge.setEnabled(false);
		overlord.markNetChange();
		pn.setFileName("");
		try {
			overlord.reset.afterProjectAppend(size);
			trace.success("view=refreshed");
			JOptionPane.showMessageDialog(this, "Merged. Save the combined project under a new name.",
					"Merge nets", JOptionPane.INFORMATION_MESSAGE);
		} catch (RuntimeException ex) {
			trace.success("view=refresh_failed cause=" + ex.getClass().getName());
			overlord.log("Merge completed. View refresh failed: " + ex, "warning", true);
			JOptionPane.showMessageDialog(this, "Merged, but some views could not be refreshed.\n"
					+ "Save under a new name and reopen the result before running analyses.",
					"Merge nets", JOptionPane.WARNING_MESSAGE);
		} finally {
			dispose();
		}
	}

	/**
	 * Tworzy dolny panel okna - tabele.
	 * @return JPanel - panel
	 */
	public JPanel getMainPanel() {
		JPanel results = new JPanel(new BorderLayout());
		results.setPreferredSize(new Dimension(1000, 800));
		
		JPanel tablesPanel = new JPanel();
		tablesPanel.setPreferredSize(new Dimension(1000, 600));
		BoxLayout boxLayout = new BoxLayout(tablesPanel, BoxLayout.X_AXIS);
		tablesPanel.setLayout(boxLayout);

		JPanel leftTablePanel = new JPanel(new BorderLayout());
		leftTablePanel.setBorder(BorderFactory.createTitledBorder("Active project net"));
		leftTablePanel.setPreferredSize(new Dimension(440, 800));
		
		JPanel middleTablePanel = new JPanel(new BorderLayout());
		middleTablePanel.setBorder(BorderFactory.createTitledBorder("Interface elements"));
		middleTablePanel.setPreferredSize(new Dimension(150, 800));
		middleTablePanel.setMinimumSize(new Dimension(150, 800));
		middleTablePanel.setMaximumSize(new Dimension(150, 800));
		
		JPanel rightTablePanel = new JPanel(new BorderLayout());
		rightTablePanel.setBorder(BorderFactory.createTitledBorder("Loaded net"));
		rightTablePanel.setPreferredSize(new Dimension(440, 800));
		

		//tabelka węzłow projektu
		projectTableModel = new MergeNodesTableModel();
		projectTable = new JTable(projectTableModel);
		projectTable.getColumnModel().getColumn(0).setHeaderValue("ID");
		projectTable.getColumnModel().getColumn(0).setPreferredWidth(30);
		projectTable.getColumnModel().getColumn(0).setMinWidth(30);
		projectTable.getColumnModel().getColumn(0).setMaxWidth(30);
		projectTable.getColumnModel().getColumn(0).setResizable(false);
		projectTable.getColumnModel().getColumn(1).setHeaderValue("Name:");
		//projectTable.getColumnModel().getColumn(1).setPreferredWidth(300);
		projectTable.getColumnModel().getColumn(1).setMinWidth(100);
    	projectTable.getColumnModel().getColumn(2).setHeaderValue("Pre:");
    	projectTable.getColumnModel().getColumn(2).setPreferredWidth(40);
    	projectTable.getColumnModel().getColumn(2).setMinWidth(40);
    	projectTable.getColumnModel().getColumn(2).setMaxWidth(40);
    	projectTable.getColumnModel().getColumn(3).setHeaderValue("Post:");
    	projectTable.getColumnModel().getColumn(3).setPreferredWidth(40);
    	projectTable.getColumnModel().getColumn(3).setMinWidth(40);
    	projectTable.getColumnModel().getColumn(3).setMaxWidth(40);
    	projectTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
    	projectTable.setFillsViewportHeight(true);
    	JScrollPane tableScrollPane = new JScrollPane(projectTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		leftTablePanel.add(tableScrollPane, BorderLayout.CENTER);
		
		//tabela łącząca
		mergeTableModel = new MergeNodesTableModel();
		mergeTable = new JTable(mergeTableModel);

		mergeTable.getColumnModel().getColumn(1).setHeaderValue("Merge:");
		mergeTable.getColumnModel().getColumn(1).setPreferredWidth(130);
		
		mergeTable.removeColumn(mergeTable.getColumnModel().getColumn(3));
		mergeTable.removeColumn(mergeTable.getColumnModel().getColumn(2));
		mergeTable.removeColumn(mergeTable.getColumnModel().getColumn(0));

    	mergeTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
    	mergeTable.setFillsViewportHeight(true);
		JScrollPane tableScrollPaneRightMiddle = new JScrollPane(mergeTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		middleTablePanel.add(tableScrollPaneRightMiddle, BorderLayout.CENTER);
		
		InputMap im = mergeTable.getInputMap(JTable.WHEN_FOCUSED);
		ActionMap am = mergeTable.getActionMap();
		im.put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "DeleteRow");
		am.put("DeleteRow", new AbstractAction() {
			@Serial
			private static final long serialVersionUID = 7224127781074461772L;

			public void actionPerformed(ActionEvent e) {
		        int row = mergeTable.getSelectedRow();
		        if (row > -1) {
		        	String value = (String) mergeTable.getValueAt(row, 0);
		            ((MergeNodesTableModel) mergeTable.getModel()).removeRow(value);
		        }
		        ((MergeNodesTableModel) mergeTable.getModel()).fireTableDataChanged();
		    }
		});
		
		//tabela zaimportowanej sieci
		importTableModel = new MergeNodesTableModel();
		importTable = new JTable(importTableModel);
		importTable.getColumnModel().getColumn(0).setHeaderValue("ID");
		importTable.getColumnModel().getColumn(0).setPreferredWidth(30);
		importTable.getColumnModel().getColumn(0).setMinWidth(30);
		importTable.getColumnModel().getColumn(0).setMaxWidth(30);
		importTable.getColumnModel().getColumn(1).setHeaderValue("Name:");
		importTable.getColumnModel().getColumn(1).setPreferredWidth(300);
		importTable.getColumnModel().getColumn(1).setMinWidth(100);
		importTable.getColumnModel().getColumn(2).setHeaderValue("Pre:");
		importTable.getColumnModel().getColumn(2).setPreferredWidth(40);
    	importTable.getColumnModel().getColumn(2).setMinWidth(40);
    	importTable.getColumnModel().getColumn(2).setMaxWidth(40);
    	importTable.getColumnModel().getColumn(3).setHeaderValue("Post:");
    	importTable.getColumnModel().getColumn(3).setPreferredWidth(40);
    	importTable.getColumnModel().getColumn(3).setMinWidth(40);
    	importTable.getColumnModel().getColumn(3).setMaxWidth(40);
    	importTable.setFillsViewportHeight(true);
    	importTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
		JScrollPane tableScrollPaneRight = new JScrollPane(importTable, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		rightTablePanel.add(tableScrollPaneRight, BorderLayout.CENTER);
		
		projectTable.getTableHeader().setReorderingAllowed(false);
		mergeTable.getTableHeader().setReorderingAllowed(false);
		importTable.getTableHeader().setReorderingAllowed(false);
		
		TableRowSorter<TableModel> projectSorter  = new TableRowSorter<TableModel>(projectTable.getModel());
		projectTable.setRowSorter(projectSorter);
		TableRowSorter<TableModel> mergeSorter  = new TableRowSorter<TableModel>(mergeTable.getModel());
		mergeTable.setRowSorter(mergeSorter);
		TableRowSorter<TableModel> importSorter  = new TableRowSorter<TableModel>(importTable.getModel());
		importTable.setRowSorter(importSorter);
		
		
		//top panel button:
		JPanel topPanel = new JPanel(null);
		topPanel.setBorder(BorderFactory.createTitledBorder("Options"));
		topPanel.setPreferredSize(new Dimension(1000, 60));
		
		JCheckBox placesViewCheckBox = new JCheckBox("Transition view");
		placesViewCheckBox.setBounds(10, 15, 150, 20);
		placesViewCheckBox.setSelected(true);
		placesViewCheckBox.addActionListener(actionEvent -> {
			AbstractButton abstractButton = (AbstractButton) actionEvent.getSource();
			transitionView = abstractButton.getModel().isSelected();

			fillProjectTable();
			fillImportTable(newNodes);
			projectTableModel.fireTableDataChanged();
			importTableModel.fireTableDataChanged();
		});
		topPanel.add(placesViewCheckBox);
		
		JButton mergeButton = new JButton("<html>Merge nodes</html>");
		mergeButton.setBounds(160, 15, 150, 36);
		mergeButton.setMargin(new Insets(0, 0, 0, 0));
		mergeButton.setFocusPainted(false);
		mergeButton.setIcon(Tools.getResIcon32("/icons/mergeWindow/mergeNodes.png"));
		mergeButton.setToolTipText("Set nodes for joining (imported net node will become another\ngraphical element location of a node from the project)");
		mergeButton.addActionListener(actionEvent -> addMergeLine());
		topPanel.add(mergeButton);
		
		
		JButton removeButton = new JButton("<html>Remove merge</html>");
		removeButton.setBounds(320, 15, 150, 36);
		removeButton.setMargin(new Insets(0, 0, 0, 0));
		removeButton.setFocusPainted(false);
		removeButton.setIcon(Tools.getResIcon32("/icons/mergeWindow/removeMergeLine.png"));
		removeButton.setToolTipText("Remove merge line");
		removeButton.addActionListener(actionEvent -> {
			int row = mergeTable.getSelectedRow();
			if (row > -1) {
				String value = (String) mergeTable.getValueAt(row, 0);
				((MergeNodesTableModel) mergeTable.getModel()).removeRow(value);
			}
			((MergeNodesTableModel) mergeTable.getModel()).fireTableDataChanged();
		});
		topPanel.add(removeButton);
		
		
		
		
		results.add(topPanel, BorderLayout.NORTH);
		results.add(tablesPanel, BorderLayout.CENTER);
		
		tablesPanel.add(leftTablePanel);
		tablesPanel.add(middleTablePanel);
		tablesPanel.add(rightTablePanel);
		
	    return results;
	}
	
	/**
	 * Przeprowadza procedurę łączenia sieci.
	 */
	private void mergeNets() {
		if (newNodes == null || newNodes.size() == 0) {
			//pokaż komunikat o błędzie
			JOptionPane.showMessageDialog(ego, "No imported net to merge with the project net.\nPlease load a net first.", 
					"Merge nets", JOptionPane.ERROR_MESSAGE);
			return;
		}
		// Import z programu Snoopy dostarcza zwykłe miejsca i tranzycje.
		if (StateAccess.busy()) {
			StateAccess.warnBusy(ego);
			return;
		}
		if (pn != overlord.getWorkspace().getProject() || nodes != pn.getNodes()
				|| !places.equals(pn.getPlaces()) || !transitions.equals(pn.getTransitions())
				|| !pn.canInsertNode(false) || !pn.accessStatesManager().canChangePlaces()) {
			JOptionPane.showMessageDialog(ego, "Cannot merge. Check the target network type, places and states.",
					"Merge nets", JOptionPane.WARNING_MESSAGE);
			return;
		}
		Dimension dimSheet0 = getSheet0NetSize(); //maksymalne rozmiary oryginalnej sieci
		Dimension dimImportedNet = getImportedNetSize(); //maksymalne rozmiary wczytanej sieci

		ArrayList<ArrayList<DataTuple>> vectors = getNodesMerge(); //pobierz dane o łączeniach
		ArrayList<DataTuple> dataTrans = vectors.get(0);
		ArrayList<DataTuple> dataPlaces = vectors.get(1);
		
		//zmień dane sieci importowanej
		ArrayList<Place> importedPlacesToRemove = new ArrayList<Place>();
		ArrayList<Transition> importedTransitionsToRemove = new ArrayList<Transition>();
		
		for(DataTuple pData : dataPlaces) {
			Place projectPlace = places.get(pData.n_org);
			Place importedPlace = newPlaces.get(pData.n_imp);
			importedPlacesToRemove.add(importedPlace);
			
			projectPlace.setPortal(true);
			for(ElementLocation el : importedPlace.getElementLocations()) {
				projectPlace.getElementLocations().add(el);
				el.setParentNode(projectPlace);
				Point oldPos = el.getPosition();
				oldPos.setLocation(oldPos.x, oldPos.y + dimSheet0.height);
				//oldPos = el.getPosition(); //check
				el.setSheetID(0);
			}
			for(ElementLocation el : importedPlace.getTextsLocations(GUIManager.locationMoveType.NAME)) {
				projectPlace.getTextsLocations(GUIManager.locationMoveType.NAME).add(el);
				el.setParentNode(projectPlace);
				el.setSheetID(0);
			}
			//XTPN Cthulhu fhtagn!
			for(ElementLocation el : importedPlace.getTextsLocations(GUIManager.locationMoveType.ALPHA)) {
				projectPlace.getTextsLocations(GUIManager.locationMoveType.ALPHA).add(el);
				el.setParentNode(projectPlace);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedPlace.getTextsLocations(GUIManager.locationMoveType.BETA)) {
				projectPlace.getTextsLocations(GUIManager.locationMoveType.BETA).add(el);
				el.setParentNode(projectPlace);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedPlace.getTextsLocations(GUIManager.locationMoveType.GAMMA)) {
				projectPlace.getTextsLocations(GUIManager.locationMoveType.GAMMA).add(el);
				el.setParentNode(projectPlace);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedPlace.getTextsLocations(GUIManager.locationMoveType.TAU)) {
				projectPlace.getTextsLocations(GUIManager.locationMoveType.TAU).add(el);
				el.setParentNode(projectPlace);
				el.setSheetID(0);
			}
		}
		for(DataTuple tData : dataTrans) {
			Transition projectTrans = transitions.get(tData.n_org);
			Transition importedTrans = newTransitions.get(tData.n_imp);
			importedTransitionsToRemove.add(importedTrans);
			
			projectTrans.setPortal(true);
			for(ElementLocation el : importedTrans.getElementLocations()) {
				projectTrans.getElementLocations().add(el);
				el.setParentNode(projectTrans);
				Point oldPos = el.getPosition();
				oldPos.setLocation(oldPos.x, oldPos.y + dimSheet0.height);
				//oldPos = el.getPosition(); //check
				el.setSheetID(0);
			}
			for(ElementLocation el : importedTrans.getTextsLocations(GUIManager.locationMoveType.NAME)) {
				projectTrans.getTextsLocations(GUIManager.locationMoveType.NAME).add(el);
				el.setParentNode(projectTrans);
				el.setSheetID(0);
			}
			//XTPN Cthulhu fhtagn!
			for(ElementLocation el : importedTrans.getTextsLocations(GUIManager.locationMoveType.ALPHA)) {
				projectTrans.getTextsLocations(GUIManager.locationMoveType.ALPHA).add(el);
				el.setParentNode(projectTrans);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedTrans.getTextsLocations(GUIManager.locationMoveType.BETA)) {
				projectTrans.getTextsLocations(GUIManager.locationMoveType.BETA).add(el);
				el.setParentNode(projectTrans);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedTrans.getTextsLocations(GUIManager.locationMoveType.GAMMA)) {
				projectTrans.getTextsLocations(GUIManager.locationMoveType.GAMMA).add(el);
				el.setParentNode(projectTrans);
				el.setSheetID(0);
			}
			for(ElementLocation el : importedTrans.getTextsLocations(GUIManager.locationMoveType.TAU)) {
				projectTrans.getTextsLocations(GUIManager.locationMoveType.TAU).add(el);
				el.setParentNode(projectTrans);
				el.setSheetID(0);
			}
		}
		for(Place place : importedPlacesToRemove) {
			newNodes.remove(place);
		}
		for(Transition trans : importedTransitionsToRemove) {
			newNodes.remove(trans);
		}
		
		//dodaj siec importowaną do głownej:
		if (pn.getProjectType() == PetriNet.GlobalNetType.XTPN)
			pn.setProjectType(PetriNet.GlobalNetType.PN);
		for(Node n : newNodes) {
			n.importOnlySetID(IdGenerator.getNextId());
			for(ElementLocation el : n.getElementLocations()) {
				Point oldPos = el.getPosition();
				oldPos.setLocation(oldPos.x, oldPos.y + dimSheet0.height);
			}
			if (n instanceof Place place) {
				if (!pn.appendPlace(place))
					throw new IllegalStateException("Cannot append imported place " + place.getName());
			} else {
				nodes.add(n);
				if (n instanceof Transition)
					pn.accessFiringRatesManager().addTrans();
			}
		}
		
		for(Arc a : newArcs) {
			a.importOnlySetID(IdGenerator.getNextId());
			for(Point p : a.accessBreaks()) {
				p.setLocation(p.x, p.y+dimSheet0.height);
			}
			arcs.add(a);
		}
		
		//powieksz panel:
		try {
			GraphPanel graphPanel = overlord.getWorkspace().getSheets().get(0).getGraphPanel();
			int width = dimSheet0.width;
			int height = dimSheet0.height;
			int addW = dimImportedNet.width;
			int addHeight = dimImportedNet.height;
			graphPanel.setSize(new Dimension(width+addW+200, height+addHeight+100));
			graphPanel.setOriginSize(new Dimension(width+addW+200, height+addHeight+100));
			
		} catch (Exception e) {
			GUIManager.getDefaultGUIManager().log("Error: cannot resize sheets.", "error", true);	
		}
		
		pn.selectProperSimulatorBox(false);
		overlord.reset.reset2ndOrderData(true);
		overlord.markNetChange();
		
		pn.repaintAllGraphPanels();
		
		//pokaż messagebox z informacją o zakończeniu
		JOptionPane.showMessageDialog(ego, "Nets merged successfully.\nPlease check the result in the main window.", 
				"Merge nets", JOptionPane.INFORMATION_MESSAGE);
		
		newNodes.clear();
		newArcs.clear();
		newTransitions.clear();
		newPlaces.clear();
		places = pn.getPlaces();
		transitions = pn.getTransitions();
		fillProjectTable();
		projectTableModel.fireTableDataChanged();
		importTableModel.clearModel();
		importTableModel.fireTableDataChanged();
		mergeTableModel.clearModel();
		mergeTableModel.fireTableDataChanged();
	}
	
	/**
	 * Zwraca 2 wektory danych liczowych: t_x <== t_y; p_x <== p_y
	 * @return ArrayList[ArrayList[DataTuple]] - wektory
	 */
	private ArrayList<ArrayList<DataTuple>> getNodesMerge() {
		try {
			ArrayList<ArrayList<DataTuple>> result = new ArrayList<>();
			ArrayList<String> tableData = mergeTableModel.getMergeVector();
			ArrayList<DataTuple> dataPlaces = new ArrayList<DataTuple>();
			ArrayList<DataTuple> dataTrans = new ArrayList<DataTuple>();
			
			for(String str : tableData) {
				String firstInt = str.substring(1, str.indexOf(" "));
				String secondInt = str.substring(str.indexOf(" <== ")+6);
				DataTuple newP = new DataTuple(Integer.parseInt(firstInt), Integer.parseInt(secondInt));
				
				if(str.charAt(0) == 'p') {
					dataPlaces.add(newP);
				} else {
					dataTrans.add(newP);
				}
			}
			result.add(dataTrans);
			result.add(dataPlaces);
			return result;
		} catch (Exception e) {
			return null;
		}
	}

	/**
	 * Zwraca rozmiary sieci z arkusza 0.
	 * @return Dimension - maksymalne x i y elementLocation's z sheet0
	 */
	private Dimension getSheet0NetSize() {
		Dimension dimSheet0 = new Dimension(0, 0);
		for(Node n : nodes) {
			for(ElementLocation el: n.getElementLocations()) {
				int subNet = el.getSheetID();
				if(subNet != 0) //tylko głowny arkusz
					continue;
				
				if(dimSheet0.getWidth() < el.getPosition().x)
					dimSheet0.setSize(el.getPosition().x, dimSheet0.getHeight());
			
				if(dimSheet0.getHeight() < el.getPosition().y)
					dimSheet0.setSize(dimSheet0.getWidth(), el.getPosition().y);
			}
		} //teraz mamy maksymalne rozmiary oryginalnej sieci
		return dimSheet0;
	}
	
	/**
	 * Zwraca maksymalne rozmiary sieci wczytanej
	 * @return (<b>Dimension</b>)
	 */
	private Dimension getImportedNetSize() {
		Dimension dimSheet0 = new Dimension(0, 0);
		
		for(Node n : newNodes) {
			for(ElementLocation el: n.getElementLocations()) {
				int subNet = el.getSheetID();
				if(subNet != 0) //tylko głowny arkusz
					continue;
				if(dimSheet0.getWidth() < el.getPosition().x)
					dimSheet0.setSize(el.getPosition().x, dimSheet0.getHeight());
			
				if(dimSheet0.getHeight() < el.getPosition().y)
					dimSheet0.setSize(dimSheet0.getWidth(), el.getPosition().y);
			}
		} //teraz mamy maksymalne rozmiary oryginalnej sieci
		return dimSheet0;
	}

	/**
	 * Wczytywanie pliku ze Snoopiego do importu.
	 */
	protected void handleSnoopyImport() {
		String lastPath = overlord.getLastPath();
		FileFilter[] filters = new FileFilter[5];
		filters[0] = new ExtensionFileFilter("All supported Snoopy files", new String[] { "SPPED", "SPEPT", "SPTPT" });
		filters[1] = new ExtensionFileFilter("Snoopy Petri Net file (.spped)", new String[] { "SPPED" });
		filters[2] = new ExtensionFileFilter("Snoopy Extended PN file (.spept)", new String[] { "SPEPT" });
		filters[3] = new ExtensionFileFilter("Snoopy Time PN file (.sptpt)", new String[] { "SPTPT" });
		filters[4] = new ExtensionFileFilter(".pnt - INA PNT file (.pnt)", new String[] { "PNT" });
		String selectedFile = Tools.selectFileDialog(lastPath, filters,  "Select PN", "Select petri net file", "");
		if(selectedFile.equals(""))
			return;
		
		File file = new File(selectedFile);
		if(!file.exists())
			return;
		
		String path = file.getPath();
		if (path.endsWith(".spped") || path.endsWith(".spept") || path.endsWith(".colpn") || path.endsWith(".sptpt")) {
			SnoopyReader reader = new SnoopyReader(0, path);
			newNodes = reader.getNodesList();
			newArcs = reader.getArcList();
		}
		
		newTransitions = new ArrayList<Transition>();
		newPlaces = new ArrayList<Place>();
		for(Node n : newNodes) {
			if(n instanceof Transition)
				newTransitions.add((Transition) n);
			else if(n instanceof Place)
				newPlaces.add((Place) n);
		}
		
		if(newNodes.size() > 0 && newArcs.size() > 0) {
			fillImportTable(newNodes);
			
		} else {
			JOptionPane.showMessageDialog(ego,"Unable to continue. Loaded nodes and/or arcs sets are empty.", 
					"Error: no data", JOptionPane.ERROR_MESSAGE);
		}
	}
	
	/**
	 * Dodaje linię łącząca miejsca i tranzycje
	 */
	protected void addMergeLine() {
		int leftSelection = projectTable.getSelectedRow();
		int rightSelection = importTable.getSelectedRow();
		if(leftSelection < 0 || rightSelection < 0)
			return;
		
		String leftTableValue = ""+ projectTable.getValueAt(leftSelection, 0);
		String rightTableValue = ""+ importTable.getValueAt(rightSelection, 0);
		
		String prefix = "p";
		if(transitionView)
			prefix = "t";
		
		String rowString = prefix+leftTableValue + " <== " + prefix+rightTableValue;
		
		if(mergeTableModel.elementIndex(rowString) == -1) {
			mergeTableModel.addNew(-1, rowString, 0, 0);
			((MergeNodesTableModel) mergeTable.getModel()).fireTableDataChanged();
		} else {
			JOptionPane.showMessageDialog(ego, "Row already present in the merge table!", 
					"Value present", JOptionPane.INFORMATION_MESSAGE);
		}
	}
	
	/**
	 * Wepełnia lewą tabelę projektu
	 */
	private void fillProjectTable() {
		if(transitionView) {
			projectTableModel.clearModel();
	    	
			int id = 0;
			for(Transition trans : transitions) {
				projectTableModel.addNew(id++, trans.getName(), trans.getInputPlaces().size(), trans.getOutputPlaces().size());
			}
		} else {
			projectTableModel.clearModel();
	    	
			int id = 0;
			for(Place place : places) {
				projectTableModel.addNew(id++, place.getName(), place.getInputTransitions().size(), place.getOutputTransitions().size());
			}
		}
		projectTable.setFillsViewportHeight(true); //żadnych update cośtam i innych!
		projectTable.validate();
	}
	
	/**
	 * Wypełnianie tabeli elementów importowanych.
	 * @param nodes ArrayList[Node] - wczytane z pliku
	 */
	private void fillImportTable(ArrayList<Node> nodes) {
		if(nodes == null || nodes.size() == 0)
			return;
		
		if(transitionView) {
			importTableModel.clearModel();
	    	
			int id = 0;
			for(Node trans : nodes) {
				if(trans instanceof Transition) {
					importTableModel.addNew(id++, trans.getName(), ((Transition)trans).getInputPlaces().size(), ((Transition)trans).getOutputPlaces().size());
				}
			}
		} else {
			importTableModel.clearModel();
	    	
			int id = 0;
			for(Node place : nodes) {
				if(place instanceof Place) {
					importTableModel.addNew(id++, place.getName(), ((Place)place).getInputTransitions().size(), ((Place)place).getOutputTransitions().size());
				}
			}
		}
		importTable.setFillsViewportHeight(true); //żadnych update cośtam i innych!
		importTable.validate();
	}
}
