package holmes.petrinet.data;

import holmes.darkgui.GUIManager;
import holmes.petrinet.elements.Arc;
import holmes.petrinet.elements.ElementLocation;
import holmes.petrinet.elements.Node;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.Transition;
import holmes.petrinet.elements.extensions.TransitionSPNExtension.StochaticsType;

import java.awt.Dimension;
import java.awt.Point;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.IdentityHashMap;

/** Native .project append. A keeps its identity. B is a private, disposable reader model. */
public final class ProjectAppend {
    private ProjectAppend() {}

    private static void require(boolean valid, String reason) {
        if (!valid) throw new IllegalArgumentException(reason);
    }

    /** Also used on A before the user chooses the second file. */
    public static void validateInput(PetriNet net) {
        require(net != null && !net.getNodes().isEmpty(), "Select a non-empty net.");
        require(net.getProjectType() == PetriNet.GlobalNetType.PN
                || net.getProjectType() == PetriNet.GlobalNetType.PN_extArcs,
                "Only classical PN projects can be joined here.");
        var ids = new HashSet<Integer>();
        var locations = new HashSet<ElementLocation>();
        var inputs = new HashSet<Arc>();
        var outputs = new HashSet<Arc>();
        for (Node node : net.getNodes()) {
            require(node != null && (node.getClass() == Place.class || node.getClass() == Transition.class),
                    "Subnets, coloured and xTPN nodes are not supported.");
            require(ids.add(node.getID()), "Duplicate node ID in the project.");
            if (node instanceof Place p) {
                require(!p.isColored && p.getPlaceType() == Place.PlaceType.PN, "Only classical places are supported.");
                require(p.getSSAvalue() == 0 && !p.isSSAconcentration(), "SSA place data are not supported.");
            } else {
                Transition t = (Transition) node;
                require(t.getTransType() == Transition.TransitionType.PN
                        && !t.timeExtension.isDPN() && !t.timeExtension.isTPN(),
                        "Only classical PN transitions are supported (check " + t.getName() + ").");
                require(!t.fpnExtension.isFunctional() && t.fpnExtension.accessFunctionsList().stream()
                        .noneMatch(f -> f.enabled || !f.simpleExpression.isEmpty()),
                        "Arc functions are not supported, including disabled formulas.");
                var type = t.spnExtension.getSPNtype();
                require((type == StochaticsType.NONE || type == StochaticsType.ST)
                        && t.spnExtension.getFiringRate() == 1
                        && (t.spnExtension.getSPNbox() == null || defaultRate(t.spnExtension.getSPNbox())),
                        "SPN transition data are not supported.");
            }
            var labels = node.getTextsLocations(GUIManager.locationMoveType.NAME);
            require(!node.getElementLocations().isEmpty() && labels.size() == node.getElementLocations().size()
                    && labels.stream().allMatch(el -> el != null && el.getPosition() != null),
                    "Missing location or name offset for " + node.getName() + ".");
            for (ElementLocation el : node.getElementLocations()) {
                require(el != null && el.getPosition() != null && el.getParentNode() == node && locations.add(el),
                        "Invalid location ownership for " + node.getName() + ".");
                require(el.getSheetID() == 0 && el.accessMetaInArcs().isEmpty() && el.accessMetaOutArcs().isEmpty(),
                        "Only a single sheet without subnets is supported.");
                for (Arc arc : el.getInArcs())
                    require(arc != null && arc.getEndLocation() == el && inputs.add(arc), "Invalid input arc.");
                for (Arc arc : el.getOutArcs())
                    require(arc != null && arc.getStartLocation() == el && outputs.add(arc), "Invalid output arc.");
            }
        }
        checkArcs(net, ids, inputs, outputs);
        checkMarkings(net);
        checkAuxiliaryVectors(net);
    }

