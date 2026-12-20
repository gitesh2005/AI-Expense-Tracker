package com.gitu.expense_tracker.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

public record ExpenseRequest(
        @NotBlank(message = "Description is required")
        @Size(max = 200, message = "Description must be at most 200 characters")
        @JsonDeserialize(using = JsonText.class)
        String description,

        @NotNull(message = "Amount is required")
        @DecimalMin(value = "0.01", message = "Amount must be greater than zero")
        @Digits(integer = 10, fraction = 2, message = "Amount must contain at most two decimal places")
        @JsonDeserialize(using = ExpenseAmount.Deserializer.class)
        BigDecimal amount,

        @JsonDeserialize(using = ExpenseRequest.DateDeserializer.class)
        LocalDate expenseDate
) {
    public static final class DateDeserializer extends StdScalarDeserializer<LocalDate> {
        private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
        private static final String INVALID_DATE = "Expense date must be a valid YYYY-MM-DD date";

        public DateDeserializer() {
            super(LocalDate.class);
        }

        @Override
        public LocalDate deserialize(JsonParser input, DeserializationContext context) {
            if (!input.hasToken(JsonToken.VALUE_STRING) || !DATE.matcher(input.getText()).matches()) {
                return context.reportInputMismatch(LocalDate.class, INVALID_DATE);
            }
            try {
                LocalDate date = LocalDate.parse(input.getText());
                return date.getYear() > 0 ? date : context.reportInputMismatch(LocalDate.class, INVALID_DATE);
            } catch (DateTimeParseException ignored) {
                return context.reportInputMismatch(LocalDate.class, INVALID_DATE);
            }
        }
    }
}
