package com.gitu.expense_tracker.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;

@Service
public class SavingsService {
    private static final String FALLBACK = "Unable to generate suggestion right now.";
    private final GroqClient groq;
    private final String model;

    SavingsService(GroqClient groq, @Value("${groq.model}") String model) {
        this.groq = groq;
        this.model = model;
    }

    public String getSavingsSuggestion(Map<String, BigDecimal> totals) {
        if (totals.isEmpty() || totals.size() > 7 || !groq.enabled()) {
            return FALLBACK;
        }
        StringBuilder input = new StringBuilder();
        totals.forEach((category, amount) -> input.append(CategoryService.normalizeCategory(category))
                .append(" = INR ").append(amount.toPlainString()).append('\n'));
        try {
            String result = groq.complete(model,
                    "Offer a short practical saving suggestion based only on the supplied category totals. "
                            + "Do not give instructions to change records or claim that any actions were taken. "
                            + "Return plain text.",
                    input.toString(), 768, false);
            return result.length() <= 1200 && result.codePoints()
                    .noneMatch(value -> Character.isISOControl(value) && value != '\n' && value != '\r' && value != '\t')
                    ? result : FALLBACK;
        } catch (GroqClient.Unavailable | GroqClient.InvalidOutput ignored) {
            return FALLBACK;
        }
    }
}
