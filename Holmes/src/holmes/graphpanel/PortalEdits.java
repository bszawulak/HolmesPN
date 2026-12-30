package holmes.graphpanel;

import holmes.darkgui.GUIManager.locationMoveType;
import holmes.graphpanel.GraphPanel.DrawModes;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Zmiana reprezentacji graficznej bez usuwania węzłów i łuków z projektu. */
final class PortalEdits {
	private PortalEdits() {}

	/** Koło dla miejsca, kwadrat dla tranzycji. Współrzędne EL uwzględniają już zoom i siatkę. */
	static ElementLocation collision(ElementLocation source) {
		Node node = source.getParentNode();
		if (!(node instanceof Place || node instanceof Transition))
			return null;

		Point p = source.getPosition();
		double diameter = 2.0 * node.getRadius();
		ElementLocation nearest = null;
		double best = Double.POSITIVE_INFINITY;
		for (ElementLocation other : node.getElementLocations()) {
			if (other == source || other.getSheetID() != source.getSheetID() || other.getParentNode() != node)
				continue;
			Point q = other.getPosition();
			double distance = p.distanceSq(q);
			boolean overlaps = node instanceof Place ? distance < diameter * diameter
					: Math.abs(p.x - q.x) < diameter && Math.abs(p.y - q.y) < diameter;
			if (overlaps && distance <= best) {
				nearest = other;
				best = distance;
			}
		}
		return nearest;
	}

	static String describe(ElementLocation el) {
		Node node = el.getParentNode();
		String prefix = node.isPortal() ? "portal[" + node.getElementLocations().indexOf(el) + "] " : "";
		Point p = el.getPosition();
		return node.getName() + "[" + prefix + "location: " + p.x + ", " + p.y + "]";
	}

	private static boolean onSheet(GraphPanel panel, ElementLocation el) {
		return el != null && el.getSheetID() == panel.getSheetId()
				&& el.getParentNode() != null && el.getParentNode().getElementLocations().contains(el);
	}

	/** Wyszukujemy łuk skierowany po węzłach, a nie po nazwach ani po współrzędnych. */
	static Arc findArc(GraphPanel panel, ElementLocation start, ElementLocation end, DrawModes mode) {
		if (!onSheet(panel, start) || !onSheet(panel, end))
			return null;
		Node from = start.getParentNode(), to = end.getParentNode();
		if (!((from instanceof Place && to instanceof Transition)
				|| (from instanceof Transition && to instanceof Place)))
			return null;
		if (!panel.getNodes().contains(from) || !panel.getNodes().contains(to))
			return null;

		Arc match = null;
		for (Arc a : panel.getArcs()) {
			if (a.getStartNode() != from || a.getEndNode() != to || a.getArcType() == TypeOfArc.META_ARC)
				continue;
			if (!onSheet(panel, a.getStartLocation()) || !onSheet(panel, a.getEndLocation()))
				continue;
			if (match != null) // Niejednoznaczny import. Nie zgadujemy, który łuk przenieść.
				return null;
			match = a;
		}
		if (match == null || (match.getStartLocation() == start && match.getEndLocation() == end))
			return null;

		TypeOfArc type = match.getArcType();
		boolean compatible = switch (mode) {
			case ARC, XARC -> type == TypeOfArc.NORMAL || type == TypeOfArc.READARC;
			case READARC -> type == TypeOfArc.READARC;
			case ARC_INHIBITOR, XINHIBITOR -> type == TypeOfArc.INHIBITOR;
			case ARC_RESET -> type == TypeOfArc.RESET;
			case ARC_EQUAL -> type == TypeOfArc.EQUAL;
			case CARC -> type == TypeOfArc.COLOR;
			default -> false;
		};
		return compatible ? match : null;
	}

	/** READARC i DOUBLE wymagają dokładnie tych samych dwóch EL. */
	static boolean validPair(Arc a) {
		Arc b = a.getVisualPartner();
		if (b == null)
			return a.getArcType() != TypeOfArc.READARC;
		if (b == a || b.getVisualPartner() != a || b.getArcType() != a.getArcType()
				|| b.getStartLocation() != a.getEndLocation() || b.getEndLocation() != a.getStartLocation())
			return false;
		if (a.getArcType() == TypeOfArc.READARC)
			return a.getPairedArc() == b && b.getPairedArc() == a && a.getWeight() == b.getWeight();
		return a.getArcType() == TypeOfArc.NORMAL && a.isDoubleArc() && b.isDoubleArc();
	}