    // The writer uses the endpoints' adjacency lists, the reader pairs by logical P/T.
    // Validate both views, otherwise a perfectly drawn read arc may change on reopening.
    private static void checkArcs(PetriNet net, Set<Integer> ids, Set<Arc> inputs, Set<Arc> outputs) {
        record Pair(Node place, Node transition) {}
        var groups = new HashMap<Pair, Arc>();
        var members = new HashSet<>(net.getArcs());
        for (Arc arc : net.getArcs()) {
            require(arc != null && inputs.remove(arc) && outputs.remove(arc), "Inconsistent arc endpoints.");
            require(ids.add(arc.getID()), "Duplicate arc ID in the project.");
            boolean read = arc.getArcType() == Arc.TypeOfArc.READARC;
            require((read || arc.getArcType() == Arc.TypeOfArc.NORMAL) && !arc.arcXTPNbox.isXTPN()
                    && !arc.arcXTPNbox.isXTPNinhibitor(), "Unsupported arc type: " + arc.getArcType() + ".");
            require(arc.getWeight() > 0, "Arc weights must be positive.");
            Node from = arc.getStartNode(), to = arc.getEndNode();
            require((from instanceof Place) != (to instanceof Place), "Expected an arc between P and T.");
            Pair key = from instanceof Place ? new Pair(from, to) : new Pair(to, from);
            Arc first = groups.putIfAbsent(key, arc);
            Arc partner = arc.getVisualPartner();
            require(!read || (arc.getPairedArc() != null && arc.getPairedArc().getWeight() == arc.getWeight()),
                    "Incomplete READARC or inconsistent read weights.");
            if (partner != null)
                require(members.contains(partner) && partner.getVisualPartner() == arc
                        && partner.getArcType() == arc.getArcType()
                        && partner.getStartLocation() == arc.getEndLocation()
                        && partner.getEndLocation() == arc.getStartLocation()
                        && (read || arc.isDoubleArc()), "Inconsistent READARC or DOUBLE ARC.");
            if (first != null)
                require(first == partner, "Ambiguous arcs between " + from.getName() + " and " + to.getName() + ".");
            for (Point bend : arc.accessBreaks())
                require(bend != null && bend.x >= 0 && bend.y >= 0 && !(bend.x == 99999 && bend.y == 11111),
                        "An arc bend cannot be stored in .project.");
        }
        require(inputs.isEmpty() && outputs.isEmpty(), "Some arcs are missing from the project.");
    }

    private static void checkMarkings(PetriNet net) {
        var states = net.accessStatesManager();
        var rows = states.accessStateMatrix();
        require(states.canChangePlaces() && states.selectedStatePN >= 0 && states.selectedStatePN < rows.size(),
                "The PN markings do not match the places or the selected row is invalid.");
        require(states.captureProblem(false).isEmpty(), "Invalid token count in the drawing.");
        for (StatePlacesVector row : rows) {
            require(row.getStateType() != null && row.getStateType().matches("[\\p{L}][\\p{L}\\p{N}_. -]*")
                    && row.getDescription() != null && row.accessVector().stream()
                    .allMatch(v -> v != null && P_StateManager.validCount(v)), "Invalid stored PN marking.");
        }
    }

    private static boolean defaultRate(SPNtransitionData v) {
        return v != null && v.sType == StochaticsType.ST && ("1.0".equals(v.ST_function) || "1".equals(v.ST_function))
                && v.IM_priority == 0 && v.DET_delay == 0 && v.SCH_rep == 0
                && "".equals(v.SCH_start) && "".equals(v.SCH_end);
    }

    private static void checkAuxiliaryVectors(PetriNet net) {
        var rates = net.accessFiringRatesManager();
        require(rates != null && rates.selectedVector == 0 && rates.accessSPNmatrix().size() == 1,
                "Expected one default firing rate vector.");
        var fr = rates.getSPNdataVector(0);
        require(fr.getSPNtype() == SPNdataVector.SPNvectorSuperType.SPN
                && fr.getSize() == net.getTransitions().size() && fr.accessVector().stream().allMatch(ProjectAppend::defaultRate),
                "Non-default or incomplete firing rates are not supported.");
        var ssa = net.accessSSAmanager();
        require(ssa.selectedSSAvector == 0 && ssa.accessSSAmatrix().size() == 1,
                "Expected one default SSA vector.");
        var row = ssa.getSSAvector(0);
        require(row.getType() == SSAplacesVector.SSAdataType.MOLECULES && row.getVolume() == 0
                && row.getSize() == net.getPlaces().size() && row.accessVector().stream().allMatch(v -> v != null && v == 0),
                "Non-default or incomplete SSA data are not supported.");
    }

