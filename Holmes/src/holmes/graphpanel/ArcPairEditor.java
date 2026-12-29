package holmes.graphpanel;

import holmes.darkgui.GUIManager;
import holmes.petrinet.data.IdGenerator;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.graphpanel.GraphPanel.DrawModes;
import java.util.Collections;

/** Wspólne operacje z menu, panelu właściwości i narzędzi rysowania. */
public final class ArcPairEditor {
	private ArcPairEditor() {}

	/** Nowa instancja na jedno odmalowanie albo na jedno polecenie użytkownika. */
	public static final class Labels {
		private java.util.IdentityHashMap<Node, String> ids;

		private String label(Node node) {
			if (ids == null) {
				ids = new java.util.IdentityHashMap<>();
				var project = GUIManager.getDefaultGUIManager().getWorkspace().getProject();
				if (project != null) {
					int p = 0, t = 0;
					for (Node n : project.getNodes()) {
						if (n instanceof Place)
							ids.put(n, "p" + p++);
						else if (n instanceof Transition)
							ids.put(n, "t" + t++);
					}
				}
			}
			return ids.getOrDefault(node, node instanceof Place ? "p?" : "t?");
		}

		public String direction(Arc arc) {
			return label(arc.getStartNode()) + "→" + label(arc.getEndNode());
		}
	}

	public static boolean createDoubleArc(Arc arc) {
		return convert(arc, true);
	}

	public static boolean createReadArc(Arc arc) {
		return convert(arc, false);
	}

	/** Sprawdzenie obu kierunków, także po powrocie z okna modalnego. */
	static boolean pairIntact(GraphPanel panel, Arc a, Arc b) {
		return a != null && b != null && a.getVisualPartner() == b && PortalEdits.validPair(a)
				&& a.getLocationSheetId() == panel.getSheetId() && b.getLocationSheetId() == panel.getSheetId()
				&& Collections.frequency(panel.getArcs(), a) == 1
				&& Collections.frequency(panel.getArcs(), b) == 1
				&& Collections.frequency(a.getStartLocation().getOutArcs(), a) == 1
				&& Collections.frequency(a.getEndLocation().getInArcs(), a) == 1
				&& Collections.frequency(b.getStartLocation().getOutArcs(), b) == 1
				&& Collections.frequency(b.getEndLocation().getInArcs(), b) == 1;
	}

	private static boolean sameRoute(Arc a, Arc b) {
		var left = a.accessBreaks();
		var right = b.accessBreaks();
		if (left.size() != right.size())
			return false;
		for (int i = 0; i < left.size(); i++)
			if (!left.get(i).equals(right.get(right.size() - 1 - i)))
				return false;
		return true;
	}

	private static String route(Arc a) {
		int count = a.accessBreaks().size();
		return count == 0 ? "straight" : count == 1 ? "1 breakpoint" : count + " breakpoints";
	}

	private static Arc chooseReadArc(GraphPanel panel, Arc a, Arc b) {
		Arc pt = a.getStartNode() instanceof Place ? a : b;
		Arc tp = pt == a ? b : a;
		boolean differentWeights = pt.getWeight() != tp.getWeight();
		if (!differentWeights && sameRoute(pt, tp))
			return pt;
		Labels labels = new Labels();
		String first = labels.direction(pt), second = labels.direction(tp);
		String msg = differentWeights
				? "Which weight should the read arc use?\nThe selected direction also determines the route."
				: "Both weights are " + pt.getWeight() + ". Which route should the read arc use?";
		msg += "\n\n" + first + "    " + route(pt) + (differentWeights ? "    weight: " + pt.getWeight() : "")
				+ "\n" + second + "    " + route(tp) + (differentWeights ? "    weight: " + tp.getWeight() : "");
		if (differentWeights) {
			first += " (" + pt.getWeight() + ")";
			second += " (" + tp.getWeight() + ")";
		}
		int result = panel.chooseArcOption("Create read arc", msg, first, second);
		return result == 0 ? pt : result == 1 ? tp : null;
	}

