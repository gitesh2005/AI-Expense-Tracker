package com.gitu.expense_tracker.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

public final class JsonText extends StdScalarDeserializer<String> {
    public JsonText() {
        super(String.class);
    }

    @Override
    public String deserialize(JsonParser input, DeserializationContext context) {
        if (!input.hasToken(JsonToken.VALUE_STRING)) {
            return context.reportInputMismatch(String.class, "Expected a JSON string");
        }
        return input.getText();
    }
}
