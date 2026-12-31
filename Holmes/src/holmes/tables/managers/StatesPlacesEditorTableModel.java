package holmes.tables.managers;

import java.awt.event.MouseEvent;
import java.io.Serial;
import java.util.ArrayList;
import java.util.EventObject;

import javax.swing.table.DefaultTableModel;

import holmes.windows.managers.HolmesStatesEditor;

public class StatesPlacesEditorTableModel extends DefaultTableModel {
	@Serial
	private static final long serialVersionUID = -7416704094839931505L;
	private String[] columnNames;
	private ArrayList<PlaceEditContainer> dataMatrix;
	private int dataSize;
	private HolmesStatesEditor boss;
	private int stateVectorIndex;
	public boolean changes = false;
	
	public static class PlaceEditContainer {
		public int ID;
		public String name;
		public Double tokens;
	}

	/**
	 * Konstruktor klasy modelującej tablicę miejsc i ich stanu.
	 * @param boss HolmesStatesEditor - obiekt okna tablicy
	 * @param stateVectorIndex int - nr wybranego wektora
	 */
	public StatesPlacesEditorTableModel(HolmesStatesEditor boss, int stateVectorIndex) {
		this.boss = boss;
		this.stateVectorIndex = stateVectorIndex;
		clearModel();
	}
	
	/**
	 * Czyści model tablicy.
	 */
	public void clearModel() {
		columnNames = new String[3];
		columnNames[0] = "ID";
		columnNames[1] = "Place Name";
		columnNames[2] = "Value";
		
		dataMatrix = new ArrayList<PlaceEditContainer>();
		dataSize = 0;
		
	}
	
	/**
	 * Dodaje nowy wektor danych do tablicy.
	 * @param ID int - indeks miejsca
	 * @param name String - nazwa miejsca
	 * @param value double - liczba tokenów
	 */
	public void addNew(int ID, String name, Double value) {
		PlaceEditContainer row = new PlaceEditContainer();
		row.ID = ID;
		row.name = name;
		row.tokens = value;
		dataMatrix.add(row);
		dataSize++;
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
        return switch (columnIndex) {
            case 0 -> Integer.class;
            case 1 -> String.class;
            case 2 -> Double.class;
            default -> Object.class;
        };
    }
    
    /**
     * Zwraca status edytowalności komórek.
     */
    public boolean isCellEditable(int row, int column) {
		return column == 2;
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
            return ((MouseEvent)evt).getClickCount() >= clickCount;
        }
        return true;
    }

    /**
     * Metoda zwracająca wartość z danej komórki.
     * @param rowIndex int - numer wiersza
     * @param columnIndex int - numer kolumny
     */
	public Object getValueAt(int rowIndex, int columnIndex) {
		return switch (columnIndex) {
			case 0 -> dataMatrix.get(rowIndex).ID;
			case 1 -> dataMatrix.get(rowIndex).name;
			case 2 -> dataMatrix.get(rowIndex).tokens;
			default -> null;
		};
	}
	
	/**
	 * Metoda pozwala zmienić edytowalne komórki tabeli.
	 * @param value Object - nowa wartość
	 * @param row int - nr wiersza (tranzycja)
	 * @param col int - nr kolumny
	 */
	public void setValueAt(Object value, int row, int col) {
		Integer count = TokenCountEditor.asCount(value);
		if (count != null && col == 2 && row >= 0 && row < dataSize)
			boss.changeRealValue(stateVectorIndex, row, count);
	}
	
	public void setQuietlyValueAt(Object value, int row, int col) {
		Integer count = TokenCountEditor.asCount(value);
		if (count != null && col == 2 && row >= 0 && row < dataSize)
			dataMatrix.get(row).tokens = count.doubleValue();
	}
}
