package holmes.files.io;

import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.TransitionProfiles;
import holmes.petrinet.data.TransitionProfiles.Profile;
import holmes.petrinet.data.TransitionProfiles.Snapshot;
import holmes.petrinet.elements.Transition;
import holmes.petrinet.elements.TransitionXTPN;
import holmes.petrinet.elements.TransitionXTPN.Interval;
import holmes.petrinet.elements.TransitionXTPN.Timing;

import java.io.BufferedWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Optional extension after the state manager block. Nothing here changes the live timings. */
final class ProjectProfileIO {
    static final String HEADER = "XTPNTransitionProfiles";
    static final String SECTION = "XTPN Transition Profiles";

    private ProjectProfileIO() {}

    static Snapshot forSave(PetriNet net, List<Transition> order) throws IOException {
        Snapshot data = net.accessTransitionProfiles().snapshot();
        if (!data.transitions().equals(order))
            throw new IOException("Transition order changed. Start Save again.");
        TransitionProfiles.validate(data.profiles(), data.selected(), order.size());
        var encoder = StandardCharsets.UTF_8.newEncoder();
        for (Profile p : data.profiles())
            if (!encoder.canEncode(p.description()))
                throw new IOException("Invalid Unicode in an α/β profile description.");
        return data;
    }

    static void write(BufferedWriter out, Snapshot data) throws IOException {
        int n = data.transitions().size();
        out.write("<" + SECTION + ">\n  version=1\n  transitions=" + n
                + "\n  count=" + data.profiles().size() + "\n  selected=" + (data.selected() + 1) + "\n");
        int row = 0;
        for (Profile profile : data.profiles()) {
            // Preserve literal markup, tabs, leading spaces and line endings, including empty text.
            byte[] text = profile.description().getBytes(StandardCharsets.UTF_8);
            out.write("  profile=" + (++row) + "\n    description=" + Base64.getEncoder().encodeToString(text) + "\n");
            for (int t = 0; t < n; t++) {
                Timing value = profile.timings().get(t);
                out.write("    t" + t + "=" + bounds(value.alpha()) + ";" + bounds(value.beta()) + "\n");
            }
        }
        out.write("<" + SECTION + " end>\n");
    }

    private static String bounds(Interval i) {
        return i.enabled() + ";" + i.min() + ";" + i.max();
    }

    /** Parse on the detached project. Issues require explicit recovery before installing any rows. */
    static void read(ProjectDocument file, PetriNet net) {
        if (net.getProjectType() != PetriNet.GlobalNetType.XTPN) {
            if (file.declared(HEADER) || file.has(SECTION))
                file.problem("Ignoring α/β profiles in a non-xTPN project.");
            return;
        }
        var transitions = net.getTransitions().stream().map(TransitionXTPN.class::cast).toList();
        if (file.has(SECTION)) {
            try {
                parse(file, net, transitions.size());
                return;
            } catch (IllegalArgumentException ex) {
                file.problem(SECTION + ": " + ex.getMessage() + " Creating one profile from Net.");
            }
        } else if (file.declared(HEADER)) {
            file.problem(SECTION + " is missing. Creating one profile from Net.");
        }
        // Older projects never declared this section. Derive their first profile without a warning.
        net.accessTransitionProfiles().install(List.of(TransitionProfiles.fromNet(transitions)), 0);
    }

    private static void parse(ProjectDocument file, PetriNet net, int n) {
        List<String> lines = file.body(SECTION);
        if (lines.size() < 4 || !lines.get(0).trim().equals("version=1"))
            throw new IllegalArgumentException("Invalid header or unsupported version.");
        if (number(lines.get(1), "transitions") != n)
            throw new IllegalArgumentException("Wrong number of transitions.");
        // A missing count or selection does not invalidate otherwise complete, numbered rows.
        int first = 2;
        int count = lines.get(first).trim().startsWith("count=") ? number(lines.get(first++), "count") : -1;
        int requested = lines.get(first).trim().startsWith("selected=") ? number(lines.get(first++), "selected") : -1;
        int selected = -1, row = 0;
        var profiles = new ArrayList<Profile>();
        for (int start = first, end; start < lines.size(); start = end) {
            end = start + 1;
            while (end < lines.size() && !lines.get(end).trim().startsWith("profile=")) end++;
            if (number(lines.get(start), "profile") != ++row)
                throw new IllegalArgumentException("Missing, duplicate or out-of-order profile ID.");
            try {
                var profile = parseProfile(lines.subList(start + 1, end), n);
                if (requested == row) selected = profiles.size();
                profiles.add(profile);
            } catch (IllegalArgumentException | CharacterCodingException ex) {
                file.problem("Skipping invalid α/β profile " + row + ". " + ex.getMessage());
            }
        }
        if (profiles.isEmpty()) throw new IllegalArgumentException("No valid profiles.");
        if (row != count) file.problem(SECTION + ": missing or incorrect count. Found " + row + " profiles.");
        if (selected < 0) file.problem("Selected α/β profile is unavailable. Using the first valid profile.");
        net.accessTransitionProfiles().install(profiles, Math.max(0, selected));
    }

    private static int number(String line, String key) {
        try {
            return Integer.parseInt(field(line, key));
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static String field(String line, String key) {
        String text = line.trim();
        if (!text.startsWith(key + "=")) throw new IllegalArgumentException("Expected " + key + ".");
        return text.substring(key.length() + 1);
    }

    private static Profile parseProfile(List<String> lines, int n) throws CharacterCodingException {
        if (lines.size() != n + 1) throw new IllegalArgumentException("Missing or extra profile data.");
        String encoded = field(lines.get(0), "description");
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (!Base64.getEncoder().encodeToString(bytes).equals(encoded))
            throw new IllegalArgumentException("Invalid profile description.");
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        var values = new ArrayList<Timing>();
        for (int t = 0; t < n; t++) {
            String[] parts = field(lines.get(t + 1), "t" + t).split(";", -1);
            if (parts.length != 6) throw new IllegalArgumentException("Expected six values at t" + t + ".");
            var timing = new Timing(interval(parts, 0), interval(parts, 3));
            timing.validate("t" + t);
            values.add(timing);
        }
        return new Profile(text, values);
    }

    private static Interval interval(String[] parts, int offset) {
        boolean on = switch (parts[offset]) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid mode flag.");
        };
        return new Interval(on, bound(parts[offset + 1]), bound(parts[offset + 2]));
    }

    private static double bound(String token) {
        // The writer uses the shortest round-tripping decimal. Reject overflow and silent underflow.
        try {
            double value = Double.parseDouble(token);
            if (Double.isFinite(value) && BigDecimal.valueOf(value).compareTo(new BigDecimal(token)) == 0)
                return value;
        } catch (NumberFormatException ignored) { }
        throw new IllegalArgumentException("Invalid time bound.");
    }
}