	private static List<Arc> outgoing(ElementLocation el, Arc a) {
		return a.getArcType() == TypeOfArc.META_ARC ? el.accessMetaOutArcs() : el.getOutArcs();
	}

	private static List<Arc> incoming(ElementLocation el, Arc a) {
		return a.getArcType() == TypeOfArc.META_ARC ? el.accessMetaInArcs() : el.getInArcs();
	}

	private static boolean canMove(GraphPanel panel, Arc a, ElementLocation start, ElementLocation end) {
		ElementLocation oldStart = a.getStartLocation(), oldEnd = a.getEndLocation();
		return onSheet(panel, oldStart) && onSheet(panel, oldEnd)
				&& onSheet(panel, start) && onSheet(panel, end)
				&& a.getStartNode() == start.getParentNode() && a.getEndNode() == end.getParentNode()
				&& validPair(a)
				&& Collections.frequency(outgoing(oldStart, a), a) == 1
				&& Collections.frequency(incoming(oldEnd, a), a) == 1
				&& (oldStart == start || !outgoing(start, a).contains(a))
				&& (oldEnd == end || !incoming(end, a).contains(a));
	}

	/** modify...Location zmienia tylko referencję. Przenosimy też wpis na właściwej liście EL. */
	private static void move(Arc a, ElementLocation start, ElementLocation end) {
		if (a.getStartLocation() != start) {
			outgoing(a.getStartLocation(), a).remove(a);
			a.modifyStartLocation(start);
			outgoing(start, a).add(a);
		}
		if (a.getEndLocation() != end) {
			incoming(a.getEndLocation(), a).remove(a);
			a.modifyEndLocation(end);
			incoming(end, a).add(a);
		}
	}

	static boolean redirect(GraphPanel panel, Arc a, ElementLocation start, ElementLocation end, DrawModes mode) {
		if (a == null || findArc(panel, start, end, mode) != a || !canMove(panel, a, start, end))
			return false;
		Arc pair = a.getVisualPartner();
		if (pair != null && (Collections.frequency(panel.getArcs(), pair) != 1
				|| !canMove(panel, pair, end, start)))
			return false;
		move(a, start, end);
		if (pair != null)
			move(pair, end, start);
		return true;
	}

	private static final List<locationMoveType> LABELS = List.of(locationMoveType.NAME,
			locationMoveType.ALPHA, locationMoveType.BETA, locationMoveType.GAMMA, locationMoveType.TAU);

	private static boolean required(Node node, locationMoveType label) {
		return switch (label) {
			case NAME -> true;
			case GAMMA -> node instanceof PlaceXTPN;
			case ALPHA, BETA, TAU -> node instanceof TransitionXTPN;
			default -> false;
		};
	}

	/** Przy remisie wybieramy mniejszy indeks EL. Cel musi przetrwać całą operację. */
	private static ElementLocation nearest(ElementLocation source, Set<ElementLocation> removing) {
		Node node = source.getParentNode();
		if (!(node instanceof Place || node instanceof Transition))
			return null;
		ElementLocation best = null;
		double min = Double.POSITIVE_INFINITY;
		for (ElementLocation candidate : node.getElementLocations()) {
			if (removing.contains(candidate) || candidate.getSheetID() != source.getSheetID()
					|| candidate.getParentNode() != node)
				continue;
			double distance = source.getPosition().distanceSq(candidate.getPosition());
			if (distance < min) {
				min = distance;
				best = candidate;
			}
		}
		return best;
	}

	/** Plan przygotowujemy bez modyfikacji sieci, także gdy kasowane są oba końce jednej pary. */
	record Removal(Map<ElementLocation, ElementLocation> targets, Set<Arc> attached, Set<Arc> moving,
				   boolean hasBreaks) {
		void moveArcs(boolean straighten) {
			for (Arc a : moving) {
				move(a, targets.getOrDefault(a.getStartLocation(), a.getStartLocation()),
						targets.getOrDefault(a.getEndLocation(), a.getEndLocation()));
				if (straighten)
					a.clearBreakPoints();
			}
		}
	}

