package holmes.petrinet.data;

import holmes.darkgui.GUIController;
import holmes.darkgui.GUIManager;
import holmes.darkgui.StateAccess;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.petrinet.elements.TransitionXTPN.Timing;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Independent of the selected p-state. The reference is for comparison only.
 * Rows are immutable. The list of logical transitions defines their column order.
 * Live edits are serialized on the Swing event thread. The reader builds a detached model.
 */
public final class TransitionProfiles {
    public record Profile(String description, List<Timing> timings) {
        public Profile {
            Objects.requireNonNull(description);
            timings = List.copyOf(timings);
        }
    }

    public record Snapshot(List<TransitionXTPN> transitions, List<Profile> profiles, int selected) {
        public Snapshot {
            transitions = List.copyOf(transitions);
            profiles = List.copyOf(profiles);
        }
    }

    private final PetriNet project;
    private Snapshot data;

    TransitionProfiles(PetriNet project) {
        this.project = project;
    }

    public static Profile fromNet(List<TransitionXTPN> transitions) {
        return new Profile("", transitions.stream().map(TransitionXTPN::timing).toList());
    }

    /** Validate stored values, not the current topology. A removed arc can block a later Apply. */
    public static void validate(List<Profile> profiles, int selected, int transitionCount) {
        if (selected < 0 || selected >= profiles.size())
            throw new IllegalArgumentException("Invalid reference profile I(" + (selected + 1) + ")");
        for (int p = 0; p < profiles.size(); p++) {
            var values = profiles.get(p).timings();
            if (values.size() != transitionCount)
                throw new IllegalArgumentException("Wrong number of transitions in I(" + (p + 1) + ")");
            for (int t = 0; t < values.size(); t++) {
                Timing value = values.get(t);
                if (!value.alpha().validForProject() || !value.beta().validForProject())
                    value.validate("I(" + (p + 1) + ") t" + t);
            }
        }
    }

    private List<TransitionXTPN> transitions() {
        var result = new ArrayList<TransitionXTPN>();
        for (var node : project.getNodes()) {
            if (node instanceof TransitionXTPN t)
                result.add(t);
            else if (node instanceof holmes.petrinet.elements.Transition)
                throw new IllegalStateException("Non-xTPN transition in a timing profile");
        }
        return result;
    }

    /** Project import. Never restore the saved reference over the actual network. */
    public void install(List<Profile> profiles, int selected) {
        var current = transitions();
        validate(profiles, selected, current.size());
        data = new Snapshot(current, profiles, selected);
    }

    public void reset() {
        data = null;
    }

    public Snapshot snapshot() {
        var current = transitions();
        if (data == null) {
            data = new Snapshot(current, List.of(fromNet(current)), 0);
        } else if (!sameOrder(current, data.transitions())) {
            // Neither mutable array indices, names nor gIDs identify a transition across edits.
            var columns = new IdentityHashMap<TransitionXTPN, Integer>();
            for (int i = 0; i < data.transitions().size(); i++)
                columns.put(data.transitions().get(i), i);
            var rows = new ArrayList<Profile>(data.profiles().size());
            for (var row : data.profiles()) {
                var values = new ArrayList<Timing>(current.size());
                for (var t : current) {
                    Integer old = columns.get(t);
                    values.add(old == null ? t.timing() : row.timings().get(old));
                }
                rows.add(new Profile(row.description(), values));
            }
            data = new Snapshot(current, rows, data.selected());
        }
        return data;
    }

