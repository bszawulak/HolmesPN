package holmes.graphpanel;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.Serial;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.swing.*;

import holmes.darkgui.GUIManager;
import holmes.darkgui.GUIController;
import holmes.darkgui.LanguageManager;
import holmes.graphpanel.popupmenu.*;
import holmes.petrinet.data.IdGenerator;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.elements.MetaNode.MetaType;
import holmes.petrinet.elements.PetriNetElement.PetriNetElementType;
import holmes.petrinet.elements.Transition.TransitionType;
import holmes.petrinet.elements.extensions.TransitionSPNExtension;
import holmes.petrinet.simulators.SimulatorGlobals;
import holmes.petrinet.subnets.SubnetsTools;
import holmes.utilities.Tools;
import holmes.varia.NetworkTransformations;
import holmes.workspace.WorkspaceSheet;

/**
 * Klasa, której zadaniem jest reprezentacja graficzna używanej w programie
 * sieci Petriego oraz oferowanie interfejsu umożliwiającego interakcję ze
 * strony użytkownika.
 */
public class GraphPanel extends JComponent {
	@Serial
	private static final long serialVersionUID = -5746225670483573975L;
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private static final int meshSize = 20;
	private PetriNet petriNet;
	private ArrayList<Node> nodes = new ArrayList<>();
	private ArrayList<Arc> arcs = new ArrayList<>();
	private SelectionManager selectionManager;
	private Point mousePt;// = new Point(WIDE / 2, HIGH / 2);
	private DrawModes drawMode = DrawModes.POINTER;
	private Rectangle selectingRect = null;
	private Arc drawnArc = null;
	private int sheetId;
	private boolean autoDragScroll = false;
	private boolean isSimulationActive = false;
	private int zoom = 100;
	private transient Point zoomHint;
	private Dimension originSize;
	private boolean drawMesh = false;
	private boolean snapToMesh = false;
	/** TRANSITION, TIMETRANSITION, FUNCTIONALTRANS, STOCHASTICTRANS, IMMEDIATETRANS, DETERMINISTICTRANS, SCHEDULEDTRANS,
	 ARC, ARC_INHIBITOR, ARC_RESET, ARC_EQUAL, READARC, ARC_MODIFIER, SUBNET_T, SUBNET_P, SUBNET_PT, CPLACE,
	 CTRANSITION, CARC, XTRANSITION, XPLACE, XARC, XINHIBITOR */
	public enum DrawModes { POINTER, ERASER, PLACE, 
		TRANSITION, TIMETRANSITION, FUNCTIONALTRANS, STOCHASTICTRANS, IMMEDIATETRANS, DETERMINISTICTRANS, SCHEDULEDTRANS,
		ARC, ARC_INHIBITOR, ARC_RESET, ARC_EQUAL, READARC, ARC_MODIFIER, SUBNET_T, SUBNET_P, SUBNET_PT, CPLACE,
		CTRANSITION, CARC, XTRANSITION, XPLACE, XARC, XINHIBITOR}
	
	/** Jeśli nie jest równy null, to znaczy, że właśnie przesuwamy jakiś punkt łamiący łuk */
	public Point arcBreakPoint = null;
	public Point arcNewBreakPoint = null;

	/**
	 * Konstruktor obiektu klasy GraphPanel
	 * @param sheetId <b>int</b> - nr arkusza
	 * @param petriNet <b>PetriNet</b> - sieć Petriego
	 * @param nodesList ArrayList[<b>Node</b>]- lista wierzchołków
	 * @param arcsList ArrayList[<b>Arc</b>]- lista łuków
	 */
	public GraphPanel(int sheetId, PetriNet petriNet, ArrayList<Node> nodesList, ArrayList<Arc> arcsList) {
		this.petriNet = petriNet;
		this.sheetId = sheetId;
		this.setNodesAndArcs(nodesList, arcsList);
		this.Initialize();
	}

	/**
	 * Inicjalizacja obiektów dla panelu.
	 */
	public void Initialize() {
		this.setBorder(BorderFactory.createLineBorder(Color.lightGray));
		this.setOpaque(true);
		this.addMouseListener(new MouseHandler());
		this.addMouseMotionListener(new MouseMotionHandler());
		this.addKeyListener(new KeyboardHandler());
		this.addMouseWheelListener(new MouseWheelHandler());
		this.setSelectionManager(new SelectionManager(this));
		this.getSelectionManager().setActionListener(petriNet);
	}

	/**
	 * Metoda pozwala na ustawienie zbioru wierzchołków oraz łuków dla danego arkusza.
	 * Zbiór ten jest wspólny dla wszystkich arkuszy i jest przechowywana w obiekcie
	 * PetriNet, o tym gdzie dany element zostanie narysowany decyduje jego lokalizacja
	 * ElementLocation.SheetId.
	 * @param nodes ArrayList[<b>Node</b>] - lista węzłów przekazywana do danego arkusza
	 * @param arcs ArrayList[<b>Arc</b>] - lista łuków przekazywana do danego arkusza
	 */
	public void setNodesAndArcs(ArrayList<Node> nodes, ArrayList<Arc> arcs) {
		this.nodes = nodes;
		this.arcs = arcs;
		this.revalidate();
		this.repaint();
	}

	@SuppressWarnings("unused")
	public void resetNodesAndArcs(ArrayList<Node> nodes, ArrayList<Arc> arcs) {
		this.nodes = nodes;
		this.arcs = arcs;
	}

	/**
	 * Metoda pozwala na ustawienie zbioru wierzchołków dla danego arkusza.
	 * Zbiór ten jest wspólny dla wszystkich arkuszy i jest przechowywana w
	 * obiekcie PetriNet, o tym gdzie dany element zostanie narysowany decyduje
	 * jego lokalizacja
	 * @param nodes ArrayList[<b>Node</b>] - lista węzłów przekazywana do danego arkusza
	 */
	public void setNodes(ArrayList<Node> nodes) {
		this.nodes = nodes;
		this.revalidate();
		this.repaint();
	}

	/**
	 * Metoda ustawia odpowiedni kursor w zależności od wybranego elementu sieci.
	 */
	public void setCursorForMode() {
		if (this.getDrawMode() == DrawModes.POINTER) {
			setCursor(Cursor.getDefaultCursor());
		} else {
			Toolkit toolkit = Toolkit.getDefaultToolkit();
			Image image = null;
			String modeName = "";
			try {
				modeName = this.getDrawMode().toString();
				image = Tools.getImageFromIcon("/cursors/"+ modeName + ".gif");
			} catch (Exception e ) {
				String strB = "err.";
				try {
					strB = String.format(lang.getText("LOGentry00330exception"), modeName);
				} catch (Exception ex2) {
					overlord.log(lang.getText("LOGentryLNGexc")+" "+"LOGentry00330exception", "error", true);
				}
				overlord.log(strB+"\n"+e.getMessage(), "error", true);
				//i tak nic nie pomoże, jak powyższe się wywali. Taka nasza Java piękna i wesoła.
			}
			Point hotSpot = new Point(0, 0);
			Cursor cursor = toolkit.createCustomCursor(image, hotSpot, this.getDrawMode().toString());
			setCursor(cursor);
		}
	}

