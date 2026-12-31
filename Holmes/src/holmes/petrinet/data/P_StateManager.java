package holmes.petrinet.data;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.PlaceXTPN;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stan zapisany w wierszu jest niezależny od aktualnego rysunku. Zastosowanie
 * wiersza lub usunięcie aktywnego zmienia wybór. Sam zapis go nie zmienia.
 * Indeksy miejsc i stanów w tym API są liczone od zera.
 */
public class P_StateManager {
	private static final LanguageManager lang = GUIManager.getLanguageManager();
	private final PetriNet pn;
	private final ArrayList<StatePlacesVector> statesMatrix = new ArrayList<>();
	private final ArrayList<MultisetM> statesMatrixXTPN = new ArrayList<>();
	public int selectedStatePN;
	public int selectedStateXTPN;

	public P_StateManager(PetriNet net) {
		this.pn = net;
		resetPN(true);
		removeAllMultisets_M(true);
	}

	public static boolean validCount(double value) {
		return Double.isFinite(value) && value >= 0 && value <= Integer.MAX_VALUE && value == Math.rint(value);
	}

	/** γL ogranicza użycie tokenu, a nie dopuszczalny wiek początkowy. */
	public static boolean validAge(double age, PlaceXTPN place) {
		return Double.isFinite(age) && age >= 0 && age <= place.getGammaMaxValue();
	}

	private boolean isXTPN() {
		return pn.checkIfXTPNpresent() || pn.getProjectType() == PetriNet.GlobalNetType.XTPN;
	}

	private static boolean inRange(int index, int size) {
		return index >= 0 && index < size;
	}

	// Jeden zapis dla Add, Replace, pierwszego wiersza i nowego miejsca.
	// γ ON: multizbiór wieków. γ OFF: dokładnie jedna liczność, również dla zera.
	private static ArrayList<Double> cell(PlaceXTPN place, boolean empty) {
		if (!place.isGammaModeActive())
			return new ArrayList<>(List.of(empty ? 0.0 : (double) place.getTokensNumber()));
		if (empty)
			return new ArrayList<>();
		ArrayList<Double> ages = place.copyMultiset();
		ages.sort(Collections.reverseOrder());
		return ages;
	}

	private static String ageProblem(List<Double> ages, PlaceXTPN place, int p) {
		for (Double age : ages) {
			if (age == null || !validAge(age, place))
				return lang.getText("SM2_ageError").formatted(p, age, place.getGammaMaxValue());
		}
		return "";
	}

	private static String liveProblem(PlaceXTPN place, int p) {
		var ages = place.accessMultiset();
		if (ages == null || place.getTokensNumber() < 0 ||
				(place.isGammaModeActive() ? ages.size() != place.getTokensNumber() : !ages.isEmpty()))
			return lang.getText("SM2_inconsistent").formatted(p);
		return ageProblem(ages, place, p);
	}

	/** Pusty tekst oznacza poprawny stan. Błąd wskazuje pierwsze wadliwe miejsce. */
	public String captureProblem(boolean xtpn) {
		if (xtpn != isXTPN() || (xtpn && pn.hasNonXTPNnodes()))
			return lang.getText("HSMwin_entry031");
		var places = pn.getPlaces();
		for (int p = 0; p < places.size(); p++) {
			if (xtpn) {
				String problem = liveProblem((PlaceXTPN) places.get(p), p);
				if (!problem.isEmpty())
					return problem;
			} else if (places.get(p).getTokensNumber() < 0) {
				return lang.getText("SM2_countError").formatted(p);
			}
		}
		return "";
	}

	public String validationProblem(int id, boolean xtpn) {
		if (xtpn != isXTPN() || (xtpn && pn.hasNonXTPNnodes()))
			return lang.getText("HSMwin_entry031");
		var places = pn.getPlaces();
		if (xtpn) {
			var m = getMultiset_M(id);
			if (m == null || !m.hasDimensions(places.size()))
				return lang.getText("HSMwin_entry031");
			for (int p = 0; p < places.size(); p++) {
				String problem = savedProblem(m, (PlaceXTPN) places.get(p), p);
				if (!problem.isEmpty())
					return problem;
			}
		} else {
			var row = getStatePN(id);
			if (row == null || row.getSize() != places.size())
				return lang.getText("HSMwin_entry031");
			for (int p = 0; p < places.size(); p++)
				if (row.accessVector().get(p) == null || !validCount(row.getTokens(p)))
					return lang.getText("SM2_countError").formatted(p);
		}
		return "";
	}

