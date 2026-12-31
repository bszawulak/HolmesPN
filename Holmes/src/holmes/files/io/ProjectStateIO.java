package holmes.files.io;

import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.data.PetriNet;
import holmes.petrinet.data.StatePlacesVector;
import holmes.utilities.Tools;

import java.io.BufferedWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import static holmes.files.io.ProjectDocument.*;

/** The drawing, stored rows and X are independent. Never apply a row while reading or writing. */
final class ProjectStateIO {
    private final PetriNet net;
    private final P_StateManager states;
    private final int places;
    private final boolean xtpn;

    ProjectStateIO(PetriNet net) {
        this.net = net;
        states = net.accessStatesManager();
        places = net.getPlaces().size();
        xtpn = net.getProjectType() == PetriNet.GlobalNetType.XTPN;
    }

    private void checkDrawing() throws IOException {
        String issue = states.captureProblem(xtpn);
        if (!issue.isEmpty()) throw new IOException("Drawing: " + issue);
    }

    void validate() throws IOException {
        checkDrawing();
        validateRows(false);
        if (xtpn) validateRows(true);
    }

    private void validateRows(boolean timed) throws IOException {
        String name = timed ? XTPN : PN;
        int n = timed ? states.accessStateMatrixXTPN().size() : states.accessStateMatrix().size();
        int selected = timed ? states.selectedStateXTPN : states.selectedStatePN;
        if (selected < 0 || selected >= n) throw new IOException(name + ": invalid selection.");
        for (int i = 0; i < n; i++) {
            String prefix = name + ", row " + (i + 1);
            MultisetM m = timed ? states.getMultiset_M(i) : null;
            StatePlacesVector pn = timed ? null : states.getStatePN(i);
            if (timed ? m == null || !m.hasDimensions(places) : pn == null || pn.getSize() != places)
                throw new IOException(prefix + ": expected " + places + " places.");
            String type = timed ? m.getStateType() : pn.getStateType();
            String description = timed ? m.getDescription() : pn.getDescription();
            if (!validType(type) || description == null)
                throw new IOException(prefix + ": invalid state type or description.");
            for (int p = 0; p < places; p++) {
                // A stored age above today's gamma max is a valid, editable conflict.
                if (timed ? !m.hasValidCell(p) : pn.accessVector().get(p) == null
                        || !P_StateManager.validCount(pn.getTokens(p)))
                    throw new IOException(prefix + ", p" + p + ": invalid token data.");
            }
        }
    }

    private static boolean validType(String value) {
        return value != null && value.matches("[\\p{L}][\\p{L}\\p{N}_. -]*");
    }

    void writeRows(BufferedWriter out, boolean timed) throws IOException {
        String name = timed ? XTPN : PN;
        int n = timed ? states.accessStateMatrixXTPN().size() : states.accessStateMatrix().size();
        out.write("<" + name + ">\n  <States: " + (places == 0 ? 0 : n) + ">\n");
        if (places > 0) {
            for (int i = 0; i < n; i++) {
                StringJoiner row = new StringJoiner(";");
                if (timed) {
                    MultisetM m = states.getMultiset_M(i);
                    for (int p = 0; p < places; p++) {
                        var cell = m.accessMultiset_K(p);
                        if (!m.isPlaceStoredAsGammaActive(p)) row.add(cell.get(0).intValue() + "(C)");
                        else if (cell.isEmpty()) row.add("-1.0");
                        else {
                            StringJoiner ages = new StringJoiner(":");
                            for (Double age : cell) ages.add(age.toString());
                            row.add(ages.toString());
                        }
                    }
                } else {
                    for (Double count : states.getStatePN(i).accessVector()) row.add(count.toString());
                }
                out.write("    " + row + "\n");
                writeLabel(out, timed, i);
            }
        }
        out.write("  <EOSt>\n<" + name + " end>\n");
    }

    private void writeLabel(BufferedWriter out, boolean timed, int i) throws IOException {
        String type = timed ? states.getMultiset_M(i).getStateType() : states.getStatePN(i).getStateType();
        String text = timed ? states.getMultiset_M(i).getDescription() : states.getStatePN(i).getDescription();
        String encoded = Tools.convertToCode(text);
        // Keep the old representation except where its literal escape sequences are ambiguous.
        boolean escaped = text.contains("#5475") || text.contains("&nbsp;") || text.contains("\r")
                || text.contains("\t") || text.contains("<");
        if (escaped) encoded = Tools.convertToCode(text.replace("%", "%25").replace("&", "%26")
                .replace("#", "%23").replace("\r", "%0D").replace("\t", "%09").replace("<", "%3C"));
        out.write("    " + type + (escaped ? ";escaped" : ";") + "\n    " + encoded + "\n");
    }

