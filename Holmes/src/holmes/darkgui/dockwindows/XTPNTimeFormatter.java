package holmes.darkgui.dockwindows;

import javax.swing.JFormattedTextField;
import java.math.BigDecimal;
import java.text.DecimalFormatSymbols;
import java.text.ParseException;

/** Wspólny bezstratny zapis granic czasu i wieku tokenu w polach edycji xTPN. */
@SuppressWarnings("serial")
public final class XTPNTimeFormatter extends JFormattedTextField.AbstractFormatter {
    private final double maximum;
    private final char separator = DecimalFormatSymbols.getInstance().getDecimalSeparator() == ',' ? ',' : '.';

    public XTPNTimeFormatter(double maximum) {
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