	/** Do wyświetlenia w potwierdzeniu. Zakresy γ pozostają własnością miejsca. */
	public int gammaModeDifferences(int id) {
		var m = getMultiset_M(id);
		var places = pn.getPlaces();
		int count = 0;
		if (m != null && m.hasDimensions(places.size())) {
			for (int p = 0; p < places.size(); p++) {
				if (places.get(p) instanceof PlaceXTPN x && x.isGammaModeActive() != m.isPlaceStoredAsGammaActive(p))
					count++;
			}
		}
		return count;
	}

	public static String savedProblem(MultisetM state, PlaceXTPN place, int p) {
		if (state == null || !state.hasValidCell(p))
			return lang.getText("SM2_cellError").formatted(p);
		return state.isPlaceStoredAsGammaActive(p) ? ageProblem(state.accessMultiset_K(p), place, p) : "";
	}

	/** Porównanie pojedynczego miejsca nie przerywa diagnostyki pozostałych kolumn. */
	public record PlaceComparison(boolean matches, String netProblem, String savedProblem) {}

	public static PlaceComparison comparePlace(MultisetM state, PlaceXTPN place, int p) {
		String netProblem = liveProblem(place, p);
		String savedProblem = savedProblem(state, place, p);
		boolean matches = netProblem.isEmpty() && savedProblem.isEmpty() && samePlace(state, place, p);
		return new PlaceComparison(matches, netProblem, savedProblem);
	}

	private static boolean samePlace(MultisetM state, PlaceXTPN place, int p) {
		if (place.isGammaModeActive() != state.isPlaceStoredAsGammaActive(p))
			return false;
		List<Double> saved = state.accessMultiset_K(p);
		if (!place.isGammaModeActive())
			return saved.get(0) == place.getTokensNumber();
		if (saved.size() != place.getTokensNumber())
			return false;
		// Typowo oba K są już uporządkowane. Sortujemy wyłącznie kopie.
		return saved.equals(place.accessMultiset()) || sameValues(saved, cell(place, false));
	}

	public record Comparison(List<Integer> differentPlaces, String problem) {
		public Comparison {
			differentPlaces = List.copyOf(differentPlaces);
		}
		public boolean valid() { return problem.isEmpty(); }
		public boolean matches() { return valid() && differentPlaces.isEmpty(); }
	}

	/** Porównanie bez zmiany wyboru, kolejności tokenów ani rezerwacji.
	 * Dokładne wartości modelu, z krotnościami, niezależne od ustawienia Fraction. */
	public Comparison compareWithNet(int stateID) {
		boolean xtpn = isXTPN();
		String problem = validationProblem(stateID, xtpn);
		if (problem.isEmpty())
			problem = captureProblem(xtpn);
		if (!problem.isEmpty())
			return new Comparison(List.of(), problem);
		var differences = new ArrayList<Integer>();
		var places = pn.getPlaces();
		for (int p = 0; p < places.size(); p++) {
			Place place = places.get(p);
			if (xtpn) {
				if (!samePlace(getMultiset_M(stateID), (PlaceXTPN) place, p))
					differences.add(p);
			} else if (place.getTokensNumber() != getStatePN(stateID).getTokens(p)) {
				differences.add(p);
			}
		}
		return new Comparison(differences, "");
	}

	private static boolean sameValues(List<Double> saved, List<Double> sortedLive) {
		if (saved.size() != sortedLive.size())
			return false;
		if (saved.equals(sortedLive))
			return true;
		var copy = new ArrayList<>(saved);
		copy.sort(Collections.reverseOrder());
		for (int i = 0; i < copy.size(); i++)
			if (copy.get(i).doubleValue() != sortedLive.get(i).doubleValue())
				return false;
		return true;
	}

	// Zmiany struktury dotyczą wszystkich wierszy, również nieaktywnej macierzy
	// PN zapisywanej w projektach xTPN. Błędny wiek nie blokuje usunięcia miejsca.
	private boolean aligned(int size, boolean xtpn) {
		if (statesMatrix.isEmpty())
			return false;
		for (var row : statesMatrix)
			if (row == null || row.getSize() != size)
				return false;
		if (xtpn) {
			if (statesMatrixXTPN.isEmpty() || pn.hasNonXTPNnodes())
				return false;
			for (var row : statesMatrixXTPN)
				if (row == null || !row.hasDimensions(size))
					return false;
		}
		return true;
	}

	public boolean canChangePlaces() {
		return aligned(pn.getPlaces().size(), isXTPN());
	}

