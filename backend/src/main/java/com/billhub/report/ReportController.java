package com.billhub.report;

import com.billhub.auth.CurrentUser;
import com.billhub.report.dto.MonthlyReportResponse;
import com.billhub.report.dto.TrendResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** 月度报表：month 缺省时取当前用户最新一笔交易所在月。 */
    @GetMapping("/monthly")
    public MonthlyReportResponse monthly(@RequestParam(required = false) String month) {
        return reportService.monthly(CurrentUser.id(), month);
    }

    /** 月度趋势：months 默认 12（1~36），endMonth 缺省时取最新交易所在月，返回按月份升序、缺月补零。 */
    @GetMapping("/trend")
    public TrendResponse trend(@RequestParam(required = false) Integer months,
                               @RequestParam(required = false) String endMonth) {
        return reportService.trend(CurrentUser.id(), months, endMonth);
    }
}