    public static void validate(PetriNet a, PetriNet b) {
        require(a != b, "Use a separate reader model for the second network.");
        validateInput(a);
        validateInput(b);
        var existing = new HashSet<>(a.getNodes());
        require(b.getNodes().stream().noneMatch(existing::contains), "The two projects share live objects.");
    }

    /** A keeps its identity and all its data. Each B location becomes a portal of A. */
    public record Link(Node a, Node b) {}

    public static void validateLinks(PetriNet a, PetriNet b, List<Link> links) {
        require(a != b, "Use a separate reader model for the second network.");
        validateLinks(a.getNodes(), a.getArcs(), b.getNodes(), b.getArcs(), links);
    }

    private record Ends(Node place, Node transition) {
        static Ends of(Arc arc) {
            return arc.getStartNode() instanceof Place
                    ? new Ends(arc.getStartNode(), arc.getEndNode()) : new Ends(arc.getEndNode(), arc.getStartNode());
        }
    }

    private static IdentityHashMap<Node,String> numbers(List<Node> nodes) {
        var ids = new IdentityHashMap<Node,String>();
        int p = 0, t = 0;
        for (Node node : nodes) {
            if (node instanceof Place) ids.put(node, "p" + p++);
            if (node instanceof Transition) ids.put(node, "t" + t++);
        }
        return ids;
    }

    // Shared by the preview and the final check. No indexes from a sorted JTable.
    public static void validateLinks(List<Node> nodesA, List<Arc> arcsA, List<Node> nodesB, List<Arc> arcsB,
                                     List<Link> links) {
        require(links != null, "Missing planned pairs.");
        if (links.isEmpty()) return;
        var left = numbers(nodesA);
        var right = numbers(nodesB);
        var usedA = new IdentityHashMap<Node,Node>();
        var mapped = new IdentityHashMap<Node,Node>();
        for (Link link : links) {
            require(link != null && left.containsKey(link.a) && right.containsKey(link.b)
                    && link.a != link.b, "A planned node is no longer available. Review the pairs.");
            require((link.a instanceof Place) == (link.b instanceof Place),
                    "Pair a place with a place or a transition with a transition.");
            require(usedA.put(link.a, link.b) == null, "A." + left.get(link.a) + " is already paired. Remove its pair first.");
            require(mapped.put(link.b, link.a) == null, "B." + right.get(link.b) + " is already paired. Remove its pair first.");
        }
        // Even two ordinary arcs in opposite directions are ambiguous if they
        // would meet via different locations. Never invent a READARC on reload.
        var existing = new HashMap<Ends,Arc>();
        for (Arc arc : arcsA) existing.putIfAbsent(Ends.of(arc), arc);
        for (Arc arc : arcsB) {
            Ends inB = Ends.of(arc);
            Node p = mapped.get(inB.place), t = mapped.get(inB.transition);
            if (p == null || t == null) continue;
            Arc other = existing.get(new Ends(p, t));
            if (other != null) {
                String type = other.getArcType() == Arc.TypeOfArc.READARC ? "a READARC"
                        : other.isDoubleArc() ? "a DOUBLE ARC" : "an arc";
                throw new IllegalArgumentException("A." + left.get(p) + " and A." + left.get(t)
                        + " already have " + type + ". Conflict with B." + right.get(inB.place)
                        + " and B." + right.get(inB.transition) + ". Remove one pair.");
            }
        }
    }

