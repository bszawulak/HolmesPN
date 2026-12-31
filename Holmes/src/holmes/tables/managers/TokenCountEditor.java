package holmes.tables.managers;

import holmes.darkgui.GUIManager;
import holmes.petrinet.data.P_StateManager;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.text.DefaultFormatterFactory;
import java.awt.Color;
import java.awt.Component;
import java.text.ParseException;

/** Edycja całkowitych liczności PN bez obcinania ułamków ani przepełnienia int. */
@SuppressWarnings("serial")
public final class TokenCountEditor extends DefaultCellEditor {
    private final JTextField field;
    private final Border normal;

    public TokenCountEditor() {
        super(new JTextField());
        field = (JTextField) getComponent();
        normal = field.getBorder();
        field.setHorizontalAlignment(JTextField.RIGHT);
        field.setToolTipText(hint());
        // JTable z terminateEditOnFocusLost po nieudanym stopCellEditing() anuluje wpis.
        // Weryfikuj przed utratą fokusu, by przycisk nie użył poprzedniej wartości.
        field.setInputVerifier(new InputVerifier() {
            @Override public boolean verify(JComponent input) {
                return getCellEditorValue() != null;
            }

            @Override public boolean shouldYieldFocus(JComponent source, JComponent target) {
                return validInput();
            }
        });
    }

    private static String hint() {
        return String.format(GUIManager.getLanguageManager().getText("SM2_tokenCount"), 0, Integer.MAX_VALUE);
    }

    /** Tabele zwracają Double również dla liczb całkowitych. Tekst użytkownika ma zawierać tylko cyfry. */
    static Integer asCount(Object value) {
        if (value instanceof Number n)
            return P_StateManager.validCount(n.doubleValue()) ? n.intValue() : null;
        if (!(value instanceof String text))
            return null;
        text = text.strip();
        if (!text.matches("[0-9]+"))
            return null;
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @Override public Component getTableCellEditorComponent(JTable table, Object value,
                                                          boolean selected, int row, int column) {
        field.setBorder(normal);
        Integer count = asCount(value);
        return super.getTableCellEditorComponent(table, count == null ? value : count, selected, row, column);
    }

    @Override public Object getCellEditorValue() {
        return asCount(field.getText());
    }

    private boolean validInput() {
        boolean valid = field.getInputVerifier().verify(field);
        field.setBorder(valid ? normal : BorderFactory.createLineBorder(Color.RED));
        return valid;
    }

    @Override public boolean stopCellEditing() {
        return validInput() && super.stopCellEditing();
    }

    /** SpinnerNumberModel dopuszcza konwersję nieprawidłowego tekstu na int przed sprawdzeniem granic. */
    public static void configure(JSpinner spinner) {
        JFormattedTextField text = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
        text.setToolTipText(hint());
        text.setFormatterFactory(new DefaultFormatterFactory(new JFormattedTextField.AbstractFormatter() {
            @Override public Integer stringToValue(String value) throws ParseException {
                Integer count = asCount(value);
                if (count == null)
                    throw new ParseException(hint(), 0);
                return count;
            }

            @Override public String valueToString(Object value) {
                return value == null ? "" : value.toString();
            }
        }));
        // Kliknięcie "Set tokens in all places" musi sprawdzić wpis, a nie poprzednią wartość.
        text.setFocusLostBehavior(JFormattedTextField.PERSIST);
    }
}