	static Removal planRemoval(GraphPanel panel, List<ElementLocation> locations) {
		Set<ElementLocation> removing = new HashSet<>(locations);
		Map<ElementLocation, ElementLocation> targets = new HashMap<>();
		if (removing.size() != locations.size())
			return null;
		Set<Node> active = new HashSet<>(panel.getNodes());
		int ends = 0;
		for (ElementLocation el : locations) {
			if (!onSheet(panel, el) || !active.contains(el.getParentNode()))
				return null;
			Node node = el.getParentNode();
			for (locationMoveType label : LABELS)
				if (required(node, label) && node.getTextsLocations(label).size() != node.getElementLocations().size())
					return null;

			ends += el.getInArcs().size() + el.getOutArcs().size()
					+ el.accessMetaInArcs().size() + el.accessMetaOutArcs().size();
			ElementLocation target = nearest(el, removing);
			if (target != null)
				targets.put(el, target);
		}

		Set<Arc> attached = new HashSet<>(), moving = new LinkedHashSet<>();
		for (Arc a : panel.getArcs()) {
			ElementLocation from = a.getStartLocation(), to = a.getEndLocation();
			boolean start = removing.contains(from), end = removing.contains(to);
			if (!start && !end)
				continue;
			if (!attached.add(a) || (start && Collections.frequency(outgoing(from, a), a) != 1)
					|| (end && Collections.frequency(incoming(to, a), a) != 1))
				return null;
			ends -= (start ? 1 : 0) + (end ? 1 : 0);
			// Gdy drugi koniec znika wraz z węzłem, tego łuku nie da się zachować.
			if ((start && !targets.containsKey(from)) || (end && !targets.containsKey(to)))
				continue;
			if (from == to || !canMove(panel, a, targets.getOrDefault(from, from), targets.getOrDefault(to, to)))
				return null;
			moving.add(a);
		}
		if (ends != 0)
			return null;
		for (Arc a : moving)
			if (a.getVisualPartner() != null && !moving.contains(a.getVisualPartner()))
				return null;
		return new Removal(targets, attached, moving, moving.stream().anyMatch(a -> !a.accessBreaks().isEmpty()));
	}

	/** Najpierw sprawdzamy całość. W razie niespójności nie przepinamy nawet pierwszego łuku. */
	static boolean merge(GraphPanel panel, ElementLocation source, ElementLocation target) {
		if (source == target || !onSheet(panel, source) || !onSheet(panel, target))
			return false;
		Node node = source.getParentNode();
		if (target.getParentNode() != node || !(node instanceof Place || node instanceof Transition)
				|| !panel.getNodes().contains(node))
			return false;

		int index = node.getElementLocations().indexOf(source);
		int count = node.getElementLocations().size();
		for (locationMoveType label : LABELS) {
			if (required(node, label) && node.getTextsLocations(label).size() != count)
				return false;
		}

		// Lista projektu jest wspólna dla arkuszy. Bierzemy wyłącznie końce przy usuwanym EL.
		List<Arc> affected = new ArrayList<>();
		for (Arc a : panel.getArcs()) {
			boolean startsHere = a.getStartLocation() == source;
			boolean endsHere = a.getEndLocation() == source;
			if (!startsHere && !endsHere)
				continue;
			if (startsHere && endsHere)
				return false;
			if (!canMove(panel, a, startsHere ? target : a.getStartLocation(), endsHere ? target : a.getEndLocation()))
				return false;
			affected.add(a);
		}
		int localCount = source.getInArcs().size() + source.getOutArcs().size()
				+ source.accessMetaInArcs().size() + source.accessMetaOutArcs().size();
		if (affected.size() != localCount || affected.stream().distinct().count() != localCount)
			return false;

		// Lista ma obejmować obie części każdej pary.
		for (Arc a : affected) {
			if (a.getVisualPartner() != null && !affected.contains(a.getVisualPartner()))
				return false;
		}
		for (Arc a : affected) {
			move(a, a.getStartLocation() == source ? target : a.getStartLocation(),
					a.getEndLocation() == source ? target : a.getEndLocation());
		}
		source.setSelected(false);
		// Po odczycie .project nieużywane listy etykiet bywają krótsze od listy EL.
		for (locationMoveType label : LABELS) {
			List<ElementLocation> offsets = node.getTextsLocations(label);
			if (offsets.size() == count)
				offsets.remove(index);
		}
		node.getElementLocations().remove(index);
		node.setPortal(node.getElementLocations().size() > 1);
		return true;
	}
}
