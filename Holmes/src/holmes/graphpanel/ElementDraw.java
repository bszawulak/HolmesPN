package holmes.graphpanel;

import java.awt.*;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import javax.imageio.ImageIO;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.elements.MetaNode.MetaType;
import holmes.petrinet.elements.Transition.TransitionType;
import holmes.utilities.Tools;

import static holmes.graphpanel.EditorResources.*;

/**
 * Klasa pomocnicza, odpowiedzialna za operacje rysowania grafiki w panelach dla sieci.
 */
public final class ElementDraw {
	private static final Font f_plain = new Font("TimesRoman", Font.PLAIN, 10);
	private static final Font f_bold = new Font("TimesRoman", Font.BOLD, 12);
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	/**
	 * Prywatny konstruktor. To powinno załatwić problem obiektów.
	 */
	private ElementDraw() { }

	/**
	 * Metoda rysuje celownik nad wskazanym elementem.
	 * @param g (<b>Graphics2D</b>)  obiekt canvas.
	 * @param x (<b>int</b>) poziom.
	 * @param y (<b>int</b>) pion.
	 * @param color (<b>Color</b>) kolor, a co?.
	 * @param light (<b>boolean</b>) true, jeśli XTPN.
	 */
	private static void drawCrossHair(Graphics2D g, int x, int y, Color color, boolean light){
		g.setColor(color); //override

		int bigger = 0;
		if(light) {
			g.setStroke(new BasicStroke(2.0f));
			bigger++;
		} else {
			g.setStroke(new BasicStroke(4.0f));
		}

		g.drawOval(x-bigger, y-bigger, 60+bigger, 60+bigger);
		g.fillArc(x + 20, y + 41, 20, 20, -45, -90);
		g.fillArc(x - 1, y + 20, 20, 20, -135, -90);
		g.fillArc(x + 20, y - 1, 20, 20, -225, -90);
		g.fillArc(x + 41, y + 20, 20, 20, -315, -90);

		g.fillArc(x + 35, y + 36, 20, 20, 0, -90);
		g.fillArc(x + 5, y + 36, 20, 20, -90, -90);
		g.fillArc(x + 5, y + 5, 20, 20, -180, -90);
		g.fillArc(x + 35, y + 5, 20, 20, -270, -90);
	}

