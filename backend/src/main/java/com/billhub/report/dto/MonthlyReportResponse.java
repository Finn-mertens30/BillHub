package com.billhub.report.dto;

import java.util.List;

public record MonthlyReportResponse(
        String month,
        MonthSummary summary,
        List<CategoryShare> expenseCategories,
        List<CategoryShare> incomeCategories) {
}