    private static boolean sameOrder(List<TransitionXTPN> a, List<TransitionXTPN> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++)
            if (a.get(i) != b.get(i)) return false;
        return true;
    }

    /** Also used by the profile preview after taking a snapshot. */
    public String problem(int transition, Timing value) {
        if (data == null || transition < 0 || transition >= data.transitions().size() || value == null
                || !value.alpha().validForProject() || !value.beta().validForProject())
            return GUIManager.getLanguageManager().getText("SM9_invalidTiming").formatted(transition);
        var t = data.transitions().get(transition);
        if (value.immediateAt(GUIManager.getDefaultGUIManager().simSettings.getCalculationsAccuracy())
                && (t.isInputTransition() || t.isOutputTransition()))
            return GUIManager.getLanguageManager().getText("SM9_boundary").formatted(transition);
        return "";
    }

    public String problem(int index) {
        snapshot();
        if (!valid(index))
            return GUIManager.getLanguageManager().getText("SM9_invalidProfile");
        var values = data.profiles().get(index).timings();
        for (int i = 0; i < values.size(); i++) {
            String error = problem(i, values.get(i));
            if (!error.isEmpty()) return error;
        }
        return "";
    }

    private boolean editable() {
        var gui = GUIManager.getDefaultGUIManager();
        if (gui.getWorkspace().getProject() != project || project.accessTransitionProfiles() != this
                || GUIController.access().getCurrentNetType() != PetriNet.GlobalNetType.XTPN
                || !project.acceptsSimulatorFamily(true) || StateAccess.busy())
            return false;
        snapshot();
        return true;
    }

    private boolean valid(int index) {
        return index >= 0 && index < data.profiles().size();
    }

    private boolean update(List<Profile> rows, int selected) {
        if (selected != data.selected() || !rows.equals(data.profiles())) {
            data = new Snapshot(data.transitions(), rows, selected);
            GUIManager.getDefaultGUIManager().markNetChange();
        }
        return true;
    }

    private boolean replace(int index, Profile profile) {
        var rows = new ArrayList<>(data.profiles());
        rows.set(index, profile);
        return update(rows, data.selected());
    }

    private boolean append(Profile profile) {
        var rows = new ArrayList<>(data.profiles());
        rows.add(profile);
        return update(rows, data.selected());
    }

    private Profile captureNet(String description) {
        var values = fromNet(data.transitions()).timings();
        for (var value : values)
            if (!value.alpha().validForProject() || !value.beta().validForProject()) return null;
        return new Profile(description, values);
    }

    public boolean capture(String description) {
        if (description == null || !editable()) return false;
        var profile = captureNet(description);
        return profile != null && append(profile);
    }

    public boolean duplicate(int index) {
        if (!editable() || !valid(index)) return false;
        return append(data.profiles().get(index));
    }

    public boolean rename(int index, String description) {
        if (description == null || !editable() || !valid(index)) return false;
        return replace(index, new Profile(description, data.profiles().get(index).timings()));
    }

    public boolean overwrite(int index) {
        if (!editable() || !valid(index)) return false;
        var profile = captureNet(data.profiles().get(index).description());
        return profile != null && replace(index, profile);
    }

    public boolean edit(int index, int transition, Timing value) {
        if (!editable() || !valid(index) || !problem(transition, value).isEmpty()) return false;
        var row = data.profiles().get(index);
        var values = new ArrayList<>(row.timings());
        values.set(transition, value);
        return replace(index, new Profile(row.description(), values));
    }

    public boolean delete(int index) {
        if (!editable() || !valid(index) || data.profiles().size() < 2) return false;
        var rows = new ArrayList<>(data.profiles());
        rows.remove(index);
        int ref = data.selected();
        if (ref == index) ref = 0;
        else if (ref > index) ref--;
        return update(rows, ref);
    }

    public boolean select(int index) {
        return editable() && valid(index) && update(data.profiles(), index);
    }

    /** Values stored behind two OFF switches still compare unequal but cannot change a running clock. */
    public boolean affectsTiming(int index) {
        if (data == null || !valid(index)) return false;
        var values = data.profiles().get(index).timings();
        for (int i = 0; i < values.size(); i++) {
            var before = data.transitions().get(i).timing();
            var after = values.get(i);
            if (after.alpha().affectsTimingComparedTo(before.alpha())
                    || after.beta().affectsTimingComparedTo(before.beta())) return true;
        }
        return false;
    }

    /** Preflight the entire row before touching any transition, reference or running clock. */
    public boolean apply(int index) {
        if (!editable() || !problem(index).isEmpty()) return false;
        boolean restart = affectsTiming(index);
        var values = data.profiles().get(index).timings();
        boolean changed = false;
        for (int i = 0; i < values.size(); i++) {
            var t = data.transitions().get(i);
            if (!values.get(i).equals(t.timing())) {
                t.applyTiming(values.get(i));
                changed = true;
            }
        }
        if (!changed) return update(data.profiles(), index);

        data = new Snapshot(data.transitions(), data.profiles(), index);
        if (restart) project.invalidateXTPNContinuation();
        var gui = GUIManager.getDefaultGUIManager();
        gui.markNetChange();
        project.repaintAllGraphPanels();
        var box = gui.getPropertiesBox();
        if (box != null && box.getCurrentDockWindow() != null)
            box.getCurrentDockWindow().refreshXTPNTransition(project);
        return true;
    }
}
