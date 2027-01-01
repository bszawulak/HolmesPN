package holmes.files.io;

import holmes.utilities.DiagnosticLog;

import java.awt.Dimension;
import java.awt.Point;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.function.Predicate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.graphpanel.GraphPanel;
import holmes.petrinet.data.*;
import holmes.petrinet.data.SSAplacesVector.SSAdataType;
import holmes.petrinet.data.SPNdataVector.SPNvectorSuperType;
import holmes.petrinet.elements.*;
import holmes.petrinet.elements.Arc.TypeOfArc;
import holmes.petrinet.elements.MetaNode.MetaType;
import holmes.petrinet.elements.Transition.TransitionType;
import holmes.petrinet.elements.extensions.TransitionSPNExtension;
import holmes.petrinet.functions.FunctionsTools;
import holmes.utilities.Tools;
import holmes.windows.HolmesNotepad;

/**
 * Metoda czytająca plik danych projektu.
 */
public class ProjectReader {
	private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private final PetriNet projectCore;
	private final ArrayList<Node> nodes;
	private final ArrayList<MetaNode> metanodes = new ArrayList<>();
	private final ArrayList<Arc> arcs;
	private ArrayList<ArrayList<Integer>> t_invariantsMatrix = null;
	private ArrayList<String> t_invariantsNames = null;
	private ArrayList<ArrayList<Integer>> p_invariantsMatrix = null;
	private ArrayList<String> p_invariantsNames = null;
	private ArrayList<ArrayList<Transition>> mctData = null;
	private ArrayList<String> mctNames = null;

	private int placesProcessed = 0;
	private int transitionsProcessed = 0;
	private int metanodesProcessed = 0;
	private int arcsProcessed = 0;
	private int t_invariantsProcessed = 0;
	private int p_invariantsProcessed = 0;
	private int mctProcessed = 0;
	
	private int globalMaxHeight = 0;
	private int globalMaxWidth = 0;
	
	//które bloki w ogóle próbowac czytać (zależne od tagów w sekcji [Project blocks]
    private boolean subnets, functions;
    private String readError = "";
    private int unreadableFunctions;
    private boolean recovered;
    private boolean repairedArcPair;

    public String getReadError() { return readError; }
    public boolean wasRecovered() { return recovered; }

	//obługa elementów kolorowanych:
	private boolean isPlaceColored = false;
	private boolean isTransitionColored = false;
	private String[] tabPlaceTokens = null;
	private String[] tabTransReqTokens = null;

	private boolean XTPNdataMode = false; //jeśli true, to znaczy, że odczytujemy sieć XTPN
	
	/**
	 * Konstruktor obiektu klasy odczytywania projektu.
	 */
	public ProjectReader() {
		projectCore = overlord.getWorkspace().getProject();
		nodes = projectCore.getNodes();
		arcs = projectCore.getArcs();
	}

	/**
	 * Osobny model do porównania etykiet. Parametr zachowuje zgodność z dotychczasowym API.
	 */
	public ProjectReader(boolean isLabelComparison) {
		projectCore = new PetriNet(null,"test");
		nodes = projectCore.getNodes();
		arcs = projectCore.getArcs();
	}

    private static void restoreCounters(String counters) {
        String[] parts = counters.split(";");
        IdGenerator.setStartId(Integer.parseInt(parts[0]));
        IdGenerator.setPlaceId(Integer.parseInt(parts[1]));
        IdGenerator.setTransitionId(Integer.parseInt(parts[2]));
    }

    public boolean readProjectForLabelComparison(String filepath) {
        if (projectCore == overlord.getWorkspace().getProject()) return false;
        String counters = IdGenerator.getCurrentValues();
        try {
            parseNetwork(new ProjectDocument(Files.readAllBytes(Path.of(filepath))));
            return true;
        } catch (Exception ex) {
            return failed(ex);
        } finally {
            restoreCounters(counters);
        }
    }

    private boolean failed(Exception ex) {
        readError = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        overlord.log(lang.getText("LOGentry00256exception") + "\n" + readError, "error", true);
        return false;
    }

    /** Batch callers never implicitly agree to a lossy recovery. */
    public boolean readProject(String filepath) {
        return readProject(filepath, null);
    }

    private record Prepared(PetriNet model, String counters, boolean repairedArcPair,
                            int places, int transitions, int arcs) {}

    // Both Open and Merge build a complete, detached model. Only Open may install it.
    private static Prepared prepare(ProjectDocument file) throws IOException {
        String previous = IdGenerator.getCurrentValues();
        try {
            IdGenerator.resetIDgenerator();
            ProjectReader parsed = new ProjectReader(true);
            parsed.parseNetwork(file);
            new ProjectStateIO(parsed.projectCore).read(file);
            ProjectProfileIO.read(file, parsed.projectCore);
            parsed.parseAnalysis(file);
            return new Prepared(parsed.projectCore, IdGenerator.getCurrentValues(), parsed.repairedArcPair,
                    parsed.placesProcessed, parsed.transitionsProcessed, parsed.arcsProcessed);
        } finally {
            restoreCounters(previous);
        }
    }

    /** Run on the editor thread, like Open. Never prompt for recovery or replace the active project. */
    public static PetriNet readForMerge(Path path) throws IOException {
        return readForMerge(Files.readAllBytes(path));
    }

    /** The caller can keep the exact bytes used for the preview and recheck them before appending. */
    public static PetriNet readForMerge(byte[] bytes) throws IOException {
        try {
            ProjectDocument file = new ProjectDocument(bytes);
            int expectedArcs = MergeSource.check(file);
            Prepared parsed = prepare(file);
            if (parsed.model().getArcs().size() != expectedArcs)
                throw new IOException("The project contains misplaced arc data.");
            if (parsed.repairedArcPair())
                throw new IOException("An arc pair needs repair. Check the directions, weights and portal locations in the source.");
            if (!file.problems().isEmpty())
                throw new IOException("Open this project separately and save a repaired copy first.\n" + file.summary());
            return parsed.model();
        } catch (RuntimeException ex) {
            throw new IOException("Invalid project: " + ex.getMessage(), ex);
        }
    }

    public boolean readProject(String filepath, Predicate<String> acceptRecovery) {
        readError = "";
        recovered = false;
        var trace = DiagnosticLog.start("project.open", "interactive=" + (acceptRecovery != null));
        if (projectCore != overlord.getWorkspace().getProject()) {
            trace.cancel("reason=stale_project");
            return false;
        }
        String phase = "read";
        try {
            Path path = Path.of(filepath);
            byte[] bytes = Files.readAllBytes(path);
            phase = "parse";
            ProjectDocument file = new ProjectDocument(bytes);
            overlord.log(lang.getText("LOGentry00241") + " " + filepath, "text", true);
            if (file.legacyEncoding)
                overlord.log("Legacy project decoded as Windows-1250.", "warning", true);

            Prepared parsed = prepare(file);

            phase = "recovery";
            boolean recovery = !file.problems().isEmpty();
            if (recovery) {
                for (String issue : file.problems()) overlord.log(issue, "warning", true);
                if (acceptRecovery == null) {
                    trace.fail("reason=recovery_required issues=" + file.problems().size());
                    readError = file.summary();
                    return false;
                }
                if (!acceptRecovery.test(file.summary())) {
                    trace.cancel("reason=recovery_declined issues=" + file.problems().size());
                    return false;
                }
            }
            // Save and continue can replace the very file we have just inspected.
            phase = "replace";
            if (!overlord.reset.newProjectInitiated(() -> unchanged(path, bytes))) {
                if (readError.isBlank()) trace.cancel("reason=replace_cancelled");
                else trace.fail("reason=source_recheck");
                return false;
            }
            phase = "install";
            restoreCounters(parsed.counters());
            install(parsed.model());
            recovered = recovery;
            phase = "refresh";
            refreshWindows();
            trace.success("type=" + projectCore.getProjectType() + " places=" + parsed.places()
                    + " transitions=" + parsed.transitions() + " arcs=" + parsed.arcs()
                    + " recovered=" + recovered + " issues=" + file.problems().size());
            return true;
        } catch (Exception ex) {
            trace.fail("phase=" + phase, ex);
            return failed(ex);
        }
    }

    private boolean unchanged(Path path, byte[] bytes) {
        try {
            if (Files.size(path) == bytes.length && Arrays.equals(Files.readAllBytes(path), bytes)) return true;
            throw new IOException("The file changed while opening. Open it again.");
        } catch (IOException ex) {
            return failed(ex);
        }
    }

    private void parseNetwork(ProjectDocument file) throws IOException {
        projectCore.setProjectType(file.netType());
        XTPNdataMode = projectCore.getProjectType() == PetriNet.GlobalNetType.XTPN;
        projectCore.setName(file.projectName());
        subnets = file.netTag("MetaNodes:");
        functions = file.netTag("Functions data block>");
        if (!readNetwork(file.reader("Net data")))
            throw new IOException(readError.isBlank() ? "Invalid network." : readError);
        if (placesProcessed != file.count("Net data", "Places")
                || transitionsProcessed != file.count("Net data", "Transitions")
                || (subnets && metanodesProcessed != file.count("Net data", "MetaNodes")))
            throw new IOException("The number of nodes differs from the network header.");
        if (unreadableFunctions > 0) file.problem("Skipped " + unreadableFunctions + " invalid arc functions.");
    }