	private static boolean convert(Arc arc, boolean asDouble) {
		if (arc == null)
			return false;
		Arc other = asDouble ? arc.getPairedArc() : arc.getDoubleArcPartner();
		if (other == null)
			return false;
		GUIManager gui = GUIManager.getDefaultGUIManager();
		var project = gui.getWorkspace().getProject();
		for (GraphPanel panel : project.getGraphPanels()) {
			if (panel.getSheetId() != arc.getLocationSheetId())
				continue;
			if (!pairIntact(panel, arc, other) || panel.portalEditBlocked())
				return false;
			Arc keep = asDouble ? arc : chooseReadArc(panel, arc, other);
			if (keep == null || project != gui.getWorkspace().getProject()
					|| !pairIntact(panel, arc, other) || arc.isDoubleArc() == asDouble || panel.portalEditBlocked())
				return false;
			Arc reverse = keep == arc ? other : arc;
			// W READARC istnieje jedna edytowalna łamana. Drugi grot korzysta z jej odwrócenia.
			if (!asDouble)
				reverse.clearBreakPoints();
			Arc.restorePair(keep, reverse, asDouble);
			gui.reset.reset2ndOrderData(true);
			gui.markNetChange();
			panel.getSelectionManager().selectOneArc(keep);
			return true;
		}
		return false;
	}

	/** Szkic został już odłączony. Łuki specjalne zachowują własny typ. */
	static void finish(GraphPanel panel, ElementLocation from, ElementLocation to, DrawModes mode) {
		TypeOfArc type = panel.convertType(mode);
		Arc reverse = null;
		if (type == TypeOfArc.NORMAL || type == TypeOfArc.READARC) {
			for (Arc a : panel.getArcs()) {
				if (a.getStartNode() != to.getParentNode() || a.getEndNode() != from.getParentNode())
					continue;
				if (a.getArcType() != TypeOfArc.NORMAL && a.getArcType() != TypeOfArc.READARC) {
					if (type == TypeOfArc.READARC) {
						panel.warnPortalEdit("A special arc already exists in the opposite direction.");
						return;
					}
					continue;
				}
				if (reverse != null || a.getArcType() != TypeOfArc.NORMAL || a.getVisualPartner() != null
						|| a.getLocationSheetId() != panel.getSheetId()
						|| a.getEndLocation().getSheetID() != panel.getSheetId()
						|| !a.getStartLocation().getOutArcs().contains(a)
						|| !a.getEndLocation().getInArcs().contains(a)) {
					panel.warnPortalEdit("Cannot identify a single opposite arc on this sheet.");
					return;
				}
				reverse = a;
			}
		}

		if ((reverse != null || type == TypeOfArc.READARC) && panel.portalEditBlocked())
			return;
		boolean redirected = reverse != null
				&& (reverse.getStartLocation() != to || reverse.getEndLocation() != from);
		if (reverse != null) {
			from = reverse.getEndLocation();
			to = reverse.getStartLocation();
			type = TypeOfArc.NORMAL;
		}
		boolean xtpn = mode == DrawModes.XARC || (reverse != null && reverse.arcXTPNbox.isXTPN())
				|| (mode == DrawModes.READARC && (from.getParentNode() instanceof PlaceXTPN
				|| from.getParentNode() instanceof TransitionXTPN));
		Arc arc = reverse == null ? new Arc(IdGenerator.getNextId(), from, to, type)
				: new Arc(from, to, "", reverse.getWeight(), TypeOfArc.NORMAL, false);
		arc.arcXTPNbox.setXTPNstatus(xtpn);
		if (mode == DrawModes.XINHIBITOR)
			arc.arcXTPNbox.setXTPNinhibitorStatus(true);
		panel.getArcs().add(arc);
		if (type == TypeOfArc.READARC) {
			Arc back = new Arc(IdGenerator.getNextId(), to, from, TypeOfArc.READARC);
			back.arcXTPNbox.setXTPNstatus(xtpn);
			panel.getArcs().add(back);
		} else if (reverse != null) {
			Arc.restorePair(reverse, arc, false);
			reverse.arcXTPNbox.setXTPNstatus(xtpn);
		}

		GUIManager gui = GUIManager.getDefaultGUIManager();
		gui.reset.reset2ndOrderData(true);
		gui.markNetChange();
		panel.repaint();
		if (redirected)
			panel.showReadArcInfo("A read arc was created at the original locations:\n"
					+ PortalEdits.describe(to) + " <-> " + PortalEdits.describe(from)
					+ "\nWeight: " + arc.getWeight()
					+ "\n\n(Both directions of a read arc must use the same locations.)");
	}
}
