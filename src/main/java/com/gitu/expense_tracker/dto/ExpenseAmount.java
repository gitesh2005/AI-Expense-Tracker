package com.gitu.expense_tracker.dto;

import com.gitu.expense_tracker.exception.InvalidInputException;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

import java.math.BigDecimal;
import java.util.regex.Pattern;

public final class ExpenseAmount {

    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,10}(?:\\.[0-9]{1,2})?");
    private static final String INVALID_AMOUNT = "Amount must be positive with up to 10 integer and 2 decimal digits";

    private ExpenseAmount() {
    }

    public static BigDecimal parse(String text) {
        if (text == null || !DECIMAL.matcher(text).matches()) {
            throw new InvalidInputException(INVALID_AMOUNT);
        }
        BigDecimal value = new BigDecimal(text);
        if (value.signum() <= 0) {
            throw new InvalidInputException(INVALID_AMOUNT);
        }
        return value;
    }

    public static BigDecimal forCalculation(BigDecimal stored) {
        // Keep legitimate historical signed or sub-paisa values without expanding extreme exponents.
        if (stored == null || stored.precision() > 34 || stored.scale() < -20 || stored.scale() > 20) {
            throw new IllegalStateException("Stored expense amount needs review");
        }
        return stored;
    }

    public static final class Deserializer extends StdScalarDeserializer<BigDecimal> {
        public Deserializer() {
            super(BigDecimal.class);
        }

        @Override
        public BigDecimal deserialize(JsonParser input, DeserializationContext context) {
            if (!input.currentToken().isNumeric()) {
                return context.reportInputMismatch(BigDecimal.class, INVALID_AMOUNT);
            }
            try {
                return parse(input.getText());
            } catch (IllegalArgumentException ignored) {
                return context.reportInputMismatch(BigDecimal.class, INVALID_AMOUNT);
            }
        }
    }
}
