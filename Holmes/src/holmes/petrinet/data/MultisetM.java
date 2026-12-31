package holmes.petrinet.data;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;

/**
 * Klasa zarządzająca stanem sieci XTPN, tj. liczbą tokenów w miejscach. Zawiera multizbiory reprezentujące
 * tokeny we wszystkich miejsach sieci.
 */
public class MultisetM implements Serializable {
    @Serial
    private static final long serialVersionUID = 2161649872359143583L;
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private final ArrayList<ArrayList<Double>> multisetM_ArrayLists;
    private final ArrayList<Integer> placesGammasVector;
    private String stateType;
    private String stateDescription;

    /**
     * Konstruktor obiektu klasy StatePlacesVectorXTPN.
     */
    public MultisetM() {
        multisetM_ArrayLists = new ArrayList<>();
        placesGammasVector = new ArrayList<>();
        stateType = "XTPN";
        stateDescription = lang.getText("MSM_entry001");
    }

    /** Niezależna kopia danych i metadanych. */
    public MultisetM copy() {
        var result = new MultisetM();
        result.stateType = stateType;
        result.stateDescription = stateDescription;
        result.placesGammasVector.addAll(placesGammasVector);
        for (var k : multisetM_ArrayLists)
            result.multisetM_ArrayLists.add(k == null ? null : new ArrayList<>(k));
        return result;
    }

    public boolean hasDimensions(int size) {
        return multisetM_ArrayLists.size() == size && placesGammasVector.size() == size;
    }

    /** Wiek powyżej obecnego γU ma pozostać dostępny do poprawienia w edytorze. */
    public boolean hasValidCell(int index) {
        var k = accessMultiset_K(index);
        if (k == null || index >= placesGammasVector.size())
            return false;
        Integer mode = placesGammasVector.get(index);
        if (Integer.valueOf(0).equals(mode))
            return k.size() == 1 && k.get(0) != null && P_StateManager.validCount(k.get(0));
        if (!Integer.valueOf(1).equals(mode))
            return false;
        for (Double value : k)
            if (value == null || !Double.isFinite(value) || value < 0)
                return false;
        return true;
    }

    public void clearMultiset() {
        multisetM_ArrayLists.clear();
        placesGammasVector.clear();
        stateType = "XTPN";
        stateDescription = lang.getText("MSM_entry001");
    }

    /**
     * Dodaje nowe miejsce (a raczej jego multizbiór K) z zadanym zbiorem tokenów do multizbioru M.
     * Używana także przy wczytywaniu sieci z pliku.
     * @param multisetK (<b>ArrayList[Double]</b>) nowy multizbiór tokenów.
     * @param isGammaMode (<b>int</b>) 1 jeśli GAMMA=ON, 0 jeśli GAMMA=OFF
     */
    public void addMultiset_K_toMultiset_M(ArrayList<Double> multisetK, int isGammaMode) {
        multisetM_ArrayLists.add(new ArrayList<>(multisetK));
        placesGammasVector.add(isGammaMode);
    }

    /**
     * Usuwa multizbiór K właśnie kasowanego miejsca z multizbioru M.
     * @param index (<b>int</b>) indeks miejsca.
     * @return boolean - true, jeśli operacja się udała
     */
    public boolean removePlaceFromMultiset_M(int index) {
        if(index < 0 || index >= multisetM_ArrayLists.size() || !hasDimensions(multisetM_ArrayLists.size()))
            return false;

        multisetM_ArrayLists.remove(index);
        placesGammasVector.remove(index);
        return true;
    }

    /**
     * Zwraca wielkość multizbioru M.
     * @return (<b>int</b>) liczba miejsca w wektorze stanu.
     */
    public int getMultiset_M_Size() {
        return multisetM_ArrayLists.size();
    }

    /**
     * Zwraca multizbiór K tokenów dla zadanego miejsca z multizbioru M.
     * @param index (<b>int</b>) indeks miejsca.
     * @return (<b>ArrayList<Double></b>) multizbiór K tokenów dla miejsca.
     */
    public ArrayList<Double> accessMultiset_K(int index) { //było: getTokens
        if(index < 0 || index >= multisetM_ArrayLists.size())
            return null;
        else
            return multisetM_ArrayLists.get(index);
    }

