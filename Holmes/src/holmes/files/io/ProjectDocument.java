package holmes.files.io;

import holmes.petrinet.data.PetriNet;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Top-level delimiters are in column zero. A missing block cannot consume the next one. */
final class ProjectDocument {
    static final String PN = "States data", XTPN = "States XTPN data", META = "State manager data";
    private static final Set<String> SECTIONS = Set.of("Net data", "Invariants data", "PlaceInv data",
            "MCT data", PN, XTPN, "Firing rates data", "SSA vectors data", META, ProjectProfileIO.SECTION);
    private final Map<String, List<String>> sections = new HashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final List<String> header;
    private String date = "";
    private String explicitType;
    boolean legacyEncoding;

    ProjectDocument(byte[] bytes) throws IOException {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            // Files written by older Windows JREs using the Polish system code page.
            text = Charset.forName("windows-1250").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            legacyEncoding = true;
        }
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<String> lines = text.lines().toList();
        int open = lines.indexOf("<Project blocks>"), close = lines.indexOf("</Project blocks>");
        if (open < 0 || close <= open) throw new IOException("Missing or incomplete project header.");
        header = lines.subList(0, close + 1);
        for (String line : header) {
            if (line.startsWith("Date:")) date = line.substring(5).trim().replace('-', '/');
            if (line.startsWith("Net type:")) {
                if (explicitType != null) throw new IOException("Duplicate Net type.");
                explicitType = line.substring(9).trim();
            }
        }
        if (header.stream().filter(line -> line.trim().equalsIgnoreCase("<" + ProjectProfileIO.HEADER + ">")).count() > 1)
            throw new IOException("Duplicate transition profile declaration.");
        String block = null;
        int from = -1;
        for (int i = close + 1; i < lines.size(); i++) {
            String tag = lines.get(i).stripTrailing();
            if (!tag.startsWith("<") || !tag.endsWith(">")) continue;
            String name = tag.substring(1, tag.length() - 1);
            if (SECTIONS.contains(name)) {
                if (block != null) incomplete(block, lines.subList(from, i));
                if (sections.containsKey(name)) throw new IOException("Duplicate section " + tag);
                block = name;
                from = i + 1;
            } else if (block != null && name.equals(block + " end")) {
                sections.put(block, lines.subList(from, i));
                block = null;
            } else if (name.equals(ProjectProfileIO.SECTION + " end")) {
                throw new IOException("Unexpected transition profile end marker.");
            }
        }
        if (block != null) incomplete(block, lines.subList(from, lines.size()));
        if (!has("Net data")) throw new IOException("No network section.");
        if (declared("StateManagerSelection") && !has(META))
            problem("Missing selection data. X defaults to the first row.");
        if (declared("FiringRatesData") && !has("Firing rates data"))
            problem("Missing firing rates. Creating a default vector.");
        if (declared("SSAmatrix") && !has("SSA vectors data"))
            problem("Missing SSA data. Creating a default vector.");
    }

    private void incomplete(String section, List<String> body) throws IOException {
        if (section.equals("Net data"))
            throw new IOException("Incomplete section <" + section + ">.");
        problem(section + " has no closing marker.");
        sections.put(section, body);
    }

    boolean declared(String name) {
        return header.stream().anyMatch(line -> line.trim().equalsIgnoreCase("<" + name + ">"));
    }

    boolean has(String name) { return sections.containsKey(name); }
    List<String> body(String name) { return sections.getOrDefault(name, List.of()); }
    String projectName() {
        for (String line : header)
            if (line.startsWith("Project name:")) return line.substring(13).stripLeading();
        return "default";
    }

    BufferedReader reader(String name) {
        return new BufferedReader(new StringReader("<" + name + ">\n" + String.join("\n", body(name)) + "\n"));
    }

    int count(String section, String label) throws IOException {
        String start = "<" + label + ":";
        for (String raw : body(section)) {
            String line = raw.trim();
            if (line.startsWith(start) && line.endsWith(">")) {
                try {
                    int n = Integer.parseInt(line.substring(start.length(), line.length() - 1).trim());
                    if (n >= 0) return n;
                } catch (NumberFormatException ignored) { }
                break;
            }
        }
        throw new IOException("Invalid or missing " + label + " count in <" + section + ">.");
    }

    int optionalCount(String name, String label) {
        if (!has(name)) return 0;
        try {
            return count(name, label);
        } catch (IOException malformed) {
            return -1;
        }
    }

    boolean netTag(String label) {
        return body("Net data").stream().anyMatch(line -> line.stripLeading().startsWith("<" + label));
    }

    PetriNet.GlobalNetType netType() throws IOException {
        boolean enabled = netTag("Place XTPN status:true>") || netTag("Transition XTPN status:true>")
                || netTag("Transition type:XTPN>") || netTag("Arc: XTPN;") || netTag("Arc: XINH;");
        boolean disabled = netTag("Place XTPN status:false>") || netTag("Transition XTPN status:false>");
        if (explicitType != null) {
            PetriNet.GlobalNetType type;
            try {
                type = PetriNet.GlobalNetType.valueOf(explicitType);
            } catch (IllegalArgumentException ex) {
                throw new IOException("Unsupported net type: " + explicitType);
            }
            if (type != PetriNet.GlobalNetType.XTPN && enabled)
                throw new IOException("Net type conflicts with xTPN nodes or arcs.");
            return type;
        }
        // Some historical PN writers also emitted inactive xTPN fields.
        if (enabled && disabled) throw new IOException("Mixed historical xTPN and PN status flags.");
        if (enabled || (!disabled && (has(XTPN) || netTag("Place XTPN gammaMode:")
                || netTag("Transition XTPN alphaMode:")))) return PetriNet.GlobalNetType.XTPN;
        return PetriNet.GlobalNetType.PN;
    }

    // Only the early July 2022 writer used ':' between places and ';' between ages.
    boolean earlySeparators() {
        return netTag("Place XTPN status:") && Pattern.matches("2022/07/(0[1-9]|1\\d|2[0-2])(\\s.*)?", date);
    }

    boolean emptyLegacyMCT() {
        if (!date.startsWith("2015/") || !has("MCT data")) return false;
        var rows = body("MCT data");
        return rows.size() >= 3 && rows.get(0).trim().equals("<MCT: 1>")
                && rows.get(1).trim().equals(";") && rows.get(2).trim().equals("<EOM>");
    }

    void problem(String issue) { problems.add(issue); }
    List<String> problems() { return problems; }
    String summary() {
        int n = Math.min(8, problems.size());
        return String.join("\n", problems.subList(0, n))
                + (n < problems.size() ? "\n… " + (problems.size() - n) + " more. See the log." : "");
    }
}
