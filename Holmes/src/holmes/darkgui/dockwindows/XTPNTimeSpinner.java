package holmes.darkgui.dockwindows;

import javax.swing.AbstractButton;
import javax.swing.AbstractSpinnerModel;
import javax.swing.BorderFactory;
import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultFormatterFactory;
import java.awt.Component;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.DecimalFormatSymbols;
import java.text.ParseException;
import java.util.function.DoubleConsumer;

/** Edycja pojedynczego końca przedziału α, β lub γ, niezależna od dokładności rysunku. */
@SuppressWarnings("serial")
final class XTPNTimeSpinner extends JSpinner {
    private DoubleConsumer handler;
    private boolean updating;

    XTPNTimeSpinner(double initialValue) {
        this(initialValue, Double.MAX_VALUE);
    }

    XTPNTimeSpinner(double initialValue, double maximum) {
        super(new TimeModel(initialValue, maximum));
        JFormattedTextField text = field();
        text.setEditable(true);
        text.setHorizontalAlignment(JFormattedTextField.RIGHT);
        // Nimbus w wierszu o wysokości 20 px zostawia na cyfry tylko 8 px.
        if (text.getInsets().top + text.getInsets().bottom > 4)
            text.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        text.setFormatterFactory(new DefaultFormatterFactory(new TimeFormatter(maximum)));
        text.setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
        // Enter ma usunąć końcowe zera także po wpisaniu tej samej wartości.
        text.addActionListener(event -> text.setValue(getValue()));
        text.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent event) {
                // Dialog podczas przytrzymania strzałki zatrzymuje timer Swinga.
                // Zwolnienie myszy po powrocie nie może wywołać drugiej zmiany.
                if (updating) {
                    for (Component component : getComponents()) {
                        if (component instanceof AbstractButton button) {
                            button.getModel().setArmed(false);
                            button.getModel().setPressed(false);
                        }
                    }
                }
            }
        });
        text.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1
                        && text.isEnabled() && text.getText().matches("[0-9]+")) {
                    text.selectAll();
                }
            }
        });
    }

    JFormattedTextField field() {
        return ((DefaultEditor) getEditor()).getTextField();
    }

    void onChange(DoubleConsumer handler) {
        this.handler = handler;
    }

    @Override
    public void setValue(Object value) {
        if (!updating)
            super.setValue(value);
    }

    /** Po rozstrzygnięciu dialogu odczytujemy obie granice z węzła bez powtórnej walidacji. */
    void setSilently(double actualValue) {
        boolean previous = updating;
        updating = true;
        try {
            // Nie ustawiaj ponownie tekstu drugiego pola, jeżeli jego wartość się
            // nie zmieniła. Użytkownik mógł już ustawić w nim kursor lub zaznaczenie.
            ((TimeModel) getModel()).replace(actualValue);
        } finally {
            updating = previous;
        }
    }

    @Override
    protected void fireStateChanged() {
        super.fireStateChanged();
        if (updating || handler == null)
            return;
        updating = true;
        try {
            handler.accept((double) getValue());
        } finally {
            updating = false;
        }
    }

    @Override
    public void commitEdit() throws ParseException {
        // Swing przed krokiem strzałki zatwierdza tekst. Anulowanie dialogu o granicach
        // nie może spowodować kroku od przywróconej, poprzedniej wartości.
        Object proposed = field().getFormatter().stringToValue(field().getText());
        super.commitEdit();
        if (!proposed.equals(getValue()))
            throw new ParseException("Cancelled xTPN interval edit", 0);
    }

    private static final class TimeModel extends AbstractSpinnerModel {
        private double value;
        private final double maximum;

        TimeModel(double initialValue, double maximum) {
            this.value = initialValue;
            this.maximum = maximum;
        }

        @Override public Double getValue() { return value; }
        @Override public Double getNextValue() { return step(1); }
        @Override public Double getPreviousValue() { return step(-1); }

        private Double step(int direction) {
            if (!Double.isFinite(value))
                return null;
            // 1,1 − 1 ma dać 0,1. Nie wykonujemy kroku, jeżeli double zgubiłby część ułamkową.
            BigDecimal next = BigDecimal.valueOf(value).add(BigDecimal.valueOf(direction));
            double result = next.doubleValue();
            return result >= 0 && result <= maximum && BigDecimal.valueOf(result).compareTo(next) == 0
                    ? result : null;
        }

        @Override
        public void setValue(Object input) {
            if (!(input instanceof Number number))
                throw new IllegalArgumentException("Expected a time value");
            double proposed = number.doubleValue();
            if (Double.compare(value, proposed) == 0)
                return;
            if (!Double.isFinite(proposed) || proposed < 0 || proposed > maximum)
                throw new IllegalArgumentException("Invalid time value");
            replace(proposed);
        }

        // Odczyt węzła może przywrócić również historyczne -1 dla wyłączonego trybu.
        private void replace(double actualValue) {
            if (Double.compare(value, actualValue) != 0) {
                value = actualValue;
                fireStateChanged();
            }
        }
    }

    private static final class TimeFormatter extends JFormattedTextField.AbstractFormatter {
        private final double maximum;
        private final char separator = DecimalFormatSymbols.getInstance().getDecimalSeparator() == ',' ? ',' : '.';

        TimeFormatter(double maximum) {
            this.maximum = maximum;
        }

        @Override
        public String valueToString(Object input) {
            double value = ((Number) input).doubleValue();
            if (!Double.isFinite(value))
                return Double.toString(value);
            return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', separator);
        }

        @Override
        public Double stringToValue(String text) throws ParseException {
            String normalized = text.trim().replace(',', '.');
            if (normalized.matches("[0-9]+([.][0-9]*)?|[.][0-9]+")) {
                BigDecimal decimal = new BigDecimal(normalized);
                double value = decimal.doubleValue();
                if (value <= maximum && BigDecimal.valueOf(value).compareTo(decimal) == 0)
                    return value;
            }
            throw new ParseException("Invalid xTPN time value", 0);
        }
    }
}