    private void parseAnalysis(ProjectDocument file) {
        if (file.has("Invariants data") && (!readTInvariants(file.reader("Invariants data"))
                || t_invariantsProcessed != file.optionalCount("Invariants data", "Invariants"))) {
            projectCore.setT_InvMatrix(null, false);
            file.problem("Invalid T-invariants. Skipping this block.");
        }
        if (file.has("PlaceInv data") && (!readPInvariants(file.reader("PlaceInv data"))
                || p_invariantsProcessed != file.optionalCount("PlaceInv data", "PInvariants"))) {
            projectCore.setP_InvMatrix(null);
            file.problem("Invalid P-invariants. Skipping this block.");
        }
        if (file.emptyLegacyMCT()) {
            overlord.log("Empty 2015 MCT placeholder skipped.", "text", true);
        } else if (file.has("MCT data") && (!readMCT(file.reader("MCT data"))
                || mctProcessed != file.optionalCount("MCT data", "MCT"))) {
            projectCore.setMCTMatrix(null, false);
            file.problem("Invalid MCT sets. Skipping this block.");
        }

        int rates = file.optionalCount("Firing rates data", "FRvectors");
        var fr = projectCore.accessFiringRatesManager();
        if (rates == 0) fr.createCleanSPNdataVector();
        else if (!readFiringRates(file.reader("Firing rates data")) || fr.accessSPNmatrix().size() != rates
                || fr.accessSPNmatrix().stream().anyMatch(v -> v.accessVector().size() != transitionsProcessed)) {
            file.problem("Invalid firing rates. Creating a default vector.");
            fr.createCleanSPNdataVector();
        }

        int vectors = file.optionalCount("SSA vectors data", "SSA vectors");
        var ssa = projectCore.accessSSAmanager();
        if (vectors == 0) ssa.createCleanSSAvector();
        else if (!readSSAvectors(file.reader("SSA vectors data")) || ssa.accessSSAmatrix().size() != vectors
                || ssa.accessSSAmatrix().stream().anyMatch(v -> v.accessVector().size() != placesProcessed)) {
            file.problem("Invalid SSA data. Creating a default vector.");
            ssa.createCleanSSAvector();
        }
    }

    private void install(PetriNet parsed) {
        projectCore.setName(parsed.getName());
        nodes.addAll(parsed.getNodes());
        arcs.addAll(parsed.getArcs());
        var source = parsed.accessStatesManager();
        var target = projectCore.accessStatesManager();
        target.resetPN(false);
        target.accessStateMatrix().addAll(source.accessStateMatrix());
        target.removeAllMultisets_M(false);
        target.accessStateMatrixXTPN().addAll(source.accessStateMatrixXTPN());
        target.selectedStatePN = source.selectedStatePN;
        target.selectedStateXTPN = source.selectedStateXTPN;
        var fr = projectCore.accessFiringRatesManager();
        fr.reset(true);
        fr.accessSPNmatrix().addAll(parsed.accessFiringRatesManager().accessSPNmatrix());
        var ssa = projectCore.accessSSAmanager();
        ssa.reset(true);
        ssa.accessSSAmatrix().addAll(parsed.accessSSAmanager().accessSSAmatrix());
        projectCore.setT_InvMatrix(parsed.getT_InvMatrix(), false);
        if (parsed.getT_InvMatrix() != null) projectCore.setT_InvDescriptions(parsed.accessT_InvDescriptions());
        projectCore.setP_InvMatrix(parsed.getP_InvMatrix());
        if (parsed.getP_InvMatrix() != null) projectCore.setP_InvDescriptions(parsed.accessP_InvDescriptions());
        projectCore.setMCTMatrix(parsed.getMCTMatrix(), false);
        if (parsed.getMCTMatrix() != null) projectCore.setMCTNames(parsed.accessMCTnames());
        projectCore.setProjectType(parsed.getProjectType());
        if (parsed.getProjectType() == PetriNet.GlobalNetType.XTPN) {
            var profiles = parsed.accessTransitionProfiles().snapshot();
            projectCore.accessTransitionProfiles().install(profiles.profiles(), profiles.selected());
        } else {
            projectCore.accessTransitionProfiles().reset();
        }
    }

    private void refreshWindows() {
        try {
            if (functionsPresent()) {
                HolmesNotepad note = java.awt.GraphicsEnvironment.isHeadless() ? null : new HolmesNotepad(640, 480);
                boolean invalid = FunctionsTools.validateFunctionNet(note, projectCore.getPlaces());
                if (note != null) {
                    if (invalid) note.setVisible(true);
                    else note.dispose();
                }
            }
            if (projectCore.getT_InvMatrix() != null) {
                overlord.getT_invBox().showT_invBoxWindow(projectCore.getT_InvMatrix());
                overlord.reset.setT_invariantsStatus(true);
            }
            if (projectCore.getP_InvMatrix() != null)
                overlord.getP_invBox().showP_invBoxWindow(projectCore.getP_InvMatrix());
            if (projectCore.getMCTMatrix() != null) {
                overlord.getMctBox().showMCT(projectCore.getMCTMatrix());
                overlord.reset.setMCTStatus(true);
            }
        } catch (RuntimeException ex) {
            overlord.log("Project loaded. Analysis panel refresh failed: " + ex, "warning", true);
        }
        try {
            overlord.subnetsGraphics.addRequiredSheets();
            projectCore.selectProperSimulatorBox(projectCore.getProjectType() == PetriNet.GlobalNetType.XTPN);
        } catch (RuntimeException ex) {
            overlord.log("Project loaded. Sheet refresh failed: " + ex, "warning", true);
        }
    }

    private boolean functionsPresent() {
        return projectCore.getTransitions().stream().anyMatch(t -> t.fpnExtension.isFunctional());
    }

	/**
	 * Metoda odczytująca dane sieci z pliku projektu i tworząca sieć na bazie miejsc, tranzycji i łuków.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readNetwork(BufferedReader buffer) {
		boolean status;
		try {
			String line; // = buffer.readLine();
			//ID GENERATOR:
			while(!((buffer.readLine()).contains("ID generator"))) //przewiń do ID generator
				;

			//PLACES:
			line = buffer.readLine();
			if(!line.contains("<Places: 0>")) { //są miejsca
				buffer.readLine(); // przewiń do -> Place: 0
				boolean go = true;
				
				while(go) {
					if(XTPNdataMode) { //tworzymy sieć XTPN
						PlaceXTPN place = new PlaceXTPN(IdGenerator.getNextId(), 0, new Point(20,20));
						readPlaceFields(buffer, place);
						line = buffer.readLine(); // przewiń do --> Place : 1 albo patrz niżej:
						if(line.contains("<Places data block end>")) {
							go = false;
						}
						placesProcessed++;
						nodes.add(place);
					} else { //tryb zwykłej sieci
						int nextID = IdGenerator.getNextId();
						Place place = new Place(nextID, 0, new Point(20,20));
						readPlaceFields(buffer, place);
						line = buffer.readLine(); // przewiń do --> Place : 1 albo patrz niżej:
						if(line.contains("<Places data block end>")) {
							go = false;
						}

						if(isPlaceColored) {
							PlaceColored impostor = resurrectAsColoredPlace(place, nextID);
							isPlaceColored = false;
							tabPlaceTokens = null;
							nodes.add(impostor);
						} else {
							nodes.add(place);
						}
						placesProcessed++;
					}
				}
				//przeczytano miejsca
			}

			//TRANSITIONS:
			while(!((line = buffer.readLine()).contains("<Transitions: "))) //przewiń do tranzycji
				;

			if(!line.contains("<Transitions: 0>")) { //są tranzycje
				buffer.readLine(); // przewiń do -> Transition: 0
				boolean go = true;
				
				while(go) {
					if(XTPNdataMode) { //tworzymy sieć XTPN
						TransitionXTPN transition = new TransitionXTPN(IdGenerator.getNextId(), 0, new Point(20,20));
						readTransitionFields(buffer, transition);
						line = buffer.readLine(); // przewiń do -> Transition: 1 lub patrz niżej:
						if(line.contains("<Transitions data block end>")) {
							go = false;
						}
						transitionsProcessed++;
						nodes.add(transition);

					} else { //tryb zwykłej sieci
						int nextID = IdGenerator.getNextId();
						Transition transition = new Transition(nextID, 0, new Point(20,20));
						readTransitionFields(buffer, transition);
						line = buffer.readLine(); // przewiń do -> Transition: 1 lub patrz niżej:
						if(line.contains("<Transitions data block end>")) {
							go = false;
						}

						if(isTransitionColored) {
							TransitionColored impostor = resurrectAsColoredTransition(transition, nextID);
							isTransitionColored = false;
							tabTransReqTokens = null;
							nodes.add(impostor);
						} else {
							nodes.add(transition);
						}
						transitionsProcessed++;
					}
				}
				//przeczytano tranzycje
			}
			
			if(subnets) {
				//METANODES:
				while(!((line = buffer.readLine()).contains("<MetaNodes: "))) //przewiń do tranzycji
					;

				if(!line.contains("<MetaNodes: 0>")) { //są tranzycje
					buffer.readLine(); // przewiń do -> Transition: 0
					boolean go = true;
					
					while(go) {
						MetaNode metanode = new MetaNode(0, IdGenerator.getNextId(), new Point(20,20), MetaType.SUBNET);
						
						for (String field : nodeFields(buffer, "MetaNode", metanodesProcessed, "<EOT>"))
							parseMetaNodesLine(field, metanode);
						line = buffer.readLine(); // przewiń do -> Transition: 1 lub patrz niżej:
						if(line.contains("<MetaNodes data block end>")) {
							go = false;
						}
						metanodesProcessed++;
						metanodes.add(metanode);
						nodes.add(metanode);
					}
					//przeczytano tranzycje
				}
			}
			ArrayList<Place> places = projectCore.getPlaces();
			ArrayList<Transition> transitions = projectCore.getTransitions();

			//ARCS:
			while(!((buffer.readLine()).contains("<Arcs data block>"))) //przewiń do łuków
				;

			int firstArc = arcs.size();
			HashSet<Arc> directed = new HashSet<>();
			while(!(line = buffer.readLine()).contains("Arcs data block end")) {
				Arc newArc = parseArcLine(line, places, transitions, metanodes);
				if (newArc == null)
					throw new IOException("Invalid arc " + arcsProcessed + ": " + line.strip());
				if(newArc != null) {
					arcsProcessed++;
					arcs.add(newArc);
					if (line.contains("_DIRECTED"))
						directed.add(newArc);
				}
			}
			restoreArcPairs(firstArc, directed);
			
			for(Transition transition : transitions) { //aktywacja wektorów funkcji
				transition.fpnExtension.checkFunctions(arcs, places);
			}
			
			int functionsRead = 0;
			int functionsFailed = 0;
			if(functions) {
				while(!((buffer.readLine()).contains("<Functions data block>"))) //przewiń do funkcji
					;
				
				while(!((line = buffer.readLine()).contains("<Functions data block end>"))) {
					boolean fReadStatus = parseFunction(line, transitions);
					if(fReadStatus)
						functionsRead++;
					else
						functionsFailed++;
				}
			}
			// validateFunctionNet pobiera tranzycje z otwartej sieci w edytorze.
			overlord.log(lang.getText("LOGentry00260a")+" "+placesProcessed+" " +lang.getText("LOGentry00260b")
					+ " "+transitionsProcessed+ " "+lang.getText("LOGentry00260c")
					+ " "+arcsProcessed+" "+lang.getText("LOGentry00260d") 
					+ " "+functionsRead+" "+ lang.getText("LOGentry00260e"), "text", true);
            unreadableFunctions = functionsFailed;
			
			status = true;
		} catch (Exception e) {
			readError = e.getMessage() == null ? e.toString() : e.getMessage();
			overlord.log(lang.getText("LOGentry00262"), "error", true);
			overlord.log(lang.getText("LOGentry00263a")+" "+placesProcessed+" "+lang.getText("LOGentry00263b")
					+" "+transitionsProcessed+ " "+lang.getText("LOGentry00263c")
					+" "+arcsProcessed+" "+lang.getText("LOGentry00263d"), "error", false);
			overlord.log(lang.getText("LOGentry00263exception")+"\n"+e.getMessage(), "error", false);
			status = false;
		}
		return status;
	}

	/**
	 * Metoda odpowiedzialna za odczyt linii funkcji.
	 * @param functionLine String - przeczytana linia
	 * @param transitions ArrayList[Transition] - wektor tranzycji
	 * @return boolean - true, jeśli się udało
	 */
	private boolean parseFunction(String functionLine, ArrayList<Transition> transitions) {
		try {
			//TODO:
			String[] table = functionLine.split(";");
			String transNumber = table[0].replace("<T", "");
			
			int transIndex = Integer.parseInt(transNumber.trim());
			Transition transition = transitions.get(transIndex);
			
			boolean correct = false;
			boolean enabled = false;
			if(table[3].contains("true"))
				correct = true;
			if(table[4].contains("true"))
				enabled = true;

			return transition.fpnExtension.updateFunctionString(table[1], table[2], correct, enabled);
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00264exception")+" "+functionLine, "warning", true);
			overlord.log(lang.getText("LOGentry00264exception")+"\n"+e.getMessage(), "warning", false);
			return false;
		}
	}
	// A tag is one line. Text in a comment must not end the enclosing node or replace a property.
	private static String fieldValue(String line) {
		return line.substring(line.indexOf(':') + 1, line.length() - 1);
	}

