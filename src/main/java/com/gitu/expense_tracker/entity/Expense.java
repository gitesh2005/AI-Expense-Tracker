package com.gitu.expense_tracker.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import java.time.LocalDate;
import java.math.BigDecimal;

@Document(collection = "expenses")
@CompoundIndexes({
        @CompoundIndex(name = "owner_expense_date_id_idx", def = "{ 'ownerId': 1, 'expenseDate': -1, '_id': -1 }"),
        @CompoundIndex(name = "owner_create_key_idx", def = "{ 'ownerId': 1, 'createRequestKey': 1 }", unique = true,
                partialFilter = "{ 'createRequestKey': { '$type': 'string' } }")
})
@Data
public class Expense {

    @Id
    private String id;

    private String ownerId;

    private String description;

    private BigDecimal amount;

    private String category;

    private LocalDate expenseDate;
    private String createRequestKey;
    private String createRequestFingerprint;
}