    /**
     * Ustawia przesłany multizbiór K tokenów w multizbiorze M dla danego miejsca.
     * @param index (<b>int</b>) indeks miejsca.
     * @param multisetK (<b>ArrayList<Double></b>) nowy multizbiór K.
     */
    public void setNewMultiset_K(int index, ArrayList<Double> multisetK, int isGammaMode) { //było setTokens
        if(index >= 0 && index < multisetM_ArrayLists.size() && index < placesGammasVector.size()) {
            multisetM_ArrayLists.set(index, new ArrayList<>(multisetK));
            placesGammasVector.set(index, isGammaMode);
        }
    }

    /**
     * Dodaje multizbiór K tokenów do już istniejącego multizbioru K danego miejsca.
     * @param index (<b>int</b>) indeks miejsca.
     * @param newMultiSetK (<b>ArrayList[Double]</b>) nowe tokeny do dodania.
     * @param sort (<b>boolean</b>) true, jeśli mamy sortować, niepotrzebne, gdy dodajemy zera.
     */
    public void addTokensMultiset_K(int index, ArrayList<Double> newMultiSetK, boolean sort) {
        if (!isPlaceStoredAsGammaActive(index) || !hasValidCell(index) || newMultiSetK == null)
            return;
        for (Double value : newMultiSetK)
            if (value == null || !Double.isFinite(value) || value < 0)
                return;
        var k = multisetM_ArrayLists.get(index);
        k.addAll(newMultiSetK);
        if (sort)
            k.sort(Collections.reverseOrder());
    }

    public boolean isPlaceStoredAsGammaActive(int placeIndex) {
        return placeIndex >= 0 && placeIndex < placesGammasVector.size()
                && Integer.valueOf(1).equals(placesGammasVector.get(placeIndex));
    }

    public void setPlaceGammaStatus(int placeIndex, boolean isGammaMode) {
        if (placeIndex >= 0 && placeIndex < placesGammasVector.size())
            placesGammasVector.set(placeIndex, isGammaMode ? 1 : 0);
    }

    /**
     * Dodawanie jednego tokenu to multizbiór K na pozycji index..
     * @param index (<b>int</b>) indeks miejsca.
     * @param token (<b>double</b>) wartość tokenu do dodania.
     */
    public void addToken(int index, double token) {
        if (isPlaceStoredAsGammaActive(index) && hasValidCell(index) && token >= 0 && Double.isFinite(token)) {
            var k = multisetM_ArrayLists.get(index);
            k.add(token);
            k.sort(Collections.reverseOrder());
        }
    }

    /**
     * Uaktualnia cały multizbiór M aktualnym stanem sieci (multizbiorami K tokenów)
     */
    public boolean overwriteMultiset_M_withNetState() {
        return overlord.getWorkspace().getProject().accessStatesManager().captureInto(this);
    }

    /**
     * Ustawia nowy opis wektora stanów (liczby tokenów sieci).
     * @param description (<b>String</b>) nowy opis wektora stanów.
     */
    public void setDescription(String description) {
        this.stateDescription = description;
    }

    /**
     * Zwraca opis wektora stanu (liczby tokenów w sieci).
     * @return (<b>String</b>) zwraca opis wektora stanów.
     */
    public String getDescription() {
        return this.stateDescription;
    }

    /**
     * Ustawia typ wektora stanu (liczby tokenów w sieci).
     * @param type (<b>String</b>) nazwa typu wektora stanów XTPN.
     */
    public void setStateType(String type) {
        this.stateType = type;
    }

    /**
     * Zwraca nazwę typu wektora stanu (liczby tokenów sieci).
     * @return (<b>String</b>) nazwa typu.
     */
    public String getStateType() {
        return this.stateType;
    }

    /**
     * Umożliwia dostęp do wektora danych stanu sieci - multizbioru M.
     * @return (<b>ArrayList[ArrayList[Double]]</b>) multizbiór M.
     */
    public ArrayList<ArrayList<Double>> accessArrayListSOfMultiset_M() {
        return this.multisetM_ArrayLists;
    }

    /**
     * Umożliwia dostęp do wektora przechowującego informację, czy miejsce jest klasyczne czy czasowe.
     * @return (<b>ArrayList[ArrayList[Integer]]</b>) wektor miejsc.
     */
    public ArrayList<Integer> accessPlacesGammaVector() {
        return this.placesGammasVector;
    }
}