    /** Extra fields after SSA are ignored by previous readers. Row numbers match m0(1), m0(2), ... */
    void writeSelection(BufferedWriter out) throws IOException {
        out.write("<" + META + ">\n  version=1\n");
        writeSelection(out, false);
        if (xtpn) writeSelection(out, true);
        out.write("<" + META + " end>\n");
    }

    private void writeSelection(BufferedWriter out, boolean timed) throws IOException {
        String key = timed ? "XTPN" : "PN";
        out.write("  selected" + key + "=" + ((timed ? states.selectedStateXTPN : states.selectedStatePN) + 1) + "\n");
        // Legacy readers cannot parse a zero-width vector. Only its labels need preserving.
        if (places == 0) {
            int n = timed ? states.accessStateMatrixXTPN().size() : states.accessStateMatrix().size();
            for (int i = 0; i < n; i++) {
                out.write("  empty" + key + "\n");
                writeLabel(out, timed, i);
            }
        }
    }

    void read(ProjectDocument file) throws IOException {
        checkDrawing();
        Map<String, String> fields = new HashMap<>();
        var zeroPN = new ArrayList<String>();
        var zeroX = new ArrayList<String>();
        var meta = file.body(META);
        if (file.has(META)) {
            if (meta.isEmpty() || !meta.get(0).trim().equals("version=1")) {
                file.problem("Unsupported state manager metadata. Selection defaults to row 1.");
            } else {
                for (int i = 1; i < meta.size(); i++) {
                    String line = meta.get(i).trim();
                    if (line.equals("emptyPN") || line.equals("emptyXTPN")) {
                        if (places != 0 || i + 2 >= meta.size()) {
                            file.problem("Unexpected empty state metadata.");
                            break;
                        }
                        var rows = line.equals("emptyPN") ? zeroPN : zeroX;
                        rows.add("");
                        rows.add(meta.get(++i));
                        rows.add(meta.get(++i));
                    } else {
                        String[] kv = line.split("=", 2);
                        if (kv[0].equals("selectedPN") || kv[0].equals("selectedXTPN")) {
                            if (kv.length != 2 || fields.putIfAbsent(kv[0], kv[1]) != null) {
                                fields.put(kv[0], "");
                                file.problem("Invalid or duplicate " + kv[0] + ".");
                            }
                        }
                    }
                }
            }
        }
        if (file.has(META) && !meta.isEmpty() && meta.get(0).trim().equals("version=1")
                && (!fields.containsKey("selectedPN") || (xtpn && !fields.containsKey("selectedXTPN"))))
            file.problem("Missing state selection. Defaulting to the first available row.");
        readTable(file, false, fields.get("selectedPN"), zeroPN);
        if (xtpn) readTable(file, true, fields.get("selectedXTPN"), zeroX);
        validate();
    }