	private static ArrayList<String> nodeFields(BufferedReader buffer, String kind, int index, String end) throws IOException {
		ArrayList<String> lines = new ArrayList<>();
		int declared = 1;
		boolean countRead = false;
		HashSet<Integer> locations = new HashSet<>();
		String id = kind + " " + index;
		String line;
		while ((line = buffer.readLine()) != null) {
			line = line.strip();
			if (line.equals(end)) {
				if (locations.size() != declared || declared <= 0)
					throw new IOException(id + ": expected " + declared + " locations, found " + locations.size());
				return lines;
			}
			if (line.isEmpty()) continue;
			if (!line.endsWith(">") || line.startsWith("<" + kind + ":") || line.equals("<EOP>") || line.equals("<EOT>"))
				throw new IOException(id + ": invalid field or missing " + end);
			if (line.startsWith("<" + kind + " locations:")) {
				if (countRead || !locations.isEmpty()) throw new IOException(id + ": duplicate or late location count");
				countRead = true;
				declared = Integer.parseInt(fieldValue(line));
			}
			if (line.startsWith("<" + kind + " location data sheet/x/y/elIndex:")) {
				int el = Integer.parseInt(line.substring(line.lastIndexOf(';') + 1, line.length() - 1));
				if (el < 0 || el >= declared || !locations.add(el))
					throw new IOException(id + ": invalid or duplicate location " + el);
			}
			lines.add(line);
		}
		throw new EOFException(id + ": missing " + end);
	}

	private static double timeValue(String line) {
		double value = Double.parseDouble(fieldValue(line));
		if (!Double.isFinite(value)) throw new IllegalArgumentException(line);
		return value;
	}

	private static boolean timeMode(String line) {
		return switch (fieldValue(line).strip().toLowerCase(java.util.Locale.ROOT)) {
			case "true" -> true;
			case "false" -> false;
			default -> throw new IllegalArgumentException(line);
		};
	}

	private static void checkBounds(String id, boolean enabled, double min, double max) {
		// Inactive parameters are retained, including the old -1 sentinel.
		if (enabled && (min < 0 || min > max))
			throw new IllegalArgumentException(id + " [" + min + ", " + max + "]");
	}

	private void readPlaceFields(BufferedReader buffer, Place place) throws IOException {
		isPlaceColored = false;
		tabPlaceTokens = null;
		String values = null;
		boolean countRead = false;
		for (String field : nodeFields(buffer, "Place", placesProcessed, "<EOP>")) {
			if (field.startsWith("<Place tokens:")) {
				if (countRead) throw new IOException("p" + placesProcessed + ": duplicate token count");
				countRead = true;
			}
			if (field.startsWith("<Place XTPN multiset:") || field.equals("<Place XTPN multiset>")) {
				if (values != null) throw new IOException("p" + placesProcessed + ": duplicate multiset");
				values = field.contains(":") ? fieldValue(field) : "";
			} else parsePlaceLine(field, place);
		}
		String id = "p" + placesProcessed;
		int count = place.getTokensNumber();
		if (!countRead || count < 0) throw new IOException(id + ": invalid or missing token count");
		if (!(place instanceof PlaceXTPN x)) return;
		checkBounds(id + " γ", x.isGammaModeActive(), x.getGammaMinValue(), x.getGammaMaxValue());
		// Older editors also wrote a list of zero ages for classical places. The count is authoritative.
		if (!x.isGammaModeActive()) {
			if (values != null && !values.isBlank())
				overlord.log(id + ": γ off. Kept " + count + " tokens and ignored obsolete ages.", "warning", true);
			return;
		}
		var ages = x.accessMultiset();
		if (values != null && !values.isBlank()) {
			for (String value : values.split(":", -1)) {
				double age;
				try {
					age = Double.parseDouble(value);
				} catch (NumberFormatException e) {
					throw new IOException(id + ": invalid token age '" + value + "'", e);
				}
				if (!P_StateManager.validAge(age, x))
					throw new IOException(lang.getText("SM2_ageError").formatted(placesProcessed, age, x.getGammaMaxValue()));
				ages.add(age);
			}
		}
		if (ages.size() != count)
			throw new IOException(id + ": " + count + " tokens, " + ages.size() + " ages with γ on");
		ages.sort(Collections.reverseOrder());
	}

	private void readTransitionFields(BufferedReader buffer, Transition transition) throws IOException {
		isTransitionColored = false;
		tabTransReqTokens = null;
		for (String field : nodeFields(buffer, "Transition", transitionsProcessed, "<EOT>"))
			parseTransitionLine(field, transition);
		if (transition instanceof TransitionXTPN x) {
			x.setTransType(TransitionType.XTPN);
			x.timing().validate("t" + transitionsProcessed);
		}
	}


	/**
	 * Metoda analizująca przeczytaną linię pliku opisującą miejsce sieci i wprowadzające odpowiednie zmiany
	 * do tworzonego obiektu miejsca.
	 * @param line String - przeczytana linia
	 * @param place Place - obiekt miejsca
	 */
	private void parsePlaceLine(String line, Place place) {
		String backup = line;
		try {
			String query = "Place gID:";
			if(line.startsWith("<" + query)) {
				//line = line.substring(line.indexOf(query)+query.length());
				return;
			}
			
			query = "Place name:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				place.setName(line);
				return;
			}
			
			query = "Place comment:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				line = Tools.decodeString(line);
				place.setComment(line);
				return;
			}
			