	/**
	 * Metoda odpowiedzialna za konwersję części sieci wyświetlanej w komponencie
	 * GraphPanel na obiekt typu BufferedImage.
	 * @return <b>BufferedImage</b> - obraz arkusza sieci
	 */
	public BufferedImage createImageFromSheet() {
		Rectangle r = getBounds();
		BufferedImage image = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_RGB);
		Graphics g = image.getGraphics();
		g.setColor(Color.white);
		g.fillRect(0, 0, getWidth(), getHeight());
		drawPetriNet((Graphics2D) g.create());
		return image;
	}

	/**
	 * Metoda pozwala na pobranie numery identyfikacyjnego danego arkusza.
	 * @return <b>int</b> - zwraca id arkusza z pola sheetId
	 */
	public int getSheetId() {
		return sheetId;
	}

	/**
	 * Metoda pozwala na ustawienie nowego identyfikatora dla danego arkusza.
	 * @param sheetID <b>int</b> - id arkusza dla sieci
	 */
	public void setSheetId(int sheetID) {
		this.sheetId = sheetID;
	}
	
	/**
	 * Metoda pozwala na pobrania listy wierzchołków przypisanych do danego arkusza.
	 * Lista ta jest wspólna dla wszystkich arkuszy i jest przechowywana w obiekcie PetriNet.
	 * @return ArrayList[<b>Node</b>] - lista węzłów
	 */
	public ArrayList<Node> getNodes() {
		return this.nodes;
	}

	/**
	 * Metoda pozwala na ustawienie zbioru łuków dla danego arkusza. Zbiór ten jest wspólny
	 * dla wszystkich arkuszy, o tym gdzie dany element zostanie narysowany, decyduje jego
	 * lokalizacja startowa i końcowa (ElementLocation.SheetId).
	 * @param arcs ArrayList[<b>Arc</b>] - lista łuków przekazywana do danego arkusza
	 */
	public void setArcs(ArrayList<Arc> arcs) {
		this.arcs = arcs;
		this.revalidate();
		this.repaint();
	}

	/**
	 * Metoda pozwala na pobrania listy łuków przypisanych do danego arkusza. Lista ta jest
	 * wspólna dla wszystkich arkuszy i jest przechowywana w obiekcie PetriNet.
	 * @return ArrayList[<b>Arc</b>] - zwraca listę łuków
	 */
	public ArrayList<Arc> getArcs() {
		return arcs;
	}

	/**
	 * Metoda pozwala na pobrania aktualnego prostokąta zaznaczenia, na podstawie którego
	 * rysowany jest obszar zaznaczenia oraz wybierane są obiekty, które kwalifikują się aby
	 * zostały zaznaczone. W sytuacji, gdy zaznaczenie nie jest rysowane, przyjmuje wartość null.
	 * @return <b>Rectangle</b> - prostokąt aktualnego zaznaczenia, z pola this.selectingRect
	 */
	public Rectangle getSelectingRect() {
		return selectingRect;
	}

	/**
	 * Przeciążona metoda paintComponent w klasie javax.swing.JComponent. Jej każdorazowe
	 * wywołanie powoduje wyczyszczenie aktualnego widoku i narysowanie go od nowa. W tym też
	 * momencie wybierane są odpowiednie elementy, które mają zastać narysowane na danym arkuszu, 
	 * na podstawie ich lokalizacji ElementLocation.sheetId, następnie każdemu z obiektów
	 * zakwalifikowanych, zlecane jest narysowanie "siebie" na dostarczonym w parametrze metody
	 * obiekcie Graphics2D. W rysowaniu wykorzystany został podwójny bufor oraz filtr antyaliasingowy.
	 * @param g <b>Graphics</b> - obiekt zawierający prezentowaną grafikę
	 */
	public void paintComponent(Graphics g) {
		g.setColor(new Color(0x00f0f0f0));
		g.fillRect(0, 0, getWidth(), getHeight());
		Graphics2D g2d = (Graphics2D) g.create();
		if (isDrawMesh())
			drawMesh(g2d);
		try {
			drawPetriNet(g2d);
		} catch (Exception e) {
			//e.printStackTrace();
			overlord.log(lang.getText("LOGentry00331critErr")+"\n"+e.getMessage(), "error", true);
			overlord.reset.emergencyRestart();
		} finally {
			g2d.dispose();
		}
		// Wskaźnik skali należy do widoku. Eksport sieci korzysta z drawPetriNet().
		if (zoomHint != null && !isPaintingForPrint())
			drawZoomHint(g);
	}

	// Po centrowaniu zmienia się początek widocznego fragmentu arkusza, a nie pozycja kursora w oknie.
	private Point cursorInView(MouseEvent e) {
		Rectangle view = getVisibleRect();
		return new Point(e.getX() - view.x, e.getY() - view.y);
	}

	private void hideZoomHint() {
		if (zoomHint != null) {
			zoomHint = null;
			repaint();
		}
	}

	private void drawZoomHint(Graphics g) {
		Rectangle view = getVisibleRect();
		Graphics2D hint = (Graphics2D) g.create();
		try {
			hint.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			hint.setFont(hint.getFont().deriveFont(Font.BOLD));
			FontMetrics fm = hint.getFontMetrics();
			String label = getZoom() + "%";
			int width = fm.stringWidth(label) + 16, height = fm.getHeight() + 8;
			int x = zoomHint.x + 16, y = zoomHint.y + 16;
			if (x + width > view.width)
				x = zoomHint.x - width - 12;
			if (y + height > view.height)
				y = zoomHint.y - height - 12;
			x = view.x + Math.max(0, Math.min(x, view.width - width));
			y = view.y + Math.max(0, Math.min(y, view.height - height));
			hint.setColor(new Color(32, 45, 59));
			hint.fillRoundRect(x, y, width, height, 10, 10);
			hint.setColor(Color.WHITE);
			hint.drawString(label, x + 8, y + 4 + fm.getAscent());
		} finally {
			hint.dispose();
		}
	}

	/**
	 * Metoda rysująca siatkę na panelu.
	 * @param g2d <b>Graphics2D</b> - obiekt rysujący
	 */
	private void drawMesh(Graphics2D g2d) {
		g2d.setColor(EditorResources.graphPanelMeshColor);
		for (int i = meshSize; i < this.getWidth(); i += meshSize)
			g2d.drawLine(i, 0, i, this.getHeight());
		
		for (int i = meshSize; i < this.getHeight(); i += meshSize)
			g2d.drawLine(0, i, this.getWidth(), i);
	}

	/**
	 * Metoda odpowiedzialna za rysowanie sieci.
	 * @param g2d Graphics2D - obiekt grafiki
	 */
	public void drawPetriNet(Graphics2D g2d) {
		g2d.translate(0, 0);
		g2d.scale((float) getZoom() / 100, (float) getZoom() / 100);
		g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		
		if(overlord.getSettingsManager().getValue("editorGridLines").equals("1")) {
			g2d.setColor(Color.lightGray);
			
			int maxWidth = (getWidth() * 100)/getZoom();
			int maxHeight = (getHeight() * 100)/getZoom();
			int counterVertical = 1;
			int counterHorizontal = 1;
			for(int i=1; i<(maxWidth/20); i++) {
				g2d.drawLine(counterVertical*20, 0, counterVertical*20, maxHeight);
				counterVertical++;
			}
			
			for(int i=1; i<(maxHeight/20); i++) {
				g2d.drawLine(0, counterHorizontal*20, maxWidth, counterHorizontal*20);
				counterHorizontal++;
			}
		}

		ElementDraw.drawSubnetsIcons(g2d);
		
		ElementDrawSettings eds = new ElementDrawSettings();
		if(overlord.getWorkspace().getProject().getSimulator().getSimNetType() == SimulatorGlobals.SimNetType.COLOR) {
			eds.color = true;
		}
		
		for (Arc a : getArcs()) {
			a.draw(g2d, this.sheetId, getZoom(), eds);
		}

		if(overlord.getSettingsManager().getValue("editorPortalLines").equals("1")) {
			for (Node n : getNodes()) {
				n.drawPortalLines(g2d, this.sheetId, eds);
			}
		}

		if (this.isSimulationActive()) {
			for (Arc a : getArcs()) {
				a.drawSimulationMovingToken(g2d, this.sheetId);
			}
		}
		
		// Kolejność na ekranie jest niezależna od kolejności w pliku i w macierzach.
		ArrayList<Node> paintOrder = new ArrayList<>(getNodes());
		paintOrder.sort(java.util.Comparator.comparingInt(Node::getID));
		for (Node n : paintOrder)
			n.draw(g2d, this.sheetId, eds);

		ArrayList<ArrayList<Node>> elements = petriNet.getPNelements();
		for (Node n : paintOrder) {
			n.drawName(g2d, this.sheetId, elements.get(0), elements.get(1), elements.get(2), elements.get(3));
		}
		
		if (getSelectingRect() != null) {
			g2d.setColor(EditorResources.selectionRectColor);
			g2d.setStroke(EditorResources.selectionRectStroke);
			g2d.drawRoundRect(getSelectingRect().x, getSelectingRect().y, getSelectingRect().width, getSelectingRect().height, 3, 3);
			g2d.setColor(EditorResources.selectionRectFill);
			g2d.fillRoundRect(getSelectingRect().x, getSelectingRect().y, getSelectingRect().width, getSelectingRect().height, 3, 3);
		}

		if (drawnArc != null) { //rysowanie łuku - dosłownie, podczas jego tworzenia - dodawania do sieci
			drawnArc.draw(g2d, this.sheetId, getZoom(), eds);
		}
		
		if(overlord.debug)
			debugInfo(g2d);
	}

	/**
	 * W prawym górnym rogu wyświetla informacje o ustawieniach symulatora.
	 * @param g2d <b>Graphics2D</b> - obiekt rysujący
	 */
	private void debugInfo(Graphics2D g2d) {
		g2d.setColor(Color.RED);
		g2d.setFont(new Font("TimesRoman", Font.BOLD, 15));
		String status;
		
		int x = 20;
		int y = 0;
		
		status = "DEBUG MODE ACTIVATED";
		g2d.drawString(status, x, y+=20);
		g2d.setColor(Color.BLACK);
		
		status = overlord.getSimulatorBox().getCurrentDockWindow().getSimulator().getSimulatorStatus().toString();
		if(status.equals("LOOP"))
			status = "Status: ACTIVE";
		else
			status = "Status: "+status;
		g2d.drawString(status, x, y+=20);
		
		status = overlord.simSettings.getNetType().toString();
		status = "Status: "+status;
		g2d.drawString(status, x, y+=20);
		
		boolean max = overlord.simSettings.isMaxMode();
		if(max)
			status = "Maximum mode ON";
		else
			status = "Maximum mode OFF";
		g2d.drawString(status, x, y+=20);
		
		boolean single = overlord.simSettings.isSingleMode();
		if(single)
			status = "Single mode ON";
		else
			status = "Single mode OFF";
		g2d.drawString(status, x, y+=20);
		
		int arcDelay = overlord.simSettings.getArcGraphicDelay();
		status = "Arc delay: "+arcDelay;
		g2d.drawString(status, x, y+=20);
		
		int transDelay = overlord.simSettings.getTransitionGraphicDelay();
		status = "Trans. firing delay: "+transDelay;
		g2d.drawString(status, x, y); //last one y
	}

	/**
	 * Metoda służąca do ustawiania skali powiększenia.
	 * @param zoom int - nowa wartość powiększenia
	 */
	public void setZoom(int zoom, int oldZoom) {
		if (getOriginSize() == null)
		   setOriginSize(this.getSize());
		
		Dimension hidden = getOriginSize();
		int orgHeight = (int) hidden.getHeight();
		int orgWidth = (int) hidden.getWidth();
		
		if (getOriginSize().width * zoom / 100 < 10)
			return;

		zoomHint = null;
		this.zoom = zoom;
		//System.out.println(this.getOriginSize().width * zoom / 100);
		//this.setSize(this.getOriginSize().width * zoom / 100, this.getOriginSize().height * zoom / 100);
		int h = orgHeight;
		h = (int) (h * (double)zoom / (double)100);
		int w = orgWidth;
		w = (int) (w * (double)zoom / (double)100);
		this.setSize(w, h);
		WorkspaceSheet sheet = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(sheetId));
		sheet.getScrollPane().revalidate();  //03072023
		this.invalidate();
		this.repaint();
	}

	/**
	 * Metoda przewijania arkusza w poziomie za pomocą wałka myszy.
	 * @param delta int - wielkość przewinięcia.
	 */
	public void scrollSheetHorizontal(int delta) {
		WorkspaceSheet sheet = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(sheetId));
		sheet.scrollHorizontal(delta);
	}
	
	/**
	 * Metoda zmiany lokalizacji elementu nazwy wskazanego wierzchołka w poziomie.
	 * @param delta (<b>int</b>) wielkość przewinięcia.
	 * @param nameType (<b>GUIManager.locationMoveTyp</b>) NAME, ALPHA, BETA, GAMMA, TAU.
	 * @return (<b>Point</b>) - współrzędne po zmianie.
	 */
	public Point nameLocationChangeHorizontal(int delta, GUIManager.locationMoveType nameType) {
		return moveLabelOffset(delta, 0, nameType);
	}

	private Point moveLabelOffset(int dx, int dy, GUIManager.locationMoveType nameType) {
		Node node = overlord.getNameLocChangeNode();
		ElementLocation el = overlord.getNameLocChangeEL();
		if (node == null || el == null || nameType == GUIManager.locationMoveType.NONE)
			return new Point();

		int index = node.getElementLocations().indexOf(el);
		ArrayList<ElementLocation> offsets = node.getTextsLocations(nameType);
		if (index < 0 || index >= offsets.size())
			return new Point();

		Point offset = offsets.get(index).getPosition();
		Point target = new Point(el.getPosition().x + offset.x + dx, el.getPosition().y + offset.y + dy);
		if (el.getSheetID() == getSheetId() && (dx != 0 || dy != 0) && isLegalLocation(target)) {
			offset.translate(dx, dy);
			overlord.markNetChange();
		}
		return offset;
	}

	/**
	 * Metoda przewijania arkusza w pionie za pomocą wałka myszy.
	 * @param delta int - wielkość przewinięcia
	 */
	public void scrollSheetVertical(int delta) {
		WorkspaceSheet sheet = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(sheetId));
		sheet.scrollVertical(delta);
	}
	
	/**
	 * Metoda zmiany lokalizacji nazwy wskazanego wierzchołka w pionie.
	 * @param delta (int) wielkość przewinięcia
	 * @param nameType (GUIManager.locationMoveType) NAME, ALPHA, BETA, GAMMA, TAU
	 * @return (Point) współrzędne po zmianie
	 */
	public Point nameLocationChangeVertical(int delta, GUIManager.locationMoveType nameType) {
		return moveLabelOffset(0, delta, nameType);
	}

	/**
	 * Metoda realizuje zmianę rozmiaru arkusza, podczas przesuwania po jego lub poza
	 * jego obszar, elementów. Jest ona jedynie wykonywana, gdy automatyczne zwiększanie
	 * rozmiaru arkusza jest aktywne (isAutoDragScroll = true). Zmiana rozmiaru liczona
	 * jest na podstawie różnicy pomiędzy wcześniejszą pozycją przeciąganego elementu a aktualną.
	 * @param currentPoint (Point) aktualna pozycja przeciąganego elementu
	 * @param previousPoint (Point) wcześniejsza pozycja przeciąganego elementu
	 */
	public void adjustScroll(Point currentPoint, Point previousPoint) {
		if (!isAutoDragScroll())
			return;
		WorkspaceSheet sheet = overlord.getWorkspace().getSheets().get(overlord.IDtoIndex(sheetId));
		Dimension viewSize = sheet.getScrollPane().getViewport().getSize();//03072023
		Point delta = new Point();
		delta.setLocation(currentPoint.x - previousPoint.x, currentPoint.y - previousPoint.y);
		JViewport viewport = sheet.getScrollPane().getViewport();//03072023
		Point viewPoint = new Point(currentPoint.x - viewport.getViewPosition().x, currentPoint.y
				- viewport.getViewPosition().y);
		if (isAutoDragScroll() && ((viewSize.width - 20) < viewPoint.x
				|| (viewSize.height - 20) < viewPoint.y || (20 > viewPoint.x || (20 > viewPoint.y)))) {
			sheet.scrollHorizontal(delta.x);
			sheet.scrollVertical(delta.y);
		}
	}

	/**
	 * Dodawanie miejsca. Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania miejsca.
	 */
	private void addNewPlace(Point p) {
		if (isLegalLocation(p)) {
			Place place = new Place(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			this.getSelectionManager().selectOneElementLocation(place.getLastLocation());
			getNodes().add(place);
			overlord.getWorkspace().getProject().accessStatesManager().addPlace(place);
			overlord.getWorkspace().getProject().accessSSAmanager().addPlace();
		}
	}
	
	/**
	 * Dodawanie miejsca dla sieci kolorowanej. Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania miejsca.
	 */
	private void addNewCPlace(Point p) {
		if (isLegalLocation(p)) {
			PlaceColored place = new PlaceColored(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			place.isColored = true;
			this.getSelectionManager().selectOneElementLocation(place.getLastLocation());
			getNodes().add(place);
			overlord.getWorkspace().getProject().accessStatesManager().addPlace(place);
			overlord.getWorkspace().getProject().accessSSAmanager().addPlace();
		}
	}

	/**
	 * Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania tranzycji.
	 */
	private void addNewTransition(Point p) {
		if (isLegalLocation(p)) {
			Transition trans = new Transition(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans();
		}
	}

	/**
	 * Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania tranzycji stochastycznej.
	 */
	private void addNewStochasticTransition(Point p) {
		if (isLegalLocation(p)) {
			Transition trans = new Transition(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			trans.spnExtension.setSPNtype(TransitionSPNExtension.StochaticsType.ST);
			trans.setTransType(TransitionType.SPN);
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans();
		}
	}
	
	/**
	 * Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania kolorowej tranzycji
	 */
	private void addNewCTransition(Point p) {
		if (isLegalLocation(p)) {
			TransitionColored trans = new TransitionColored(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			trans.setTransType(TransitionType.CPN);
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans();
		}
	}
	
	/**
	 * Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania tranzycji czasowej.
	 */
	private void addNewTimeTransition(Point p) {
		if (isLegalLocation(p)) {
			Transition trans = new Transition(IdGenerator.getNextId(),this.sheetId, NetworkTransformations.alignToGrid(p));
			trans.setTransType(TransitionType.TPN);
			trans.timeExtension.setTPNstatus(true);
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans();
		}
	}

	/**
	 * Dodawanie tranzycji XTPN. Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania tranzycji xTPN.
	 */
	private void addNewXTPNTransition(Point p) {
		if (isLegalLocation(p)) {
			TransitionXTPN trans = new TransitionXTPN(IdGenerator.getNextId(),this.sheetId, NetworkTransformations.alignToGrid(p));
			trans.setTransType(TransitionType.XTPN);
			//trans.setXTPNstatus(true);
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans(); // TODO: ?????
		}
	}

	/**
	 * Dodawanie miejsca XTPN. Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania miejsca
	 */
	private void addNewNXTPNPlace(Point p) {
		if (isLegalLocation(p)) {
			PlaceXTPN place = new PlaceXTPN(IdGenerator.getNextId(), this.sheetId, NetworkTransformations.alignToGrid(p));
			//place.setXTPNplaceStatus(true);
			this.getSelectionManager().selectOneElementLocation(place.getLastLocation());
			getNodes().add(place);
			overlord.getWorkspace().getProject().accessStatesManager().addPlace(place);
			overlord.getWorkspace().getProject().accessSSAmanager().addPlace();
		}
	}
	
	/**
	 * Metoda związana z mousePressed(MouseEvent).
	 * @param p (Point) punkt dodawania tranzycji funkcyjnej/
	 */
	@SuppressWarnings("unused")
	private void addNewFunctionalTransition(Point p) {
		if (isLegalLocation(p)) {
			Transition trans = new Transition(IdGenerator.getNextId(),this.sheetId, NetworkTransformations.alignToGrid(p));
			trans.fpnExtension.setFunctional(true);
			this.getSelectionManager().selectOneElementLocation(trans.getLastLocation());
			getNodes().add(trans);
			overlord.getWorkspace().getProject().accessFiringRatesManager().addTrans();
		}
	}

	/**
	 * Metoda dodaje nowy meta-węzeł (i podsieć typu P) we wskazane miejsce.
	 * @param p Point - lokalizacja
	 */
	private void addNewSubnetP(Point p) {
		if (isLegalLocation(p)) {
			overlord.getWorkspace().newTab(true, p, this.sheetId, MetaType.SUBNETPLACE);
		}
	}
	
	/**
	 * Metoda dodaje nowy meta-węzeł (i podsieć typu T) we wskazane miejsce.
	 * @param p Point - lokalizacja
	 */
	private void addNewSubnetT(Point p) {
		if (isLegalLocation(p)) {
			overlord.getWorkspace().newTab(true, p, this.sheetId, MetaType.SUBNETTRANS);
		}
	}

	/**
	 * Metoda dodaje nowy meta-węzeł (i podsieć typu PT) we wskazane miejsce.
	 * @param p Point - lokalizacja
	 */
	private void addNewSubnetPT(Point p) {
		if (isLegalLocation(p)) {
			if(overlord.getSettingsManager().getValue("editorSnoopyCompatibleMode").equals("1")) {
					JOptionPane.showMessageDialog(null, lang.getText("GP_entry001"),
							lang.getText("GP_entry001t"), JOptionPane.INFORMATION_MESSAGE);
					return;
			}
			overlord.getWorkspace().newTab(true, p, this.sheetId, MetaType.SUBNET);
		}
	}
	/**
	 * Metoda sprawdza czy podany punkt jest akceptowalny z punktu widzenia rozmiarów arkusza.
	 * Wykorzystywana jest ta metoda podczas przeciągania elementów po arkuszu.
	 * @param point Point - punkt, którego poprawność współrzędnych będzie sprawdzana
	 * @return boolean - true jeśli podany w parametrze punkt jest poprawny; 
	 * 		false w przypadku przeciwnym
	 */
	public boolean isLegalLocation(Point point) {
		Dimension orgSize = getOriginSize();
		int panelWidht = orgSize.width;
		int panelHeight = orgSize.height;
		
		//if(point.x > 20 && point.y > 20 && point.x < (getSize().width - 20) && point.y < (getSize().height - 20)) {
		return (point.x > 20 && point.y > 20 && point.x < (panelWidht - 20) && point.y < (panelHeight - 20));
	}

	/**
	 * Usuwanie łuku - rozkaz z menu kontekstowego na łuku
	 */
	public void clearDrawnArc() {
		if (this.drawnArc != null) {
			drawnArc.unlinkElementLocations();
			drawnArc = null;
		}
	}
	
	/**
	 * Metoda zwraca obiekt przechowujący dane o całej rysowanej sieci.
	 * @return PetriNet - reprezentacja sieci w programie
	 */
	public PetriNet getPetriNet() {
		return petriNet;
	}
	
	/**
	 * Metoda pozwala na ustawienie aktualnego prostokąta zaznaczenia, na podstawie którego
	 * rysowany jest obszar zaznaczenia oraz wybierane są obiekty, które kwalifikują się aby
	 * został zaznaczone.
	 * @param selectingRect Rectangle - obszar prostokątny definiujący zaznaczenie
	 */
	public void setSelectingRect(Rectangle selectingRect) {
		this.selectingRect = selectingRect;
	}

	/**
	 * Metoda pozwala na pobranie aktualnie używanego trybu rysowania. Dostępne tryby definiowane
	 * są przez typ DrawModes.
	 * @return DrawModes - aktualny tryb rysowania, z pola this.drawMode:  TRANSITION, TIMETRANSITION, 
	 * FUNCTIONALTRANS, IMMEDIATETRANS, DETERMINISTICTRANS, SCHEDULEDTRANS, ARC, ARC_INHIBITOR, ARC_RESET, 
	 * ARC_EQUAL, READARC, ARC_MODIFIER, SUBNET_T, SUBNET_P, SUBNET_PT, CPLACE, CARC
	 */
	public DrawModes getDrawMode() {
		return this.drawMode;
	}

	/**
	 * Metoda pozwala na ustawienie aktualnego trybu rysowania na bieżącym arkuszu. Tryby
	 * definiowane są przez typ DrawModes. Ustawienie trybu rysowania powoduje zmianę
	 * kursora na arkuszu.
	 * @param newMode DrawModes - nowy tryb rysowania : TRANSITION, TIMETRANSITION, FUNCTIONALTRANS, IMMEDIATETRANS, 
	 * DETERMINISTICTRANS, CHEDULEDTRANS, ARC, ARC_INHIBITOR, ARC_RESET, ARC_EQUAL, READARC, ARC_MODIFIER, SUBNET_T, 
	 * SUBNET_P, SUBNET_PT
	 */
	public void setDrawMode(DrawModes newMode) {
		this.drawMode = newMode;
		this.setCursorForMode();
	}
	
	/**
	 * Metoda pozwala na pobranie stanu symulacji. Jeśli symulacja jest aktywna
	 * (isSimulationActive = true) wszelkie interakcje z arkuszem są zablokowane.
	 * @return boolean - true jeśli symulacja jest aktualnie aktywna;
	 * 		false jeśli symulacja jest zatrzymana
	 */
	public boolean isSimulationActive() {
		return isSimulationActive;
	}

	/**
	 * Metoda pozwala na ustawienie stanu symulacji dla danego arkusza. W sytuacji gdy symulacja
	 * jest aktywna (isSimulationActive = true) wszelkie interakcje z danym arkuszem zostają
	 * zablokowane do momentu jej zakończenia.
	 * @param isSimulationActive boolean - true jeśli symulacja ma być aktywna
	 */
	public void setSimulationActive(boolean isSimulationActive) {
		this.isSimulationActive = isSimulationActive;
	}

	/**
	 * Metoda pozwala ustawić obiekt klasy SelectionManager zarządzający zaznaczeniem
	 * na danym arkuszu.
	 * @param selectionManager SelectionManager - nowy manager zaznaczenia
	 */
	public void setSelectionManager(SelectionManager selectionManager) {
		this.selectionManager = selectionManager;
	}

	/**
	 * Metoda pozwala pobrać obiekt klasy SelectionManager zarządzający zaznaczeniem na
	 * danym arkuszu.
	 * @return SelectionManager - manager selekcji
	 */
	public SelectionManager getSelectionManager() {
		return selectionManager;
	}

	/**
	 * Metoda pozwala pobrać nowy obiekt będący menu kontekstowym dla danego arkusza.
	 * @return SheetPopupMenu - obiekt menu kontekstowego
	 */
	public SheetPopupMenu getSheetPopupMenu(PetriNetElementType pne) {
		return new SheetPopupMenu(this, pne);
	}

	/**
	 * Metoda pozwala pobrać nowy obiekt będący menu kontekstowym dla każdego miejsca.
	 * @param el ElementLocation - kliknięty element
	 * @param pne PetriNetElementType - typ klikniętego elementu
	 * @return PlacePopupMenu - obiekt menu kontekstowego
	 */
	public PlacePopupMenu getPlacePopupMenu(ElementLocation el, PetriNetElementType pne) {
		return new PlacePopupMenu(this, el, pne);
	}

	/**
	 * Metoda pozwala pobrać nowy obiekt będący menu kontekstowym dla każdej tranzycji.
	 * @param el ElementLocation - kliknięty element
	 * @param pne PetriNetElementType - typ klikniętego elementu
	 * @return TransitionPopupMenu - obiekt menu kontekstowego tranzycji
	 */
	public TransitionPopupMenu getTransitionPopupMenu(ElementLocation el, PetriNetElementType pne) {
		return new TransitionPopupMenu(this, el, pne);
	}
	
	/**
	 * Metoda pozwala pobrać nowy obiekt będący menu kontekstowym dla meta-węzła.
	 * @param el ElementLocation - kliknięty element
	 * @param pne PetriNetElementType - typ klikniętego elementu
	 * @return MetaNodePopupMenu - obiekt menu kontekstowego dla meta-węzła
	 */
	public MetaNodePopupMenu getMetaNodePopupMenu(ElementLocation el, PetriNetElementType pne) {
		return new MetaNodePopupMenu(this, el, pne);
	}

	/**
	 * Metoda pozwala pobrać nowy obiekt będący menu kontekstowym dla każdego łuku.
	 * @param arc Arc - obiekt klikniętego łuku
	 * @param pne PetriNetElementType - typ klikniętego elementu
	 * @param mousePt2  Point - kliknięty punkt
	 * @return ArcPopupMenu - obiekt menu kontekstowego
	 */
	public ArcPopupMenu getArcPopupMenu(Arc arc, PetriNetElementType pne, Point mousePt2) {
		arcNewBreakPoint = (Point) mousePt2.clone(); //będzie potrzebne (opcjonalnie) w oknie kontekstowycm
		return new ArcPopupMenu(this, arc, pne);
	}

	/**
	 * Metoda zwracająca aktualny punkt w którym znajduje się kursor
	 * @return Point - punkt
	 */
	public Point getMousePt() {
		return mousePt;
	}

	/**
	 * WTH?
	 * @return (<b>boolean</b>)
	 */
	public boolean isDrawMesh() {
		return drawMesh;
	}

	/**
	 * WTH?
	 * @param drawMesh something?
	 */
	@SuppressWarnings("unused")
	public void setDrawMesh(boolean drawMesh) {
		this.drawMesh = drawMesh;
		this.invalidate();
		this.repaint();
	}

	/**
	 * Metoda pozwala na sprawdzenie stanu automatycznego zwiększania rozmiaru arkusza
	 * podczas przeciągania obiektu poza jego prawy bądź dolny brzeg. Jeśli przyjmuje
	 * wartość true, to podczas przeciągania obiektów poza obszar arkusza, zostanie on
	 * automatycznie zwiększony.
	 * @return (<b>boolean</b>) - true jeśli automatyczna zmiana arkusza jest aktywna;
	 * 		false w przypadku przeciwnym.
	 */
	public boolean isAutoDragScroll() {
		return autoDragScroll;
	}

	/**
	 * Metoda pozwala na ustawienie stanu automatycznego zwiększania rozmiaru arkusza podczas
	 * przeciągania obiektu poza jego prawy bądź dolny brzeg. Jeśli przyjmuje wartość true, to
	 * podczas przeciągania obiektów poza obszar arkusza, zostanie on automatycznie zwiększony.
	 * @param autoDragScroll (<b>boolean</b>) nowy stan automatycznego zwiększania rozmiaru arkusza.
	 */
	public void setAutoDragScroll(boolean autoDragScroll) {
		this.autoDragScroll = autoDragScroll;
	}
	
	/**
	 * Nastarsi górole nie pamietajo, co to robi.
	 * @return (<b>boolean</b>) - jakaś wartość logiczna, byle dobra bo się softłyr wywoli.
	 */
	public boolean isSnapToMesh() {
		return snapToMesh;
	}

	/**
	 * Patrz komentorz wyżyj. Ło Jezusicku, ale tu dziwnie.
	 * @param snapToMesh (<b>boolean</b>) wartość logiczna, to chyba logiczne.
	 */
	public void setSnapToMesh(boolean snapToMesh) {
		this.snapToMesh = snapToMesh;
	}

	/**
	 * Metoda zwracająca liczbową wartość powiększenia.
	 * @return (<b>int</b>) zoom.
	 */
	public int getZoom() {
		return zoom;
	}

	/**
	 * Metoda zwracająca obiekt wymiarów obrazu. Związana z metodą setZoom().
	 * @return Dimension - obiekt wymiarów
	 */
	public Dimension getOriginSize() {
		return originSize;
	}

	/**
	 * Metoda ustawiająca wymiary obrazu. Związana z metodą setZoom().
	 * @param originSize Dimension - obiekt wymiarów
	 */
	public void setOriginSize(Dimension originSize) {
		this.originSize = originSize;
	}

	/**
	 * Metoda powiększająca panel jeśli istnieją elementy, których współrzędne wykraczają poza aktualne granice
	 */
	public void adjustOriginSize() {
		int margin = 50;
		List<ElementLocation> elements = overlord.subnetsHQ.getSubnetElementLocations(sheetId);
		int width = elements.stream().map(location -> location.getPosition().x).max(Comparator.naturalOrder()).orElseThrow() + margin;
		int height = elements.stream().map(location -> location.getPosition().y).max(Comparator.naturalOrder()).orElseThrow() + margin;
		originSize.width = Math.max(width, originSize.width);
		originSize.height = Math.max(height, originSize.height);
		setZoom(zoom, zoom);
	}

	//***********************************************************************************
	//***********************************************************************************
	//***********************************************************************************
	//***********************************************************************************
	//***********************************************************************************

	/**
	 * Prywatna klasa wewnątrz GraphPanel, zajmująca się skrótami klawiatury,
	 * obsługiwanymi przez obiekt klasy GraphPanel.
	 */
	private static class KeyboardHandler implements KeyListener {
		@Override
		public void keyTyped(KeyEvent e) {
			System.out.println(e.getKeyChar());
		}

		@Override
		public void keyPressed(KeyEvent e) {
			System.out.println(e.getKeyChar());
		}

		@Override
		public void keyReleased(KeyEvent e) {
			System.out.println(e.getKeyChar());
		}
	}

	/** Okno zawierające edytor, niezależnie od rozmiaru i przewinięcia arkusza. */
	public Window dialogOwner() {
		return SwingUtilities.getWindowAncestor(this);
	}

	int chooseArcOption(String title, String message, String... choices) {
		String[] options = java.util.Arrays.copyOf(choices, choices.length + 1);
		options[choices.length] = "Cancel";
		return JOptionPane.showOptionDialog(dialogOwner(), message, title, JOptionPane.DEFAULT_OPTION,
				JOptionPane.QUESTION_MESSAGE, null, options, options[choices.length]);
	}

	/** Nowe komunikaty są niezależne od ustawień językowych JVM i Holmesa. */
	boolean confirmPortalEdit(String title, String message) {
		Object[] options = {"Yes", "No"};
		return JOptionPane.showOptionDialog(dialogOwner(), message, title, JOptionPane.YES_NO_OPTION,
				JOptionPane.QUESTION_MESSAGE, null, options, options[1]) == 0;
	}

	void warnPortalEdit(String message) {
		JOptionPane.showMessageDialog(dialogOwner(), message, "Portal editing", JOptionPane.WARNING_MESSAGE);
	}

	boolean removePortalBreaks() {
		Object[] options = {"Keep", "Remove"};
		return JOptionPane.showOptionDialog(dialogOwner(), "Keep or remove the existing breakpoints?",
				"Arc breakpoints", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
				null, options, options[0]) == 1;
	}

	void showReadArcInfo(String message) {
		JOptionPane.showOptionDialog(dialogOwner(), message, "Read arc created", JOptionPane.DEFAULT_OPTION,
				JOptionPane.INFORMATION_MESSAGE, null, new Object[]{"OK"}, "OK");
	}

	boolean portalEditBlocked() {
		String msg = "Stop the simulation before editing portals or paired arcs.";
		if (isSimulationActive()) {
			warnPortalEdit(msg);
			return true;
		}
		return overlord.reset.isSimulatorActiveWarning(msg, "Portal editing")
				|| overlord.reset.isXTPNSimulatorActiveWarning(msg, "Portal editing");
	}

	private void offerArcMove(ElementLocation start, ElementLocation end, DrawModes mode) {
		Arc arc = PortalEdits.findArc(this, start, end, mode);
		if (arc == null) {
			warnPortalEdit("An arc already exists in this direction.\n"
					+ "To move it, use the matching arc tool and a different portal on this sheet.");
			return;
		}
		if (portalEditBlocked())
			return;

		String oldPath = PortalEdits.describe(arc.getStartLocation()) + " -> " + PortalEdits.describe(arc.getEndLocation());
		String newPath = PortalEdits.describe(start) + " -> " + PortalEdits.describe(end);
		Arc partner = arc.getVisualPartner();
		String what = arc.isDoubleArc() ? "both directions of the double arc"
				: partner != null ? "both directions of the read arc" : "this arc";
		if (!confirmPortalEdit("Move existing arc", "An arc already exists:\n" + oldPath
				+ "\n\nMove " + what + " to the following locations?\n" + newPath) || portalEditBlocked())
			return;

		boolean hasBreaks = !arc.accessBreaks().isEmpty() || (partner != null && !partner.accessBreaks().isEmpty());
		boolean remove = hasBreaks && removePortalBreaks();
		if (portalEditBlocked())
			return;
		if (arc.getVisualPartner() == partner && PortalEdits.redirect(this, arc, start, end, mode)) {
			if (remove) {
				arc.clearBreakPoints();
				if (partner != null)
					partner.clearBreakPoints();
			}
			overlord.markNetChange();
			repaint();
		} else {
			warnPortalEdit("The arc or its connections are inconsistent. No arc was moved.");
		}
	}

	/**
	 * Prywatna klasa wewnątrz GraphPanel, zajmująca się realizacją funkcji programu
	 * wywoływanych za pomocą myszy.
	 */
	private class MouseHandler extends MouseAdapter {
		private ElementLocation draggedPortal;
		private Point portalOrigin;
		private Point breakPointOrigin;

		@Override
		public void mouseExited(MouseEvent e) {
			hideZoomHint();
		}

		private boolean onlySelected(ElementLocation el) {
			List<ElementLocation> selected = getSelectionManager().getSelectedElementLocations();
			return selected.size() == 1 && selected.get(0) == el && getSelectionManager().getSelectedArcs().isEmpty();
		}

		private void finishPortalDrag(MouseEvent e) {
			ElementLocation source = draggedPortal;
			Point origin = portalOrigin;
			// Okno modalne uruchamia własną pętlę zdarzeń. Nie zostawiamy aktywnego gestu.
			draggedPortal = null;
			portalOrigin = null;
			if (source == null || e.getButton() != MouseEvent.BUTTON1 || getDrawMode() != DrawModes.POINTER
					|| arcBreakPoint != null || getSelectingRect() != null || !onlySelected(source)
					|| source.getSheetID() != getSheetId() || source.getPosition().equals(origin))
				return;

			ElementLocation target = PortalEdits.collision(source);
			if (target == null)
				return;

			String question = "Merge the dragged portal of " + source.getParentNode().getName()
					+ " from (" + origin.x + ", " + origin.y + ") into\n" + PortalEdits.describe(target)
					+ "?\n\nAll attached arcs will move to the stationary location.";
			if (!portalEditBlocked() && confirmPortalEdit("Merge portals", question) && !portalEditBlocked()) {
				if (onlySelected(source) && PortalEdits.merge(GraphPanel.this, source, target)) {
					overlord.markNetChange();
					getSelectionManager().selectOneElementLocation(target);
					return;
				}
				warnPortalEdit("The locations, labels or arcs are inconsistent. No portals were merged.");
			}
			// No, zamknięcie dialogu lub odmowa operacji. Nie zostawiamy dwóch EL na sobie.
			source.forceSetPosition(new Point(origin));
			source.setNotSnappedPosition(new Point(origin));
			getSelectionManager().dragSelected();
		}
		/**
		 * Metoda aktywowana w momencie puszczenia przycisku myszy.
		 */
		public void mouseReleased(MouseEvent e) {
			finishPortalDrag(e);
			if(arcBreakPoint != null) {
				Point released = e.getPoint();
				released.setLocation(released.getX() * 100 / zoom, released.getY() * 100 / zoom);
				// Samo kliknięcie w granicach uchwytu nie przesuwa punktu.
				arcBreakPoint.setLocation(released.equals(mousePt) ? breakPointOrigin : released);
				if (!arcBreakPoint.equals(breakPointOrigin))
					overlord.markNetChange();
				arcBreakPoint = null;
				breakPointOrigin = null;
				setSelectingRect(null);
				e.getComponent().repaint();
			} else {
			
				setSelectingRect(null);
				e.getComponent().repaint();
			}
		}

		/**
		 * Metoda aktywowana przez podwójne kliknięcie przycisku myszy.
		 * @param e (<b>MouseEvent</b>) obiekt przekazywany w efekcie podwójnego kliknięcia.
		 */
		public void mouseClicked(MouseEvent e) {
			if (e.getClickCount() == 2) {
				if (e.getButton() == MouseEvent.BUTTON1 && !e.isShiftDown())
					getSelectionManager().doubleClickReactionHandler();
				if (e.getButton() == MouseEvent.BUTTON1 && e.isShiftDown())
					getSelectionManager().decreaseTokensNumber();
			} else if (e.getClickCount() == 1) {
				if (e.getButton() == MouseEvent.BUTTON1 && e.isControlDown()) {
					getSelectionManager().doubleClickReactionHandler();
				}
			}
		}

		/**
		 * Przeciążona metoda mousePressed w klasie java.awt.event.MouseAdapter,
		 * zostaje wywołana za każdym razem, gdy którekolwiek z klawiszy myszy zostanie
		 * naciśnięty nad obszarem arkusza. W następstwie tego zdarzenia sprawdzane jest dla
		 * miejsca kliknięcia czy zostały spełnione warunki przecięcia z którymkolwiek z lokalizacji
		 * wierzchołków ElementLocation lub łuków znajdujących się na bieżącym arkuszu. W
		 * zależności od wyniku tego sprawdzenia oraz trybu rysowania i modyfikatorów kliknięcia
		 * (prawy i lewy przycisk myszy, klawisz Ctrl, Alt, Shift podejmowane są odpowiednie
		 * akcje, w dużej mierze przy wykorzystaniu obiektu SelectionManager.
		 * @param e (<b>MouseEvent</b>) obiekt klasy przekazywany w efekcie kliknięcia myszą.
		 */
		public void mousePressed(MouseEvent e) {
			hideZoomHint();
			draggedPortal = null;
			portalOrigin = null;
			//reset trybu przesuwania napisu:
			overlord.setNameLocationChangeMode(null, null, GUIManager.locationMoveType.NONE);
			
			mousePt = e.getPoint();
			mousePt.setLocation(e.getPoint().getX() * 100 / zoom, e.getPoint().getY() * 100 / zoom);
			ElementLocation el = getSelectionManager().getPossiblySelectedElementLocation(mousePt, 0);
			Arc a = getSelectionManager().getPossiblySelectedArc(mousePt);
			
			if (a != null && el == null && e.getButton() == MouseEvent.BUTTON1
					&& getDrawMode() != DrawModes.ERASER) {
				arcBreakPoint = a.checkBreakIntersection(mousePt);
				if (arcBreakPoint != null) {
					breakPointOrigin = new Point(arcBreakPoint);
					return;
				}
			}

			// nie kliknięto ani w Node ani w Arc
			if (el == null && a == null) {
				Integer clickedSubnetID = getPossiblyClickedSubnetID(mousePt);
				if (clickedSubnetID != null) {
					if (e.getButton() == MouseEvent.BUTTON1) {
						int tabID = overlord.getWorkspace().accessSheetsIDtable().indexOf(clickedSubnetID);
						overlord.getTabbedWorkspace().setSelectedIndex(tabID);
					} else if (e.getButton() == MouseEvent.BUTTON3) {
						SubnetIconPopupMenu.createAndShow(e, overlord.getWorkspace().getSelectedSheet().getGraphPanel(), clickedSubnetID);
					}
					return;
				}

				if (e.getButton() == MouseEvent.BUTTON3) { //menu kontekstowe
					if (getDrawMode() == DrawModes.POINTER)
						getSheetPopupMenu(PetriNetElementType.UNKNOWN).show(e);
					
					setDrawMode(DrawModes.POINTER);
					overlord.getToolBox().selectPointer(); //przywraca tryb wybierania z JTree po lewej
				}
				if (!e.isShiftDown() && !e.isControlDown()) {
					overlord.getWorkspace().globalDeselection();
					getSelectionManager().deselectAllElements();
					clearSelectionColors();
				}

				if(e.isAltDown()) //wycentruj ekran
					centerOnPoint(mousePt);

				PetriNet project = overlord.getWorkspace().getProject();

				switch (getDrawMode()) {
					case POINTER -> {
						getSelectionManager().selectSheet();
						setSelectingRect(new Rectangle(mousePt.x, mousePt.y, 0, 0));
						clearDrawnArc();
					}
					case PLACE -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry002"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putPlace();
						}
					}
					case TRANSITION -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry003"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putTransition();
						}
					}
					case STOCHASTICTRANS -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry004"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putStochasticTransition();
						}
					}
					case ARC, XARC, XINHIBITOR -> {
						clearDrawnArc();
						//overlord.getWorkspace().getProject().restoreMarkingZero();
					}
					case TIMETRANSITION -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry005"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putTimeTransition();
						}
					}
					case XTRANSITION -> {
						if(project.getNodes().isEmpty()) {
							_putXTPNtransition(project);
						} else if (project.hasNonXTPNnodes()){
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry006"),
									lang.getText("GP_entry006t"), JOptionPane.INFORMATION_MESSAGE);
							//TODO
							/*
							String[] options = {"Place and transform project", "Cancel placement"};
							int answer = JOptionPane.showOptionDialog(null,
									"Holmes detected non-XTPN places or transitions. XTPN transition can only be" +
											"\nused with other XTPN elements. Transform all non-XTPN nodes into XTPN?" +
											"\nThis operation cannot be undone, cancel and save project if necessary." +
											"\nTransformed places (into XTPN) will still have gamma mode turned off.",
									"Non-XTPN nodes present",
									JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
							if (answer == 0) {
								project.transformAllIntoXTPNnodes();
								_putXTPNtransition(project);
							}

							 */
						} else { //to samo co w pierwszy ifie
							_putXTPNtransition(project);
						}
					}
					case XPLACE -> {
						if(project.getNodes().isEmpty()) {
							_putXTPNplace(project);
						} else if (project.hasNonXTPNnodes()){
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry007"),
									lang.getText("GP_entry007t"), JOptionPane.INFORMATION_MESSAGE);
							//TODO
							/*
							String[] options = {"Place and transform project", "Cancel placement"};
							int answer = JOptionPane.showOptionDialog(null,
									"Holmes detected non-XTPN places or transitions. XTPN place can only be" +
											"\nused with other XTPN elements. Transform all non-XTPN nodes into XTPN?" +
											"\nThis operation cannot be undone, cancel and save project if necessary." +
											"\nTransformed places (into XTPN) will still have gamma mode turned off.",
									"Non-XTPN nodes present",
									JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
							if (answer == 0) {
								project.transformAllIntoXTPNnodes();
								_putXTPNplace(project);
							}
							 */
						} else { //to samo co w pierwszy ifie
							_putXTPNplace(project);
						}
					}
					case CPLACE -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry008"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putColorPlace();
						}
					}
					case CTRANSITION -> {
						if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry009"),
									lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						} else {
							_putColorTransition();
						}
					}
					case SUBNET_P -> addNewSubnetP(mousePt);
					case SUBNET_T -> addNewSubnetT(mousePt);
					case SUBNET_PT -> addNewSubnetPT(mousePt);
					//case FUNCTIONALTRANS -> {
					//	overlord.getWorkspace().getProject().restoreMarkingZero();
					//	addNewFunctionalTransition(mousePt);
					//	overlord.reset.reset2ndOrderData(true);
					//	overlord.markNetChange();
					//}
					default -> {
					}
				}
			} else if (el != null) {
				// kliknięto w Node, możliwe że też w łuk, ale nie zostanie on
				// zaznaczony, ponieważ to Node jest na wierzchu
				if (getDrawMode() == DrawModes.ARC 
						|| getDrawMode() == DrawModes.READARC 
						|| getDrawMode() == DrawModes.ARC_INHIBITOR 
						|| getDrawMode() == DrawModes.ARC_RESET 
						|| getDrawMode() == DrawModes.ARC_EQUAL
						|| getDrawMode() == DrawModes.CARC
						|| getDrawMode() == DrawModes.XARC
						|| getDrawMode() == DrawModes.XINHIBITOR) {
					if (e.getButton() == MouseEvent.BUTTON1)
						handleArcsDrawing(el, getDrawMode());
					else
						clearDrawnArc();
					
				} else if (getDrawMode() == DrawModes.ERASER && e.getButton() == MouseEvent.BUTTON1) {
					getSelectionManager().deleteFromEditor(el);
					return;
				} else {
					if (e.isShiftDown())
						getSelectionManager().selectElementLocation(el);
					else if (e.isControlDown())
						getSelectionManager().toggleElementLocationSelection(el);
					else if (!getSelectionManager().isElementLocationSelected(el)) {
						getSelectionManager().selectOneElementLocation(el);
						getSelectionManager().deselectAllArcs();
					}
					clearDrawnArc();
					if (e.getButton() == MouseEvent.BUTTON1 && getDrawMode() == DrawModes.POINTER
							&& !e.isShiftDown() && !e.isControlDown() && !e.isAltDown() && !e.isMetaDown()
							&& onlySelected(el) && el.getParentNode().getElementLocations().size() > 1) {
						draggedPortal = el;
						portalOrigin = new Point(el.getPosition());
					}
				}
				if (e.getButton() == MouseEvent.BUTTON3) { //menu kontekstowe węzła
					if (el.getParentNode().getType() == PetriNetElementType.PLACE) {
						getPlacePopupMenu(el, PetriNetElementType.PLACE).show(e);
					} else if (el.getParentNode().getType() == PetriNetElementType.TRANSITION) {
						getTransitionPopupMenu(el, PetriNetElementType.TRANSITION).show(e);
					} else if (el.getParentNode().getType() == PetriNetElementType.META) {
						getMetaNodePopupMenu(el, PetriNetElementType.META).show(e);
					}
				}
			} else { // kliknięto w łuk, więc zostanie on zaznaczony //było: if (a != null) {
				if (getDrawMode() == DrawModes.ERASER && e.getButton() == MouseEvent.BUTTON1) {
					if (a.isDoubleArc()) {
						clearDrawnArc();
						getSelectionManager().deleteDoubleArc(a, mousePt);
						return;
					}
					if(overlord.reset.isSimulatorActiveWarning(
							lang.getText("GP_entry010"), lang.getText("warning")))
						return;
					if(overlord.reset.isXTPNSimulatorActiveWarning(
							lang.getText("GP_entry011"), lang.getText("warning")))
						return;
					
					Object[] options = {lang.getText("delete"), lang.getText("cancel"),};
					int n = JOptionPane.showOptionDialog(dialogOwner(),
							lang.getText("GP_entry012"),
							lang.getText("GP_entry012t"), JOptionPane.YES_NO_OPTION,
							JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
					if (n == 0) {
						//overlord.getWorkspace().getProject().restoreMarkingZero();
						
						getSelectionManager().deleteArc(a);
						overlord.reset.reset2ndOrderData(true);
						overlord.markNetChange();
					}
				} else {
					if (e.isShiftDown()) {
						a.setSelected(true);
					} else if (e.isControlDown()) {
						a.setSelected(!a.getSelected());
					} else if (!getSelectionManager().isArcSelected(a)) {
						getSelectionManager().deselectAllElementLocations();
						getSelectionManager().selectOneArc(a);
					}
				}
				clearDrawnArc();
				if (e.getButton() == MouseEvent.BUTTON3) { // menu konteksowe łuku
					getArcPopupMenu(a, PetriNetElementType.ARC, mousePt).show(e);
				}
			}
			e.getComponent().repaint();
		}

		/**
		 * Metoda zwracająca id podsieci, której ikona została kliknięta.
		 * @param mousePoint Point - kliknięty punkt
		 * @return Integer - id podsieci lub null jeśl nie kliknięto w żadną ikonę
		 */
		private Integer getPossiblyClickedSubnetID(Point mousePoint) {
			if (overlord.getWorkspace().getSelectedSheet().getId() != 0) {
				return null;
			}

			int x = 20;
			int y = 20;
			List<MetaNode> metaNodes = overlord.getWorkspace().getProject().getMetaNodes().stream()
					.sorted(Comparator.comparingInt(MetaNode::getMySheetID).thenComparing(MetaNode::getRepresentedSheetID))
					.toList();
			for (MetaNode metaNode : metaNodes) {
				Rectangle subnetIcon = new Rectangle(x, y, 40, 40);
				if (subnetIcon.contains(mousePoint)) {
					return metaNode.getRepresentedSheetID();
				}
				x += 60;
			}
			return null;
		}

		private void _putPlace() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewPlace(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putTransition() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewTransition(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putStochasticTransition() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewStochasticTransition(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putTimeTransition() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewTimeTransition(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putColorPlace() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewCPlace(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putColorTransition() {
			overlord.getWorkspace().getProject().selectProperSimulatorBox(false);
			//overlord.getWorkspace().getProject().restoreMarkingZero();
			addNewCTransition(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putXTPNtransition(PetriNet project) {
			project.setProjectType(PetriNet.GlobalNetType.XTPN); // ustawia status projektu
			overlord.getWorkspace().getProject().selectProperSimulatorBox(true);
			//overlord.getWorkspace().getProject().restoreMarkingZeroXTPN();
			addNewXTPNTransition(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}
		private void _putXTPNplace(PetriNet project) {
			project.setProjectType(PetriNet.GlobalNetType.XTPN);
			overlord.getWorkspace().getProject().selectProperSimulatorBox(true);
			//overlord.getWorkspace().getProject().restoreMarkingZeroXTPN();
			addNewNXTPNPlace(mousePt);
			overlord.reset.reset2ndOrderData(true);
			overlord.markNetChange();
		}

		/**
		 * Metoda odpowiedzialna za rysowanie łuków między wierzchołkami sieci.
		 * @param clickedLocation (<b>ElementLocation</b>) gdzie kliknięto.
		 * @param arcType (<b>DrawModes</b>) tryb rysowania, tj. rodzaj rysowanego łuku.
		 */
		private void handleArcsDrawing(ElementLocation clickedLocation, DrawModes arcType) {
			getSelectionManager().deselectAllElements();
			
			Node node = clickedLocation.getParentNode();
			if(node.isInvisible()) {
				JOptionPane.showMessageDialog(null, lang.getText("GP_entry013"),
						lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
				return;
			}
			
			if(drawnArc == null && node instanceof MetaNode) {
				if(arcType == DrawModes.ARC) {
					drawnArc = new Arc(clickedLocation, TypeOfArc.NORMAL);
					return;
				} else {
					JOptionPane.showMessageDialog(null, lang.getText("GP_entry014"),
							lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
					return;
				}
			}
			
			if (drawnArc == null) {
				if(arcType == DrawModes.ARC) {
					drawnArc = new Arc(clickedLocation, TypeOfArc.NORMAL);
				} else if(arcType == DrawModes.XARC) {
					drawnArc = new Arc(clickedLocation, TypeOfArc.NORMAL);
					drawnArc.arcXTPNbox.setXTPNstatus(true);
				} else if(arcType == DrawModes.XINHIBITOR) {
					drawnArc = new Arc(clickedLocation, TypeOfArc.INHIBITOR);
					drawnArc.arcXTPNbox.setXTPNinhibitorStatus(true);
				} else if (arcType == DrawModes.READARC) {
					drawnArc = new Arc(clickedLocation, TypeOfArc.READARC);
				} else if(arcType == DrawModes.ARC_INHIBITOR) {
					if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry017"),
								lang.getText("GP_entry016"), JOptionPane.WARNING_MESSAGE);
					} else {
						drawnArc = new Arc(clickedLocation, TypeOfArc.INHIBITOR);
					}
				} else if(arcType == DrawModes.ARC_RESET) {
					if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry017"),
								lang.getText("GP_entry016"), JOptionPane.WARNING_MESSAGE);
					} else {
						drawnArc = new Arc(clickedLocation, TypeOfArc.RESET);
					}
				} else if(arcType == DrawModes.ARC_EQUAL) {
					if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry017"),
								lang.getText("GP_entry016"), JOptionPane.WARNING_MESSAGE);
					} else {
						drawnArc = new Arc(clickedLocation, TypeOfArc.EQUAL);
					}
				} else if(arcType == DrawModes.CARC) {
					if(GUIController.access().getCurrentNetType() == PetriNet.GlobalNetType.XTPN) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry017"),
								lang.getText("GP_entry016"), JOptionPane.WARNING_MESSAGE);
					} else {
						drawnArc = new Arc(clickedLocation, TypeOfArc.NORMAL);
					}
				}
			} else {
				if(clickedLocation.getParentNode() instanceof MetaNode) { //kończymy w meta-node
					if(drawnArc.getStartLocation().getParentNode() instanceof MetaNode) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry018"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}
					if(drawnArc.getArcType() != TypeOfArc.NORMAL) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry019"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}

					MetaNode n = (MetaNode) clickedLocation.getParentNode();

					if(drawnArc.getStartLocation().getParentNode() instanceof Place && n.getMetaType() == MetaType.SUBNETPLACE ) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry020"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}
					if(drawnArc.getStartLocation().getParentNode() instanceof Transition && n.getMetaType() == MetaType.SUBNETTRANS ) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry021"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}

					//dodaj połączenie z T lub P do Meta
					//MetaNode metanode = (MetaNode)clickedLocation.getParentNode();
					overlord.subnetsHQ.addArcToMetanode(drawnArc.getStartLocation(), clickedLocation, drawnArc);
					clearDrawnArc();
					return;
				}
				
				if(drawnArc.getStartLocation().getParentNode() instanceof MetaNode) { // połączenie z METANODE
					// skoro tu jesteśmy, to znaczy że kliknięto w miejsce lub tranzycję, 
					// ale nie meta-node bo poprzedni if by to wyłowił
					MetaNode n = (MetaNode) drawnArc.getStartLocation().getParentNode();
					
					if(clickedLocation.getParentNode() instanceof Place && n.getMetaType() == MetaType.SUBNETPLACE ) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry022"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}
					if(clickedLocation.getParentNode() instanceof Transition && n.getMetaType() == MetaType.SUBNETTRANS ) {
						JOptionPane.showMessageDialog(null, lang.getText("GP_entry023"),
								lang.getText("problem"), JOptionPane.WARNING_MESSAGE);
						clearDrawnArc();
						return;
					}
					overlord.subnetsHQ.addArcFromMetanode(clickedLocation, drawnArc.getStartLocation(), drawnArc);
					clearDrawnArc();
					return;
				}
				
				//zwykły łuk poza meta-nodami:
				if (drawnArc.checkIsCorect(clickedLocation)) {
					boolean proceed = true;

					boolean duplicate = isArcDuplicated(drawnArc.getStartLocation(), clickedLocation);

					if(clickedLocation.getSheetID() > 0) {
						ArrayList<MetaNode> metas = overlord.getWorkspace().getProject().getMetaNodes();
						int first = SubnetsTools.isInterface(drawnArc.getStartLocation(), metas);
						int second = SubnetsTools.isInterface(clickedLocation, metas);
						
						if(first > 0 && second > 0) {
							JOptionPane.showMessageDialog(null, lang.getText("GP_entry026"),
									lang.getText("GP_entry026t"),  JOptionPane.WARNING_MESSAGE);
								proceed = false;
						}
					}

					if (duplicate) {
						ElementLocation start = drawnArc.getStartLocation();
						// Konstruktor szkicu wpisał go do outArcs. Odłączamy go przed dialogiem.
						clearDrawnArc();
						if (proceed)
							offerArcMove(start, clickedLocation, arcType);
						return;
					}

					if(proceed) { //dokończ rysowanie łuku, dodaj do listy
						if ((arcType == DrawModes.ARC_INHIBITOR || arcType == DrawModes.ARC_RESET || arcType == DrawModes.ARC_EQUAL
								|| arcType == DrawModes.XINHIBITOR)
								&& clickedLocation.getParentNode() instanceof Place) {
							JOptionPane.showMessageDialog(null,  lang.getText("GP_entry027"), lang.getText("problem"),
									JOptionPane.WARNING_MESSAGE);
							clearDrawnArc();
						} else {
							ElementLocation start = drawnArc.getStartLocation();
							clearDrawnArc();
							ArcPairEditor.finish(GraphPanel.this, start, clickedLocation, arcType);
						}
					}
					else {
						clearDrawnArc();
					}
				} //if (drawnArc.checkIsCorect(clickedLocation)) {
			}
		}
	} //end class MouseHandler

	/**
	 * Prywatna klasa wewnątrz GraphPanel, realizująca interakcje ze strony
	 * myszy związane z jej poruszaniem się po arkuszu.
	 */
	private class MouseMotionHandler extends MouseMotionAdapter {
		Point delta = new Point();

		/**
		 * Przeciążona metoda mouseDragged w klasie java.awt.event.MouseMotionAdapter,
		 * zostaje wywołana za każdym razem, gdy którekolwiek z klawiszy myszy zostanie
		 * naciśnięty w połączeniu z przesuwaniem myszy nad obszarem arkusza. W następstwie
		 * tego zdarzenia sprawdzane jest dla miejsca kliknięcia zostały spełnione warunki
		 * przecięcia z którymkolwiek z lokalizacji wierzchołków ElementLocation lub łuków
		 * znajdujących się na bieżącym arkuszu. Jeśli warunki zostaną spełnione, wykonywane
		 * jest przesunięcie pozycji wszystkich zaznaczonych lokalizacji wierzchołków, a co
		 * za tym idzie łuków, o wektor przesunięcia myszy. W przypadku niespełnienia tych
		 * warunków oraz gdy aktualnym narzędziem rysowania jest wskaźnik, rysowany jest
		 * prostokąt zaznaczenia, połączony ze sprawdzaniem na bieżąco, które elementy
		 * zawierają się w obszarze zaznaczenia.
		 * @param e (<b>MouseEvent</b>) obiekt klasy przekazywany w efekcie przeciągnięcia myszą.
		 */
		public void mouseDragged(MouseEvent e) {
			hideZoomHint();
			Point dragPoint = e.getPoint();
			dragPoint.setLocation(e.getX() * 100 / zoom, e.getY() * 100 / zoom);
			if(arcBreakPoint != null) {
				int x = Math.max(dragPoint.x, 10);
				int y = Math.max(dragPoint.y, 10);
				arcBreakPoint.setLocation(x, y);
				e.getComponent().repaint();
				return;
			}
			
			if ((getDrawMode() == DrawModes.ARC || getDrawMode() == DrawModes.READARC || getDrawMode() == DrawModes.ARC_INHIBITOR 
					|| getDrawMode() == DrawModes.ARC_RESET || getDrawMode() == DrawModes.ARC_EQUAL
					|| getDrawMode() == DrawModes.CARC || getDrawMode() == DrawModes.XARC || getDrawMode() == DrawModes.XINHIBITOR)
					&& drawnArc != null)
				return;
			if (getSelectingRect() != null) {
				getSelectingRect().setBounds(Math.min(mousePt.x, dragPoint.x),
						Math.min(mousePt.y, dragPoint.y),
						Math.abs(mousePt.x - dragPoint.x),
						Math.abs(mousePt.y - dragPoint.y));
				getSelectionManager().selectInRect(getSelectingRect());
			} else {
				delta.setLocation(dragPoint.getX() - mousePt.x, dragPoint.getY() - mousePt.y);
				for (ElementLocation el : getSelectionManager().getSelectedElementLocations()) {
					if (isSnapToMesh())
						el.updateLocationWithMeshSnap(delta, meshSize);
					else
						el.updateLocation(delta);
					getSelectionManager().dragSelected();
				}
				if (delta.x != 0 || delta.y != 0) {
					boolean movedBreaks = false;
					for (Arc a : getSelectionManager().getSelectedArcs()) {
						if (a.accessBreaks().isEmpty())
							continue;
						a.updateAllBreakPointsLocations(delta);
						movedBreaks = true;
					}
					if (movedBreaks)
						overlord.markNetChange();
				}
				
				adjustScroll(dragPoint, mousePt);
				mousePt = dragPoint;
			}
			e.getComponent().repaint();
		}

		/**
		 * Metoda pochłaniająca zasoby jak czarna dziura. Wywoływana za każdym razem, gdy kursor
		 * znajdzie się nad panelem rysowania. Nie trzeba mówić, że przerysowywanie sieci w każdej
		 * takiej chwili nie jest najlepszym pomysłem. A to tu było zanim przyszedłem. Cud, że program
		 * się uruchamiał w ogóle...
		 */
		@Override
		public void mouseMoved(MouseEvent e) {
			if (zoomHint != null && !zoomHint.equals(cursorInView(e)))
				hideZoomHint();
			if (e.getButton() == MouseEvent.BUTTON3) {
				return;
			}
			
			if ((getDrawMode() == DrawModes.ARC || getDrawMode() == DrawModes.READARC ||getDrawMode() == DrawModes.ARC_INHIBITOR 
					|| getDrawMode() == DrawModes.ARC_RESET || getDrawMode() == DrawModes.ARC_EQUAL 
					|| getDrawMode() == DrawModes.CARC || getDrawMode() == DrawModes.XARC || getDrawMode() == DrawModes.XINHIBITOR ) && drawnArc != null) {
				Point movePoint = e.getPoint();
				movePoint.setLocation(e.getX() * 100 / zoom, e.getY() * 100 / zoom);
				drawnArc.setEndPoint(movePoint);
				ElementLocation hover = getSelectionManager().getPossiblySelectedElementLocation(movePoint, 0);
				if (drawnArc.checkIsCorect(hover))
					drawnArc.setEndPoint(hover.getPosition());
				e.getComponent().repaint();
			} else {
				//clearDrawnArc(); //WTH?!
				//e.getComponent().repaint(); //ŁO JEZU!!!!!!!!!!!!
			}
			//e.getComponent().repaint(); //WTF?! NA CZYM TO MA DZIAŁAĆ, NA KOMPACH NASA???
		}
	} //end class MouseMotionHandler

	/**
	 * Wewnątrzna klasa odpowiedzialna za obługę rolki myszy.
	 */
	public class MouseWheelHandler implements MouseWheelListener {
		/**
		 * Metoda odpowiedzialna za działanie rozpoczęte przez przesuwanie rolki
		 * myszy nad arkusze. W zależności czy wciśniętych jest klawisz CTRL czy
		 * też SHIFT czy też żaden klawisz - działania są różne.
		 * @param e MouseWheelEvent - obiekt klasy przekazywany w efekcie użycia wałka myszy
		 */
		public void mouseWheelMoved(MouseWheelEvent e) {
			if (!e.isControlDown())
				hideZoomHint();
			if (e.isControlDown()) { //zoom
				Point cursor = cursorInView(e);
				int oldZoom = getZoom();
				setZoom(oldZoom - 10 * e.getWheelRotation(), oldZoom);
				if (getZoom() == oldZoom)
					return;
				Point newPoint = new Point();
				newPoint.setLocation(e.getX() * 100.0 / getZoom(), e.getY() * 100.0 / getZoom());
				centerOnPoint(newPoint);
				zoomHint = cursor;
				repaint();

			} else if (e.isShiftDown()) {  // przewijanie lewo/prawo
				try {
					if (overlord.getNameLocChangeMode() != GUIManager.locationMoveType.NONE) { //przewijanie lokalizacji napisu
						Point newP = nameLocationChangeHorizontal(e.getWheelRotation() * e.getScrollAmount()
								, overlord.getNameLocChangeMode());
						e.getComponent().repaint(); // bo samo się nie wywoła (P.S. NIE. Nie kombinuj. NIE!)

						if (overlord.getNameLocChangeMode() == GUIManager.locationMoveType.NAME) {
							var dock = overlord.getPropertiesBox().getCurrentDockWindow();
							if (dock != null && dock.nameLocationXSpinnerModel != null && dock.nameLocationYSpinnerModel != null) {
								boolean previous = dock.doNotUpdate;
								dock.doNotUpdate = true;
								try {
									dock.nameLocationXSpinnerModel.setValue(newP.x);
									dock.nameLocationYSpinnerModel.setValue(newP.y);
								} finally {
									dock.doNotUpdate = previous;
								}
							}
						}
					} else { //normalne przewijanie arkusza w poziomie
						scrollSheetHorizontal(e.getWheelRotation() * e.getScrollAmount() * 30);
					}
				} catch (Exception ex) {
					Node node = overlord.getNameLocChangeNode();
					ElementLocation el = overlord.getNameLocChangeEL();
					int index = node == null || el == null ? -1 : node.getElementLocations().indexOf(el);
					overlord.log("Horizontal mouse wheel action failed (sheet=" + getSheetId()
							+ ", label=" + overlord.getNameLocChangeMode() + ", EL=" + index
							+ ", rotation=" + e.getWheelRotation() + "): " + ex, "error", true);
				}
			} else { // przewijanie góra/dół
				if(overlord.getNameLocChangeMode() != GUIManager.locationMoveType.NONE) { //przewijanie lokalizacji napisu
					Point newP =  nameLocationChangeVertical(e.getWheelRotation() * e.getScrollAmount()
							, overlord.getNameLocChangeMode());
					e.getComponent().repaint(); // bo samo się nie wywoła (P.S. NIE. Nie kombinuj. NIE!)

					if(overlord.getNameLocChangeMode() == GUIManager.locationMoveType.NAME) { //tylko dla nazwy węzła
						if(overlord.getPropertiesBox().getCurrentDockWindow().nameLocationXSpinnerModel != null) {
							overlord.getPropertiesBox().getCurrentDockWindow().doNotUpdate = true;
							overlord.getPropertiesBox().getCurrentDockWindow().nameLocationXSpinnerModel.setValue(newP.x);
							overlord.getPropertiesBox().getCurrentDockWindow().nameLocationYSpinnerModel.setValue(newP.y);
							overlord.getPropertiesBox().getCurrentDockWindow().doNotUpdate = false;
						}
					}
				} else { //normalne przewijanie arkusza w pionie
					scrollSheetVertical(e.getWheelRotation() * e.getScrollAmount() * 30);
				}
			}
		}
	} // end class MouseWheelHandler

	/**
	 * Zadaniem tej metody jest wycentrowanie ekranu na klikniętych współrzędnych.
	 * @param mousePt (<b>Point</b>) współrzędne centrowania.
	 */
	public void centerOnPoint(Point mousePt) {
		//CompositeTabDock xxx = overlord.getWorkspace().getWorkspaceDock();
		WorkspaceSheet ws = overlord.getWorkspace().getSelectedSheet();
		if(ws == null) {
			overlord.log(lang.getText("LOGentry00332"), "warning", true);
			return;
		}
		
		int visibleX = ws.getScrollPane().getWidth(); //03072023 DODANO .getScrollPane().
		int visibleY = ws.getScrollPane().getHeight(); //tyle pikseli dokładnie widać na ekranie//03072023
		//jeśli odejmiemy powyższe od getSize otrzymamy dane ile w pionie i w poziomie nie widać
		int clickedX = mousePt.x;
		int clickedY = mousePt.y;
		
		int centerX = visibleX / 2;
		int centerY = visibleY / 2; //współrzedne środka panelu
		
		int barHorX =  ws.getScrollPane().getHorizontalScrollBar().getValue(); // aktualna wartość przesunięcia //03072023
		int barVerY =  ws.getScrollPane().getVerticalScrollBar().getValue();//03072023
		
		centerX += barHorX;
		centerY += barVerY;
		
		double zoom = getZoom();
		zoom = 100/zoom;
		//centerX *= zoom;
		//centerY *=  zoom;

		centerX = (int)(centerX * zoom);
		centerY = (int)(centerY * zoom);
		
		if(clickedX <= centerX && clickedY <= centerY) { //I cwiartka, przesuwanie w lewo/góra
			scrollSheetHorizontal(-(centerX - clickedX)); // w lewo
			scrollSheetVertical(-(centerY - clickedY)); //w górę
		} else if(clickedX > centerX && clickedY <= centerY) { //II cwiartka, przesuwanie w prawo/góra
			scrollSheetHorizontal(clickedX - centerX); //w prawo
			scrollSheetVertical(-(centerY - clickedY)); //w górę
		} else if(clickedX > centerX && clickedY > centerY) { //III cwiartka, przesuwanie w prawo/dół
			scrollSheetHorizontal(clickedX - centerX); //w prawo
			scrollSheetVertical(clickedY - centerY); //w dół
		} else if(clickedX <= centerX && clickedY > centerY) { //IV cwiartka, przesuwanie w lewo/dół
			scrollSheetHorizontal(-(centerX - clickedX)); // w lewo
			scrollSheetVertical(clickedY - centerY); //w dół
		} 
	}

	public TypeOfArc convertType(DrawModes arcType) {
		if (arcType == DrawModes.ARC_INHIBITOR || arcType == DrawModes.XINHIBITOR)
			return TypeOfArc.INHIBITOR;
		else if (arcType == DrawModes.CARC)
			return TypeOfArc.COLOR;
		else if(arcType == DrawModes.ARC_EQUAL)
			return TypeOfArc.EQUAL;
		else if(arcType == DrawModes.ARC_RESET)
			return TypeOfArc.RESET;
		else if(arcType == DrawModes.READARC)
			return TypeOfArc.READARC;
		else
			return TypeOfArc.NORMAL;
	}

	/**
	 * Metoda usuwa status selected dla wszystkich portali.
	 */
	public void clearSelectionColors() {
		ArrayList<Node> nodes = overlord.getWorkspace().getProject().getNodes();
		for(Node n : nodes) {
			if(n.isPortal())
				for(ElementLocation el : n.getElementLocations()) {
					el.setSelected(false);
					el.setPortalSelected(false);
				}
		}
	}

	/**
	 * Metoda sprawdza, czy z wierzchołka DO którego prowadzimy łuk nie wychodzi już inny łuk skierowany tam,
	 * skąd właśnie wychodzi łuk aktualnie rysowany - wtedy zwraca true jako sygnał, że nie można dodawać.
	 * @param startLocation (<b>ElementLocation</b>) lokalizacja wierzchołka startowego.
	 * @param endLocation (<b>ElementLocation</b>) lokalizacja wierzchołka docelowego.
	 * @return (<b>boolean</b>) - true, jeśli nie można dodać z uwagi na obecność nieprawidłowego typu łuku skierowanego z
	 * 		wierzchołka docelowego do wierzchołka startowego z którego prowadzony jest właśnie nowy łuk.
	 */
	public boolean isReverseArcPresent(ElementLocation startLocation, ElementLocation endLocation) {
		Node node = endLocation.getParentNode();
		for(ElementLocation el : node.getElementLocations()) {
			ArrayList<Arc> candidates = el.getOutArcs();
			for (Arc a : candidates) {
				if (locationFamily(a.getEndLocation(), startLocation)) {
					//if(a.getArcType() != TypesOfArcs.NORMAL) {
					return true;
					//}
				}
			}
		}
		return false;
	}
	
	/**
	 * Metoda sprawdza, czy testLoc należy do zbioru lokalizacji wierzchołka, do którego na pewno należy obiekt 'location'
	 * @param location (<b>ElementLocation</b>) sprawdzamy cały zbiór do którego on należy.
	 * @param testLoc (<b>ElementLocation</b>) - element testowany.
	 * @return (<b>boolean</b>) - true, jeśli testLoc należy do zbioru lokalizacji wierzchołka który na pewno zawiera lokalizację
	 * 		przesłaną jako 'location'.
	 */
	private boolean locationFamily(ElementLocation location, ElementLocation testLoc ) {
		Node node = location.getParentNode();
		for(ElementLocation el : node.getElementLocations()) { //wszystkie, nie tylko samo location!
			if(el == testLoc)
				return true;
		}
		return false;
	}

	/**
	 * Metoda pomocnicza, sprawdza czy rysowany właśnie łuk już istnieje.
	 * @param startLocation ElementLocation - lokalizacja startowa nowego łuku
	 * @param endLocation ElementLocation - lokalizacja wierzchołka docelowego
	 * @return boolean - true, jeśli istnieje już łuk pomiędzy lokalizacjami
	 */
	public boolean isArcDuplicated(ElementLocation startLocation, ElementLocation endLocation) {
		boolean result = false;
		for(ElementLocation el : startLocation.getParentNode().getElementLocations()) {
			ArrayList<Arc> outArcs = el.getOutArcs(); //wszystkie wychodzące ze start EL
			for(Arc a : outArcs) { //dla każdego łuku:
				ElementLocation arcEndLocation = a.getEndLocation();
				if(arcEndLocation == null)
					continue;
				
				Node endNode = arcEndLocation.getParentNode();
				if(endLocation.getParentNode().equals(endNode)) {
					result = true;
					break;
				}
			}
		}
		return result;
	}
}