    /** Legacy Snoopy already owns its import lists. Consume only the paired B nodes. */
    public static void attachSnoopyPairs(PetriNet a, ArrayList<Node> nodes, List<Arc> arcs, List<Link> pairs, int dy) {
        validateLinks(a.getNodes(), a.getArcs(), nodes, arcs, pairs);
        if (pairs.isEmpty()) return;
        var attached = new ArrayList<Portal>();
        try {
            for (Link link : pairs) {
                for (ElementLocation el : link.b.getElementLocations()) {
                    Point p = el.getPosition();
                    el.forceSetPosition(new Point(p.x, Math.addExact(p.y, dy)));
                    el.setSheetID(0);
                }
                var portal = new Portal(link);
                attached.add(portal);
                portal.attach();
                nodes.remove(link.b);
            }
        } catch (RuntimeException ex) {
            for (Portal portal : attached) portal.restore();
            throw ex;
        }
    }

    /** Record original list sizes so the live node can be restored even after a partial transfer. */
    private static final class Portal {
        private static final GUIManager.locationMoveType[] LABELS = {
                GUIManager.locationMoveType.NAME, GUIManager.locationMoveType.ALPHA,
                GUIManager.locationMoveType.BETA, GUIManager.locationMoveType.GAMMA, GUIManager.locationMoveType.TAU
        };
        private final Node keep, incoming;
        private final int locations;
        private final boolean wasPortal;
        private final int[] offsets = new int[LABELS.length];

        Portal(Link link) {
            keep = link.a;
            incoming = link.b;
            locations = keep.getElementLocations().size();
            wasPortal = keep.isPortal();
            for (int i = 0; i < LABELS.length; i++) offsets[i] = keep.getTextsLocations(LABELS[i]).size();
        }

        void attach() {
            // Arc endpoints reference ElementLocation directly. Preserve the actual locations,
            // partner links, bends and local adjacency lists, including B's existing portals.
            for (ElementLocation el : incoming.getElementLocations()) {
                keep.getElementLocations().add(el);
                el.setParentNode(keep);
            }
            keep.setPortal(true);
            for (var label : LABELS) {
                var target = keep.getTextsLocations(label);
                var from = incoming.getTextsLocations(label);
                if (target.isEmpty() && from.isEmpty()) continue;
                // Unused offsets may be sparse in legacy PN projects.
                while (target.size() < locations) target.add(new ElementLocation(0, new Point(), keep));
                for (int i = 0; i < incoming.getElementLocations().size(); i++) {
                    var offset = i < from.size() ? from.get(i) : null;
                    Point point = offset == null || offset.getPosition() == null ? new Point() : new Point(offset.getPosition());
                    target.add(new ElementLocation(0, point, keep));
                }
            }
        }

        void restore() {
            var list = keep.getElementLocations();
            for (int i = locations; i < list.size(); i++) list.get(i).setParentNode(incoming);
            list.subList(locations, list.size()).clear();
            keep.setPortal(wasPortal);
            for (int i = 0; i < LABELS.length; i++) {
                var target = keep.getTextsLocations(LABELS[i]);
                target.subList(offsets[i], target.size()).clear();
            }
        }
    }

    private static <T> void appendUnpaired(List<T> target, List<T> source, boolean[] paired) {
        for (int i = 0; i < paired.length; i++) if (!paired[i]) target.add(source.get(i));
    }

    private static StatePlacesVector join(StatePlacesVector left, StatePlacesVector right,
                                          String type, String description, boolean[] paired) {
        StatePlacesVector row = new StatePlacesVector();
        row.accessVector().addAll(left.accessVector());
        appendUnpaired(row.accessVector(), right.accessVector(), paired);
        row.setStateType(type);
        row.setDescription(description);
        return row;
    }

    /** Keep X(A)'s index. The two selected rows meet exactly once. Never restore a row on the drawing. */
    private static ArrayList<StatePlacesVector> markings(P_StateManager a, P_StateManager b, boolean[] paired) {
        StatePlacesVector xa = a.getStatePN(a.selectedStatePN), xb = b.getStatePN(b.selectedStatePN);
        var result = new ArrayList<StatePlacesVector>();
        for (var row : a.accessStateMatrix()) {
            String description = row.getDescription();
            if (row == xa && !xb.getDescription().isBlank() && !xb.getDescription().equals(description)) {
                String suffix = "\n[B] " + xb.getDescription();
                if (!description.endsWith(suffix)) description += suffix;
            }
            result.add(join(row, xb, row.getStateType(), description, paired));
        }
        for (int i = 0; i < b.accessStateMatrix().size(); i++) {
            if (i == b.selectedStatePN) continue;
            var row = b.getStatePN(i);
            String description = row.getDescription();
            result.add(join(xa, row, row.getStateType(), description.startsWith("[B] ") ? description : "[B] " + description, paired));
        }
        return result;
    }

