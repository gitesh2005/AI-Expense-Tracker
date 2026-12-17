package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.dto.ExpenseRequest;
import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.exception.ConflictException;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Service
public class ExpenseCreationService {

    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private final ExpenseRepository expenses;
    private final CategoryService categories;
    private final ObjectMapper json;

    public ExpenseCreationService(ExpenseRepository expenses, CategoryService categories, ObjectMapper json) {
        this.expenses = expenses;
        this.categories = categories;
        this.json = json;
    }

    public Expense create(String ownerId, ExpenseRequest request, String requestKey) {
        if (requestKey == null) {
            return expenses.insert(manualExpense(ownerId, request));
        }
        if (!REQUEST_KEY.matcher(requestKey).matches()) {
            throw new InvalidInputException("Idempotency-Key must be 1–128 letters, digits, underscores or hyphens");
        }

        String fingerprint = fingerprint(request);
        var existing = expenses.findByOwnerIdAndCreateRequestKey(ownerId, requestKey);
        if (existing.isPresent()) {
            return validateReplay(existing.get(), fingerprint);
        }

        Expense expense = manualExpense(ownerId, request);
        expense.setCreateRequestKey(requestKey);
        expense.setCreateRequestFingerprint(fingerprint);
        try {
            return expenses.insert(expense);
        } catch (DuplicateKeyException collision) {
            Expense winner = expenses.findByOwnerIdAndCreateRequestKey(ownerId, requestKey).orElseThrow(() -> collision);
            return validateReplay(winner, fingerprint);
        }
    }

    public Expense createReceipt(String ownerId, ExpenseRequest request) {
        String category = CategoryService.fallbackCategory(request.description());
        return expenses.insert(newExpense(ownerId, request, category));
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
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(canonical)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Expense fingerprint is unavailable", exception);
        }
    }
}
