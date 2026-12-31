package holmes.tables.managers;

import holmes.darkgui.GUIManager;
import holmes.darkgui.LanguageManager;
import holmes.darkgui.dockwindows.XTPNTimeFormatter;
import holmes.petrinet.data.MultisetM;
import holmes.petrinet.data.P_StateManager;
import holmes.petrinet.elements.Place;
import holmes.petrinet.elements.PlaceXTPN;
import holmes.windows.managers.HolmesStatesManager;

import javax.swing.table.AbstractTableModel;
import java.awt.event.MouseEvent;
import java.io.Serial;
import java.util.ArrayList;
import java.util.EventObject;
import java.util.List;

/**
 * Model tabeli zapisanych p-stanów xTPN.
 */
public class StatesPlacesTableModelXTPN extends AbstractTableModel {
    @Serial
    private static final long serialVersionUID = -318971819221435499L;
    private static final GUIManager overlord = GUIManager.getDefaultGUIManager();
    private static final LanguageManager lang = GUIManager.getLanguageManager();
    private String[] columnNames;
    private ArrayList<ArrayList<String>> dataMatrix;
    private int dataSize;
    private final HolmesStatesManager boss;

    public boolean changes = false;

    /**
     * Konstruktor klasy modelującej tablicę stanów początkowych.
     */
    public StatesPlacesTableModelXTPN(int placesNumber, HolmesStatesManager boss) {
        this.boss = boss;
        clearModel(placesNumber);
    }

    /**
     * Czyści model tablicy.
     * @param placesNumber int - liczba miejsc sieci
     */
    public void clearModel(int placesNumber) {
        columnNames = new String[placesNumber+2];
        columnNames[0] = "Selected";
        columnNames[1] = "mID";
        for(int i=0; i<placesNumber; i++) {
            columnNames[i+2] = "p"+i;
        }

        dataMatrix = new ArrayList<ArrayList<String>>();
        dataSize = 0;
    }

    /**
     * Metoda służaca do dodawania nowego wiersza (danych tranzycji) do tabeli danych.
     * @param dataRow ArrayList[String] - wiersz danych
     */
    public void addNew(ArrayList<String> dataRow) {
        dataMatrix.add(dataRow);
        dataSize++;
    }

    /**
     * Metoda ustawia flagę wyboru odpowiedniego stanu.
     * @param row int - nr wiersza
     */
    public void setSelected(int row) {
        for(int i=0; i<dataSize; i++) {
            if(i == row)
                dataMatrix.get(i).set(0, "X");
            else
                dataMatrix.get(i).set(0, "");
        }
    }

    /**
     * Metoda zwracająca liczbę kolumn.
     * @return int - liczba kolumn
     */
    public int getColumnCount() {
        return columnNames.length;
    }

    /**
     * Metoda zwracająca aktualną liczbę wierszy danych.
     * @return int - liczba wierszy
     */
    public int getRowCount() {
        return dataSize;
    }

    /**
     * Metoda zwracająca nazwy kolumn.
     * @param columnIndex int - numer kolumny
     * @return String - nazwa kolumny
     */
    public String getColumnName(int columnIndex) {
        return columnNames[columnIndex];
    }

    /**
     * Metoda zwraca typ pola danej kolumny.
     * @param columnIndex int - numer kolumny
     * @return Class - typ danych w kolumnie
     */
    public Class<?> getColumnClass(int columnIndex) {
        if (dataMatrix.isEmpty()) {
            return Object.class;
        }
        return getValueAt(0, columnIndex).getClass();
    }

    /**
     * Zwraca status edytowalności komórek.
     */
    public boolean isCellEditable(int row, int column) {
        return false;
    }

    /**
     * Określa po ilu kliknięciach następuje edycja komórki
     * @param evt EventObject
     * @return boolean
     */
    @SuppressWarnings("unused")
    public boolean isCellEditable(EventObject evt) {
        if (evt instanceof MouseEvent) {
            int clickCount = 1;

            // For single-click activation
            //clickCount = 1;
            // For double-click activation
            //clickCount = 2;
            // For triple-click activation
            //clickCount = 3;

            return ((MouseEvent)evt).getClickCount() >= clickCount;
        }
        return true;
    }

