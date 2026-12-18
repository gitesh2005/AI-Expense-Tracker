package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.dto.ExpenseRequest;
import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.exception.ConflictException;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.mongodb.MongoException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Pattern;

@Service
public class ExpenseCreationService {

    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private final ExpenseRepository expenses;
    private final CategoryService categories;
    private final ObjectMapper json;
    private final MongoOperations mongo;
    private final TransactionTemplate transactions;

    public ExpenseCreationService(ExpenseRepository expenses, CategoryService categories, ObjectMapper json,
                                  MongoOperations mongo, MongoTransactionManager transactionManager) {
        this.expenses = expenses;
        this.categories = categories;
        this.json = json;
        this.mongo = mongo;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public Expense create(String ownerId, ExpenseRequest request, String requestKey) {
        if (requestKey == null) {
            return expenses.insert(manualExpense(ownerId, request));
        }
        if (!REQUEST_KEY.matcher(requestKey).matches()) {
            throw new InvalidInputException("Idempotency-Key must be 1–128 letters, digits, underscores or hyphens");
        }

        String fingerprint = fingerprint(request);
        String operationId = hash((ownerId + "\0" + requestKey).getBytes(StandardCharsets.UTF_8));
        CreateOutcome outcome = mongo.findById(operationId, CreateOutcome.class);
        if (outcome != null) return replayOutcome(outcome, ownerId, fingerprint);
        var existing = expenses.findByOwnerIdAndCreateRequestKey(ownerId, requestKey);
        if (existing.isPresent()) {
            return validateReplay(existing.get(), fingerprint);
        }

        Expense expense = manualExpense(ownerId, request);
        expense.setCreateRequestKey(requestKey);
        expense.setCreateRequestFingerprint(fingerprint);
        for (int attempt = 0; ; attempt++) {
            try {
                return transactions.execute(status -> {
                    Expense saved = expenses.insert(expense);
                    mongo.insert(new CreateOutcome(operationId, ownerId, saved.getId(), fingerprint));
                    return saved;
                });
            } catch (RuntimeException failure) {
                if (!(failure instanceof DuplicateKeyException) && !retryableTransaction(failure)) throw failure;
                CreateOutcome winnerOutcome = mongo.findById(operationId, CreateOutcome.class);
                if (winnerOutcome != null) return replayOutcome(winnerOutcome, ownerId, fingerprint);
                var winner = expenses.findByOwnerIdAndCreateRequestKey(ownerId, requestKey);
                if (winner.isPresent()) return validateReplay(winner.get(), fingerprint);
                if (attempt >= 4 || Thread.currentThread().isInterrupted()) throw failure;
                LockSupport.parkNanos(10_000_000L << attempt);
            }
        }
    }

    private boolean retryableTransaction(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof MongoException mongoError && (mongoError.getCode() == 112
                    || mongoError.hasErrorLabel("TransientTransactionError")
                    || mongoError.hasErrorLabel("UnknownTransactionCommitResult"))) return true;
        }
        return false;
    }

    private Expense replayOutcome(CreateOutcome outcome, String ownerId, String fingerprint) {
        if (!ownerId.equals(outcome.ownerId()) || !fingerprint.equals(outcome.fingerprint())) {
            throw new ConflictException(ConflictException.Reason.IDEMPOTENCY_CONFLICT);
        }
        return expenses.findById(outcome.expenseId()).filter(expense -> ownerId.equals(expense.getOwnerId()))
                .orElseThrow(() -> new ConflictException(ConflictException.Reason.EXPENSE_ALREADY_PROCESSED));
    }

    private Expense manualExpense(String ownerId, ExpenseRequest request) {
        String category = CategoryService.normalizeCategory(categories.categorize(request.description().trim()));
        return newExpense(ownerId, request, category);
    }

    private Expense newExpense(String ownerId, ExpenseRequest request, String category) {
        Expense expense = new Expense();
        expense.setOwnerId(ownerId);
        expense.setDescription(request.description().trim());
        expense.setAmount(request.amount());
        expense.setExpenseDate(request.expenseDate() == null ? LocalDate.now() : request.expenseDate());
        expense.setCategory(category);
        return expense;
    }

    private Expense validateReplay(Expense expense, String fingerprint) {
        if (!fingerprint.equals(expense.getCreateRequestFingerprint())) {
            throw new ConflictException(ConflictException.Reason.IDEMPOTENCY_CONFLICT);
        }
        return expense;
    }

    private String fingerprint(ExpenseRequest request) {
        ExpenseRequest canonical = new ExpenseRequest(request.description().trim(),
                request.amount().stripTrailingZeros(), request.expenseDate());
        return hash(json.writeValueAsBytes(canonical));
    }

    private String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Expense fingerprint is unavailable", exception);
        }
    }

    @Document("expense_create_outcomes")
    record CreateOutcome(@Id String id, @Indexed String ownerId, String expenseId, String fingerprint) {}
}
