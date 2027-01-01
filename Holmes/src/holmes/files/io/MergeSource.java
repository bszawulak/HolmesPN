package holmes.files.io;

import holmes.petrinet.data.PetriNet;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Check data the regular reader can normalize or ignore. Model constraints shared
 * by both projects are checked separately when building the append plan.
 */
final class MergeSource {
    private static final Pattern ARC = Pattern.compile(
            "<Arc:(NORMAL|NORMAL_DIRECTED|READARC);(?:P\\d+\\(\\d+\\)->T\\d+\\(\\d+\\)"
                    + "|T\\d+\\(\\d+\\)->P\\d+\\(\\d+\\));(\\d+)>");

    private MergeSource() {}

    static int check(ProjectDocument file) throws IOException {
        var type = file.netType();
        if (type != PetriNet.GlobalNetType.PN && type != PetriNet.GlobalNetType.PN_extArcs)
            throw new IOException("Only classical PN projects can be merged. This project is " + type + ".");
        if (file.netTag("MetaNodes:") && file.count("Net data", "MetaNodes") != 0)
            throw new IOException("Projects containing subnets cannot be merged.");
        if (file.has(ProjectDocument.XTPN))
            throw new IOException("The source contains xTPN states.");

        int arcs = 0;
        boolean inArcs = false, inFunctions = false;
        for (String raw : file.body("Net data")) {
            String line = raw.trim();
            switch (line) {
                case "<Arcs data block>" -> inArcs = true;
                case "<Arcs data block end>" -> inArcs = false;
                case "<Functions data block>" -> inFunctions = true;
                case "<Functions data block end>" -> inFunctions = false;
                default -> {
                    if ((inFunctions && !line.isEmpty())
                            || (line.startsWith("<T") && line.length() > 2 && Character.isDigit(line.charAt(2))))
                        throw new IOException("Arc functions cannot be merged, even when disabled.");
                    if (inArcs || line.startsWith("<Arc:")) checkArc(line, ++arcs);
                    if (line.startsWith("<Transition type:") && !line.equals("<Transition type:PN>"))
                        throw new IOException("Only classical PN transitions can be merged. Found " + line);
                    if (line.startsWith("<Place SSAvalue:")) {
                        try {
                            if (Double.parseDouble(line.substring("<Place SSAvalue:".length(), line.length() - 1)) != 0)
                                throw new IOException("Custom SSA values cannot be merged.");
                        } catch (NumberFormatException e) {
                            throw new IOException("Invalid SSA value in the source.", e);
                        }
                    }
                }
            }
        }
        // The standard loader maps unknown stochastic type codes to ST and SPN.
        var rates = file.body("Firing rates data");
        if (file.optionalCount("Firing rates data", "FRvectors") == 1 && rates.size() >= 4) {
            boolean modern = rates.get(1).trim().startsWith("version101:");
            String[] fields = rates.get(modern ? 1 : 2).trim().split(";");
            for (int i = modern ? 6 : 0; i < fields.length; i += modern ? 7 : 1)
                if (!fields[i].equals("ST")) throw new IOException("Custom stochastic types cannot be merged.");
            if (!rates.get(modern ? 2 : 3).trim().split(";", -1)[0].equals("SPN"))
                throw new IOException("Unsupported firing rate vector type.");
        }
        return arcs;
    }

    private static void checkArc(String line, int index) throws IOException {
        String text = line.replace(" ", "");
        var arc = ARC.matcher(text);
        if (!arc.lookingAt()) {
            int end = text.indexOf(';');
            String type = text.startsWith("<Arc:") && end > 5 && end < 32 ? " (" + text.substring(5, end) + ")" : "";
            throw new IOException("Invalid or unsupported arc " + index + type
                    + ". Only normal, double and read arcs are supported.");
        }
        // Older files also stored the ordinary weight as the first of six colour slots.
        String tail = text.substring(arc.end());
        String legacy = ";false;" + arc.group(2) + ":0:0:0:0:0";
        if (tail.endsWith(legacy)) tail = tail.substring(0, tail.length() - legacy.length());
        if (tail.isEmpty() || tail.equals(";99999-11111")) return;
        if (!tail.startsWith(";")) throw new IOException("Invalid data for arc " + index + ".");
        try {
            for (String point : tail.substring(1).split("x", -1)) {
                String[] xy = point.split("-", -1);
                if (xy.length != 2) throw new IOException("Invalid bend or unsupported colour data for arc " + index + ".");
                int x = Integer.parseInt(xy[0]), y = Integer.parseInt(xy[1]);
                if (x == 99999 && y == 11111) throw new IOException("Unexpected empty bend marker for arc " + index + ".");
            }
        } catch (NumberFormatException e) {
            throw new IOException("Invalid bend coordinates for arc " + index + ".", e);
        }
    }
}
