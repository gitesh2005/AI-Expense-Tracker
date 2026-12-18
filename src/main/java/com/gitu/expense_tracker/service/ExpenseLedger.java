package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.dto.ExpenseAmount;
import com.gitu.expense_tracker.dto.ExpenseResponse;
import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Service
public class ExpenseLedger {
    private final MongoOperations mongo;

    public ExpenseLedger(MongoOperations mongo) {
        this.mongo = mongo;
    }

    @Transactional(readOnly = true)
    public Page page(String owner, int size, String cursor) {
        if (size < 1 || size > 1000) throw new InvalidInputException("Invalid ledger page size");
        var position = cursor == null ? null : Position.parse(cursor);
        List<Document> documents = mongo.execute("expenses", collection -> {
            var ownerFilter = Filters.eq("ownerId", owner);
            Bson query = position == null ? ownerFilter : Filters.and(ownerFilter, position.after());
            return collection.find(query).sort(Sorts.descending("expenseDate", "_id"))
                    .limit(size + 1).into(new ArrayList<>());
        });
        boolean hasNext = documents.size() > size;
        var visible = documents.subList(0, Math.min(size, documents.size()));
        var rows = visible.stream().map(row -> mongo.getConverter().read(Expense.class, row))
                .map(ExpenseResponse::from).toList();
        return new Page(rows, hasNext ? Position.from(visible.getLast()).encode() : null,
                position == null ? summarize(owner) : null);
    }

    private Summary summarize(String owner) {
        long count = 0;
        var total = BigDecimal.ZERO;
        var categories = new TreeMap<String, BigDecimal>();
        var months = new TreeMap<YearMonth, BigDecimal>();
        var referenceMonth = YearMonth.now();
        // Include the adjacent month for a browser whose civil date differs from the server.
        var earliest = referenceMonth.minusMonths(6);
        var latest = referenceMonth.plusMonths(1);
        var query = Query.query(Criteria.where("ownerId").is(owner)).cursorBatchSize(250);
        query.fields().include("amount", "category", "expenseDate");
        try (var stream = mongo.stream(query, Expense.class)) {
            var entries = stream.iterator();
            while (entries.hasNext()) {
                Expense expense = entries.next();
                BigDecimal amount = ExpenseAmount.forCalculation(expense.getAmount());
                count++;
                total = total.add(amount);
                categories.merge(CategoryService.normalizeCategory(expense.getCategory()), amount, BigDecimal::add);
                if (expense.getExpenseDate() != null) {
                    var month = YearMonth.from(expense.getExpenseDate());
                    if (!month.isBefore(earliest) && !month.isAfter(latest)) {
                        months.merge(month, amount, BigDecimal::add);
                    }
                }
            }
        }
        var categoryTotals = new TreeMap<String, String>();
        categories.forEach((name, amount) -> categoryTotals.put(name, amount.toPlainString()));
        var monthlyTotals = new TreeMap<String, String>();
        months.forEach((month, amount) -> monthlyTotals.put(month.toString(), amount.toPlainString()));
        var average = count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        return new Summary(count, total.toPlainString(), average.toPlainString(), categoryTotals, monthlyTotals);
    }

    public record Page(List<ExpenseResponse> expenses, String nextCursor, Summary summary) {}

    public record Summary(long count, String total, String average, Map<String, String> categories,
                          Map<String, String> months) {}

    private record Position(Date date, Object id) {
        static Position from(Document document) {
            return new Position(document.getDate("expenseDate"), document.get("_id"));
        }

        static Position parse(String cursor) {
            if (!cursor.matches("(none|-?[0-9]{1,16})\\.(o|s)\\.[A-Za-z0-9_-]{1,128}")) {
                throw new InvalidInputException("Invalid ledger cursor");
            }
            String[] parts = cursor.split("\\.", 3);
            if (parts[1].equals("o") && !ObjectId.isValid(parts[2])) {
                throw new InvalidInputException("Invalid ledger cursor");
            }
            Date date = parts[0].equals("none") ? null : new Date(Long.parseLong(parts[0]));
            return new Position(date, parts[1].equals("o") ? new ObjectId(parts[2]) : parts[2]);
        }

        String encode() {
            return (date == null ? "none" : date.getTime()) + "." + (id instanceof ObjectId ? "o" : "s") + "." + id;
        }

        Bson after() {
            Bson earlierId = Filters.lt("_id", id);
            if (id instanceof ObjectId) {
                earlierId = Filters.or(earlierId, Filters.type("_id", org.bson.BsonType.STRING));
            }
            var equalDateAndEarlierId = Filters.and(Filters.eq("expenseDate", date), earlierId);
            return date == null ? equalDateAndEarlierId : Filters.or(equalDateAndEarlierId,
                    Filters.lt("expenseDate", date), Filters.eq("expenseDate", null));
        }
    }
}
