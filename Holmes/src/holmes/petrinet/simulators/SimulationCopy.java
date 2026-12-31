package holmes.petrinet.simulators;

import holmes.petrinet.elements.*;
import holmes.petrinet.functions.FunctionContainer;

import java.awt.Point;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Pomoc przy budowie roboczej sieci PN lub xTPN. Każdy węzeł powstaje raz,
 * ze wszystkimi lokalizacjami portali, przez konstruktor z jawną nazwą i ID.
 * Ani węzły, ani łuki kopii nie zużywają numerów z IdGenerator edytora.
 */
public final class SimulationCopy {
    private final IdentityHashMap<ElementLocation, ElementLocation> locations = new IdentityHashMap<>();
    private final IdentityHashMap<Arc, Arc> arcs = new IdentityHashMap<>();

    public ArrayList<ElementLocation> locations(Node source) {
        var result = new ArrayList<ElementLocation>();
        for (ElementLocation old : source.getElementLocations()) {
            var location = new ElementLocation(old.getSheetID(), new Point(old.getPosition()), null);
            locations.put(old, location);
            result.add(location);
        }
        return result;
    }

    private Node node(Node source) {
        // Konstruktor Node ustawił rodzica każdej nowej lokalizacji.
        return locations.get(source.getElementLocations().get(0)).getParentNode();
    }

    /** Wywołać po utworzeniu wszystkich węzłów. Zachowujemy kolejność w obu kierunkach. */
    public void connect(List<? extends Transition> originals) {
        for (var entry : locations.entrySet()) {
            for (Arc arc : entry.getKey().getOutArcs()) {
                ElementLocation end = locations.get(arc.getEndLocation());
                if (end == null)
                    throw new IllegalArgumentException("Arc outside the simulation network");
                // Konstruktor z dwoma końcami wykrywa READARC automatycznie.
                // Tu typ i partner są już znane, również dla NORMAL w obie strony.
                var copy = new Arc(entry.getValue(), arc.getArcType());
                copy.importOnlySetID(arc.getID());
                copy.modifyEndLocation(end);
                copy.setEndPoint(null);
                copy.checkIsCorect(end);
                for (int color = 0; color < 6; color++)
                    copy.setColorWeight(arc.getColorWeight(color), color);
                arcs.put(arc, copy);
            }
        }
        for (var entry : locations.entrySet()) {
            for (Arc arc : entry.getKey().getInArcs()) {
                Arc copy = arcs.get(arc);
                if (copy == null)
                    throw new IllegalArgumentException("Missing input arc in the simulation network");
                entry.getValue().addInArc(copy);
                Arc partner = arcs.get(arc.getVisualPartner());
                if (partner != null && copy.getVisualPartner() == null)
                    Arc.restorePair(copy, partner, arc.isDoubleArc());
            }
        }
        for (Transition original : originals) {
            var transition = (Transition) node(original);
            transition.setKnockout(original.isKnockedOut());
            transition.fpnExtension.setFunctional(original.fpnExtension.isFunctional());
            var functions = original.fpnExtension.accessFunctionsList();
            if (functions == null)
                continue;
            for (FunctionContainer old : functions) {
                Arc arc = arcs.get(old.arc);
                if (arc == null)
                    continue;
                var copy = new FunctionContainer(transition);
                copy.arc = arc;
                copy.fID = old.fID;
                copy.inTransArc = old.inTransArc;
                copy.simpleExpression = old.simpleExpression;
                copy.correct = old.correct;
                copy.enabled = old.enabled;
                copy.currentValue = old.currentValue;
                old.involvedPlaces.forEach((name, place) -> copy.involvedPlaces.put(name, (Place) node(place)));
                transition.fpnExtension.accessFunctionsList().add(copy);
            }
        }
    }
}