    /**
     * Metoda zwracająca wartość z danej komórki.
     * @param rowIndex int - numer wiersza
     * @param columnIndex int - numer kolumny
     */
    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        Object returnValue;
        if(columnIndex < 2) {
            return dataMatrix.get(rowIndex).get(columnIndex);
        } else {
            try {
                returnValue = dataMatrix.get(rowIndex).get(columnIndex);
                return returnValue.toString();
                //return Double.parseDouble(strVal);
            } catch (Exception e) {
                return -1;
            }
        }

    }

    /**
     * Ustawia nową wartość we wskazanej komórce tabeli stanów.
     * @param value Object - nowa wartość, tokeny
     * @param row int - nr wiersza
     * @param col int - nr kolumny
     *
     *     NIEUŻYWANA, WSZYSTKIE KOLUMNY READ ONLY!
     */
    public void setValueAt(Object value, int row, int col) {
        double newValue;
        try {
            newValue = Double.parseDouble(value.toString());
            if(newValue < 0)
                newValue = 0;
            ArrayList<String> rowVector = dataMatrix.get(row);
            rowVector.set(col, ""+(int)newValue);

            //boss.changeStateXTPN(row, col, newValue);
        } catch (Exception ex) {
            overlord.log(lang.getText("LOGentry00427exception")+"\n"+ex.getMessage(), "error", true);
        }
    }

    public void setQuietlyValueAt(Object value, int row, int col) {
        double newValue;
        try {
            newValue = Double.parseDouble(value.toString());
            if(newValue < 0)
                newValue = 0;
            ArrayList<String> rowVector = dataMatrix.get(row);
            rowVector.set(col, ""+(int)newValue);
        } catch (Exception ex) {
            overlord.log(lang.getText("LOGentry00428exception")+"\n"+ex.getMessage(), "error", true);
        }
    }

    /** Wiersz 0 ma własny model. Indeksy zapisanych M i opisów nadal zaczynają się od zera. */
    public static final class NetPreview extends AbstractTableModel {
        @Serial
        private static final long serialVersionUID = 1L;
        private final List<Place> places;
        private final String[] cells;
        private final P_StateManager.PlaceComparison[] comparisons;
        private final XTPNTimeFormatter format = new XTPNTimeFormatter(Double.MAX_VALUE);
        private MultisetM reference;
        private int index;
        private int matches, differences, conflicts;
        private boolean invalidSaved, invalidNet;

        public NetPreview(List<Place> places) {
            this.places = places;
            comparisons = new P_StateManager.PlaceComparison[places.size()];
            cells = new String[places.size() + 2];
            cells[0] = "0";
            cells[1] = lang.getText("SM35_net");
        }

        @Override public int getRowCount() { return 1; }
        @Override public int getColumnCount() { return cells.length; }
        @Override public String getValueAt(int row, int column) { return cells[column]; }
        public int matches() { return matches; }
        public int differences() { return differences; }
        public int conflicts() { return conflicts; }

        public void refresh(P_StateManager manager) {
            index = manager.selectedStateXTPN;
            reference = manager.getMultiset_M(index);
            matches = differences = conflicts = 0;
            boolean missing = reference == null || !reference.hasDimensions(places.size());
            invalidSaved = missing;
            invalidNet = false;
            for (int p = 0; p < places.size(); p++) {
                PlaceXTPN place = (PlaceXTPN) places.get(p);
                String count = place.getTokensNumber() + (place.isGammaModeActive() ? "" : " (C)");
                if (missing) {
                    cells[p + 2] = "? " + count;
                    comparisons[p] = null;
                    conflicts++;
                    continue;
                }
                var result = P_StateManager.comparePlace(reference, place, p);
                comparisons[p] = result;
                boolean badNet = !result.netProblem().isEmpty();
                boolean badSaved = !result.savedProblem().isEmpty();
                invalidNet |= badNet;
                invalidSaved |= badSaved;
                if (badNet || badSaved) {
                    cells[p + 2] = (badNet || !reference.hasValidCell(p) ? "? " : "! ") + count;
                    conflicts++;
                } else if (result.matches()) {
                    cells[p + 2] = "= " + count;
                    matches++;
                } else {
                    cells[p + 2] = "≠ " + count;
                    differences++;
                }
            }
            fireTableRowsUpdated(0, 0);
        }

        public String summary() {
            if (places.isEmpty())
                return lang.getText("SM35_noPlaces");
            if (reference == null)
                return lang.getText("SM35_noRef");
            String title = lang.getText("SM35_ref").formatted(index + 1);
            if (invalidSaved)
                return title + "   ·   " + lang.getText("SM35_blocked");
            if (invalidNet)
                return title + "   ·   " + lang.getText("SM35_netIssue");
            return title;
        }

        // Teksty tworzymy dopiero przy najechaniu. Dużych K nie wypisujemy w całości.
        private String describe(boolean gamma, int count, List<Double> ages) {
            if (!gamma)
                return lang.getText("SM35_count").formatted(count);
            var text = new StringBuilder("[");
            for (int i = 0; i < Math.min(5, ages.size()); i++) {
                if (i > 0) text.append(" · ");
                Double age = ages.get(i);
                String value = format.valueToString(age);
                text.append(value.length() <= 18 ? value : age.toString());
            }
            if (ages.size() > 5)
                text.append(" …");
            return lang.getText("SM35_ages").formatted(count, text.append(']'));
        }

        private String describe(MultisetM state, int p) {
            boolean gamma = state.isPlaceStoredAsGammaActive(p);
            var ages = state.accessMultiset_K(p);
            return describe(gamma, gamma ? ages.size() : ages.get(0).intValue(), ages);
        }

        public String netTip(int column) {
            if (column < 2)
                return lang.getText("SM35_netTip");
            int p = column - 2;
            var result = comparisons[p];
            if (result == null)
                return lang.getText(reference == null ? "SM35_noRef" : "SM35_unreadable");
            var place = (PlaceXTPN) places.get(p);
            String net = result.netProblem().isEmpty()
                    ? describe(place.isGammaModeActive(), place.getTokensNumber(), place.accessMultiset())
                    : result.netProblem();
            String saved = result.savedProblem().isEmpty() ? describe(reference, p) : result.savedProblem();
            String detail = "";
            if (result.netProblem().isEmpty() && result.savedProblem().isEmpty()) {
                boolean mode = place.isGammaModeActive() != reference.isPlaceStoredAsGammaActive(p);
                detail = "<br>" + lang.getText(result.matches() ? "SM35_sameTip" : mode ? "SM35_modeTip" : "SM35_diffTip");
            }
            return "<html><b>p" + p + "</b> &nbsp; " + lang.getText("SM35_net") + " &nbsp; " + net
                    + "<br><b>X</b> &nbsp; m0(" + (index + 1) + ") &nbsp; " + saved + detail + "</html>";
        }

        public String storedTip(MultisetM state, int column) {
            if (column < 2)
                return lang.getText("SM35_resetTip");
            int p = column - 2;
            if (state == null || !state.hasDimensions(places.size()))
                return lang.getText("SM35_unreadable");
            String problem = P_StateManager.savedProblem(state, (PlaceXTPN) places.get(p), p);
            return problem.isEmpty() ? "p" + p + "   ·   " + describe(state, p) : problem;
        }
    }
}