	/**
	 * Główna metoda statyczna odpowiedzialna za rysowanie węzłów sieci.
	 * @param node (<b>Node</b>) obiekt węzła.
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 * @param sheetId (<b>int</b>) numer arkusza.
	 * @param eds (<b>ElementDrawSettings</b>) opcje rysowania.
	 * @return (<b>Graphics2D</b>) - obiekt rysujący.
	 */
	@SuppressWarnings("UnusedReturnValue")
	public static Graphics2D drawElement(Node node, Graphics2D g, int sheetId, ElementDrawSettings eds) {
		if(node instanceof Transition) {
			Transition trans = (Transition)node;
			Color portalColor = new Color(224,224,224);
            Color normalColor = new Color(224,224,224);
			Color tpnNormalColor = Color.GRAY;

			if(eds.nonDefColors) {
				normalColor = transDefColor;
				portalColor = transDefColor;
			}
			if(eds.snoopyMode) {
				normalColor = Color.WHITE;
				if(!eds.nonDefColors) {
					portalColor = Color.LIGHT_GRAY;
				} else {
					if(portalColor.equals(new Color(224, 224, 224))) {
						portalColor = Color.LIGHT_GRAY;
					}
				}
			}

			for (ElementLocation el : trans.getNodeLocations(sheetId)) { //rysowanie tranzycji
				int radius = trans.getRadius();
				g.setColor(Color.WHITE);
				Rectangle nodeBounds = new Rectangle(el.getPosition().x - radius, el.getPosition().y - radius, radius * 2, radius * 2);

				if(eds.view3d) {
					Color backup = g.getColor();
					g.setColor(Color.LIGHT_GRAY);
					g.fillRect(nodeBounds.x+4, nodeBounds.y+4, nodeBounds.width+1, nodeBounds.height+1);
					g.setColor(Color.GRAY);
					g.fillRect(nodeBounds.x+3, nodeBounds.y+3, nodeBounds.width+1, nodeBounds.height+1);
					g.setColor(Color.DARK_GRAY);
					g.fillRect(nodeBounds.x+2, nodeBounds.y+2, nodeBounds.width+1, nodeBounds.height+1);
					g.setColor(Color.BLACK);
					g.fillRect(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width+1, nodeBounds.height+1);
					g.setColor(Color.WHITE);
					g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					g.setColor(backup);
				}

				if (!trans.isLaunching()) { //jeśli nieaktywna
					if (trans.drawGraphBoxT.isGlowed_MTC()) { //jeśli ma się świecić jako MCT
						g.setColor(EditorResources.glowMTCTransitonColorLevel1);
						g.setStroke(EditorResources.glowStrokeLevel1);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowMTCTransitonColorLevel2);
						g.setStroke(EditorResources.glowStrokeLevel2);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowMTCTransitonColorLevel3);
						g.setStroke(EditorResources.glowStrokeLevel3);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					} else if (trans.drawGraphBoxT.isGlowed()) {
						g.setColor(EditorResources.glowTransitonColorLevel1);
						g.setStroke(EditorResources.glowStrokeLevel1);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowTransitonColorLevel2);
						g.setStroke(EditorResources.glowStrokeLevel2);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowTransitonColorLevel3);
						g.setStroke(EditorResources.glowStrokeLevel3);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					} else if (trans.isGlowed_Sub()) { //jeśli ma się świecić jako podsieć
						g.setColor(EditorResources.glowMTCTransitonColorLevel1);
						g.setStroke(EditorResources.glowStrokeLevel1);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowMTCTransitonColorLevel2);
						g.setStroke(EditorResources.glowStrokeLevel2);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.glowMTCTransitonColorLevel3);
						g.setStroke(EditorResources.glowStrokeLevel3);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					}

					//NIGDY ELSE!:
					if (el.isSelected()) { // && !el.isPortalSelected()) {  //kliknięto dany ElementLocation
						//błękitna poświata:
						g.setColor(EditorResources.selectionColorLevel1);
						g.setStroke(EditorResources.glowStrokeLevel1);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.selectionColorLevel2);
						g.setStroke(EditorResources.glowStrokeLevel2);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						g.setColor(EditorResources.selectionColorLevel3);
						g.setStroke(EditorResources.glowStrokeLevel3);
						g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

						try { //kliknięty element
							drawCrossHair(g, nodeBounds.x-(trans.getRadius()), nodeBounds.y-(trans.getRadius()), lightSky, false);
						} catch (Exception ex) {
							overlord.log(lang.getText("LOGentry00322exception")+"\n"+ex.getMessage(), "error", true);
						}
					}
				} else { //if (!trans.isLaunching())
					g.setColor(EditorResources.launchColorLevel1);
					g.setStroke(EditorResources.glowStrokeLevel1);
					g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.launchColorLevel2);
					g.setStroke(EditorResources.glowStrokeLevel2);
					g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.launchColorLevel3);
					g.setStroke(EditorResources.glowStrokeLevel3);
					g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				}


				// *************** blok wypełniania kwadratu tranzycji: ***************
				if (trans.drawGraphBoxT.isGlowed()) { //inwarianty
					g.setColor(EditorResources.glowTransitonColorLevel3);
					int row = 4;
					g.fillRect(nodeBounds.x-row, nodeBounds.y-row, nodeBounds.width+(2*row), nodeBounds.height+(2*row));
				} else if(trans.drawGraphBoxT.isGlowed_MTC()) { //mct
					g.setColor(EditorResources.glowMTCTransitonColorLevel3);
				} else if(trans.drawGraphBoxT.isColorChanged()) { //klaster lub inny powód
					g.setColor(trans.drawGraphBoxT.getTransitionNewColor());
				} else if(el.isSelected()) { //czy kliknięto, wtedy błękitna poświata
					g.setColor(EditorResources.selectionColorLevel3);
				} else {
					g.setColor(normalColor);
					if( ((Transition)node).getTransType() == TransitionType.TPN) {
						g.setColor(tpnNormalColor);
					}

					//[MR2025]:
					//if(trans.isPortal()) {
					//	g.setColor(Color.WHITE);
					//}
				}
				//wypełnianie:
				Color back = g.getColor(); // te 4 linie: lekki trójwymiar, ładniejsza tranzycja
				g.setColor(Color.white);
				g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				g.setColor(back);
				// *************** koniec bloku wypełniania kwadratu tranzycji: ***************


				if(trans.qSimBoxT.qSimDrawed && el.qSimDrawed) { //jeżeli quickSim, override above color
					if(trans.qSimBoxT.qSimFired == 0) {
						if(trans.qSimBoxT.qSimDrawStats) {
							try {
								g.setColor(new Color(96,96,96));
								g.fillRect(nodeBounds.x+2, nodeBounds.y+10, 23, 10);
								g.setColor(Color.BLACK);
								g.drawRect(nodeBounds.x+2, nodeBounds.y+10, 23, 10);
								
								g.fillRect(nodeBounds.x+25, nodeBounds.y+12, 3, 6);
								g.setColor(Color.RED);

								g.drawLine(nodeBounds.x+15, nodeBounds.y+11, nodeBounds.x+13, nodeBounds.y+15);
								g.drawLine(nodeBounds.x+13, nodeBounds.y+15, nodeBounds.x+16, nodeBounds.y+14);
								g.drawLine(nodeBounds.x+16, nodeBounds.y+14, nodeBounds.x+14, nodeBounds.y+19);
							} catch (Exception ex) {
								overlord.log(lang.getText("LOGentry00323exception")+"\n"+ex.getMessage(), "error", true);
							}
						}
						g.setColor(trans.qSimBoxT.qSimOvalColor);
						g.setStroke(new BasicStroke(2.5F));
						
						int os = trans.qSimBoxT.qSimOvalSize;
						g.drawOval(nodeBounds.x-os, nodeBounds.y-os, nodeBounds.width +(2*os), nodeBounds.height +(2*os));
						g.drawOval(nodeBounds.x-(os+1), nodeBounds.y-(os+1), nodeBounds.width +(2*os+2), nodeBounds.height +(2*os+2));
					} else {
						if(trans.qSimBoxT.qSimDrawStats) {
							g.setColor(trans.qSimBoxT.qSimFillColor);
							g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
							
							g.setColor(Color.white);
							g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height-(trans.qSimBoxT.qSimFillValue-2));
						}
					}
				} else { //bez tego tranzycje będą na biało, bez wypełnienia kolorem:
					//tutaj jest faktyczne wypełnianie:
					g.fillRect(nodeBounds.x+2, nodeBounds.y+2, nodeBounds.width-3, nodeBounds.height-3);
				}

				//rysowanie zewnętrznej ramki:
				g.setColor(Color.BLACK);
				g.setStroke(new BasicStroke(1.5F));
				g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

				//dla tranzycji czasowych, w tym XTPN (po else)
				timeTransitionsSpecialFeatures(g, trans, nodeBounds);

				//SYMBOL TRANZYCJI FUNKCYJNEJ
				if(trans.fpnExtension.isFunctional()) {
					int posX = nodeBounds.x + nodeBounds.width / 2 - g.getFontMetrics().stringWidth("f") / 2 - 3;
					int posY = nodeBounds.y + nodeBounds.height / 2 + 5;
					Font old = g.getFont();
					Color oldC = g.getColor();
					g.setFont(new Font("Garamond", Font.BOLD + Font.ITALIC, 22));
					g.setColor(Color.RED);
					g.drawString("f", posX, posY);	
					g.setFont(old);
					g.setColor(oldC);
				}
				
				//SYMBOL TRANZYCJI KOLOROWANEJ
				if(trans.getTransType() == TransitionType.CPN) {
					int posX = nodeBounds.x + nodeBounds.width / 2 - g.getFontMetrics().stringWidth("C") / 2 - 3;
					int posY = nodeBounds.y + nodeBounds.height / 2 + 8;
					Font old = g.getFont();
					Color oldC = g.getColor();
					g.setFont(new Font("Garamond", Font.BOLD, 22));
					g.setColor(Color.RED);
					g.drawString("C", posX, posY);	
					g.setFont(old);
					g.setColor(oldC);
				}

				//WYŚWIETLANIE DANYCH O ODPALENIACH
				if (trans.drawGraphBoxT.getFiring_INV() > 0) {
					int posX = nodeBounds.x + nodeBounds.width + 6 - g.getFontMetrics().stringWidth(Integer.toString(trans.drawGraphBoxT.getFiring_INV())) / 2;
					//int posY = nodeBounds.y + nodeBounds.height / 2  + 5;
					int posY = nodeBounds.y;
					g.setColor(Color.BLACK);
					g.setFont(new Font("Garamond", Font.BOLD, 16));
					g.drawString(Integer.toString(trans.drawGraphBoxT.getFiring_INV()), posX, posY);
				}
				
				//WYŚWIETLANIE DANYCH ODNOŚNIE WYSTĘPOWANIA TRANZYCJI W KLASTRZE:
				if(trans.drawGraphBoxT.isColorChanged() && trans.drawGraphBoxT.getNumericalValueVisibility()) {
					String clNumber = formatD(trans.drawGraphBoxT.getNumericalValueDOUBLE());

					int posX = nodeBounds.x + nodeBounds.width - (g.getFontMetrics().stringWidth(clNumber) / 2);
					int posY = nodeBounds.y - 1;// + (nodeBounds.height / 2) + 5;
					Font old = g.getFont();
					Color oldC = g.getColor();
					
					g.setFont(new Font("TimesRoman", Font.BOLD, 14));
					g.setColor(Color.black);
					g.drawString(clNumber, posX-5+trans.drawGraphBoxT.valueXoff, posY+trans.drawGraphBoxT.valueYoff);
					
					g.setFont(old);
					g.setColor(oldC);
				}
				
				if(trans.isKnockedOut()) { //chodzi tu o knockout symulacyjny - błyskawica
					try {
						BufferedImage img = ImageIO.read(Objects.requireNonNull(ElementDraw.class.getResource("/icons/offlineTransition2.png")));
						g.drawImage(img, null, nodeBounds.x-(trans.getRadius()+2), nodeBounds.y-(trans.getRadius()+2));
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00324exception")+"\n"+ex.getMessage(), "error", true);
					}
				}
				
				if(trans.isInvisible()) { //chodzi o knockout t-inwariantów, przekreślone oko
					try {
						BufferedImage img = ImageIO.read(Objects.requireNonNull(ElementDraw.class.getResource("/icons/invisibility2.png")));
						g.drawImage(img, null, nodeBounds.x-(trans.getRadius()-10), nodeBounds.y-(trans.getRadius()-8));
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00325exception")+"\n"+ex.getMessage(), "error", true);
					}
				}
				
				//dodatkowy tekst nad tranzycją:
				if(trans.drawGraphBoxT.isShowedAddText()) {
					String txt = trans.drawGraphBoxT.returnAddText();
					
					int posX = nodeBounds.x + nodeBounds.width - (g.getFontMetrics().stringWidth(txt) / 2);
					int posY = nodeBounds.y - 1;// + (nodeBounds.height / 2) + 5;
					Font old = g.getFont();
					Color oldC = g.getColor();
					
					g.setFont(new Font("TimesRoman", Font.BOLD, 14)); 
					g.setColor(Color.BLACK);
					g.drawString(txt, posX+trans.drawGraphBoxT.txtXoff, posY+trans.drawGraphBoxT.txtYoff);
					
					g.setFont(old);
					g.setColor(oldC);
				}


				if (el.isPortalSelected() && !el.isSelected()) { //kliknięto ten portal, ale NIE TEN ElementLocation
					if(eds.snoopyMode) {
						g.setColor(EditorResources.selectionColorLevel3);
						g.fillRect(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-2, nodeBounds.height-2);
					}
					drawCrossHair(g, nodeBounds.x-(trans.getRadius()), nodeBounds.y-(trans.getRadius()), lightSky2, true);
				}

				if (trans.isPortal()) { //rysowanie wewnętrznej ramki:
					if(eds.snoopyMode) {
						g.setColor(normalColor);
						g.fillRect(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-2, nodeBounds.height-2);
					} else {
						//g.drawRect(nodeBounds.x + 3, nodeBounds.y + 3, nodeBounds.width - 6, nodeBounds.height - 6);
						//[MR2025]:
						if(eds.newPlacePortal) {
							g.setColor(Color.black);
							g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
							g.setColor(normalColor);
							g.fillRect(nodeBounds.x + 4, nodeBounds.y + 4, nodeBounds.width - 8, nodeBounds.height - 8);
						} else {
							g.setColor(Color.black);
							g.drawRect(nodeBounds.x + 3, nodeBounds.y + 3, nodeBounds.width - 6, nodeBounds.height - 6);
						}
					}
				}

				if(trans.branchColor != null){
					Color oldColor = g.getColor();
					g.setColor(trans.branchColor);
					g.drawRect(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-1, nodeBounds.height-1);
					g.setColor(oldColor);
					trans.drawGraphBoxT.setColorWithNumber(true, trans.branchColor, false, 0, true, "");
				}

				if(!trans.branchBorderColors.isEmpty()){
					int x = 0;
					int y = 0;
					for (Color c: trans.branchBorderColors) {
						g.setColor(Color.black);
						g.fillOval(nodeBounds.x+40+x, nodeBounds.y+y, 6, 6);
						g.setColor(c);
						g.fillOval(nodeBounds.x+40+x, nodeBounds.y+y, 5, 5);
						y=y+6;
						if(y==42) { //ah, yes. The Answer to the Ultimate Question of Life, the Universe, and Everything
							y=0;
							x=x+6;
						}
					}
				}

				if (eds.color || trans instanceof TransitionColored) {
					try {
						assert trans instanceof TransitionColored;
						coloredTransitionDemo(g, (TransitionColored) trans, nodeBounds);
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00326exception")+"\n"+ex.getMessage(), "error", true);
					}
				}
			}
		} else if(node instanceof Place) { //rysowanie miejsca
			Place place = (Place)node;
			Color portalColor = Color.WHITE;
			//Color portalSelColor = EditorResources.selectionColorLevel3;
            //Color subNetColor = EditorResources.glowMTCTransitonColorLevel3;
			Color normalColor = Color.WHITE;

			if(eds.nonDefColors) {
				normalColor = placeDefColor;
				portalColor = placeDefColor;
			}
			if(eds.snoopyMode) {
				if(!eds.nonDefColors) {
					portalColor = Color.LIGHT_GRAY;
				} else {
					if(portalColor.equals(Color.WHITE))
						portalColor = Color.LIGHT_GRAY;
				}
			}
			
			for (ElementLocation el : node.getNodeLocations(sheetId)) {
				Rectangle nodeBounds = new Rectangle(el.getPosition().x - place.getRadius(), el.getPosition().y - place.getRadius(),
						place.getRadius() * 2, place.getRadius() * 2);

				if(eds.view3d) {
					Color backup = g.getColor();
					g.setColor(Color.DARK_GRAY);
					g.fillOval(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width+1, nodeBounds.height+1);
					g.fillOval(nodeBounds.x+2, nodeBounds.y+2, nodeBounds.width+1, nodeBounds.height+1);
					g.setColor(normalColor); //kolor
					g.fillOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					g.setColor(backup);
				}

				if (place.isGlowed_Sub()) { //jeśli ma się świecić jako podsieć
					g.setColor(EditorResources.glowMTCTransitonColorLevel1);
					g.setStroke(EditorResources.glowStrokeLevel1);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.glowMTCTransitonColorLevel2);
					g.setStroke(EditorResources.glowStrokeLevel2);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.glowMTCTransitonColorLevel3);
					g.setStroke(EditorResources.glowStrokeLevel3);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				}

				if (el.isSelected() && !el.isPortalSelected()) { //dla miejsca ale nie portalu:
					//lekka błękitna poświata wokół:
					g.setColor(EditorResources.selectionColorLevel1);
					g.setStroke(EditorResources.glowStrokeLevel1);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.selectionColorLevel2);
					g.setStroke(EditorResources.glowStrokeLevel2);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.selectionColorLevel3);
					g.setStroke(EditorResources.glowStrokeLevel3);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					try {
						drawCrossHair(g, nodeBounds.x-(place.getRadius()-6), nodeBounds.y-(place.getRadius()-6), lightSky, false);
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00327exception")+"\n"+ex.getMessage(), "error", true);
					}
				} else if (el.isPortalSelected()) { //jeżeli kliknięto portal, ale nie ten ElementLocation
					//błękitna poświata:
					g.setColor(EditorResources.selectionColorLevel1);
					g.setStroke(EditorResources.glowStrokeLevel1);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.selectionColorLevel2);
					g.setStroke(EditorResources.glowStrokeLevel2);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

					g.setColor(EditorResources.selectionColorLevel3);
					g.setStroke(EditorResources.glowStrokeLevel3);
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				}


				// *************** blok wypełniania okręgu miejsca: ***************
				if (place.isGlowed_Sub()){
					g.setColor(EditorResources.glowMTCTransitonColorLevel3); //subnet color
				} else if (el.isSelected()){
					g.setColor(EditorResources.selectionColorLevel3);
				} else {
					g.setColor(normalColor);
				}
				g.fillOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

				if(!eds.nonDefColors) {
					Color backup = g.getColor(); // te 4 linie: lekki trojwymiar, ladniejsza
					g.setColor(Color.white); //najpierw na biało ZARYSUJ łuk wewnątrz:
					g.fillOval(nodeBounds.x+3, nodeBounds.y+3, nodeBounds.width-3, nodeBounds.height-3);
					g.setColor(backup); //przywróc kolor ustawiony wyżej i zamaluj głównym kolorem:
					g.fillOval(nodeBounds.x+3, nodeBounds.y+3, nodeBounds.width-3, nodeBounds.height-3);
				}
				// *************** koniec bloku wypełniania okręgu miejsca: ***************

				//rysowanie zewnętrznej ramki:
				g.setColor(Color.BLACK);
				g.setStroke(new BasicStroke(1.5F));
				g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);


				//w czasie sumulacji miejsca mogą zmieniać kolory:
				if(eds.crazyColors && !(place instanceof PlaceXTPN)) {
					g.setColor(getColor(place.getTokensNumber()));
					g.fillOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
					g.setColor(Color.DARK_GRAY);
					g.setStroke(new BasicStroke(1.5F));
					g.drawOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				}

				if(place.isInvisible()) {
					try {
						//BufferedImage img = ImageIO.read(ElementDraw.class.getResource("/icons/invisibility.png"));
						BufferedImage img = ImageIO.read(Objects.requireNonNull(ElementDraw.class.getResource("/icons/invisibility2.png")));
						g.drawImage(img, null, nodeBounds.x-(place.getRadius()-15), nodeBounds.y-(place.getRadius()-13));
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00328exception")+"\n"+ex.getMessage(), "error", true);
					}
				}

				// _XTPN symbol
				if(place instanceof PlaceXTPN ) { //miejsce XTPN
					//klepsydra:
					if( ((PlaceXTPN)place).isGammaModeActive() ) {
						g.setColor(lightGray);
						int[] xpoints = {nodeBounds.x+10, nodeBounds.x+27, nodeBounds.x+19};
						int[] ypoints = {nodeBounds.y+9, nodeBounds.y+9, nodeBounds.y+18};
						Polygon p = new Polygon(xpoints, ypoints, 3);
						g.fillPolygon(p);
						int[] xpoints2 = {nodeBounds.x+10, nodeBounds.x+27, nodeBounds.x+19};
						int[] ypoints2 = {nodeBounds.y+28, nodeBounds.y+28, nodeBounds.y+19};
						p = new Polygon(xpoints2, ypoints2, 3);
						g.fillPolygon(p);

						g.setColor(Color.GRAY);
						g.drawLine(nodeBounds.x + 9, nodeBounds.y + 9, nodeBounds.x + 28, nodeBounds.y + 9);
						g.drawLine(nodeBounds.x + 9, nodeBounds.y + 28, nodeBounds.x + 28, nodeBounds.y + 28);
						g.drawLine(nodeBounds.x + 10, nodeBounds.y + 10, nodeBounds.x + 27, nodeBounds.y + 27);
						g.drawLine(nodeBounds.x + 10, nodeBounds.y + 27, nodeBounds.x + 27, nodeBounds.y + 10);

					} else {
						g.setColor(Color.LIGHT_GRAY);
						//[MR 2026.03.09] usunięcie klepsydry
						//g.drawLine(nodeBounds.x + 10, nodeBounds.y + 10, nodeBounds.x + 27, nodeBounds.y + 10);
						//g.drawLine(nodeBounds.x + 10, nodeBounds.y + 27, nodeBounds.x + 27, nodeBounds.y + 27);
						//g.drawLine(nodeBounds.x + 11, nodeBounds.y + 11, nodeBounds.x + 26, nodeBounds.y + 26);
						//g.drawLine(nodeBounds.x + 11, nodeBounds.y + 26, nodeBounds.x + 26, nodeBounds.y + 11);
					}
					g.setColor(Color.black);

					g.setFont(new Font("TimesRoman", Font.PLAIN, 7));
				}

				if(place.qSimBoxP.qSimDrawed && el.qSimDrawed) {
					if(place.qSimBoxP.qSimTokens == 0) {
						g.setColor(place.qSimBoxP.qSimOvalColor);
						g.setStroke(new BasicStroke(2.5F));
						int os = place.qSimBoxP.qSimOvalSize;
						g.drawOval(nodeBounds.x-os, nodeBounds.y-os, nodeBounds.width +(2*os), nodeBounds.height +(2*os));
						g.drawOval(nodeBounds.x-(os+1), nodeBounds.y-(os+1), nodeBounds.width +(2*os+2), nodeBounds.height +(2*os+2));
					} else {
						if(place.qSimBoxP.qSimDrawStats) {
							g.setStroke(new BasicStroke(1F));

							g.setColor(place.qSimBoxP.qSimFillColor);
							g.fillRect(nodeBounds.x+35, nodeBounds.y-25, 10, nodeBounds.height);
							
							g.setColor(Color.WHITE);
							g.fillRect(nodeBounds.x+35, nodeBounds.y-25, 10, nodeBounds.height-(place.qSimBoxP.qSimFillValue-2));
							
							g.setColor(Color.BLACK);
							g.drawRect(nodeBounds.x+35, nodeBounds.y-25, 10, nodeBounds.height);
						}
					}
				}
				
				// KOLOROWANKI
				if(place.drawGraphBoxP.isColorChanged() ) {
					Color oldColor = g.getColor();
					g.setColor(place.drawGraphBoxP.getPlaceNewColor());
					g.fillOval(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-1, nodeBounds.height-1);
					g.setColor(oldColor);
				}
				
				if(place.drawGraphBoxP.getNumericalValueVisibility()) {
					String clNumber = formatD(place.drawGraphBoxP.getNumericalValueDOUBLE());
					int posX = nodeBounds.x + nodeBounds.width - (g.getFontMetrics().stringWidth(clNumber) / 2);
					int posY = nodeBounds.y - 1;// + (nodeBounds.height / 2) + 5;
					Font old = g.getFont();
					Color oldC = g.getColor();
					g.setFont(new Font("TimesRoman", Font.BOLD, 14)); 
					g.setColor(Color.black);
					g.drawString(clNumber, posX-5+place.drawGraphBoxP.valueXoff, posY+place.drawGraphBoxP.valueYoff);
					g.setFont(old);
					g.setColor(oldC);
				}

				//dodatkowy tekst nad miejscem
				if(place.drawGraphBoxP.showAddText()) {
					String txt = place.drawGraphBoxP.returnAddText();
					int posX = nodeBounds.x + nodeBounds.width - (g.getFontMetrics().stringWidth(txt) / 2);
					int posY = nodeBounds.y - 1;// + (nodeBounds.height / 2) + 5;
					Font old = g.getFont();
					Color oldC = g.getColor();
					g.setFont(new Font("TimesRoman", Font.BOLD, 14)); 
					g.setColor(Color.BLACK);
					g.drawString(txt, posX+place.drawGraphBoxP.txtXoff, posY+place.drawGraphBoxP.txtYoff);
					g.setFont(old);
					g.setColor(oldC);
				}

				if (el.isPortalSelected() && !el.isSelected()) { //kliknięto portal, ale NIE TEN ElementLocation
					if(eds.snoopyMode) { //portal selected color
						g.setColor(EditorResources.selectionColorLevel3);
						g.fillOval(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-2, nodeBounds.height-2);
					}
					drawCrossHair(g, nodeBounds.x-(place.getRadius()-6), nodeBounds.y-(place.getRadius()-6), lightSky2, true);
				}

				//rysowanie wewnętrznej ramki:
				if (place.isPortal()) {
					if(eds.snoopyMode) {
						g.setColor(portalColor);
						g.fillOval(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-2, nodeBounds.height-2);
					} else {
						//g.setColor(Color.BLACK);
						g.drawOval(nodeBounds.x + 3, nodeBounds.y + 3, nodeBounds.width - 6, nodeBounds.height - 6);
						//[MR2025]:
						if(eds.newPlacePortal) {
							g.setColor(Color.black);
							g.fillOval(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
							g.setColor(Color.white);
							g.fillOval(nodeBounds.x + 4, nodeBounds.y + 4, nodeBounds.width - 8, nodeBounds.height - 8);
							
							/*g.setColor(stargate1);
							g.fillOval(nodeBounds.x + 4, nodeBounds.y + 4, nodeBounds.width - 7, nodeBounds.height - 7);
							g.setColor(stargate2);
							g.fillOval(nodeBounds.x + 6, nodeBounds.y + 6, nodeBounds.width - 11, nodeBounds.height - 11);
							g.setColor(stargate3);
							g.fillOval(nodeBounds.x + 8, nodeBounds.y + 8, nodeBounds.width - 15, nodeBounds.height - 15);
							g.setColor(stargate4);
							g.fillOval(nodeBounds.x + 9, nodeBounds.y + 9, nodeBounds.width - 17, nodeBounds.height - 17);
							g.setColor(stargate5);
							g.fillOval(nodeBounds.x + 10, nodeBounds.y + 10, nodeBounds.width - 19, nodeBounds.height - 19);
							g.setColor(stargate6);
							g.fillOval(nodeBounds.x + 11, nodeBounds.y + 11, nodeBounds.width - 21, nodeBounds.height - 21);
							*/
						} else {
							g.setColor(Color.white);
							g.fillOval(nodeBounds.x + 4, nodeBounds.y + 4, nodeBounds.width - 8, nodeBounds.height - 8);
						}
					}
				}

				//TOKENY TUTAJ!
				drawTokens(g, place, nodeBounds);

				if(place.branchColor != null){
					Color oldColor = g.getColor();
					g.setColor(place.branchColor);
					g.fillOval(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width-1, nodeBounds.height-1);
					g.setColor(oldColor);
				}

				if(!place.branchBorderColors.isEmpty()){
					int x = 0;
					int y = 0;
					for (Color c: place.branchBorderColors) {
						g.setColor(Color.black);
						g.fillOval(nodeBounds.x+40+x, nodeBounds.y+y, 6, 6);
						g.setColor(c);
						g.fillOval(nodeBounds.x+40+x, nodeBounds.y+y, 5, 5);
						y=y+6;
						if(y==42) //ah, yes. The Answer to the Ultimate Question of Life, the Universe, and Everything
						{
							y=0;
							x=x+6;
						}
					}
				}

				if (eds.color || place instanceof PlaceColored) {
					try {
                        assert place instanceof PlaceColored;
                        coloredPlaceDemo(g, (PlaceColored) place, nodeBounds);
					} catch (Exception ex) {
						overlord.log(lang.getText("LOGentry00329exception")+"\n"+ex.getMessage(), "error", true);
					}
				}
			}
		} else if(node instanceof MetaNode) { //TODO: znacznik meta
			MetaNode metanode = (MetaNode)node;
			for (ElementLocation el : metanode.getNodeLocations(sheetId)) {
				int radius = metanode.getRadius();
				//radius = 30;
				Rectangle nodeBounds = new Rectangle(el.getPosition().x - radius, el.getPosition().y - radius, radius * 2, radius * 2);
				
				g.setColor(new Color(224,224,224));
				g.setColor(Color.DARK_GRAY);
				g.setStroke(new BasicStroke(1.5F));

				g.drawRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);
				g.drawRect(nodeBounds.x+1, nodeBounds.y+1, nodeBounds.width, nodeBounds.height);
				g.drawRect(nodeBounds.x+2, nodeBounds.y+2, nodeBounds.width, nodeBounds.height);
				g.setColor(Color.LIGHT_GRAY);
				g.fillRect(nodeBounds.x, nodeBounds.y, nodeBounds.width, nodeBounds.height);

				if(((MetaNode)node).getMetaType() == MetaType.SUBNETTRANS) {
					g.setStroke(new BasicStroke(2F));
					g.setColor(Color.RED);
					g.drawLine(nodeBounds.x + 7, nodeBounds.y + 7, nodeBounds.x + 23, nodeBounds.y + 7);
					g.drawLine(nodeBounds.x + 7, nodeBounds.y + 23, nodeBounds.x + 23, nodeBounds.y + 23);
					g.drawLine(nodeBounds.x + 7, nodeBounds.y + 7, nodeBounds.x + 7, nodeBounds.y + 23);
					g.drawLine(nodeBounds.x + 23, nodeBounds.y + 7, nodeBounds.x + 23, nodeBounds.y + 23);
				} else if(((MetaNode)node).getMetaType() == MetaType.SUBNETPLACE) {
					g.setStroke(new BasicStroke(2F));
					g.setColor(Color.RED);
					g.drawOval(nodeBounds.x + 6, nodeBounds.y + 6, 18, 18);
				} else if(((MetaNode)node).getMetaType() == MetaType.SUBNET) {
					g.setStroke(new BasicStroke(2F));
					g.setColor(Color.RED);
					g.drawOval(nodeBounds.x + 6, nodeBounds.y + 6, 18, 18);
					
					g.drawLine(nodeBounds.x + 10, nodeBounds.y + 10, nodeBounds.x + 20, nodeBounds.y + 10);
					g.drawLine(nodeBounds.x + 10, nodeBounds.y + 20, nodeBounds.x + 20, nodeBounds.y + 20);
					g.drawLine(nodeBounds.x + 10, nodeBounds.y + 10, nodeBounds.x + 10, nodeBounds.y + 20);
					g.drawLine(nodeBounds.x + 20, nodeBounds.y + 10, nodeBounds.x + 20, nodeBounds.y + 20);
				}
				
				g.setColor(Color.black);
				g.setFont(new Font("TimesRoman", Font.PLAIN, 7));
				g.setColor(EditorResources.glowTransitonTextColor);

			}
		}
		return g;
	}

	/**
	 * Rysowanie klepsydr (na końcu) oraz zabawa z wyświetlaniem danych dla tranzycji TPN / DPN
	 * @param g <b>Graphics2D</b>
	 * @param trans <b>Transition</b>
	 * @param nodeBounds <b>Rectangle</b>
	 */
	private static void timeTransitionsSpecialFeatures(Graphics2D g, Transition trans, Rectangle nodeBounds) {
		if(trans.getTransType() == TransitionType.TPN) {
			int dpnTextOffset = -5;
			if(trans.timeExtension.isTPN()) {
				dpnTextOffset = -15;
				g.setColor(Color.black);
				g.setFont(f_plain);
				String eft = String.valueOf( trans.timeExtension.getEFT() );
				g.drawString(eft, nodeBounds.x+35, nodeBounds.y + 8);

				String lft = String.valueOf( trans.timeExtension.getLFT() );
				g.drawString(lft, nodeBounds.x +35, nodeBounds.y + 28);

				int intTimer = (int) trans.timeExtension.getTPNtimer();
				int intFireTime = (int) trans.timeExtension.getTPNtimerLimit();
				String timeInfo = intTimer+"  /  "+intFireTime;

				if(!trans.isActive())
					timeInfo = "# / #";

				int offset = -9;
				if(timeInfo.length() < 7)
					offset = 4;
				else if(timeInfo.length() < 9)
					offset = 1;
				else if(timeInfo.length() < 10)
					offset = -3;
				else if(timeInfo.length() < 11)
					offset = -5;
				else if(timeInfo.length() < 12)
					offset = -7;

				g.drawString(timeInfo, nodeBounds.x + offset, nodeBounds.y - 4);
			}
			//może być RÓWNOCZEŚNIE DPN:
			if(trans.timeExtension.isDPN()) {
				String dur = String.valueOf( trans.timeExtension.getDPNduration() );
				if(trans.timeExtension.getDPNtimer() >= 0) {
					dur = trans.timeExtension.getDPNtimer() + " / "+dur;
				} else {
					dur = " # / "+dur;
				}
				dur = "("+dur+")";
				int offset;
				//if(dur.length() < 7)
				//	offset = 2;
				//else
				if(dur.length() < 9)
					offset = -1;
				else if(dur.length() < 10)
					offset = -3;
				else if(dur.length() < 11)
					offset = -7;
				else if(dur.length() < 12)
					offset = -10;
				else
					offset = -13;

				g.setFont(f_bold);
				g.setColor(Color.red);
				g.drawString(dur, nodeBounds.x +offset, nodeBounds.y + dpnTextOffset);
				g.setColor(Color.black);
				g.setFont(f_plain);
			}

			//klepsydra:
			g.setColor(Color.LIGHT_GRAY);
			g.drawLine(nodeBounds.x + 8, nodeBounds.y + 7, nodeBounds.x + 22, nodeBounds.y + 7);
			g.drawLine(nodeBounds.x + 8, nodeBounds.y + 23, nodeBounds.x + 22, nodeBounds.y + 23);
			g.drawLine(nodeBounds.x + 9, nodeBounds.y + 8, nodeBounds.x + 21, nodeBounds.y + 22);
			g.drawLine(nodeBounds.x + 9, nodeBounds.y + 22, nodeBounds.x + 21, nodeBounds.y + 8);
			g.setColor(Color.black);
			g.setFont(new Font("TimesRoman", Font.PLAIN, 7));
		} else if( trans instanceof TransitionXTPN ) {
			//klepsydra:
			g.setColor(Color.DARK_GRAY);
			g.drawLine(nodeBounds.x + 8, nodeBounds.y + 7, nodeBounds.x + 22, nodeBounds.y + 7);
			g.drawLine(nodeBounds.x + 8, nodeBounds.y + 23, nodeBounds.x + 22, nodeBounds.y + 23);
			g.drawLine(nodeBounds.x + 9, nodeBounds.y + 8, nodeBounds.x + 21, nodeBounds.y + 22);
			g.drawLine(nodeBounds.x + 9, nodeBounds.y + 22, nodeBounds.x + 21, nodeBounds.y + 8);
			g.setColor(Color.black);
			g.setFont(new Font("TimesRoman", Font.PLAIN, 7));
		}
	}

	/**
	 * Główna metoda statyczna odpowiedzialna za rysowanie łuku sieci.
	 * @param arc (<b>Arc</b>) obiekt łuku.
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 * @param sheetId (<b>int</b>) numer arkusza.
	 * @param zoom (<b>int</b>) zoom.
	 * @param eds (<b>ElementDrawSettings</b>) ustawienia rysowania.
	 * @return (<b>Graphics2D</b>) obiekt rysujący.
	 */
	@SuppressWarnings("UnusedReturnValue")
	public static Graphics2D drawArc(Arc arc, Graphics2D g, int sheetId, int zoom, ElementDrawSettings eds) {
		if (arc.getLocationSheetId() != sheetId)
			return g;

		boolean prodSim = arc.arcXTPNbox.getXTPNprodStatus();
		boolean actSim = arc.arcXTPNbox.getXTPNactStatus();

		Stroke sizeStroke = g.getStroke();
		ArrayList<Point> breakPoints = arc.accessBreaks();
		if (arc.getPairedArc() != null && !arc.isMainArcOfPair()) {
			// Drugi grot ma stykać się z tą samą łamaną, także po edycji punktów.
			breakPoints = new ArrayList<>(arc.getPairedArc().accessBreaks());
			java.util.Collections.reverse(breakPoints);
		}
		int breaks = breakPoints.size();

		Point startP = new Point(arc.getStartLocation().getPosition());
		Point endP = new Point();
		int endRadius = 0;
		if (arc.getEndLocation() == null) {
			endP = arc.getTempEndPoint();
		} else {
			endP = (Point)arc.getEndLocation().getPosition().clone();
			endRadius = arc.getEndLocation().getParentNode().getRadius();// * zoom / 100;
		}

		int distX = Tools.absolute(startP.x - endP.x);
		int distY = Tools.absolute(startP.y - endP.y);

		if(distX == distY) {
			startP.setLocation(startP.x+1, startP.y); //yes, this magic is essential
		}

		int incFactorM = 0;
		int incFactorRadius = 0;
		if(arc.arcQSimBox.qSimForcedArc) {
			incFactorM = 6;
			incFactorRadius = 15;
		}

		Point tmpStart = (Point)startP.clone();
		if(breaks>0) {
			tmpStart = breakPoints.get(breaks-1);
		}

		double alfa = endP.x - tmpStart.x + endP.y - tmpStart.y == 0 ? 0 : Math.atan(((double) endP.y - (double) tmpStart.y) / ((double) endP.x - (double) tmpStart.x));
		double alfaCos = Math.cos(alfa);
		double alfaSin = Math.sin(alfa);
		//double sign = endP.x < arc.getStartLocation().getPosition().x ? 1 : -1;
		double sign = endP.x < tmpStart.x ? 1 : -1;
		double M = 4 + incFactorM;
		double xp = endP.x + endRadius * alfaCos * sign;
		double yp = endP.y + endRadius * alfaSin * sign;
		double xl = endP.x + (endRadius + 10 + incFactorRadius) * alfaCos * sign + M * alfaSin;
		double yl = endP.y + (endRadius + 10 + incFactorRadius) * alfaSin * sign - M * alfaCos;
		double xk = endP.x + (endRadius + 10 + incFactorRadius) * alfaCos * sign - M * alfaSin;
		double yk = endP.y + (endRadius + 10 + incFactorRadius) * alfaSin * sign + M * alfaCos;

		if (arc.getSelected()) {
			g.setColor(EditorResources.selectionColorLevel3);
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(startP.x, startP.y, endP.x, endP.y);
			g.drawPolygon(new int[] { (int) xp, (int) xl, (int) xk },
					new int[] { (int) yp, (int) yl, (int) yk }, 3);
		}

		if (arc.isGlowed_Sub() && breaks == 0) {
			g.setColor(EditorResources.glowMTCTransitonColorLevel3);
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(startP.x, startP.y, endP.x, endP.y);
			g.drawPolygon(new int[] { (int) xp, (int) xl, (int) xk },
					new int[] { (int) yp, (int) yl, (int) yk }, 3);
		}

		g.setStroke(new BasicStroke(1.0f));
		if (arc.getIsCorect()) {
			if(arc.getArcType() == TypeOfArc.COLOR) {
				g.setStroke(new BasicStroke(2.0f));
				g.setColor(Color.blue);
			} else
				g.setColor(Color.darkGray);
		} else
			g.setColor(new Color(176, 23, 31));

		//NIE-KLIKNIĘTY ŁUK
		if (arc.getPairedArc() == null || arc.isMainArcOfPair()) {
			//czyli nie rysuje kreski tylko wtedy, jeśli to podrzędny łuk w ramach read-arc - żeby nie dublować
			if(arc.getArcType() == TypeOfArc.META_ARC) {
				g.setColor( new Color(30, 144, 255, 150));
				Stroke backup = g.getStroke();
				g.setStroke(new BasicStroke(4));
				g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
				g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
				g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
				g.setStroke(backup);
			} else {
				//int sizeS = Integer.parseInt(overlord.getSettingsManager().getValue("editorGraphArcLineSize"));
				if(arc.arcXTPNbox.isXTPN() || arc.arcXTPNbox.isXTPNinhibitor()) {
					g.setStroke(new BasicStroke(2));
				} else {
					g.setStroke(new BasicStroke(eds.arcSize));
				}

				if(breaks > 0) {
					drawBreaks(g, arc, startP, (int) xp, (int) yp, breakPoints, breaks, eds);
				} else {
					if(!arc.arcDecoBox.layers.isEmpty()) {
						int move=0;
						for (Color color : arc.arcDecoBox.layers) {
							g.setColor(Color.black);
							Stroke backup = g.getStroke();
							g.setStroke(new BasicStroke(3));
							g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
							g.setColor(color);
							g.setStroke(new BasicStroke(2));
							g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
							g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
							g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
							g.setStroke(backup);
							move=move+3;
						}
						//arc.layers.clear();
					} else {
						if(arc.arcXTPNbox.isXTPN()) {
							if (actSim) {
								g.setColor(activationXTPNcolor);
							} else if (prodSim) {
								g.setColor(productionXTPNcolor);
							} else {
								g.setStroke(new BasicStroke(eds.arcSize));
								g.setColor(arcNeutralXTPNcolor);
							}
						} else if (arc.arcXTPNbox.isXTPNinhibitor()) {
							g.setColor(inhibitorXTPNcolor);
						}

						g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
					}
				}
			}
		} else {
			if(arc.arcXTPNbox.isXTPN() || arc.arcXTPNbox.isXTPNinhibitor()) { //łuki XTPN mają grubszą kreskę
				g.setStroke(new BasicStroke(2));
			} else {
				g.setStroke(new BasicStroke(eds.arcSize));
			}

			if(breaks > 0) {
				drawBreaks(g, arc, startP, (int) xp, (int) yp, breakPoints, breaks, eds);
			} else {
				if(!arc.arcDecoBox.layers.isEmpty()) {
					int move=0;
					for (Color color : arc.arcDecoBox.layers) {
						g.setColor(Color.black);
						Stroke backup = g.getStroke();
						g.setStroke(new BasicStroke(3));
						g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
						g.setColor(color);
						g.setStroke(new BasicStroke(2));
						g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
						g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
						g.drawLine(startP.x+move, startP.y+move, (int) xp+move, (int) yp+move);
						g.setStroke(backup);
						move=move+3;
					}
					//arc.layers.clear();
				} else {
					if(arc.arcXTPNbox.isXTPN()) {
						if(actSim) { //jeśli łuk jest z miejsca, które podtrzymuje aktywność tranzycji:
							g.setColor(activationXTPNcolor);
						} else if(prodSim) { //jeśli łuk jest z tranzycji, która po nim coś wyprodukuje
							g.setColor(productionXTPNcolor);
						}
					} else if(arc.arcXTPNbox.isXTPNinhibitor()) {
						g.setColor(inhibitorXTPNcolor);
					}

					g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
				}
			}
		}

		if(arc.arcDecoBox.isColorChanged() && breaks == 0) {
			Color oldColor = g.getColor();
			g.setColor(arc.arcDecoBox.getArcNewColor());
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(startP.x, startP.y, endP.x, endP.y);
			g.drawPolygon(new int[] { (int) xp, (int) xl, (int) xk },
					new int[] { (int) yp, (int) yl, (int) yk }, 3);
			g.setColor(oldColor);
		}

		if(arc.arcQSimBox.qSimForcedArc && breaks == 0) {
			g.setColor(arc.arcQSimBox.qSimForcedColor);
			g.setStroke(new BasicStroke(4));
			g.drawLine(startP.x, startP.y, (int) xp, (int) yp);
			
			alfa = endP.x - startP.x + endP.y - startP.y == 0 ? 0 : Math.atan(((double) endP.y - (double) startP.y) / ((double) endP.x - (double) startP.x));
			alfaCos = Math.cos(alfa);
			alfaSin = Math.sin(alfa);
			//double sign = endP.x < arc.getStartLocation().getPosition().x ? 1 : -1;
			sign = endP.x < startP.x ? 1 : -1;
			M = 4 + incFactorM;
			xp = endP.x + endRadius * alfaCos * sign;
			yp = endP.y + endRadius * alfaSin * sign;
			xl = endP.x + (endRadius + 10 + incFactorRadius) * alfaCos * sign + M * alfaSin;
			yl = endP.y + (endRadius + 10 + incFactorRadius) * alfaSin * sign - M * alfaCos;
			xk = endP.x + (endRadius + 10 + incFactorRadius) * alfaCos * sign - M * alfaSin;
			yk = endP.y + (endRadius + 10 + incFactorRadius) * alfaSin * sign + M * alfaCos;
		}

		//STRZAŁKI
		//int leftRight = 0; //im wieksze, tym bardziej w prawo
		//int upDown = 0; //im większa, tym mocniej w dół
		g.setStroke(sizeStroke);
		
		if(arc.getArcType() == TypeOfArc.NORMAL || arc.getArcType() == TypeOfArc.READARC ) {
			if(arc.arcXTPNbox.isXTPN()) {
				M += 2;
				if(actSim) {
					g.setColor(activationXTPNcolor);
				} else if(prodSim) {
					g.setColor(productionXTPNcolor);
				} else {
					g.setStroke(new BasicStroke(eds.arcSize));
					g.setColor(arcNeutralXTPNcolor);
				}

				xl = endP.x + (endRadius + 20) * alfaCos * sign + M * alfaSin;
				yl = endP.y + (endRadius + 20) * alfaSin * sign - M * alfaCos;
				xk = endP.x + (endRadius + 20) * alfaCos * sign - M * alfaSin;
				yk = endP.y + (endRadius + 20) * alfaSin * sign + M * alfaCos;

				g.fillPolygon(new int[] { (int) xp, (int) xl, (int) xk },
						new int[] { (int) yp, (int) yl, (int) yk }, 3);
			} else {
				g.fillPolygon(new int[] { (int) xp, (int) xl, (int) xk },
						new int[] { (int) yp, (int) yl, (int) yk }, 3);
			}
		} else if(arc.getArcType() == TypeOfArc.COLOR ) {
			g.fillPolygon(new int[] { (int) xp, (int) xl, (int) xk }, 
					new int[] { (int) yp, (int) yl, (int) yk }, 3);
		} else if (arc.getArcType() == TypeOfArc.INHIBITOR) {
			if(arc.arcXTPNbox.isXTPNinhibitor()) {
				g.setColor(inhibitorXTPNcolor);
				g.setStroke(new BasicStroke(2));
			}

			int xPos = (int) ((xl + xk)/2);
	    	int yPos = (int) ((yl + yk)/2);
			
			
			/*
			jeżeli alfaSin = 1 lub -1 a w tym samym czasie alfaCos = 0, lub
			jeżeli alfaCos = 1 lub -1 a w tym samym czasie alfaSin = 1, wtedy piiii = 3.14
			jednak im bardziej wskazują te dwie zmienne (alfaSin i alfaCos) na kąt 45% (bo opisane
			wyżej to kąty proste: 0, 90, 180 i 270 stopni), tym bardziej wartość piiii będzie rosnąc
			do wartości 5.
			 */	
			double piiii = 3.14;
			
			if(!((alfaSin > -0.45 && alfaSin < 0.45) || (alfaCos > 0 && alfaCos < 0.45)) ) {
				double angle = Math.abs(alfaSin) + Math.abs(alfaCos);
				piiii = 3.14 + (12.52) * (angle / 2);
			}
	
			int xT = (int) ((xPos - xp)/piiii);
			int yT = (int) ((yPos - yp)/piiii);
	    	
	    	if(arc.arcQSimBox.qSimForcedArc) {
				g.setColor(arc.arcQSimBox.qSimForcedColor);
				g.setStroke(new BasicStroke(4));
				g.drawOval(xPos-6-xT, yPos-6-yT, 12, 12);
	    	} else {
				//wypełnij na biało:
				g.setColor(graphPanelColor);
				g.fillOval(xPos-6-xT, yPos-6-yT, 12, 12);
				g.setColor(Color.black);
	    		g.drawOval(xPos-6-xT, yPos-6-yT, 12, 12);
	    	}

			//g.drawString("AlfaS: " +alfaSin + " AlfaCos: "+alfaCos+" Alfa: "+alfa , 200, 100);
			
		} else if (arc.getArcType() == TypeOfArc.RESET) {
			g.fillPolygon(new int[] { (int) xp, (int) xl, (int) xk }, 
					new int[] { (int) yp, (int) yl, (int) yk }, 3);
			
			xl = endP.x + (endRadius + 30) * alfaCos * sign + M * alfaSin;
			yl = endP.y + (endRadius + 30) * alfaSin * sign - M * alfaCos;
			xk = endP.x + (endRadius + 30) * alfaCos * sign - M * alfaSin;
			yk = endP.y + (endRadius + 30) * alfaSin * sign + M * alfaCos;
			double newxp = endP.x - (endRadius-45) * alfaCos * sign;
			double newyp = endP.y - (endRadius-45) * alfaSin * sign;

			g.fillPolygon(new int[] { (int) newxp, (int) xl, (int) xk }, 
					new int[] { (int) newyp, (int) yl, (int) yk }, 3);
		} else if (arc.getArcType() == TypeOfArc.EQUAL) {
			int xPos = (int) ((xl + xk)/2);
			int yPos = (int) ((yl + yk)/2);
			int xT = (int) ((xPos - xp)/3.14);
			int yT = (int) ((yPos - yp)/3.14);

			g.fillOval(xPos-4-xT, yPos-4-yT, 8, 8);

			xT = (int) ((xPos - xp));
			yT = (int) ((yPos - yp));

			g.fillOval(xPos-4+xT, yPos-4+yT, 8, 8);
		} else if (arc.getArcType() == TypeOfArc.META_ARC) {
			double Mmeta = 6;
			double xpmeta = endP.x + (endRadius-10) * alfaCos * sign;
			double ypmeta = endP.y + (endRadius-10) * alfaSin * sign;
			double xlmeta = endP.x + (endRadius + 13) * alfaCos * sign + Mmeta * alfaSin;
			double ylmeta = endP.y + (endRadius + 13) * alfaSin * sign - Mmeta * alfaCos;
			double xkmeta = endP.x + (endRadius + 13) * alfaCos * sign - Mmeta * alfaSin;
			double ykmeta = endP.y + (endRadius + 13) * alfaSin * sign + Mmeta * alfaCos;
			
			g.setColor( new Color(30, 144, 255, 250));
			g.fillPolygon(new int[] { (int) xpmeta, (int) xlmeta, (int) xkmeta }, 
					new int[] { (int) ypmeta, (int) ylmeta, (int) ykmeta }, 3);
		}
		
		
		//**********************************************
		//***********    LOKALIZACJA WAGI    ***********
		//**********************************************
		String wTxt = Integer.toString(arc.getWeight());
		if(arc.getArcType() == TypeOfArc.COLOR) {
			wTxt = arc.getColorWeight(0)+","+arc.getColorWeight(1)+","+arc.getColorWeight(2)+","+
					arc.getColorWeight(3)+","+arc.getColorWeight(4)+","+arc.getColorWeight(5);
		}
		
		Font originalFont = g.getFont();
		if (arc.isDoubleArc()) {
			String text = eds.arcLabels.direction(arc) + " " + wTxt;
			g.setFont(eds.doubleArcWeightFont);
			drawArcWeight(g, text, arc, startP, endP);
		} else if ((arc.getPairedArc() == null || arc.isMainArcOfPair())
				&& (arc.getWeight() > 1 || arc.getArcType() == TypeOfArc.COLOR)) {
			if (arc.getArcType() != TypeOfArc.COLOR) {
				g.setFont(eds.arcWeightFont);
				drawArcWeight(g, wTxt, arc, startP, endP);
			} else {
				g.setFont(new Font("Tahoma", Font.PLAIN, 18));
				if (!arc.accessBreaks().isEmpty()) {
					Point breakP = arc.accessBreaks().get(0);
					g.drawString(wTxt, breakP.x, breakP.y - 10);
				} else {
					int x_weight = (endP.x + startP.x) / 2;
					int y_weight = (endP.y + startP.y) / 2;

					//double atang = Math.atan2(p2.y-p1.y,p2.x-p1.x)*180.0/Math.PI;
					double atang = Math.toDegrees(Math.atan2(endP.y-startP.y,endP.x-startP.x));
					if(atang < 0){
						atang += 360;
					}
					if(atang == 90 || atang == 270) { //pionowo
						x_weight = x_weight + 10;
					}
					atang = atang % 90;
					if(atang < 45.0) {
						y_weight = y_weight + 5;
						x_weight = x_weight - 5;
					} else {
						y_weight = y_weight - 15;
					}

					//test długości ciągu wag:
					int aW0 = arc.getColorWeight(0);
					int aW1 = arc.getColorWeight(1);
					int aW2 = arc.getColorWeight(2);
					int aW3 = arc.getColorWeight(3);
					int aW4 = arc.getColorWeight(4);
					int aW5 = arc.getColorWeight(5);
					int defract = 0;
					if(aW0 > 0)
						defract += 7;
					if(aW1 > 0)
						defract += 7;
					if(aW2 > 0)
						defract += 7;
					if(aW3 > 0)
						defract += 7;
					if(aW4 > 0)
						defract += 7;
					if(aW5 > 0)
						defract += 7;
				
					x_weight-=defract;
					y_weight+=10;
					
					if(aW0 > 0) {
						g.setColor(cRed);
						g.drawString(""+aW0, x_weight, y_weight);
						x_weight += 11;
					}
					if(aW1 > 0) {
						g.setColor(cGreen);
						g.drawString(""+aW1, x_weight, y_weight);
						x_weight += 11;
					}
					if(aW2 > 0) {
						g.setColor(cBlue);
						g.drawString(""+aW2, x_weight, y_weight);
						x_weight += 11;
					}
					if(aW3 > 0) {
						g.setColor(cYellow);
						g.drawString(""+aW3, x_weight, y_weight);
						x_weight += 11;
					}
					if(aW4 > 0) {
						g.setColor(cGrey);
						g.drawString(""+aW4, x_weight, y_weight);
						x_weight += 11;
					}
					if(aW5 > 0) {
						g.setColor(cBlack);
						g.drawString(""+aW5, x_weight, y_weight);
						x_weight += 11;
					}
				}
			}
		}
		g.setFont(originalFont);
		return g;
	}

	private static void drawArcWeight(Graphics2D g, String text, Arc arc, Point start, Point end) {
		FontMetrics fm = g.getFontMetrics();
		int width = fm.stringWidth(text);
		boolean placeFirst = arc.isDoubleArc() && arc.getStartNode() instanceof Place;
		boolean above = placeFirst;
		int x = (start.x + end.x) / 2;
		int y = (start.y + end.y) / 2;
		List<Point> breaks = arc.accessBreaks();
		if (!breaks.isEmpty()) {
			// Wspólne załamanie obu kierunków wybieramy zawsze od strony miejsca.
			int i = arc.isDoubleArc() ? (breaks.size() - (placeFirst ? 1 : 0)) / 2 : 0;
			Point bend = breaks.get(i);
			x = bend.x;
			y = bend.y;
			if (i > 0) start = breaks.get(i - 1);
			if (i + 1 < breaks.size()) end = breaks.get(i + 1);
			if (y < Math.min(start.y, end.y) || y > Math.max(start.y, end.y)) {
				// Nad wierzchołkiem lub pod dolnym załamaniem linia nie przecina napisu.
				above = y < start.y;
				boolean shared = arc.isDoubleArc() && arc.getDoubleArcPartner().accessBreaks().contains(bend);
				x += shared ? (placeFirst ? 5 : -width - 5) : -width / 2;
			} else if (x < Math.min(start.x, end.x) || x > Math.max(start.x, end.x)) {
				x += x < start.x ? -width - 5 : 5;
			} else {
				x += arcWeightOffset(start, end, width, above);
			}
		} else {
			if (arc.isDoubleArc()) {
				List<Point> other = arc.getDoubleArcPartner().accessBreaks();
				if (!other.isEmpty() && other.get(other.size() / 2).y != y)
					above = other.get(other.size() / 2).y > y;
			}
			x += arcWeightOffset(start, end, width, above);
		}
		g.drawString(text, x, y + (above ? -fm.getDescent() - 4 : fm.getAscent() + 4));
	}

	private static int arcWeightOffset(Point start, Point end, int width, boolean above) {
		int dx = end.x - start.x, dy = end.y - start.y;
		if (Math.abs(dx) < 3) return 12;
		if (Math.abs(dy) < 3) return -width / 2;
		// Na skosie podpisy zajmują przeciwne strony linii.
		boolean descending = (dx > 0) == (dy > 0);
		return descending == above ? 5 : -width - 5;
	}

	/**
	 * Metoda rysuje łuk łamany.
	 * @param g (<b></b>Graphics2D) obiekt rysujący
	 * @param arc (<b>Arc</b>) łuk sieci.
	 * @param startP (<b>Point</b>) punkt startowy łuku.
	 * @param endPx (<b>int</b>) współrzędna x elementu docelowego łuku.
	 * @param endPy (<b>int</b>) współrzędna y elementu docelowego łuku.
	 * @param breaksVector (<b>ArrayList[Point]</b>) wektor punktów łąmiących.
	 * @param breaks (<b>int</b>) liczba punktów łamiących
	 * @param eds (<b>ElementDrawSettings</b>)
	 */
	private static void drawBreaks(Graphics2D g, Arc arc, Point startP, int endPx, int endPy, ArrayList<Point> breaksVector, int breaks, ElementDrawSettings eds) {
		if(arc.arcQSimBox.qSimForcedArc) {
			g.setColor(arc.arcQSimBox.qSimForcedColor);
			g.setStroke(new BasicStroke(4));
		}

		boolean prodSim = arc.arcXTPNbox.getXTPNprodStatus();
		boolean actSim = arc.arcXTPNbox.getXTPNactStatus();

		if(arc.arcXTPNbox.isXTPN()) {
			if(actSim) {
				g.setColor(activationXTPNcolor);
				g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
			} else if(prodSim) {
				g.setColor(productionXTPNcolor);
				g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
			} else {
				g.setStroke(new BasicStroke(eds.arcSize));
				g.setColor(arcNeutralXTPNcolor);
				g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
			}
		} else if(arc.arcXTPNbox.isXTPNinhibitor()) {
			g.setColor(inhibitorXTPNcolor);
			g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
		} else {
			g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
		}
		
		//g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);

		if(arc.arcDecoBox.isColorChanged()) {
			Color oldColor = g.getColor();
			g.setColor(arc.arcDecoBox.getArcNewColor());
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
			g.setColor(oldColor);
		}

		if( arc.isGlowed_Sub()) {
			Color oldColor = g.getColor();
			g.setColor(EditorResources.glowMTCTransitonColorLevel3);
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(startP.x, startP.y, breaksVector.get(0).x, breaksVector.get(0).y);
			g.setColor(oldColor);
		}

		if(!arc.arcDecoBox.layers.isEmpty()) {
			int move = 0;
			for (Color color : arc.arcDecoBox.layers) {
				g.setColor(Color.black);
				Stroke backup = g.getStroke();
				g.setStroke(new BasicStroke(3));
				g.drawLine(startP.x+move, startP.y+move, breaksVector.get(0).x +move, breaksVector.get(0).y +move);
				g.setColor(color);
				g.setStroke(new BasicStroke(2));
				g.drawLine(startP.x + move, startP.y + move, breaksVector.get(0).x + move, breaksVector.get(0).y + move);
				g.drawLine(startP.x + move, startP.y + move, breaksVector.get(0).x + move, breaksVector.get(0).y + move);
				g.drawLine(startP.x + move, startP.y + move, breaksVector.get(0).x + move, breaksVector.get(0).y + move);
				g.setStroke(backup);
				move = move + 3;
			}
		}

		for(int b=1; b<breaks; b++) {
			Point breakPoint = breaksVector.get(b-1);

			if(arc.arcXTPNbox.isXTPN()) {
				if(actSim) {
					g.setColor(activationXTPNcolor);
					g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
				} else if(prodSim) {
					g.setColor(productionXTPNcolor);
					g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
				} else {
					g.setStroke(new BasicStroke(eds.arcSize));
					g.setColor(arcNeutralXTPNcolor);
					g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
				}
			} else if(arc.arcXTPNbox.isXTPNinhibitor()) {
				g.setColor(inhibitorXTPNcolor);
				g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
			} else {
				g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
			}
			//g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
			g.fillOval(breakPoint.x-3, breakPoint.y-3, 6, 6);

			if(arc.arcDecoBox.isColorChanged() ) {
				Color oldColor = g.getColor();
				g.setColor(arc.arcDecoBox.getArcNewColor());
				g.setStroke(EditorResources.glowStrokeArc);
				g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
				g.setColor(oldColor);
			}
			if(arc.isGlowed_Sub() ) {
				Color oldColor = g.getColor();
				g.setColor(EditorResources.glowMTCTransitonColorLevel3);
				g.setStroke(EditorResources.glowStrokeArc);
				g.drawLine(breakPoint.x, breakPoint.y, breaksVector.get(b).x, breaksVector.get(b).y);
				g.setColor(oldColor);
			}

			int move=0;
			for (Color color : arc.arcDecoBox.layers) {
				g.setColor(Color.black);
				Stroke backup = g.getStroke();
				g.setStroke(new BasicStroke(3));
				g.drawLine(breakPoint.x+move, breakPoint.y+move, breaksVector.get(b).x +move, breaksVector.get(b).y+move);
				g.setColor(color);
				g.setStroke(new BasicStroke(2));
				g.drawLine(breakPoint.x+move, breakPoint.y+move, breaksVector.get(b).x+move, breaksVector.get(b).y+move);
				g.drawLine(breakPoint.x+move, breakPoint.y+move, breaksVector.get(b).x+move, breaksVector.get(b).y+move);
				g.drawLine(breakPoint.x+move, breakPoint.y+move, breaksVector.get(b).x+move, breaksVector.get(b).y+move);
				g.setStroke(backup);
				move=move+3;
			}
		}
		Point lastPoint = breaksVector.get(breaks-1);

		if(arc.arcXTPNbox.isXTPN()) {
			if(actSim) {
				g.setColor(activationXTPNcolor);
				g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
			} else if(prodSim) {
				g.setColor(productionXTPNcolor);
				g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
			} else {
				g.setStroke(new BasicStroke(eds.arcSize));
				g.setColor(arcNeutralXTPNcolor);
				g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
			}
		} else if(arc.arcXTPNbox.isXTPNinhibitor()) {
			g.setColor(inhibitorXTPNcolor);
			g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
		} else {
			g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
		}

		//g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
		g.fillOval(lastPoint.x-3, lastPoint.y-3, 6, 6);
		if(arc.arcDecoBox.isColorChanged()) {
			Color oldColor = g.getColor();
			g.setColor(arc.arcDecoBox.getArcNewColor());
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
			g.setColor(oldColor);
		}
		if(arc.isGlowed_Sub()) {
			Color oldColor = g.getColor();
			g.setColor(EditorResources.glowMTCTransitonColorLevel3);
			g.setStroke(EditorResources.glowStrokeArc);
			g.drawLine(lastPoint.x, lastPoint.y, endPx, endPy);
			g.setColor(oldColor);
		}

		if(!arc.arcDecoBox.layers.isEmpty()) {
			int move = 0;
			for (Color color : arc.arcDecoBox.layers) {
				g.setColor(Color.black);
				Stroke backup = g.getStroke();
				g.setStroke(new BasicStroke(3));
				g.drawLine(lastPoint.x+move, lastPoint.y+move, endPx+move, endPy+move);
				g.setColor(color);
				g.setStroke(new BasicStroke(2));
				g.drawLine(lastPoint.x + move, lastPoint.y + move, endPx + move, endPy + move);
				g.drawLine(lastPoint.x + move, lastPoint.y + move, endPx + move, endPy + move);
				g.drawLine(lastPoint.x + move, lastPoint.y + move, endPx + move, endPy + move);
				g.setStroke(backup);
				move = move + 3;
			}
		}
	}

	/**
	 * Metoda rysująca tokeny w miejscu.
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 * @param place (<b>Place</b>) obiekt miejsca.
	 * @param nodeBounds (<b>Rectangle</b>) zakres rysowania.
	 */
	private static void drawTokens(Graphics2D g, Place place, Rectangle nodeBounds) {
		g.setColor(Color.black);
		g.setFont(new Font("TimesRoman", Font.BOLD, 14));
		
		if(place.isColored) {
				int posX = nodeBounds.x + nodeBounds.width / 2 - g.getFontMetrics().stringWidth("C") / 2 - 3;
				int posY = nodeBounds.y + nodeBounds.height / 2 + 8;
				Font old = g.getFont();
				Color oldC = g.getColor();
				g.setFont(new Font("Garamond", Font.BOLD, 22));
				g.setColor(Color.RED);
				g.drawString("C", posX, posY);	
				g.setFont(old);
				g.setColor(oldC);
			return;
		}

		//rozdzielone, XTPN może będzie mieć inne tokeny
		if( place instanceof PlaceXTPN) {
			if (place.getTokensNumber() == 1) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor);
				g.fillOval(x-5, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-5, 10, 10);
			} else if (place.getTokensNumber() == 2) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //lewy
				g.fillOval(x-12, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy
				g.fillOval(x+2, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y-5, 10, 10);
			} else if (place.getTokensNumber() == 3) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //środkowy górny
				g.fillOval(x-5, y-10, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-10, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy dolny
				g.fillOval(x-12, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y+1, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy dolny
				g.fillOval(x+2, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y+1, 10, 10);
			} else if (place.getTokensNumber() == 4) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //lewy górny
				g.fillOval(x-12, y-11, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y-11, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy górny
				g.fillOval(x+2, y-11, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y-11, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy dolny
				g.fillOval(x-12, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y+1, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy dolny
				g.fillOval(x+2, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y+1, 10, 10);
			} else if (place.getTokensNumber() == 5) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //górny
				g.fillOval(x-5, y-16, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-16, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy
				g.fillOval(x-16, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-16, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //środkowy
				g.fillOval(x-5, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy
				g.fillOval(x+6, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+6, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //dolny
				g.fillOval(x-5, y+6, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y+6, 10, 10);
			} else if (place.getTokensNumber() == 6) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //górny
				g.fillOval(x-5, y-16, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-16, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy górny
				g.fillOval(x-16, y-7, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-16, y-7, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //środkowy
				g.fillOval(x-5, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy górny
				g.fillOval(x+6, y-7, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+6, y-7, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //dolny lewy
				g.fillOval(x-11, y+4, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-11, y+4, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //dolny prawy
				g.fillOval(x+2, y+4, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y+4, 10, 10);
			}
			else if (place.getTokensNumber() > 6) {
				g.setColor(Color.RED);
				g.setFont(new Font("TimesRoman", Font.BOLD, 18));

				g.drawString(
						Integer.toString(place.getTokensNumber()),
						nodeBounds.x + nodeBounds.width / 2 - g.getFontMetrics().stringWidth(Integer.toString(place.getTokensNumber())) / 2,
						nodeBounds.y + nodeBounds.height / 2 + 6);
			}
		} else {
			if (place.getTokensNumber() == 1) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor);
				g.fillOval(x-5, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-5, 10, 10);
			} else if (place.getTokensNumber() == 2) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //lewy
				g.fillOval(x-12, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y-5, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy
				g.fillOval(x+2, y-5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y-5, 10, 10);
			} else if (place.getTokensNumber() == 3) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //środkowy górny
				g.fillOval(x-5, y-10, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-5, y-10, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy dolny
				g.fillOval(x-12, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y+1, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy dolny
				g.fillOval(x+2, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y+1, 10, 10);
			} else if (place.getTokensNumber() == 4) {
				int x = nodeBounds.x + nodeBounds.width / 2;
				int y = nodeBounds.y + nodeBounds.height / 2;

				g.setColor(EditorResources.tokenDefaultColor); //lewy górny
				g.fillOval(x-12, y-11, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y-11, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy górny
				g.fillOval(x+2, y-11, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y-11, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //lewy dolny
				g.fillOval(x-12, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x-12, y+1, 10, 10);

				g.setColor(EditorResources.tokenDefaultColor); //prawy dolny
				g.fillOval(x+2, y+1, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval(x+2, y+1, 10, 10);
			} else if (place.getTokensNumber() > 4) {
				g.drawString(
						Integer.toString(place.getTokensNumber()),
						nodeBounds.x + nodeBounds.width / 2 - g.getFontMetrics().stringWidth(Integer.toString(place.getTokensNumber())) / 2,
						nodeBounds.y + nodeBounds.height / 2 + 5);
			}
		}
	}
	
	/**
	 * Metoda zmienia liczbę double na formatowany ciąg znaków.
	 * @param value double - liczba
	 * @return String - ciąg znaków
	 */
	private static String formatD(double value) {
        DecimalFormat df = new DecimalFormat("#.####");
        String txt = "";
        txt += df.format(value);
        txt = txt.replace(",", ".");
		return txt;
	}
	
	private static Color getColor(int tokens) {
		long steps = overlord.simSettings.currentStep;
		if(steps>10) {
			if(tokens < 10)
				return Color.white;

			if(tokens > steps * 0.65) {
				return new Color(255, 0, 0);
			} else if(tokens > steps * 0.6) {
				return new Color(255, 96, 0);
			} else if(tokens > steps * 0.55) {
				return new Color(255, 164, 0);
			} else if(tokens > steps * 0.45) {
				return new Color(255, 220, 0);
			} else if(tokens > steps * 0.4) {
				return new Color(255, 255, 0);
			} else if(tokens > steps * 0.35) {
				return new Color(196, 255, 0);
			} else if(tokens > steps * 0.25) {
				return new Color(154, 255, 0);
			} else if(tokens > steps * 0.2) {
				return new Color(100, 255, 0);
			} else if(tokens > steps * 0.15) {
				return new Color(0, 200, 0);
			} else {
				return new Color(0, 164, 0);
			}
		}
		
		return Color.white;
	}

	/**
	 * Rysowanie tokenów w ruchu podczas symulacji. Odpalane przez symulator (time trigger) tyle razy, aż wartość
	 * z getGraphicalSimulationSteps() przekroczy maksymalną. Sprawdzane to jest w Arc.incrementSimulationStep(), wartość
	 * maksymalna to: GRAPHICAL_STEPS_COUNTER = overlord.simSettings.getArcDelay();
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 * @param sheetId (<b>int</b>) indeks arkusza.
	 * @param arc (<b>Arc</b>) łuk sieci, po którym rusza się token.
	 */
	public static void drawMovingToken(Graphics2D g, int sheetId, Arc arc) {
		int STEP_COUNT = overlord.simSettings.getArcGraphicDelay();
		int step = arc.getGraphicalSimulationSteps();
		int weight; //arc.getWeight();
		
		if (!arc.isTransportingTokens || arc.getLocationSheetId() != sheetId  || step > STEP_COUNT) { //koniec rysowania ruchu tokenów
			return;
		}

		weight = arc.getWeight();
		ArrayList<Point> breakPoints;
		int breaks = (breakPoints=arc.accessBreaks()).size(); //pro...
		Point startPos = arc.getStartLocation().getPosition();
		Point endPos = arc.getEndLocation().getPosition();

		double arcWidth = 0;
		double stepSize;
		if(breaks > 0) { //o żesz...
			handleBrokenArc(g, STEP_COUNT, step, breakPoints, breaks, startPos, endPos, arcWidth, weight, arc);
		} else {
			arcWidth = Math.hypot(startPos.x - endPos.x, startPos.y - endPos.y); //suma po breakach, potem wybrać odcinek, a potem jego dlugość
			stepSize = arcWidth / (double) STEP_COUNT;
			double a;
			double b;
			if (arc.isSimulationForwardDirection()) {
				a = startPos.x - stepSize * step * (startPos.x - endPos.x) / arcWidth;
				b = startPos.y - stepSize * step * (startPos.y - endPos.y) / arcWidth;
			} else {
				a = endPos.x + stepSize * step * (startPos.x - endPos.x) / arcWidth;
				b = endPos.y + stepSize * step * (startPos.y - endPos.y) / arcWidth;
			}
			
			g.setColor(EditorResources.tokenDefaultColor);

			boolean trollMode = false;
			if(trollMode) {
				try {
					BufferedImage img = ImageIO.read(ElementDraw.class.getResource("/icons/tokenV2.png"));
					g.drawImage(img, null, (int) a - 5, (int) b - 5);
				} catch (Exception ex) {
					overlord.log(lang.getText("LOGentry00604exception")+"\n"+ex.getMessage(), "error", true);
				}
			} else {
				g.fillOval((int) a - 5, (int) b - 5, 10, 10);
				g.setColor(Color.black);
				g.setStroke(EditorResources.tokenDefaultStroke);
				g.drawOval((int) a - 5, (int) b - 5, 10, 10);
			}
			
			String wTxt = Integer.toString(weight);
			if(arc.getArcType() == TypeOfArc.COLOR) {
				wTxt = arc.getColorWeight(0)+","+arc.getColorWeight(1)+","+arc.getColorWeight(2)+","+
						arc.getColorWeight(3)+","+arc.getColorWeight(4)+","+arc.getColorWeight(5);
			}
			
			Font font1 = new Font("Tahoma", Font.BOLD, 14);
			Font font2 = new Font("Tahoma", Font.BOLD, 13);
			Font font3 = new Font("Tahoma", Font.PLAIN, 12);
			
			TextLayout textLayout1 = new TextLayout(wTxt, font1, g.getFontRenderContext());
			TextLayout textLayout2 = new TextLayout(wTxt, font2, g.getFontRenderContext());
			TextLayout textLayout3 = new TextLayout(wTxt, font3, g.getFontRenderContext());
			
			g.setColor(new Color(255, 255, 255, 70));
			textLayout1.draw(g, (int) a + 10, (int) b);
			g.setColor(new Color(255, 255, 255, 150));
			textLayout2.draw(g, (int) a + 10, (int) b);
			g.setColor(Color.black);
			textLayout3.draw(g, (int) a + 10, (int) b);
		}
	}

	/**
	 * Rysowanie ikon podsieci na panelu sieci głównej.
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 */
	public static void drawSubnetsIcons(Graphics2D g) {
		//GUIManager overlord = GUIManager.getDefaultGUIManager();
		if (overlord.getWorkspace().getSelectedSheet().getId() != 0) {
			return;
		}
		int x = 20;
		int y = 20;
		List<MetaNode> metaNodes = overlord.getWorkspace().getProject().getMetaNodes().stream()
				.sorted(Comparator.comparingInt(MetaNode::getMySheetID).thenComparing(MetaNode::getRepresentedSheetID))
				.toList();
		for (MetaNode metaNode : metaNodes) {
			if (metaNode.getMySheetID() == 0) {
				g.setColor(new Color(94, 179, 48));
			} else {
				g.setColor(new Color(73, 86, 204));
			}
			g.fillRect(x, y, 40, 40);
			g.setColor(Color.BLACK);
			String label = String.format("%d-%d", metaNode.getMySheetID(), metaNode.getRepresentedSheetID());
			drawCenteredString(g, label, x, y + 40, 40, 20);
			x += 60;
		}
	}

	/**
	 * Metoda rysująca napis wyśrodkowany w podanych wymiarach prostokąta
	 * @param g Graphics - obiekt rysujący
	 * @param text String - podany tekst
	 * @param x int - współrzędna x
	 * @param y int - współrzędna y
	 * @param width int - szerokość
	 * @param height int - wysokość
	 */
	private static void drawCenteredString(Graphics g, String text, int x, int y, int width, int height) {
		FontMetrics metrics = g.getFontMetrics(g.getFont());
		int textX = x + (width - metrics.stringWidth(text)) / 2;
		int textY = y + ((height - metrics.getHeight()) / 2) + metrics.getAscent();
		g.drawString(text, textX, textY);
	}

	/**
	 * Rysowanie tokenów po łuku łamanym. Euklides dziękuje i idzie w cholerę, bo ma dosyć.
	 * @param g (<b>Graphics2D</b>) obiekt rysujący.
	 * @param STEP_COUNT (<b>int</b>) max. licznik kroków (faz rysowania).
	 * @param step (<b>int</b>) aktualny krok.
	 * @param breakPoints (<b>ArrayList[Point]</b>) lista punktów łamiących łuku.
	 * @param breaks (<b>int</b>) liczba powyższych.
	 * @param startPos (<b>Point</b>) pozycja węzła startowego.
	 * @param endPos (<b>Point</b>) pozycja węzła końcowego łuku.
	 * @param arcWidth (<b>int</b>) szerokość kreski łuku.
	 * @param weight (<b>int</b>) waga łuku.
	 * @param arc (<b>Arc</b>) obiekt łuku.
	 */
	private static void handleBrokenArc(Graphics2D g, int STEP_COUNT, int step, ArrayList<Point> breakPoints,
										int breaks, Point startPos, Point endPos, double arcWidth, int weight, Arc arc) {
		double stepSize;
		double tmp;
		double a = 0;
		double b = 0;

		ArrayList<Double> segmentLengths = new ArrayList<Double>(); //dlugości odcinków
		ArrayList<Point> allPointsVector = new ArrayList<Point>(); //odcinki składające się na łuk
		tmp = Math.hypot(startPos.x - breakPoints.get(0).x, startPos.y - breakPoints.get(0).y);
		segmentLengths.add(tmp);
		allPointsVector.add(startPos);
		arcWidth += tmp;
		allPointsVector.add(breakPoints.get(0));
		for(int br=1; br<breaks; br++) {
			tmp = Math.hypot(breakPoints.get(br-1).x - breakPoints.get(br).x, breakPoints.get(br-1).y - breakPoints.get(br).y);
			segmentLengths.add(tmp);
			allPointsVector.add(breakPoints.get(br));
			arcWidth += tmp;
		}
		tmp = Math.hypot(breakPoints.get(breaks-1).x - endPos.x, breakPoints.get(breaks-1).y - endPos.y); //suma odcinków
		segmentLengths.add(tmp);
		allPointsVector.add(endPos);
		arcWidth += tmp;
		//koniec liczenia długości łuku

		stepSize = arcWidth / (double) STEP_COUNT;
		double endPoint = stepSize * step;

		double counter = segmentLengths.get(0);
		for(int i=1; i<segmentLengths.size()+1; i++) { //kosmos panie, kosmos
			if(counter > endPoint) {
				double distInCurrent = counter - endPoint;
				double tylePrzeszedl = segmentLengths.get(i-1) - distInCurrent;
				double proportion = tylePrzeszedl / segmentLengths.get(i-1);
				//proportion *= distances.get(i-1); //długość do przebycia

				Point startingPoint = allPointsVector.get(i-1);
				Point endingPoint = allPointsVector.get(i);
				int signX = 1;
				int signY = 1;
				if(startingPoint.x > endingPoint.x)
					signX = -1;
				if(startingPoint.y > endingPoint.y)
					signY = -1;

				int distX = Math.abs(startingPoint.x - endingPoint.x);
				int distY = Math.abs(startingPoint.y - endingPoint.y);

				a = startingPoint.x + (signX * proportion * distX);
				b = startingPoint.y + (signY * proportion * distY);
				//b = endPos.y + stepSize * step * (startPos.y - endPos.y) / arcWidth;

				break;
			}
			if(i < segmentLengths.size())
				counter += segmentLengths.get(i);
		}

		g.setColor(EditorResources.tokenDefaultColor);
		g.fillOval((int) a - 5, (int) b - 5, 10, 10);
		g.setColor(Color.black);
		g.setStroke(EditorResources.tokenDefaultStroke);
		g.drawOval((int) a - 5, (int) b - 5, 10, 10);

		String wTxt = Integer.toString(weight);
		if(arc.getArcType() == TypeOfArc.COLOR) {
			wTxt = arc.getColorWeight(0)+","+arc.getColorWeight(1)+","+arc.getColorWeight(2)+","+
					arc.getColorWeight(3)+","+arc.getColorWeight(4)+","+arc.getColorWeight(5);
		}

		Font font1 = new Font("Tahoma", Font.BOLD, 14);
		Font font2 = new Font("Tahoma", Font.BOLD, 13);
		Font font3 = new Font("Tahoma", Font.PLAIN, 12);
		TextLayout textLayout1 = new TextLayout(wTxt, font1, g.getFontRenderContext());
		TextLayout textLayout2 = new TextLayout(wTxt, font2, g.getFontRenderContext());
		TextLayout textLayout3 = new TextLayout(wTxt, font3, g.getFontRenderContext());

		g.setColor(new Color(255, 255, 255, 70));
		textLayout1.draw(g, (int) a + 10, (int) b);
		g.setColor(new Color(255, 255, 255, 150));
		textLayout2.draw(g, (int) a + 10, (int) b);
		g.setColor(Color.black);
		textLayout3.draw(g, (int) a + 10, (int) b);
	}


	// ***************** METODY NIEPOWAŻNE: *****************
	/**
	 * Ja po prostu nie chcę tego widzieć w głównej metodzie. Cała masa linijek o niczym.
	 * Nic tu nie ma, proszę się rozejść.
	 * @param g <b>Graphics2D</b>
	 * @param trans <b>TransitionColored</b>
	 * @param nodeBounds <b>Rectangle</b>
	 */
	private static void coloredTransitionDemo(Graphics2D g, TransitionColored trans, Rectangle nodeBounds) {
		Font currentFont = g.getFont();
		Font newFont = currentFont.deriveFont(currentFont.getSize() * 1.4F);
		g.setFont(newFont);

		int r0 = trans.getRequiredColoredTokens(0);
		int r1 = trans.getRequiredColoredTokens(1);
		int r2 = trans.getRequiredColoredTokens(2);
		int r3 = trans.getRequiredColoredTokens(3);
		int r4 = trans.getRequiredColoredTokens(4);
		int r5 = trans.getRequiredColoredTokens(5);
		String txtT0 = "" +r0;
		String txtT1 = "" +r1;
		String txtT2 = "" +r2;
		String txtT3 = "" +r3;
		String txtT4 = "" +r4;
		String txtT5 = "" +r5;
		int txtW0 = g.getFontMetrics().stringWidth(txtT0);
		int txtW1 = g.getFontMetrics().stringWidth(txtT1);
		int txtW2 = g.getFontMetrics().stringWidth(txtT2);
		int txtW3 = g.getFontMetrics().stringWidth(txtT3);
		int txtW4 = g.getFontMetrics().stringWidth(txtT4);
		int txtW5 = g.getFontMetrics().stringWidth(txtT5);
		g.setColor(Color.black);
		String txt = "<";
		int posX = nodeBounds.x - (g.getFontMetrics().stringWidth(txt) / 2 ) - 15;
		int posY = nodeBounds.y - 1;
		g.drawString(txt, posX, posY);
		int lastSize = g.getFontMetrics().stringWidth(txt);
		if(r0 > 0) {
			posX += (txtW0 - 6*txtT0.length() + lastSize);
			g.setColor(cRed);
			g.drawString(txtT0, posX, posY);
			lastSize = txtW0;
		}
		if(r1 > 0) {
			posX += (txtW1 - 6*txtT1.length()  + lastSize);
			g.setColor(cGreen);
			g.drawString(txtT1, posX, posY);
			lastSize = txtW1;
		}
		if(r2 > 0) {
			posX += (txtW2 - 6*txtT2.length()  + lastSize);
			g.setColor(cBlue);
			g.drawString(txtT2, posX, posY);
			lastSize = txtW2;
		}
		if(r3 > 0) {
			posX += (txtW3 - 6*txtT3.length()  + lastSize);
			g.setColor(cYellow);
			g.drawString(txtT3, posX, posY);
			lastSize = txtW3;
		}
		if(r4 > 0) {
			posX += (txtW4 - 6*txtT4.length()  + lastSize);
			g.setColor(cGrey);
			g.drawString(txtT4, posX, posY);
			lastSize = txtW4;
		}
		if(r5 > 0) {
			posX += (txtW5 - 6*txtT5.length()  + lastSize);
			g.setColor(cBlack);
			g.drawString(txtT5, posX, posY);
			lastSize = txtW5;
		}
		txt = ">";
		posX += (g.getFontMetrics().stringWidth(txt) );
		g.setColor(cBlack);
		g.drawString(txt, posX, posY);

		g.setFont(currentFont);
	}

	/**
	 * Ja po prostu nie chcę tego widzieć w głównej metodzie. Cała masa linijek o niczym.
	 * Nic tu nie ma, proszę się rozejść.
	 * @param g <b>Graphics2D</b>
	 * @param place <b>PlaceColored</b>
	 * @param nodeBounds <b>Rectangle</b>
	 */
	private static void coloredPlaceDemo(Graphics2D g, PlaceColored place, Rectangle nodeBounds) {
		Font currentFont = g.getFont();
		Font newFont = currentFont.deriveFont(currentFont.getSize() * 1.4F);
		g.setFont(newFont);

		String txtT0 = "" + place.getColorTokensNumber(0);
		String txtT1 = "" + place.getColorTokensNumber(1);
		String txtT2 = "" + place.getColorTokensNumber(2);
		String txtT3 = "" + place.getColorTokensNumber(3);
		String txtT4 = "" + place.getColorTokensNumber(4);
		String txtT5 = "" + place.getColorTokensNumber(5);
		int txtW0 = g.getFontMetrics().stringWidth(txtT0);
		int txtW1 = g.getFontMetrics().stringWidth(txtT1);
		int txtW2 = g.getFontMetrics().stringWidth(txtT2);
		int txtW3 = g.getFontMetrics().stringWidth(txtT3);
		int txtW4 = g.getFontMetrics().stringWidth(txtT4);
		int txtW5 = g.getFontMetrics().stringWidth(txtT5);

		g.setColor(Color.black);
		String txt = "[";
		int posX = nodeBounds.x - (g.getFontMetrics().stringWidth(txt) / 2 ) - 15;
		int posY = nodeBounds.y - 1;// + (nodeBounds.height / 2) + 5;
		g.drawString(txt, posX, posY);

		posX += (txtW0 - 8*txtT0.length() );
		g.setColor(cRed);
		g.drawString(txtT0, posX, posY);

		posX += (txtW1 - 10*txtT1.length()  + txtW0);
		g.setColor(cGreen);
		g.drawString(txtT1, posX, posY);

		posX += (txtW2 - 10*txtT2.length()  + txtW1);
		g.setColor(cBlue);
		g.drawString(txtT2, posX, posY);

		posX += (txtW3 - 10*txtT3.length()  + txtW2);
		g.setColor(cYellow);
		g.drawString(txtT3, posX, posY);

		posX += (txtW4 - 10*txtT4.length()  + txtW3);
		g.setColor(cGrey);
		g.drawString(txtT4, posX, posY);

		posX += (txtW5 - 10*txtT5.length()  + txtW4);
		g.setColor(cBlack);
		g.drawString(txtT5, posX, posY);

		txt = "]";
		posX += (g.getFontMetrics().stringWidth(txt) + txtW5 -5);
		g.setColor(cBlack);
		g.drawString(txt, posX, posY);

		g.setFont(currentFont);
	}
}
