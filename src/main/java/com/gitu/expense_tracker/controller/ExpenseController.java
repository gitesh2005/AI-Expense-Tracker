package com.gitu.expense_tracker.controller;

import com.gitu.expense_tracker.entity.Expense;
import com.gitu.expense_tracker.dto.CategoryUpdateRequest;
import com.gitu.expense_tracker.dto.ExpenseAmount;
import com.gitu.expense_tracker.dto.ExpenseRequest;
import com.gitu.expense_tracker.dto.ExpenseResponse;
import com.gitu.expense_tracker.dto.MonthlyArchiveResponse;
import com.gitu.expense_tracker.exception.ResourceNotFoundException;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.gitu.expense_tracker.repository.ExpenseRepository;
import com.gitu.expense_tracker.repository.MonthlyArchiveRepository;
import com.gitu.expense_tracker.security.UserPrincipal;
import com.gitu.expense_tracker.service.CategoryService;
import com.gitu.expense_tracker.service.ExpenseCreationService;
import com.gitu.expense_tracker.service.ExpenseLedger;
import com.gitu.expense_tracker.service.MonthlyArchiveService;
import com.gitu.expense_tracker.service.SavingsService;
import com.gitu.expense_tracker.service.ScreenshotService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.DeferredSXSSFSheet;
import org.apache.poi.xssf.streaming.DeferredSXSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private static final Set<String> ALLOWED_CATEGORIES = Set.of("Food", "Travel", "Shopping", "Bills", "Entertainment", "Health", "Other");
    // The response remains a list for compatibility with the dashboard. Clients can request
    // subsequent pages with ?page=N&size=N, while an omitted size is still bounded.
    private static final int MAX_PAGE_SIZE = 1000;
    private static final long MAX_PAGE_OFFSET = 100_000;
    private static final int BATCH_SIZE = 250;
    private static final Pattern RECORD_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Sort EXPENSE_SORT = Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("id"));
    private static final Sort ARCHIVE_SORT = Sort.by(Sort.Order.desc("archivedDate"), Sort.Order.desc("id"));

    @Autowired
    private ExpenseRepository expenseRepository;

    @Autowired
    private MongoOperations mongo;

    @Autowired
    private ExpenseCreationService expenseCreationService;

    @Autowired
    private ExpenseLedger expenseLedger;

    @Autowired
    private MonthlyArchiveService monthlyArchiveService;

    @Autowired
    private MonthlyArchiveRepository monthlyArchiveRepository;

    @Autowired
    private ScreenshotService screenshotService;

    @Autowired
    private SavingsService savingsService;

    @GetMapping(headers = "!X-Expense-Ledger")
    public List<ExpenseResponse> getAllExpenses(@RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "1000") int size,
                                                @AuthenticationPrincipal UserPrincipal principal) {
        return expenseRepository.findAllByOwnerId(principal.id(), pageable(page, size, EXPENSE_SORT))
                .getContent().stream().map(ExpenseResponse::from).toList();
    }

    @GetMapping(headers = "X-Expense-Ledger=1")
    public ExpenseLedger.Page getLedger(@RequestParam(defaultValue = "100") int size,
                                        @RequestHeader(name = "X-Ledger-Cursor", required = false) String cursor,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return expenseLedger.page(principal.id(), size, cursor);
    }

    @PostMapping
    public ExpenseResponse addExpense(@Valid @RequestBody ExpenseRequest request,
                                      @RequestHeader(name = "Idempotency-Key", required = false) String requestKey,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        if (request == null) {
            throw new InvalidInputException("Request body is required");
        }
        return ExpenseResponse.from(expenseCreationService.create(principal.id(), request, requestKey));
    }

    @DeleteMapping("/{id}")
    public void deleteExpense(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        requireRecordId(id);
        expenseRepository.deleteByIdAndOwnerId(id, principal.id());
    }

    @DeleteMapping
    public void deleteAllExpenses(@AuthenticationPrincipal UserPrincipal principal) {
        monthlyArchiveService.closeCurrentExpenses(principal.id());
    }

    @GetMapping("/archives")
    public List<MonthlyArchiveResponse> getArchives(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "1000") int size,
                                                    @AuthenticationPrincipal UserPrincipal principal) {
        return monthlyArchiveRepository.findAllByOwnerId(principal.id(), pageable(page, size, ARCHIVE_SORT))
                .getContent().stream().map(MonthlyArchiveResponse::from).toList();
    }

    @GetMapping("/insights")
    public Map<String, String> getInsights(@AuthenticationPrincipal UserPrincipal principal) {
        Map<String, BigDecimal> categoryTotals = new TreeMap<>();
        int page = 0;
        Slice<Expense> batch;
        do {
            batch = expenseRepository.findAllByOwnerId(principal.id(),
                    PageRequest.of(page++, BATCH_SIZE, EXPENSE_SORT));
            for (Expense e : batch.getContent()) {
                categoryTotals.merge(CategoryService.normalizeCategory(e.getCategory()),
                        ExpenseAmount.forCalculation(e.getAmount()), BigDecimal::add);
            }
        } while (batch.hasNext());

        if (categoryTotals.isEmpty()) {
            Map<String, String> result = new HashMap<>();
            result.put("suggestion", "Add some expenses first to get savings suggestions.");
            return result;
        }

        String suggestion = savingsService.getSavingsSuggestion(categoryTotals);

        Map<String, String> result = new HashMap<>();
        result.put("suggestion", suggestion);
        return result;
    }

    @PostMapping(path = "/receipt-preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ReceiptPreview previewReceipt(MultipartHttpServletRequest upload) {
        List<MultipartFile> images = upload.getFiles("image");
        if (images.size() != 1 || upload.getMultiFileMap().size() != 1) {
            throw new InvalidInputException("Upload exactly one receipt image");
        }
        Map<String, String> extracted = screenshotService.extractExpenseFromImage(images.getFirst());

        String description = extracted.get("description");
        if (description == null || description.isBlank() || description.length() > 200) {
            throw new InvalidInputException("Description must be 1-200 characters");
        }
        return new ReceiptPreview(description.trim(), ExpenseAmount.parse(extracted.get("amount")), LocalDate.now());
    }

    public record ReceiptPreview(String description, BigDecimal amount, LocalDate expenseDate) {}

    @PutMapping("/{id}/category")
    public ExpenseResponse updateCategory(@PathVariable String id, @Valid @RequestBody CategoryUpdateRequest request,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        if (request == null) {
            throw new InvalidInputException("Request body is required");
        }
        requireRecordId(id);
        String category = request.category();
        if (category == null || !ALLOWED_CATEGORIES.contains(category)) throw new InvalidInputException("Invalid category");

        Query ownedExpense = Query.query(Criteria.where("id").is(id).and("ownerId").is(principal.id()));
        Expense updated = mongo.findAndModify(ownedExpense, Update.update("category", category),
                FindAndModifyOptions.options().returnNew(true), Expense.class);
        if (updated == null) {
            throw new ResourceNotFoundException();
        }
        return ExpenseResponse.from(updated);
    }

    @DeleteMapping("/archives/{id}")
    public void deleteArchive(@PathVariable String id, @AuthenticationPrincipal UserPrincipal principal) {
        requireRecordId(id);
        monthlyArchiveRepository.deleteByIdAndOwnerId(id, principal.id());
    }

    @GetMapping("/export")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportExcel(@AuthenticationPrincipal UserPrincipal principal) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var workbook = new DeferredSXSSFWorkbook(100)) {
            var sheet = (DeferredSXSSFSheet) workbook.createSheet("Expenses");
            int[] widths = {27, 48, 19, 24, 14};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            // Generate one row at a time inside the existing read snapshot.
            sheet.setRowGenerator(rows -> writeExpenseSheet(rows, principal.id()));
            workbook.write(out);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=expenses.xlsx")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(out.toByteArray());
    }

    private void writeExpenseSheet(Sheet sheet, String ownerId) {
        Row header = sheet.createRow(0);
        String[] columns = {"ID", "Description", "Category", "Amount", "Date"};
        for (int i = 0; i < columns.length; i++) {
            header.createCell(i).setCellValue(columns[i]);
        }

        int rowIdx = 1;
        BigDecimal total = BigDecimal.ZERO;
        var query = Query.query(Criteria.where("ownerId").is(ownerId)).with(EXPENSE_SORT).cursorBatchSize(BATCH_SIZE);
        try (var records = mongo.stream(query, Expense.class)) {
            var entries = records.iterator();
            while (entries.hasNext()) {
                Expense e = entries.next();
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(e.getId());
                row.createCell(1).setCellValue(safeSpreadsheetText(e.getDescription()));
                row.createCell(2).setCellValue(safeSpreadsheetText(e.getCategory()));
                BigDecimal amount = ExpenseAmount.forCalculation(e.getAmount());
                writeMoneyCell(row.createCell(3), amount);
                row.createCell(4).setCellValue(e.getExpenseDate() == null ? "" : e.getExpenseDate().toString());
                total = total.add(amount);
            }
        }

        Row totalRow = sheet.createRow(rowIdx + 1);
        totalRow.createCell(2).setCellValue("Total:");
        writeMoneyCell(totalRow.createCell(3), total);

    }

    private void writeMoneyCell(Cell cell, BigDecimal amount) {
        double numeric = amount.doubleValue();
        if (Double.isFinite(numeric) && amount.stripTrailingZeros().precision() <= 15
                && BigDecimal.valueOf(numeric).compareTo(amount) == 0) {
            cell.setCellValue(numeric);
        } else {
            cell.setCellValue(amount.toPlainString());
        }
    }

    private Pageable pageable(int page, int size, Sort sort) {
        if (page < 0) {
            throw new InvalidInputException("Page must be zero or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidInputException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        if ((long) page * size > MAX_PAGE_OFFSET) {
            throw new InvalidInputException("Page offset must be at most " + MAX_PAGE_OFFSET);
        }
        return PageRequest.of(page, size, sort);
    }

    private void requireRecordId(String id) {
        if (!RECORD_ID.matcher(id).matches()) {
            throw new InvalidInputException("Invalid record ID");
        }
    }

    private String safeSpreadsheetText(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.matches("^[=+\\-@].*") ? "'" + trimmed : value;
    }
}