	/** Wywołanie po dodaniu węzła do projektu. Portal nie dodaje miejsca. */
	public boolean addPlace(Place place) {
		var places = pn.getPlaces();
		int p = places.indexOf(place);
		if (p < 0 || !aligned(places.size() - 1, place instanceof PlaceXTPN))
			return false;
		if (place instanceof PlaceXTPN x) {
			if (!liveProblem(x, p).isEmpty())
				return false;
			var values = cell(x, false);
			for (var row : statesMatrixXTPN) {
				row.accessArrayListSOfMultiset_M().add(p, new ArrayList<>(values));
				row.accessPlacesGammaVector().add(p, x.isGammaModeActive() ? 1 : 0);
			}
		} else if (pn.checkIfXTPNpresent()) {
			return false;
		}
		for (var row : statesMatrix)
			row.accessVector().add(p, 0.0);
		return true;
	}

	/** Wywołanie przed usunięciem węzła z projektu. */
	public boolean removePlace(int index) {
		if (!inRange(index, pn.getPlaces().size()) || !canChangePlaces())
			return false;
		if (isXTPN())
			for (var row : statesMatrixXTPN)
				row.removePlaceFromMultiset_M(index);
		for (var row : statesMatrix)
			row.removePlace(index);
		return true;
	}

	public boolean swapPlaces(int first, int second) {
		int n = pn.getPlaces().size();
		if (!inRange(first, n) || !inRange(second, n) || !canChangePlaces())
			return false;
		if (isXTPN()) {
			for (var row : statesMatrixXTPN) {
				Collections.swap(row.accessArrayListSOfMultiset_M(), first, second);
				Collections.swap(row.accessPlacesGammaVector(), first, second);
			}
		}
		for (var row : statesMatrix)
			Collections.swap(row.accessVector(), first, second);
		return true;
	}

	private static int selectionAfterRemoval(int selected, int removed, int size) {
		if (selected == removed || !inRange(selected, size))
			return 0;
		return selected > removed ? selected - 1 : selected;
	}

	// Znakowania PN

	public StatePlacesVector getStatePN(int index) {
		return inRange(index, statesMatrix.size()) ? statesMatrix.get(index) : null;
	}

	public StatePlacesVector getCurrentStatePN() {
		return getStatePN(selectedStatePN);
	}

	private StatePlacesVector marking(boolean empty) {
		var row = new StatePlacesVector();
		for (Place place : pn.getPlaces()) {
			int count = empty ? 0 : place.getTokensNumber();
			if (count < 0)
				return null;
			row.addPlace(count);
		}
		return row;
	}

	public boolean addCurrentStatePN() {
		if (isXTPN())
			return false;
		var row = marking(false);
		return row != null && statesMatrix.add(row);
	}

	public boolean addNewCleanStatePN() {
		return !isXTPN() && statesMatrix.add(marking(true));
	}

	/** ProjectReader tworzy też macierz pomocniczą zwykłych liczności dla xTPN. */
	public boolean createCleanStatePN() {
		var row = marking(false);
		if (row == null)
			return false;
		row.setDescription(lang.getText("PSM_entry001"));
		resetPN(false);
		statesMatrix.add(row);
		return true;
	}

	public boolean setNetworkStatePN(int stateID) {
		if (!validationProblem(stateID, false).isEmpty())
			return false;
		var places = pn.getPlaces();
		var row = getStatePN(stateID);
		for (int p = 0; p < places.size(); p++) {
			places.get(p).setTokensNumber((int) row.getTokens(p));
			places.get(p).freeReservedTokens();
		}
		selectedStatePN = stateID;
		return true;
	}

	public boolean removeStatePN(int stateID) {
		if (isXTPN() || statesMatrix.size() <= 1 || !inRange(stateID, statesMatrix.size()))
			return false;
		selectedStatePN = selectionAfterRemoval(selectedStatePN, stateID, statesMatrix.size());
		statesMatrix.remove(stateID);
		return true;
	}

	public boolean replaceStoredStateWithNetStatePN(int stateID) {
		var row = getStatePN(stateID);
		if (isXTPN() || row == null)
			return false;
		var current = marking(false);
		if (current == null)
			return false;
		row.accessVector().clear();
		row.accessVector().addAll(current.accessVector());
		return true;
	}

	public String getStateDescriptionPN(int selected) {
		var row = getStatePN(selected);
		return row == null ? "" : row.getDescription();
	}

	public void setStateDescriptionPN(int selected, String newText) {
		var row = getStatePN(selected);
		if (row != null)
			row.setDescription(newText);
	}