			query = "Place tokens:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				place.setTokensNumber(Integer.parseInt(line));
				return;
			}

			query = "Place SSAvalue:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				try {
					double ssaValue = Double.parseDouble(line);
					place.setSSAvalue(ssaValue);
				} catch (Exception exc) {
					overlord.log(lang.getText("LOGentry00266exception")+" "+placesProcessed
							+"\n"+exc.getMessage(), "error", true);
					place.setSSAvalue(0);
				}
				return;
			}

			query = "Place SSAconcStatus:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				try {
					boolean isConc = Boolean.parseBoolean(line);
					place.setSSAconcentrationStatus(isConc);
				} catch (Exception exc) {
					overlord.log(lang.getText("LOGentry00267exception")+" "+placesProcessed
							+"\n"+exc.getMessage(), "error", true);
					place.setSSAconcentrationStatus(false);
				}
				return;
			}

			query = "Place XTPN status:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				return;
			}

			query = "Place XTPN gammaMode:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((PlaceXTPN)place).setGammaModeStatus(timeMode(line));
				return;
			}

			query = "Place XTPN gammaVisible:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {//isGammaModeActiveXTPN
					((PlaceXTPN)place).setGammaRangeVisibility(true);
				} else if(line.contains("false")) {
					((PlaceXTPN)place).setGammaRangeVisibility(false);
				} else {
					overlord.log(lang.getText("LOGentry00269")+" "+placesProcessed, "error", true);
					((PlaceXTPN)place).setGammaRangeVisibility(true);
				}
				return;
			}

			query = "Place XTPN gammaMin:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((PlaceXTPN)place).setGammaMinValue(timeValue(line), true);
				return;
			}

			query = "Place XTPN gammaMax:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				double max = timeValue(line);
				if (max > Integer.MAX_VALUE) throw new IllegalArgumentException(line);
				((PlaceXTPN)place).setGammaMaxValue(max, true);
				return;
			}

			query = "Place XTPN fractionSize:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				try {
					int fractionSize = Integer.parseInt(line);
					((PlaceXTPN)place).setFractionForPlaceXTPN(fractionSize);
				} catch (Exception exc) {
					overlord.log(lang.getText("LOGentry00272")+" "+placesProcessed
							+"\n"+exc.getMessage(), "error", true);
					((PlaceXTPN)place).setFractionForPlaceXTPN(6);
				}
				return;
			}

			query = "Place portal status:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					place.setPortal(true);
				} else if(line.contains("false")) {
					place.setPortal(false);
				} else {
					overlord.log(lang.getText("LOGentry00274")+" "+placesProcessed, "error", true);
					place.setPortal(false);
				}
				return;
			}
			
			query = "Place locations:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				try {
					int elLocSize = Integer.parseInt(line);
					for(int e=0; e<elLocSize-1; e++) {
						place.getElementLocations().add(new ElementLocation(0, new Point(20,20), place));
						place.getTextsLocations(GUIManager.locationMoveType.NAME).add(new ElementLocation(0, new Point(0,0), place));
						if(place.getPlaceType() == Place.PlaceType.XTPN) {
							place.getTextsLocations(GUIManager.locationMoveType.GAMMA).add(new ElementLocation(0, new Point(0,0), place));
						}
					}
				} catch (Exception exc) {
					overlord.log(lang.getText("LOGentry00275exception")+" "+placesProcessed
							+"\n"+exc.getMessage(), "error", true);
				}

				return;
			}
			//poniższa część MUSI się wywołać PO tej wyżej, inaczej nie będzie odpowiednio dużo pól ElementLocation!
			
			query = "Place location data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				place.getElementLocations().get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				place.getElementLocations().get(eLocIndex).forceSetPosition(newP);
				place.getElementLocations().get(eLocIndex).setNotSnappedPosition(newP);

				setGlobalXY(pointX, pointY); //update graph panel
				
				return;
			}
			query = "Place name offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				place.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				place.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).forceSetPosition(newP);
				place.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

			query = "Place gamma offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);

				place.getTextsLocations(GUIManager.locationMoveType.GAMMA).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				place.getTextsLocations(GUIManager.locationMoveType.GAMMA).get(eLocIndex).forceSetPosition(newP);
				place.getTextsLocations(GUIManager.locationMoveType.GAMMA).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

			query = "Place invisible:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					place.setInvisibility(true);
				}
				return;
			}
			
			query = "Place colored:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					isPlaceColored = true;
					//place.isColored = true;
				}
				return;
			}
			
			query = "Place colors:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				tabPlaceTokens = line.split(";");
			}
		} catch (Exception e) {
			throw new IllegalArgumentException("p" + placesProcessed + ": " + backup, e);
		}
	}
	
	/**
	 * Metoda analizująca przeczytaną linię pliku opisującą tranzycję sieci i wprowadzające odpowiednie zmiany
	 * do tworzonego obiektu tranzycji.
	 * @param line String - przeczytana linia
	 * @param transition Transition - modyfikowany obiekt tranzycji
	 */
	private void parseTransitionLine(String line, Transition transition) {
		String backup = line;
		try {
			String query = "Transition gID:";
			if(line.startsWith("<" + query)) {
				//line = line.substring(line.indexOf(query)+query.length());
				return;
			}
			
			query = "Transition type:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");

				switch (line) {
					case "PN" -> transition.setTransType(TransitionType.PN);
					case "TPN" -> transition.setTransType(TransitionType.TPN);
					case "SPN" -> transition.setTransType(TransitionType.SPN);
					case "CPN", "CPNbasic" -> {
						transition.setTransType(TransitionType.CPN);
						isTransitionColored = true;
					}
					case "XTPN" -> transition.setTransType(TransitionType.XTPN);
				}
				return;
			}
			
			query = "Transition name:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				transition.setName(line);
				return;
			}
			
			query = "Transition comment:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				line = Tools.decodeString(line);
				transition.setComment(line);
				return;
			}
			
			query = "Transition eft:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				double eft = Double.parseDouble(line);
				transition.timeExtension.forceSetEFT(eft);
				return;
			}
			
			query = "Transition lft:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				double lft = Double.parseDouble(line);
				transition.timeExtension.setLFT(lft);
				return;
			}
			
			query = "Transition duration:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				double duration = Double.parseDouble(line);
				transition.timeExtension.setDPNduration(duration);
				return;
			}
			
			query = "Transition TPN status:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				transition.timeExtension.setTPNstatus(line.contains("true"));
				return;
			}
			
			query = "Transition DPN status:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				transition.timeExtension.setDPNstatus(line.contains("true"));
				return;
			}
			
			query = "Transition function flag:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				transition.fpnExtension.setFunctional(line.contains("true"));
				return;
			}
			
			query = "Transition portal status:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					transition.setPortal(true);
				}
				return;
			}

			query = "Transition XTPN status:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				return;
			}

			query = "Transition XTPN alphaMode:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setAlphaModeStatus(timeMode(line));
				return;
			}

			query = "Transition XTPN alphaVisible:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {//isGammaModeActiveXTPN
					((TransitionXTPN)transition).setAlphaRangeVisibility(true);
				} else if(line.contains("false")) {
					((TransitionXTPN)transition).setAlphaRangeVisibility(false);
				} else {
					overlord.log(lang.getText("LOGentry00278")+" "+transitionsProcessed, "error", true);
					((TransitionXTPN)transition).setAlphaRangeVisibility(true);
				}
				return;
			}

			query = "Transition XTPN alphaMin:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setAlphaMinValue(timeValue(line), true);
				return;
			}

			query = "Transition XTPN alphaMax:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setAlphaMaxValue(timeValue(line), true);
				return;
			}

			query = "Transition XTPN betaMode:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setBetaModeStatus(timeMode(line));
				return;
			}

			query = "Transition XTPN betaVisible:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {//isGammaModeActiveXTPN
					((TransitionXTPN)transition).setBetaRangeVisibility(true);
				} else if(line.contains("false")) {
					((TransitionXTPN)transition).setBetaRangeVisibility(false);
				} else {
					overlord.log(lang.getText("LOGentry00282")+" "+transitionsProcessed, "error", true);
					((TransitionXTPN)transition).setBetaRangeVisibility(true);
				}
				return;
			}

			query = "Transition XTPN betaMin:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setBetaMinValue(timeValue(line), true);
				return;
			}

			query = "Transition XTPN betaMax:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				((TransitionXTPN)transition).setBetaMaxValue(timeValue(line), true);
				return;
			}

			query = "Transition XTPN tauVisible:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {//isGammaModeActiveXTPN
					((TransitionXTPN)transition).setTauTimersVisibility(true);
				} else if(line.contains("false")) {
					((TransitionXTPN)transition).setTauTimersVisibility(false);
				} else {
					overlord.log(lang.getText("LOGentry00285")+" "+transitionsProcessed, "error", true);
					((TransitionXTPN)transition).setTauTimersVisibility(true);
				}
				return;
			}

			query = "Transition XTPN massAction:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					((TransitionXTPN)transition).setMassActionKineticsXTPNstatus(true);
				} else if(line.contains("false")) {
					((TransitionXTPN)transition).setMassActionKineticsXTPNstatus(false);
				} else {
					overlord.log(lang.getText("LOGentry00286")+" "+transitionsProcessed, "error", true);
					((TransitionXTPN)transition).setMassActionKineticsXTPNstatus(false);
				}
				return;
			}

			query = "Transition XTPN fractionSize:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				try {
					int fractionSize = Integer.parseInt(line);
					((TransitionXTPN)transition).setFraction_xTPN(fractionSize);
				} catch (Exception exc) {
					overlord.log(lang.getText("LOGentry00287exception")+" "+transitionsProcessed
							+"\n"+ exc.getMessage(), "error", true);
					((TransitionXTPN)transition).setFraction_xTPN(6);
				}
				return;
			}

			query = "Transition XTPN immediate:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					((TransitionXTPN)transition).setImmediateStatusXTPN(true);
				} else if(line.contains("false")) {
					((TransitionXTPN)transition).setImmediateStatusXTPN(false);
				} else {
					overlord.log(lang.getText("LOGentry00288")+" "+transitionsProcessed, "error", true);
					((TransitionXTPN)transition).setImmediateStatusXTPN(false);
				}
				return;
			}
			
			query = "Transition locations:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				int elLocSize = Integer.parseInt(line);
				for(int e=0; e<elLocSize-1; e++) {
					transition.getElementLocations().add(new ElementLocation(0, new Point(20,20), transition));
					transition.getTextsLocations(GUIManager.locationMoveType.NAME).add(new ElementLocation(0, new Point(0,0), transition));
					if (transition instanceof TransitionXTPN) {
						transition.getTextsLocations(GUIManager.locationMoveType.ALPHA).add(new ElementLocation(0, new Point(0,0), transition));
						transition.getTextsLocations(GUIManager.locationMoveType.BETA).add(new ElementLocation(0, new Point(0,0), transition));
						transition.getTextsLocations(GUIManager.locationMoveType.TAU).add(new ElementLocation(0, new Point(0,0), transition));
					}
				}
				return;
			}
			//poniższa część MUSI się wywołać PO tej wyżej, inaczej nie będzie odpowiednio dużo pól ElementLocation!
			
			query = "Transition location data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				transition.getElementLocations().get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				transition.getElementLocations().get(eLocIndex).forceSetPosition(newP);
				transition.getElementLocations().get(eLocIndex).setNotSnappedPosition(newP);

				setGlobalXY(pointX, pointY); //update graph panel
				return;
			}

			query = "Transition name offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				transition.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				transition.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).forceSetPosition(newP);
				transition.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

			query = "Transition alpha offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);

				transition.getTextsLocations(GUIManager.locationMoveType.ALPHA).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				transition.getTextsLocations(GUIManager.locationMoveType.ALPHA).get(eLocIndex).forceSetPosition(newP);
				transition.getTextsLocations(GUIManager.locationMoveType.ALPHA).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

			query = "Transition beta offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);

				transition.getTextsLocations(GUIManager.locationMoveType.BETA).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				transition.getTextsLocations(GUIManager.locationMoveType.BETA).get(eLocIndex).forceSetPosition(newP);
				transition.getTextsLocations(GUIManager.locationMoveType.BETA).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

			query = "Transition tau offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query) && XTPNdataMode) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);

				transition.getTextsLocations(GUIManager.locationMoveType.TAU).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				transition.getTextsLocations(GUIManager.locationMoveType.TAU).get(eLocIndex).forceSetPosition(newP);
				transition.getTextsLocations(GUIManager.locationMoveType.TAU).get(eLocIndex).setNotSnappedPosition(newP);
				return;
			}

            query = "Transition invisible:";
            if(line.startsWith("<" + query)) {
                line = line.substring(line.indexOf(query)+query.length());
                line = line.replace(">","");
                if(line.contains("true")) {
                    transition.setInvisibility(true);
                }
                return;
            }

            query = "Transition knockout:";
            if(line.startsWith("<" + query)) {
                line = line.substring(line.indexOf(query)+query.length());
                line = line.replace(">","");
                if(line.contains("true")) {
                    transition.setKnockout(true);
                }
                return;
            }
            
			query = "Transition colored:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				if(line.contains("true")) {
					isTransitionColored = true;
				}
				return;
			}
			
			query = "Transition colors threshold:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				tabTransReqTokens = line.split(";");
			}
		} catch (Exception e) {
			throw new IllegalArgumentException("t" + transitionsProcessed + ": " + backup, e);
		}
	}
	
	/**
	 * Metoda analizująca przeczytaną linię pliku opisującą meta-węzeł sieci i wprowadzająca odpowiednie zmiany
	 * do tworzonego obiektu.
	 * @param line String - przeczytana linia
	 * @param metanode MetaNode - modyfikowany obiekt tranzycji
	 */
	private void parseMetaNodesLine(String line, MetaNode metanode) {
		String backup = line;
		try {
			String query = "MetaNode gID:";
			if(line.startsWith("<" + query)) {
				return;
			}
			
			query = "MetaNode type:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");

				switch (line) {
					case "SUBNETTRANS" -> metanode.setMetaType(MetaType.SUBNETTRANS);
					case "SUBNETPLACE" -> metanode.setMetaType(MetaType.SUBNETPLACE);
					case "SUBNET" -> metanode.setMetaType(MetaType.SUBNET);
					default -> metanode.setMetaType(MetaType.UNKNOWN);
				}
				return;
			}
			
			query = "MetaNode name:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				metanode.setName(line);
				return;
			}
			
			query = "MetaNode comment:";
			if(line.startsWith("<" + query)) {
				line = fieldValue(line);
				line = Tools.decodeString(line);
				metanode.setComment(line);
				return;
			}
			
			query = "MetaNode representedSheet:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				int sheetR = Integer.parseInt(line);
				metanode.setRepresentedSheetID(sheetR);
				return;
			}
			
			query = "MetaNode locations:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				int elLocSize = Integer.parseInt(line);
				for(int e=0; e<elLocSize-1; e++) {
					metanode.getElementLocations().add(new ElementLocation(0, new Point(20,20), metanode));
					metanode.getTextsLocations(GUIManager.locationMoveType.NAME).add(new ElementLocation(0, new Point(0,0), metanode));
				}
				return;
			}
			//poniższa część MUSI się wywołać PO tej wyżej, inaczej nie będzie odpowiednio dużo pól ElementLocation!
			
			query = "MetaNode location data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				metanode.getElementLocations().get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				metanode.getElementLocations().get(eLocIndex).forceSetPosition(newP);
				metanode.getElementLocations().get(eLocIndex).setNotSnappedPosition(newP);

				setGlobalXY(pointX, pointY); //update graph panel
				
				return;
			}
			query = "MetaNode name offset data sheet/x/y/elIndex:";
			if(line.startsWith("<" + query)) {
				line = line.substring(line.indexOf(query)+query.length());
				line = line.replace(">","");
				String[] tab = line.split(";");
				int sheetID = Integer.parseInt(tab[0]);
				int pointX = Integer.parseInt(tab[1]);
				int pointY = Integer.parseInt(tab[2]);
				int eLocIndex = Integer.parseInt(tab[3]);
				
				metanode.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setSheetID(sheetID);
				Point newP = new Point(pointX, pointY);
				metanode.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).forceSetPosition(newP);
				metanode.getTextsLocations(GUIManager.locationMoveType.NAME).get(eLocIndex).setNotSnappedPosition(newP);
				//return;
			}
		} catch (Exception e) {
			throw new IllegalArgumentException("MetaNode " + metanodesProcessed + ": " + backup, e);
		}
	}
	
	/** Para dotyczy węzłów na danym arkuszu. Pierwszy rekord określa oba EL. */
	private void restoreArcPairs(int firstArc, HashSet<Arc> directed) {
		record PairKey(Node place, Node transition, int sheet) {}
		LinkedHashMap<PairKey, ArrayList<Arc>> groups = new LinkedHashMap<>();
		for (int i = firstArc; i < arcs.size(); i++) {
			Arc arc = arcs.get(i);
			if (arc.getArcType() != TypeOfArc.NORMAL && arc.getArcType() != TypeOfArc.READARC)
				continue;
			Node start = arc.getStartNode(), end = arc.getEndNode();
			int sheet = arc.getStartLocation().getSheetID();
			if (sheet != arc.getEndLocation().getSheetID()
					|| !(start instanceof Place && end instanceof Transition
							|| start instanceof Transition && end instanceof Place)) {
				keepSingleArc(arc);
				continue;
			}
			PairKey key = start instanceof Place ? new PairKey(start, end, sheet) : new PairKey(end, start, sheet);
			groups.computeIfAbsent(key, k -> new ArrayList<>(2)).add(arc);
		}

		for (ArrayList<Arc> group : groups.values()) {
			Arc first = group.get(0);
			if (group.size() != 2 || first.getStartNode() != group.get(1).getEndNode()) {
				if (group.stream().anyMatch(directed::contains)) repairedArcPair = true;
				for (Arc arc : group)
					keepSingleArc(arc);
				continue;
			}
			Arc second = group.get(1);
			boolean split = first.getStartLocation() != second.getEndLocation()
					|| first.getEndLocation() != second.getStartLocation();
			boolean readTag = first.getArcType() == TypeOfArc.READARC || second.getArcType() == TypeOfArc.READARC;
			boolean asDouble = directed.contains(first) || directed.contains(second)
					|| first.getWeight() != second.getWeight() || (split && !readTag);
			if (split || (readTag && (asDouble || first.getArcType() != second.getArcType())))
				repairedArcPair = true;
			if (split)
				alignReverseArc(first, second);
			Arc.restorePair(first, second, asDouble);
			if (split || (readTag && asDouble))
				overlord.log("Loaded " + first.getStartNode().getName() + " <-> " + first.getEndNode().getName()
						+ " as a " + (asDouble ? "double arc" : "read arc")
						+ (split ? " at the first stored locations" : "") + ". Both weights were preserved.", "warning", true);
		}
	}

	/** Brak jednoznacznego partnera nie upoważnia do dodania ani usunięcia łuku. */
	private void keepSingleArc(Arc arc) {
		if (arc.getArcType() == TypeOfArc.READARC) {
			repairedArcPair = true;
			arc.setArcType(TypeOfArc.NORMAL);
			overlord.log("No unique reverse arc for " + arc.getStartNode().getName() + " -> "
					+ arc.getEndNode().getName() + ". Kept this arc as a normal arc.", "warning", true);
		}
	}

	private void alignReverseArc(Arc first, Arc second) {
		if (second.getStartLocation() != first.getEndLocation()) {
			second.getStartLocation().removeOutArc(second);
			second.modifyStartLocation(first.getEndLocation());
			second.getStartLocation().addOutArc(second);
		}
		if (second.getEndLocation() != first.getStartLocation()) {
			second.getEndLocation().removeInArc(second);
			second.modifyEndLocation(first.getStartLocation());
			second.getEndLocation().addInArc(second);
		}
	}

	/**
	 * Metoda czytające dane o łukach z pliku projektu Holmes.
	 * @param line String - ostatnio przeczytana linia
	 * @param places ArrayList[Place] - wektor miejsc
	 * @param transitions ArrayList[Transition] - wektor tranzycji
	 * @param metanodes ArrayList[MetaNode] - wektor meta-węzłów
	 * @return Arc - obiekt łuku
	 */
	private Arc parseArcLine(String line, ArrayList<Place> places, ArrayList<Transition> transitions, ArrayList<MetaNode> metanodes) {
		// <Arc: NORMAL; P0(0) -> T3(0); 1>
		String backup = line;
		boolean XTPNarc = false;
		boolean XTPNinh = false;
		try {
			line = line.replace(" ", "");
			String[] tab = line.split(";");

			String typeLine = tab[0];
			TypeOfArc arcType = TypeOfArc.NORMAL;
			if(typeLine.contains("COLOR")) {
				arcType = TypeOfArc.COLOR;
			} else if(typeLine.contains("READARC")) {
				arcType = TypeOfArc.READARC;
				XTPNarc = XTPNdataMode;
			} else if(typeLine.contains("INHIBITOR")) {
				arcType = TypeOfArc.INHIBITOR;
			} else if(typeLine.contains("RESET")) {
				arcType = TypeOfArc.RESET;
			} else if(typeLine.contains("EQUAL")) {
				arcType = TypeOfArc.EQUAL;
			} else if(typeLine.contains("META_ARC")) {
				arcType = TypeOfArc.META_ARC;
			} else if(typeLine.contains("XTPN")) {
				XTPNarc = true;
			} else if(typeLine.contains("XINH")) {
				arcType = TypeOfArc.INHIBITOR;
				XTPNinh = true;
			} else if(XTPNdataMode && typeLine.contains("NORMAL")) {
				XTPNarc = true;
			}
			
			tab[2] = tab[2].replace(">", "");
			int weight = Integer.parseInt(tab[2]);
			
			String arcData = tab[1];
			boolean placeFirst = false;
			boolean metaFirst = false;
			boolean metaSecond = false;
			boolean isThereTransition = false;
			if(arcData.indexOf("P")==0)
				placeFirst = true;
			
			if(arcData.indexOf("M") > 0) {
				metaSecond = true;
			}
			if(arcData.indexOf("M") == 0) {
				metaFirst = true;
				metaSecond = false;
			}
			
			if(arcData.contains("T"))
				isThereTransition = true;
			
			arcData = arcData.replace("P", "");
			arcData = arcData.replace("T", "");
			arcData = arcData.replace("M", "");
			arcData = arcData.replace(")->", " ");
			arcData = arcData.replace(")", "");
			arcData = arcData.replace("(", " ");
			String[] arcDataTable = arcData.split(" ");
			
			int placeIndex;
			int transIndex;
			int metaIndex;
			int placeElLoc;
			int transElLoc;
			int metaElLoc;
			
			boolean colorReadOk = false;
			boolean colorStatus = false;
			String[] colorsWeights = null;
			try {
				int len = tab.length;
				if(len > 4) { //kolor, opcjonalnie
					if(tab[3].contains("true") || tab[3].contains("false")) { //jakimś cudem brak info o łuku łamanym
						if(tab[3].equals("true")) {
							colorStatus = true;
						}
						colorsWeights = tab[4].split(":");
						colorReadOk = true;
					} else {
						if(tab[4].equals("true")) {
							colorStatus = true;
						}
						colorsWeights = tab[5].split(":");
						colorReadOk = true;
					}
				}
			} catch (Exception ex) {
				overlord.log(lang.getText("LOGentry00291exception")+"\n"+ex.getMessage(), "error", true);
			}
			
			if(placeFirst) { //pierwsze jest miejsce
				if(!metaSecond) {
					placeIndex = Integer.parseInt(arcDataTable[0]);
					placeElLoc = Integer.parseInt(arcDataTable[1]);
					transIndex = Integer.parseInt(arcDataTable[2]);
					transElLoc = Integer.parseInt(arcDataTable[3]);
					
					ElementLocation pEL = places.get(placeIndex).getElementLocations().get(placeElLoc);
					ElementLocation tEL = transitions.get(transIndex).getElementLocations().get(transElLoc);
					Arc newArc = new Arc(pEL, tEL, "", weight, arcType, false);
					if(XTPNarc)
						newArc.arcXTPNbox.setXTPNstatus(true);
					if(XTPNinh)
						newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
					
					newArc.clearBreakPoints();
					if(tab.length > 3)
						addBroken(newArc, tab[3]);
					
					if(colorReadOk)
						addColorsToArc(newArc, colorStatus, colorsWeights);
					return newArc;
				} else { //metaSecond == true
					placeIndex = Integer.parseInt(arcDataTable[0]);
					placeElLoc = Integer.parseInt(arcDataTable[1]);
					metaIndex = Integer.parseInt(arcDataTable[2]);
					metaElLoc = Integer.parseInt(arcDataTable[3]);
					
					ElementLocation pEL = places.get(placeIndex).getElementLocations().get(placeElLoc);
					ElementLocation mEL = metanodes.get(metaIndex).getElementLocations().get(metaElLoc);
					Arc newArc = new Arc(pEL, mEL, "", weight, arcType);
					if(XTPNarc)
						newArc.arcXTPNbox.setXTPNstatus(true);
					if(XTPNinh)
						newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
					
					newArc.clearBreakPoints();
					if(tab.length > 3)
						addBroken(newArc, tab[3]);
					
					return newArc;
				}
			} else { //placeFirst = false
				if(metaFirst) {
					if(isThereTransition) { //druga jest tranzycja
						metaIndex = Integer.parseInt(arcDataTable[0]);
						metaElLoc = Integer.parseInt(arcDataTable[1]);
						transIndex = Integer.parseInt(arcDataTable[2]);
						transElLoc = Integer.parseInt(arcDataTable[3]);
						
						ElementLocation mEL = metanodes.get(metaIndex).getElementLocations().get(metaElLoc);
						ElementLocation tEL = transitions.get(transIndex).getElementLocations().get(transElLoc);
						Arc newArc = new Arc(mEL, tEL, "", weight, arcType);
						if(XTPNarc)
							newArc.arcXTPNbox.setXTPNstatus(true);
						if(XTPNinh)
							newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
						
						newArc.clearBreakPoints();
						if(tab.length > 3)
							addBroken(newArc, tab[3]);

						return newArc;
					} else { //drugie jest miejsce
						metaIndex = Integer.parseInt(arcDataTable[0]);
						metaElLoc = Integer.parseInt(arcDataTable[1]);
						placeIndex = Integer.parseInt(arcDataTable[2]);
						placeElLoc = Integer.parseInt(arcDataTable[3]);
						
						ElementLocation mEL = metanodes.get(metaIndex).getElementLocations().get(metaElLoc);
						ElementLocation pEL = places.get(placeIndex).getElementLocations().get(placeElLoc);
						Arc newArc = new Arc(mEL, pEL, "", weight, arcType);
						if(XTPNarc)
							newArc.arcXTPNbox.setXTPNstatus(true);
						if(XTPNinh)
							newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
						
						newArc.clearBreakPoints();
						if(tab.length > 3)
							addBroken(newArc, tab[3]);
						
						if(colorReadOk)
							addColorsToArc(newArc, colorStatus, colorsWeights);
						return newArc;
					}
				} else { //placesFirst = false, metaFirst = false -> pierwsza jest tranzycja
					if(metaSecond) { //drugi jest meta węzeł
						transIndex = Integer.parseInt(arcDataTable[0]);
						transElLoc = Integer.parseInt(arcDataTable[1]);
						metaIndex = Integer.parseInt(arcDataTable[2]);
						metaElLoc = Integer.parseInt(arcDataTable[3]);
						
						ElementLocation tEL = transitions.get(transIndex).getElementLocations().get(transElLoc);
						ElementLocation mEL = metanodes.get(metaIndex).getElementLocations().get(metaElLoc);
						Arc newArc = new Arc(tEL, mEL, "", weight, arcType);
						if(XTPNarc)
							newArc.arcXTPNbox.setXTPNstatus(true);
						if(XTPNinh)
							newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
						
						newArc.clearBreakPoints();
						if(tab.length > 3)
							addBroken(newArc, tab[3]);
						
						if(colorReadOk)
							addColorsToArc(newArc, colorStatus, colorsWeights);
						return newArc;
					} else { //drugie jest miejsce
						transIndex = Integer.parseInt(arcDataTable[0]);
						transElLoc = Integer.parseInt(arcDataTable[1]);
						placeIndex = Integer.parseInt(arcDataTable[2]);
						placeElLoc = Integer.parseInt(arcDataTable[3]);
						
						ElementLocation tEL = transitions.get(transIndex).getElementLocations().get(transElLoc);
						ElementLocation pEL = places.get(placeIndex).getElementLocations().get(placeElLoc);
						Arc newArc = new Arc(tEL, pEL, "", weight, arcType, false);
						if(XTPNarc)
							newArc.arcXTPNbox.setXTPNstatus(true);
						if(XTPNinh)
							newArc.arcXTPNbox.setXTPNinhibitorStatus(true);
						
						newArc.clearBreakPoints();
						if(tab.length > 3)
							addBroken(newArc, tab[3]);
						
						if(colorReadOk)
							addColorsToArc(newArc, colorStatus, colorsWeights);
						return newArc;
					}
				}
			}
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00292exception")+" "+backup
					+"\n"+e.getMessage(), "error", true);
		}
		return null;
	}

	/**
	 * Dodaje dane wag kolorów do łuku.
	 * @param newArc Arc - obiekt łuku
	 * @param colorStatus boolean - status koloru
	 * @param colorsWeights string[] - tablica wag (string!)
	 */
	private void addColorsToArc(Arc newArc, boolean colorStatus, String[] colorsWeights) {
		try {
			if(colorStatus)
				newArc.setArcType(TypeOfArc.COLOR);
			
			newArc.setColorWeight(Integer.parseInt(colorsWeights[0]), 0);
			newArc.setColorWeight(Integer.parseInt(colorsWeights[1]), 1);
			newArc.setColorWeight(Integer.parseInt(colorsWeights[2]), 2);
			newArc.setColorWeight(Integer.parseInt(colorsWeights[3]), 3);
			newArc.setColorWeight(Integer.parseInt(colorsWeights[4]), 4);
			newArc.setColorWeight(Integer.parseInt(colorsWeights[5]), 5);
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00293exception")+" "+newArc.toString()
					+"\n"+e.getMessage(), "error", true);
		}
	}

	/**
	 * Dodaje nowy wektor punktów łamiących łuk.
	 * @param newArc Arc - łuk
	 * @param brokenLine String - linia punktów
	 */
	private void addBroken(Arc newArc, String brokenLine) {
		if(!brokenLine.contains("-")) { //musi mieć, jeśli to faktycznie blok danych o łuku łamanych, choćby 99999-11111 przy jego braku
			return;
		}

		String[] tab = brokenLine.split("x");
		for (String s : tab) {
			try {
				String[] coords = s.split("-");
				int x = Integer.parseInt(coords[0]);
				int y = Integer.parseInt(coords[1]);

				if (x == 99999 && y == 11111)
					return;

				newArc.addBreakPoint(new Point(x, y));
			} catch (Exception ex) {
				overlord.log(lang.getText("LOGentry00294exception")+"\n"+ex.getMessage(), "error", true);
			}
		}
	}

	/**
	 * Metoda pomocnicza czytająca z pliku projektu blok danych o t-inwariantach.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readTInvariants(BufferedReader buffer) {
		try {
			String line;
			while(!((buffer.readLine()).contains("<Invariants data>"))) //przewiń do inwariantów
				;
			
			line = buffer.readLine();
			int transNumber = projectCore.getTransitions().size();
			StringBuilder problemWithInv = new StringBuilder();
			int problems = 0;
			int readedLine = -1;
			
			if(!line.contains("<Invariants: 0>")) { //są miejsca
				boolean go = true;
				t_invariantsMatrix = new ArrayList<>();
				
				line = buffer.readLine();
				while(go) {
					readedLine++;
					ArrayList<Integer> invariant = new ArrayList<>();
					line = line.replace(" ", "");
					String[] tab = line.split(";");
					
					for(int i=1; i<tab.length; i++) {
						invariant.add(Integer.parseInt(tab[i]));
					}

					line = buffer.readLine();
					if(line.contains("<EOI>")) {
						go = false;
					}
					
					if(invariant.size() == transNumber) {
						t_invariantsMatrix.add(invariant);
						t_invariantsProcessed++;
					} else {
						problems++;
						problemWithInv.append(readedLine).append(",");
					}
				}
				projectCore.setT_InvMatrix(t_invariantsMatrix, false);
				
				if(problems==0) {
					while(!((buffer.readLine()).contains("<Invariants names>"))) //przewiń do nazw inwariantów
						;
					t_invariantsNames = new ArrayList<String>();
					line = buffer.readLine();
					int readLines = 1;
					go = true;
					while(go) {
						line = line.trim();
						line = Tools.decodeString(line);
						t_invariantsNames.add(line);
						
						line = buffer.readLine();
						if(line.contains("<EOIN>")) {
							go = false;
						} else {
							readLines++;
						}
					}
					projectCore.setT_InvDescriptions(t_invariantsNames);
					if(readLines != t_invariantsMatrix.size()) {
						
						overlord.log(lang.getText("LOGentry00295a")+t_invariantsMatrix.size()+
								lang.getText("LOGentry00295b")+readLines+lang.getText("LOGentry00295c"), "error", true);
						return false;
					}
				} else {
					overlord.log(lang.getText("LOGentry00296")+" "+problemWithInv, "error", true);
					return false;
				}
			}
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00297exception")+" "+t_invariantsProcessed
					+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda pomocnicza czytająca z pliku projektu blok danych o p-inwariantach.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readPInvariants(BufferedReader buffer) {
		try {
			String line;
			while(!((buffer.readLine()).contains("<PlaceInv data>"))) //przewiń do inwariantów
				;
			
			line = buffer.readLine();
			int placeNumber = projectCore.getPlaces().size();
			StringBuilder problemWithInv = new StringBuilder();
			int problems = 0;
			int readedLine = -1;
			
			if(!line.contains("<PInvariants: 0>")) { //są miejsca
				boolean go = true;
				p_invariantsMatrix = new ArrayList<>();
				
				line = buffer.readLine();
				while(go) {
					readedLine++;
					ArrayList<Integer> invariant = new ArrayList<>();
					line = line.replace(" ", "");
					String[] tab = line.split(";");
					
					for(int i=1; i<tab.length; i++) {
						invariant.add(Integer.parseInt(tab[i]));
					}

					line = buffer.readLine();
					if(line.contains("<EOPI>")) {
						go = false;
					}
					
					if(invariant.size() == placeNumber) {
						p_invariantsMatrix.add(invariant);
						p_invariantsProcessed++;
					} else {
						problems++;
						problemWithInv.append(readedLine).append(",");
					}
				}
				
				projectCore.setP_InvMatrix(p_invariantsMatrix);
				
				if(problems==0) {
					while(!((buffer.readLine()).contains("<PInvariants names>"))) //przewiń do nazw inwariantów
						;
					
					p_invariantsNames = new ArrayList<String>();
					line = buffer.readLine();
					int readLines = 1;
					go = true;
					while(go) {
						line = line.trim();
						line = Tools.decodeString(line);
						p_invariantsNames.add(line);
						
						line = buffer.readLine();
						if(line.contains("<EOPIN>")) {
							go = false;
						} else {
							readLines++;
						}
					}
					projectCore.setP_InvDescriptions(p_invariantsNames);
					if(readLines != p_invariantsMatrix.size()) {
						overlord.log(lang.getText("LOGentry00298a")+p_invariantsMatrix.size()+
								lang.getText("LOGentry00298b")+readLines+lang.getText("LOGentry00298c"), "error", true);
						return false;
					}
				} else {
					overlord.log(lang.getText("LOGentry00299")+" "+problemWithInv, "error", true);
					return false;
				}
			}
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00300exception")+" "+p_invariantsProcessed
					+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda czyta blok danych o zbiorach MCT.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readMCT(BufferedReader buffer) {
		try {
			String line;
			while(!((buffer.readLine()).contains("<MCT data>"))) //przewiń do zbiorów MCT
				;
			
			line = buffer.readLine();
			ArrayList<Transition> transitions = projectCore.getTransitions();
			int transNumber = transitions.size();
			StringBuilder problemWithMCTLines = new StringBuilder();
			int problems = 0;
			int readedLine = -1;
			
			if(!line.contains("<MCT: 0>")) { //są miejsca
				boolean go = true;
				mctData = new ArrayList<ArrayList<Transition>>();
				
				line = buffer.readLine();
				while(go) {
					readedLine++;
					ArrayList<Transition> mct = new ArrayList<Transition>();
					line = line.replace(" ", "");
					String[] tab = line.split(";");

					for (String s : tab) {
						int mctNumber = Integer.parseInt(s);
						if (mctNumber < transNumber) {
							mct.add(transitions.get(mctNumber));
						} else {
							problems++;
							problemWithMCTLines.append(readedLine).append(",");
						}
					}

					line = buffer.readLine();
					if(line.contains("<EOM>")) {
						go = false;
					}
					mctData.add(mct);
					mctProcessed++;
				}
				projectCore.setMCTMatrix(mctData, false);
				
				if(problems==0) {
					while(!((buffer.readLine()).contains("<MCT names>"))) //przewiń do nazw inwariantów
						;
					
					mctNames = new ArrayList<String>();
					line = buffer.readLine();
					int readLines = 1;
					go = true;
					while(go) {
						line = line.trim();
						line = Tools.decodeString(line);
						mctNames.add(line);
						
						line = buffer.readLine();
						if(line.contains("<EOIMn>") || line.contains("<EOMn>")) {
							go = false;
						} else {
							readLines++;
						}
					}
					projectCore.setMCTNames(mctNames);
					
					if(readLines != mctData.size()) {
						overlord.log(lang.getText("LOGentry00301a")+mctData.size()+
								lang.getText("LOGentry00301b")+readLines+lang.getText("LOGentry00301c"), "error", true);
						return false;
					}
					
				} else {
					overlord.log(lang.getText("LOGentry00302")+" "+problemWithMCTLines, "error", true);
					return false;
				}
			}
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00303exception")+" "+t_invariantsProcessed
					+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Czyta dane wektorów odpaleń tranzycji w modelu SPN.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readFiringRates(BufferedReader buffer) {
		try {
			String line;
			while(!(buffer.readLine().contains("<Firing rates data>"))) //przewiń do wektorów firing rates
				;
			
			line = buffer.readLine();
			if(line.contains("<FRvectors: 0>"))
				return false;
			
			boolean go = true;
			SPNdataVectorManager frateMngr = projectCore.accessFiringRatesManager();
			frateMngr.reset(true);

			line = buffer.readLine();
			try {
				while(go) {
					SPNdataVector frVector = new SPNdataVector();
					line = line.replace(" ", "");
					String[] dataVectorTable = line.split(";");
					
                if (!line.startsWith("version101:") && dataVectorTable.length == transitionsProcessed) {
						//old project file
						line = buffer.readLine();//typ tranzycji
						line = line.replace(" ", "");
						String[] tabType = line.split(";");
						
						ArrayList<SPNtransitionData> dataVector = new ArrayList<SPNtransitionData>();
						for(int i=0; i<dataVectorTable.length; i++) {
							TransitionSPNExtension.StochaticsType subType = switch (tabType[i]) {
								case "DT" -> TransitionSPNExtension.StochaticsType.DT;
								case "IM" -> TransitionSPNExtension.StochaticsType.IM;
								case "SchT" -> TransitionSPNExtension.StochaticsType.SchT;
								default -> TransitionSPNExtension.StochaticsType.ST;
							};

							//TODO: nowy konstruktor, wektor zapisu
							SPNtransitionData frc = frVector.newContainer(dataVectorTable[i], subType);
							dataVector.add(frc);
						}
						frVector.accessVector().addAll(dataVector); //boxing
					} else {
						//new SPN block
						frVector.setSPNtype(SPNvectorSuperType.SPN);
						frVector.setDescription("Read errors");
						ArrayList<SPNtransitionData> dataVector = parseSPNdataVector(dataVectorTable, frVector);
						frVector.accessVector().addAll(dataVector);
					}

					line = buffer.readLine(); //dane dodatkowe
					line = line.trim();
					dataVectorTable = line.split(";");
					
					if(dataVectorTable[0].equals("SSA")) {
						frVector.setSPNtype(SPNvectorSuperType.SSA);
					} else {
						frVector.setSPNtype(SPNvectorSuperType.SPN);
					}

					line = buffer.readLine();
					line = line.trim();
					line = Tools.decodeString(line);
					frVector.setDescription(line);

					line = buffer.readLine();
					if(line.contains("<EOFRv>")) {
						go = false;
					}
					
					frateMngr.accessSPNmatrix().add(frVector); //boxing in manager
				}
			} catch (Exception e) {
				overlord.log(lang.getText("LOGentry00312exception")+" "+(frateMngr.accessSPNmatrix().size()+1)
						+"\n"+e.getMessage(), "error", true);
                return false;
            }
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00315exception")
					+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Czyta tablicę danych wektora SPN składającą się z tekstowego zapisu obiektów SPNtransitionData.
	 * @param dataVectorTable String[] - tablica danych
	 * @param frVector SPNdataVector
	 * @return ArrayList[SPNtransitionData] - wektor danych obiektów SPNtransitionData
	 */
	private ArrayList<SPNtransitionData> parseSPNdataVector(String[] dataVectorTable, SPNdataVector frVector) {
		ArrayList<SPNtransitionData> spnVector = new ArrayList<SPNtransitionData>();
        if (!dataVectorTable[0].startsWith("version101:") || dataVectorTable.length != 7L * transitionsProcessed)
            throw new IllegalArgumentException("Invalid SPN vector size or version.");
        dataVectorTable[0] = dataVectorTable[0].substring("version101:".length());
			for(int i=0; i<transitionsProcessed; i++) {
				SPNtransitionData box = frVector.newContainer();
				box.ST_function = dataVectorTable[i*7];
            box.IM_priority = Integer.parseInt(dataVectorTable[i*7+1]);
            box.DET_delay = Integer.parseInt(dataVectorTable[i*7+2]);
            box.SCH_start = dataVectorTable[i*7+3];
            box.SCH_rep = Integer.parseInt(dataVectorTable[i*7+4]);
				box.SCH_end = dataVectorTable[(i*7)+5];

				switch (dataVectorTable[(i * 7) + 6]) {
					case "IM" -> box.sType = TransitionSPNExtension.StochaticsType.IM;
					case "DT" -> box.sType = TransitionSPNExtension.StochaticsType.DT;
					case "SchT" -> box.sType = TransitionSPNExtension.StochaticsType.SchT;
					default -> box.sType = TransitionSPNExtension.StochaticsType.ST;
				}
				spnVector.add(box);
			}
		return spnVector;
	}

	/**
	 * Metoda czyta blok danych z wektorami SSA.
	 * @param buffer (<b>BufferedReader</b>) obiekt czytający.
	 * @return (<b>boolean</b>) - true, jeśli się udało.
	 */
	@SuppressWarnings("StatementWithEmptyBody")
	private boolean readSSAvectors(BufferedReader buffer) {
		try {
			String line;
			while(!(buffer.readLine().contains("<SSA vectors data>"))) //przewiń do wektorów SSA
				;
			
			line = buffer.readLine();
			if(line.contains("<SSA vectors: 0>"))
				return false;
			
			boolean go = true;
			SSAplacesManager ssaMngr = projectCore.accessSSAmanager();
			ssaMngr.reset(true);

			line = buffer.readLine();
			try {
				while(go) {
					SSAplacesVector pVector = new SSAplacesVector();
					line = line.replace(" ", "");
					String[] tab = line.split(";");

					for (String s : tab) {
                    double value = Double.parseDouble(s);
                    if (!Double.isFinite(value)) return false;
                    pVector.accessVector().add(value);
					}

					line = buffer.readLine(); //dane dodatkowe
					line = line.trim();
					tab = line.split(";");
					if(tab[0].equals("CAPACITY") || tab[0].equals("MOLECULES")) {
						pVector.setType(SSAdataType.MOLECULES);
					} else {
						pVector.setType(SSAdataType.CONCENTRATION);
					}
					double volume = Double.parseDouble(tab[1]);
                if (!Double.isFinite(volume)) return false;
                pVector.setVolume(volume);
					
					line = buffer.readLine(); //nazwa
					line = line.trim();
					line = Tools.decodeString(line);
					pVector.setDescription(line);
					
					line = buffer.readLine();
					if(line.contains("<EOSSA>")) {
						go = false;
					}
					ssaMngr.accessSSAmatrix().add(pVector);
				}
			} catch (Exception ex) {
				overlord.log(lang.getText("LOGentry00319exception")+"\n"+ex.getMessage(), "error", true);
                return false;
            }
			return true;
		} catch (Exception e) {
			overlord.log(lang.getText("LOGentry00321exception")+"\n"+e.getMessage(), "error", true);
			return false;
		}
	}
	
	/**
	 * Metoda pomocnicza, służąca do aktualizacji współrzędnych x i y elementów sieci - zapamiętuje 
	 * największe wartości do tej pory przeczytane.
	 * @param x int - współrzędna x
	 * @param y int - współrzędna y
	 */
	private void setGlobalXY(int x, int y) {
		if(x > globalMaxWidth)
			globalMaxWidth = x;
		if(y > globalMaxHeight)
			globalMaxHeight = y;
	}
	
	/**
	 * Metoda ustalająca wymiary panelu graficznego sieci, w oparciu o aktualne wartości x i y (związana
	 * z metodą setGlobalXY(...).
	 */
	@SuppressWarnings("unused")
	private void setGraphPanelSize() {
		int nodeSID = overlord.getWorkspace().getSheets().size() - 1;
		int SIN = overlord.IDtoIndex(nodeSID);
		GraphPanel graphPanel = overlord.getWorkspace().getSheets().get(SIN).getGraphPanel();
		graphPanel.setSize(new Dimension(globalMaxWidth+300, globalMaxHeight+200));
		graphPanel.setOriginSize(graphPanel.getSize());
		graphPanel.repaint();
	}

	public ArrayList<Node> getNodes() {
		return nodes;
	}

	public ArrayList<Arc> getArcs() {
		return arcs;
	}

	private PlaceColored resurrectAsColoredPlace(Place place, int pID) {
		PlaceColored rise = new PlaceColored(pID, 0, new Point(20,20));
		rise.setPlaceType(Place.PlaceType.CPN);
		rise.setName(place.getName());
		rise.setComment(place.getComment());
		rise.setTokensNumber(place.getTokensNumber());
		rise.setPortal(place.isPortal());
		rise.setInvisibility(place.isInvisible());
		rise.setSSAvalue(place.getSSAvalue());
		rise.setSSAconcentrationStatus(place.isSSAconcentration());

		rise.getElementLocations().clear();
		for(ElementLocation elementLocation : place.getElementLocations()) {
			elementLocation.setParentNode(rise);
			rise.getElementLocations().add(elementLocation);
		}
		rise.getTextsLocations(GUIManager.locationMoveType.NAME).clear();
		for(ElementLocation elementLocation : place.getTextsLocations(GUIManager.locationMoveType.NAME)) {
			rise.getTextsLocations(GUIManager.locationMoveType.NAME).add(elementLocation);
		}
		rise.getTextsLocations(GUIManager.locationMoveType.GAMMA).clear();
		for(ElementLocation elementLocation : place.getTextsLocations(GUIManager.locationMoveType.GAMMA)) {
			rise.getTextsLocations(GUIManager.locationMoveType.GAMMA).add(elementLocation);
		}

		rise.isColored = true;
		if(tabPlaceTokens != null) {
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[0]), 0);
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[1]), 1);
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[2]), 2);
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[3]), 3);
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[4]), 4);
			rise.setColorTokensNumber(Integer.parseInt(tabPlaceTokens[5]), 5);
		}
		return rise;
	}

	private TransitionColored resurrectAsColoredTransition(Transition transition, int tID) {
		TransitionColored rise = new TransitionColored(tID, 0, new Point(20,20));
		rise.setTransType(TransitionType.CPN);
		rise.setName(transition.getName());
		rise.setComment(transition.getComment());
		rise.timeExtension.forceSetEFT(transition.timeExtension.getEFT());
		rise.timeExtension.setLFT(transition.timeExtension.getLFT());
		rise.timeExtension.setDPNduration(transition.timeExtension.getDPNduration());
		rise.timeExtension.setTPNstatus(transition.timeExtension.isTPN());
		rise.timeExtension.setDPNstatus(transition.timeExtension.isDPN());
		rise.fpnExtension.setFunctional(transition.fpnExtension.isFunctional());
		rise.setPortal(transition.isPortal());
		rise.setInvisibility(transition.isInvisible());
		rise.setKnockout(transition.isKnockedOut());

		rise.getElementLocations().clear();
		for(ElementLocation elementLocation : transition.getElementLocations()) {
			elementLocation.setParentNode(rise);
			rise.getElementLocations().add(elementLocation);
		}
		rise.getTextsLocations(GUIManager.locationMoveType.NAME).clear();
		for(ElementLocation elementLocation : transition.getTextsLocations(GUIManager.locationMoveType.NAME)) {
			rise.getTextsLocations(GUIManager.locationMoveType.NAME).add(elementLocation);
		}
		rise.getTextsLocations(GUIManager.locationMoveType.ALPHA).clear();
		for(ElementLocation elementLocation : transition.getTextsLocations(GUIManager.locationMoveType.ALPHA)) {
			rise.getTextsLocations(GUIManager.locationMoveType.ALPHA).add(elementLocation);
		}
		rise.getTextsLocations(GUIManager.locationMoveType.BETA).clear();
		for(ElementLocation elementLocation : transition.getTextsLocations(GUIManager.locationMoveType.BETA)) {
			rise.getTextsLocations(GUIManager.locationMoveType.BETA).add(elementLocation);
		}

		if(tabTransReqTokens != null) {
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[0]), 0);
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[1]), 1);
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[2]), 2);
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[3]), 3);
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[4]), 4);
			rise.setRequiredColoredTokens(Integer.parseInt(tabTransReqTokens[5]), 5);
		} else {
			rise.setRequiredColoredTokens(1, 0);
			rise.setRequiredColoredTokens(1, 1);
			rise.setRequiredColoredTokens(1, 2);
			rise.setRequiredColoredTokens(1, 3);
			rise.setRequiredColoredTokens(1, 4);
			rise.setRequiredColoredTokens(1, 5);
		}
		return rise;
	}
}