    private void readTable(ProjectDocument file, boolean timed, String selection, List<String> zeroRows) throws IOException {
        String name = timed ? XTPN : PN;
        if (timed) states.removeAllMultisets_M(false);
        else states.resetPN(false);
        List<String> rows = zeroRows;
        if (!file.has(name) && (file.declared(timed ? "StatesXTPNMatrix" : "StatesMatrix") || selection != null))
            file.problem(name + " is missing. Creating one row from the drawing.");
        if (file.has(name)) {
            List<String> block = file.body(name);
            int start = !block.isEmpty() && block.get(0).trim().startsWith("<States:") ? 1 : 0;
            int end = block.size();
            if (end > start && block.get(end - 1).trim().equals("<EOSt>")) end--;
            else file.problem(name + ": missing <EOSt>.");
            int size = end - start;
            int declared = -1;
            try {
                if (start != 0) declared = file.count(name, "States");
            } catch (IOException ignored) { /* compared against the actual rows below */ }
            if (declared != size / 3 || size % 3 != 0)
                file.problem(name + ": expected " + (declared < 0 ? "a valid count" : declared + " rows")
                        + ", found " + size / 3 + " complete triples and " + size % 3 + " extra lines.");
            if (size > 0) rows = block.subList(start, end);
        }
        int requested = 1, selected = -1, kept = 0;
        if (selection != null) {
            try {
                requested = Integer.parseInt(selection);
                if (requested <= 0) throw new NumberFormatException();
            } catch (NumberFormatException ex) {
                requested = 1;
                file.problem(name + ": invalid selection. Using first available row.");
            }
        }
        boolean early = timed && file.earlySeparators();
        for (int pos = 0; pos + 2 < rows.size(); pos += 3) {
            int id = pos / 3 + 1;
            try {
                String[] tags = rows.get(pos + 1).trim().split(";", -1);
                if (tags.length == 0 || !validType(tags[0])) throw new IllegalArgumentException("Invalid state type.");
                String description = Tools.decodeString(rows.get(pos + 2).trim());
                if (tags.length > 1 && tags[1].equals("escaped"))
                    description = description.replace("%3C", "<").replace("%09", "\t").replace("%0D", "\r")
                            .replace("%23", "#").replace("%26", "&").replace("%25", "%");
                String line = rows.get(pos).trim();
                String[] cells = line.isEmpty() ? new String[0] : early ? earlyCells(line) : line.split(";", -1);
                if (cells.length != places)
                    throw new IllegalArgumentException("Found " + cells.length + " columns for " + places + " places.");
                if (timed) {
                    var row = new MultisetM();
                    for (int p = 0; p < places; p++) readCell(row, cells[p].trim(), p, early);
                    row.setStateType(tags[0]);
                    row.setDescription(description);
                    states.accessStateMatrixXTPN().add(row);
                } else {
                    var row = new StatePlacesVector();
                    for (int p = 0; p < places; p++) row.addPlace(count(cells[p], p));
                    row.setStateType(tags[0]);
                    row.setDescription(description);
                    states.accessStateMatrix().add(row);
                }
                if (id == requested) selected = kept;
                kept++;
            } catch (IllegalArgumentException ex) {
                file.problem(name + ", row " + id + " skipped. " + ex.getMessage());
            }
        }
        if (kept == 0) {
            if (!(timed ? states.createFirstMultiset_M() : states.createCleanStatePN()))
                throw new IOException("Cannot create the first state from the drawing.");
            if (!rows.isEmpty()) file.problem(name + ": creating one row from the drawing.");
        }
        if (selected < 0 && selection != null && (requested != 1 || kept > 0))
            file.problem(name + ": selected row " + requested + " unavailable. Using row 1.");
        if (timed) states.selectedStateXTPN = Math.max(0, selected);
        else states.selectedStatePN = Math.max(0, selected);
    }

    // July 2022: ':' after a nonempty timed cell, ';' after -1.0 or a classical count.
    private static String[] earlyCells(String line) {
        var result = new ArrayList<String>();
        int from = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c != ';' && c != ':') continue;
            if (c == ';' && !line.startsWith("-1.0;", from) && !line.startsWith("-1;", from)
                    && !line.startsWith("(C)", i - 3)) continue;
            result.add(line.substring(from, i));
            from = i + 1;
        }
        result.add(line.substring(from));
        return result.toArray(String[]::new);
    }

    private static double count(String text, int place) {
        try {
            double n = Double.parseDouble(text.trim());
            if (P_StateManager.validCount(n)) return n;
        } catch (NumberFormatException ignored) { }
        throw new IllegalArgumentException("Invalid token count at p" + place + ".");
    }

    private static void readCell(MultisetM row, String cell, int p, boolean early) {
        var ages = new ArrayList<Double>();
        if (cell.endsWith("(C)")) {
            ages.add(count(cell.substring(0, cell.length() - 3), p));
            row.addMultiset_K_toMultiset_M(ages, 0);
            return;
        }
        String[] tokens = cell.split(early ? ";" : ":", -1);
        for (String token : tokens) {
            try {
                double age = Double.parseDouble(token.trim());
                if (tokens.length == 1 && age == -1) break;
                if (!Double.isFinite(age) || age < 0) throw new NumberFormatException();
                ages.add(age);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid token age at p" + p + ".");
            }
        }
        ages.sort(Collections.reverseOrder());
        row.addMultiset_K_toMultiset_M(ages, 1);
    }
}
