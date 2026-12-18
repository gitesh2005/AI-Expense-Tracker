package com.gitu.expense_tracker.dto;

import com.gitu.expense_tracker.entity.MonthlyArchive;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MonthlyArchiveResponse(
        String id,
        String monthLabel,
        BigDecimal totalAmount,
        String categoryBreakdown,
        LocalDate archivedDate,
        String totalAmountExact
) {
    public static MonthlyArchiveResponse from(MonthlyArchive archive) {
        return new MonthlyArchiveResponse(archive.getId(), archive.getMonthLabel(), archive.getTotalAmount(),
                archive.getCategoryBreakdown(), archive.getArchivedDate(),
                archive.getTotalAmount() == null ? null : archive.getTotalAmount().toPlainString());
    }
}
