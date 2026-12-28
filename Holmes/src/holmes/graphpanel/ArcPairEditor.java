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

	public static boolean createDoubleArc(Arc arc) {
		if (arc == null || arc.getArcType() != TypeOfArc.READARC || !PortalEdits.validPair(arc))
			return false;
		GUIManager gui = GUIManager.getDefaultGUIManager();
		for (GraphPanel panel : gui.getWorkspace().getProject().getGraphPanels()) {
			if (panel.getSheetId() != arc.getLocationSheetId())
				continue;
			Arc other = arc.getPairedArc();
			if (Collections.frequency(panel.getArcs(), arc) != 1
					|| Collections.frequency(panel.getArcs(), other) != 1 || panel.portalEditBlocked())
				return false;
			Arc.restorePair(arc, other, true);
			gui.reset.reset2ndOrderData(true);
			gui.markNetChange();
			panel.getSelectionManager().selectOneArc(arc);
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
