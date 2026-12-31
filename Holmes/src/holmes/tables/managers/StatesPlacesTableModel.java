package holmes.tables.managers;

import java.awt.event.MouseEvent;
import java.io.Serial;
import java.util.ArrayList;
import java.util.EventObject;

import javax.swing.table.AbstractTableModel;

import holmes.windows.managers.HolmesStatesManager;

/**
 * Model tabeli stanów początkowych sieci (klasyczny).
 */
public class StatesPlacesTableModel extends AbstractTableModel {
	@Serial
	private static final long serialVersionUID = 7776195572631920285L;
	private String[] columnNames;
	private ArrayList<ArrayList<String>> dataMatrix;
	private int dataSize;
	private HolmesStatesManager boss;
	
	public boolean changes = false;

	/**
	 * Konstruktor klasy modelującej tablicę stanów początkowych.
	 */
	public StatesPlacesTableModel(int placesNumber, HolmesStatesManager boss) {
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
        return columnIndex < 2 ? String.class : Double.class;
    }
    
    /**
     * Zwraca status edytowalności komórek.
     */
    public boolean isCellEditable(int row, int column) {
		return ( column > 1 );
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
		ArrayList<String> row = dataMatrix.get(rowIndex);
		if (columnIndex >= row.size())
			return null;
		String text = row.get(columnIndex);
		if (columnIndex < 2 || text == null)
			return text;
		try {
			return Double.valueOf(text);
		} catch (NumberFormatException ex) {
			return null;
		}
	}
	
	/**
	 * Ustawia nową wartość we wskazanej komórce tabeli stanów.
	 * @param value Object - nowa wartość, tokeny
	 * @param row int - nr wiersza
	 * @param col int - nr kolumny
	 */
	public void setValueAt(Object value, int row, int col) {
		Integer count = TokenCountEditor.asCount(value);
		if (count != null && row >= 0 && row < dataSize && col >= 2 && col < getColumnCount())
			boss.changeState(row, col, count);
	}
	
	public void setQuietlyValueAt(Object value, int row, int col) {
		Integer count = TokenCountEditor.asCount(value);
		if (count != null && row >= 0 && row < dataSize && col >= 2 && col < dataMatrix.get(row).size())
			dataMatrix.get(row).set(col, count.toString());
	}
}
