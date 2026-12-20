package com.gitu.expense_tracker;

import com.gitu.expense_tracker.dto.ExpenseRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExpenseInputTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void acceptsExactDecimalAndValidCalendarDate() {
        ExpenseRequest request = read("9999999999.99", "\"2024-02-29\"");
        assertEquals(new BigDecimal("9999999999.99"), request.amount());
        assertEquals(LocalDate.of(2024, 2, 29), request.expenseDate());
        assertNull(read("0.01", "null").expenseDate());
    }

    @Test
    void rejectsMalformedOrOutOfRangeAmounts() {
        for (String amount : new String[] {"0", "-1", "1e3", "1.001", "10000000000", "\"10.00\"", "true", "[1]"}) {
            assertThrows(JacksonException.class, () -> read(amount, "null"), amount);
        }
    }

    @Test
    void rejectsInvalidDatesAndWrongJsonTypes() {
        for (String date : new String[] {"\"2025-02-29\"", "\"2024-13-01\"", "\"0000-01-01\"",
                "\"2024-1-01\"", "\"2024-01-01T00:00:00Z\"", "[2024,1,1]", "20240101"}) {
            assertThrows(JacksonException.class, () -> read("1", date), date);
        }
    }

    @Test
    void doesNotCoerceNumericDescriptionsToStrings() {
        assertThrows(JacksonException.class,
                () -> json.readValue("{\"description\":1234,\"amount\":1}", ExpenseRequest.class));
    }

    private ExpenseRequest read(String amount, String date) {
        return json.readValue("{\"description\":\"Lunch\",\"amount\":" + amount + ",\"expenseDate\":" + date + "}",
                ExpenseRequest.class);
    }
}