    /** Include bends and label offsets. Keep the two fragments on the same 20 px grid. */
    private static final class Bounds {
        long left = Long.MAX_VALUE, top = Long.MAX_VALUE, right, bottom;

        private void include(long x, long y) {
            left = Math.min(left, x);
            top = Math.min(top, y);
            right = Math.max(right, x);
            bottom = Math.max(bottom, y);
        }

        Bounds(PetriNet net, IdentityHashMap<Node,Node> mapped) {
            for (Node node : net.getNodes()) {
                var labels = node.getTextsLocations(GUIManager.locationMoveType.NAME);
                long halfName = Math.max(20, mapped.getOrDefault(node, node).getName().length() * 5L);
                for (int i = 0; i < node.getElementLocations().size(); i++) {
                    Point p = node.getElementLocations().get(i).getPosition();
                    Point label = labels.get(i).getPosition();
                    long x = (long)p.x + label.x, y = (long)p.y + label.y + node.getRadius() + 15;
                    include(p.x, p.y);
                    include(x - halfName, y);
                    include(x + halfName, y);
                }
            }
            for (Arc arc : net.getArcs())
                for (Point bend : arc.accessBreaks()) include(bend.x, bend.y);
        }
    }

    private record Layout(int dx, int dy, Dimension canvas) {
        private static Layout plan(PetriNet a, PetriNet b, boolean right, IdentityHashMap<Node,Node> mapped) {
            Bounds base = new Bounds(a, mapped), incoming = new Bounds(b, mapped);
            long dx = right ? base.right + 120 - incoming.left : Math.max(0, 40 - incoming.left);
            long dy = right ? Math.max(0, 40 - incoming.top) : base.bottom + 120 - incoming.top;
            dx = Math.floorDiv(dx + 19, 20) * 20;
            dy = Math.floorDiv(dy + 19, 20) * 20;
            long width = Math.max(base.right, incoming.right + dx) + 100;
            long height = Math.max(base.bottom, incoming.bottom + dy) + 100;
            // GraphPanel converts between logical and screen pixels using integer arithmetic.
            require(width <= Integer.MAX_VALUE / 100 && height <= Integer.MAX_VALUE / 100
                    && Math.abs(dx) <= Integer.MAX_VALUE && Math.abs(dy) <= Integer.MAX_VALUE,
                    "Coordinates exceed the supported sheet size.");
            for (Arc arc : b.getArcs())
                for (Point bend : arc.accessBreaks())
                    require(bend.x + dx != 99999 || bend.y + dy != 11111,
                            "A bend would become a reserved .project marker. Try the other direction.");
            return new Layout((int)dx, (int)dy, new Dimension((int)width, (int)height));
        }
    }