	public ArrayList<StatePlacesVector> accessStateMatrix() {
		return statesMatrix;
	}

	public void resetPN(boolean createFirstVector) {
		statesMatrix.clear();
		if (createFirstVector) {
			var row = new StatePlacesVector();
			row.setDescription(lang.getText("PSM_entry001"));
			statesMatrix.add(row);
		}
		selectedStatePN = 0;
	}

	// P-stany xTPN

	public MultisetM getMultiset_M(int index) {
		return inRange(index, statesMatrixXTPN.size()) ? statesMatrixXTPN.get(index) : null;
	}

	private MultisetM snapshot(boolean empty) {
		if (!isXTPN() || pn.hasNonXTPNnodes() || (!empty && !captureProblem(true).isEmpty()))
			return null;
		var row = new MultisetM();
		for (Place place : pn.getPlaces()) {
			var x = (PlaceXTPN) place;
			row.addMultiset_K_toMultiset_M(cell(x, empty), x.isGammaModeActive() ? 1 : 0);
		}
		return row;
	}

	public boolean createNewMultiset_M_basedOnNet() {
		var row = snapshot(false);
		return row != null && statesMatrixXTPN.add(row);
	}

	public boolean addNewCleanMultiset_M() {
		var row = snapshot(true);
		return row != null && statesMatrixXTPN.add(row);
	}

	public boolean createFirstMultiset_M() {
		var row = snapshot(false);
		if (row == null)
			return false;
		row.setDescription(lang.getText("PSM_entry001"));
		removeAllMultisets_M(false);
		statesMatrixXTPN.add(row);
		return true;
	}

	public boolean replaceNetStateWithSelectedMultiset_M(int stateID) {
		if (pn.isSimulationActive() || !validationProblem(stateID, true).isEmpty())
			return false;
		var places = pn.getPlaces();
		// Sortuj wyłącznie kopię. Żadna lista w wierszu nie trafia do żywej sieci.
		var copy = getMultiset_M(stateID).copy();
		for (int p = 0; p < places.size(); p++) {
			var place = (PlaceXTPN) places.get(p);
			var values = copy.accessMultiset_K(p);
			boolean gamma = copy.isPlaceStoredAsGammaActive(p);
			if (gamma)
				values.sort(Collections.reverseOrder());
			boolean rangeVisible = place.isGammaRangeVisible();
			place.setGammaModeStatus(gamma);
			place.setGammaRangeVisibility(rangeVisible);
			place.replaceMultiset(gamma ? values : new ArrayList<>());
			place.setTokensNumber(gamma ? values.size() : values.get(0).intValue());
			place.freeReservedTokens();
		}
		selectedStateXTPN = stateID;
		pn.invalidateXTPNContinuation();
		return true;
	}

	public boolean removeMultiset_M(int stateID) {
		if (!isXTPN() || statesMatrixXTPN.size() <= 1 || !inRange(stateID, statesMatrixXTPN.size()))
			return false;
		selectedStateXTPN = selectionAfterRemoval(selectedStateXTPN, stateID, statesMatrixXTPN.size());
		statesMatrixXTPN.remove(stateID);
		return true;
	}

	public boolean replaceStoredMultiset_M_withCurrentNetState(int stateID) {
		return captureInto(getMultiset_M(stateID));
	}

	boolean captureInto(MultisetM row) {
		if (row == null)
			return false;
		var current = snapshot(false);
		if (current == null)
			return false;
		// Zachowaj obiekt, opis i typ. Listy pochodzą z prywatnej kopii.
		row.accessArrayListSOfMultiset_M().clear();
		row.accessArrayListSOfMultiset_M().addAll(current.accessArrayListSOfMultiset_M());
		row.accessPlacesGammaVector().clear();
		row.accessPlacesGammaVector().addAll(current.accessPlacesGammaVector());
		return true;
	}

	public String getMultiset_M_Description(int selected) {
		var row = getMultiset_M(selected);
		return row == null ? "" : row.getDescription();
	}

	public void setMultiset_M_Description(int selected, String newText) {
		var row = getMultiset_M(selected);
		if (row != null)
			row.setDescription(newText);
	}

	public ArrayList<MultisetM> accessStateMatrixXTPN() {
		return statesMatrixXTPN;
	}

	public void removeAllMultisets_M(boolean createFirstVector) {
		statesMatrixXTPN.clear();
		if (createFirstVector) {
			var row = new MultisetM();
			row.setDescription(lang.getText("PSM_entry001"));
			statesMatrixXTPN.add(row);
		}
		selectedStateXTPN = 0;
	}
}
