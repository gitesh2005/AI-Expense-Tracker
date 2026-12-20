package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.dto.ExpenseAmount;
import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.entity.MonthlyArchive;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.MonthlyArchiveRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;

@Service
public class MonthlyArchiveService {
    private static final int BATCH_SIZE = 250;
    private static final Sort EXPENSE_SORT = Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("id"));

    private final ExpenseRepository expenses;
    private final MonthlyArchiveRepository archives;
    private final ObjectMapper json;

    public MonthlyArchiveService(ExpenseRepository expenses, MonthlyArchiveRepository archives, ObjectMapper json) {
        this.expenses = expenses;
        this.archives = archives;
        this.json = json;
    }

    @Transactional
    public void closeCurrentExpenses(String ownerId) {
        Map<String, BigDecimal> totals = new TreeMap<>();
        BigDecimal total = BigDecimal.ZERO;
        int page = 0;
        Slice<Expense> batch;
        do {
            batch = expenses.findAllByOwnerId(ownerId, PageRequest.of(page++, BATCH_SIZE, EXPENSE_SORT));
            for (Expense expense : batch.getContent()) {
                BigDecimal amount = ExpenseAmount.forCalculation(expense.getAmount());
                totals.merge(CategoryService.normalizeCategory(expense.getCategory()), amount, BigDecimal::add);
                total = total.add(amount);
            }
        } while (batch.hasNext());

        if (totals.isEmpty()) {
            return;
        }

        LocalDate today = LocalDate.now();
        MonthlyArchive archive = new MonthlyArchive();
        archive.setOwnerId(ownerId);
        archive.setMonthLabel(today.format(DateTimeFormatter.ofPattern("MMMM yyyy")));
        archive.setTotalAmount(total);
        archive.setCategoryBreakdown(json.writeValueAsString(totals));
        archive.setArchivedDate(today);
        archives.insert(archive);
        expenses.deleteAllByOwnerId(ownerId);
    }
}