    private record Counters(int next, int place, int transition) {
        static Counters current() {
            String[] v = IdGenerator.getCurrentValues().split(";");
            return new Counters(Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]));
        }

        void install() {
            IdGenerator.setStartId(next);
            IdGenerator.setPlaceId(place);
            IdGenerator.setTransitionId(transition);
        }

        Counters updated(PetriNet a, PetriNet b, int addP, int addT) {
            long start = next;
            for (Node node : a.getNodes()) start = Math.max(start, 1L + node.getID());
            for (Arc arc : a.getArcs()) start = Math.max(start, 1L + arc.getID());
            long g = start + addP + addT + b.getArcs().size();
            long p = Math.max(place, a.getPlaces().size()) + (long)addP;
            long t = Math.max(transition, a.getTransitions().size()) + (long)addT;
            require(g < Integer.MAX_VALUE && p < Integer.MAX_VALUE && t < Integer.MAX_VALUE,
                    "The project has no free identifiers.");
            return new Counters((int)g, (int)p, (int)t);
        }
    }

    /** Only the disposable B is edited. Labels are offsets, not absolute positions. */
    private static void prepare(PetriNet b, Layout layout, int firstId, IdentityHashMap<Node,Node> mapped) {
        int id = firstId;
        for (Node node : b.getNodes()) {
            if (!mapped.containsKey(node)) node.importOnlySetID(id++);
            for (ElementLocation el : node.getElementLocations()) {
                Point p = el.getPosition();
                el.forceSetPosition(new Point(p.x + layout.dx, p.y + layout.dy));
            }
            // No formulas passed validation. Drop blank fID caches containing B's former place numbers.
            if (node instanceof Transition t) t.fpnExtension.createNewFunctionsVector();
        }
        for (Arc arc : b.getArcs()) {
            arc.importOnlySetID(id++);
            arc.updateAllBreakPointsLocations(new Point(layout.dx, layout.dy));
        }
    }

    /**
     * Run on the EDT after confirmation. The detached B must be discarded after this call.
     * Keep A's live lists, which are also used by the graph panels. No resets, callbacks,
     * dialogs or file operations while they are being updated.
     */
    public static Dimension append(PetriNet a, PetriNet b, boolean right) {
        return append(a, b, right, List.of());
    }

    public static Dimension append(PetriNet a, PetriNet b, boolean right, List<Link> links) {
        validate(a, b);
        validateLinks(a, b, links);
        var mapped = new IdentityHashMap<Node,Node>();
        var portals = new ArrayList<Portal>();
        for (Link link : links) {
            mapped.put(link.b, link.a);
            portals.add(new Portal(link));
        }
        var places = b.getPlaces();
        var transitions = b.getTransitions();
        boolean[] pairedP = new boolean[places.size()], pairedT = new boolean[transitions.size()];
        int addP = 0, addT = 0;
        for (int i = 0; i < pairedP.length; i++) {
            pairedP[i] = mapped.containsKey(places.get(i));
            if (!pairedP[i]) addP++;
        }
        for (int i = 0; i < pairedT.length; i++) {
            pairedT[i] = mapped.containsKey(transitions.get(i));
            if (!pairedT[i]) addT++;
        }
        Layout layout = Layout.plan(a, b, right, mapped);
        var before = Counters.current();
        var after = before.updated(a, b, addP, addT);
        var states = a.accessStatesManager().accessStateMatrix();
        var oldRows = new ArrayList<>(states);
        var rows = markings(a.accessStatesManager(), b.accessStatesManager(), pairedP);
        var rates = a.accessFiringRatesManager().getSPNdataVector(0).accessVector();
        var ssa = a.accessSSAmanager().getSSAvector(0).accessVector();
        var nodes = a.getNodes();
        var arcs = a.getArcs();
        int n = nodes.size(), e = arcs.size(), p = ssa.size(), t = rates.size();
        prepare(b, layout, after.next - addP - addT - b.getArcs().size(), mapped);
        try {
            for (Portal portal : portals) portal.attach();
            for (Node node : b.getNodes()) if (!mapped.containsKey(node)) nodes.add(node);
            arcs.addAll(b.getArcs());
            appendUnpaired(rates, b.accessFiringRatesManager().getSPNdataVector(0).accessVector(), pairedT);
            appendUnpaired(ssa, b.accessSSAmanager().getSSAvector(0).accessVector(), pairedP);
            states.clear();
            states.addAll(rows);
            after.install();
            validateInput(a);
            return layout.canvas;
        } catch (RuntimeException | Error failure) {
            before.install();
            for (Portal portal : portals) portal.restore();
            nodes.subList(n, nodes.size()).clear();
            arcs.subList(e, arcs.size()).clear();
            rates.subList(t, rates.size()).clear();
            ssa.subList(p, ssa.size()).clear();
            states.clear();
            states.addAll(oldRows);
            throw failure;
        }
    }
}
