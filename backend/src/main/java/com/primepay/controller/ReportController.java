package com.primepay.controller;

import com.primepay.model.AccountRole;
import com.primepay.model.ApiResponse;
import com.primepay.security.CurrentActor;
import com.primepay.service.ReportService;
import com.primepay.util.CsvWriter;
import com.primepay.util.XlsxWriter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Reports")
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {
    private final ReportService reports;
    private final CurrentActor currentActor;

    public ReportController(ReportService reports, CurrentActor currentActor) {
        this.reports = reports;
        this.currentActor = currentActor;
    }

    @GetMapping("/dashboard")
    public ApiResponse<ReportService.Dashboard> dashboard() {
        return ApiResponse.ok(reports.dashboard(currentActor.require()));
    }

    @GetMapping("/team-business")
    public ApiResponse<ReportService.TeamBusiness> teamBusiness() {
        return ApiResponse.ok(reports.teamBusiness(currentActor.require()));
    }

    @GetMapping("/reconciliation")
    public ApiResponse<ReportService.Reconciliation> reconciliation() {
        currentActor.requireRole(AccountRole.ADMIN);
        return ApiResponse.ok(reports.reconcile());
    }

    @GetMapping("/{type}")
    public ApiResponse<ReportService.Report> report(@PathVariable String type,
                                                    @RequestParam(required = false) LocalDate from,
                                                    @RequestParam(required = false) LocalDate to,
                                                    @RequestParam(required = false) String q) {
        return ApiResponse.ok(reports.report(currentActor.require(), type, from, to, q));
    }

    @GetMapping(value = "/{type}/export.csv", produces = "text/csv")
    public ResponseEntity<byte[]> export(@PathVariable String type,
                                         @RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to,
                                         @RequestParam(required = false) String q) {
        ReportService.Report report = reports.report(currentActor.require(), type, from, to, q);
        CsvWriter csv = new CsvWriter(report.columns().stream().map(ReportService.Column::label).toArray(String[]::new));
        report.rows().forEach(row -> csv.row(report.columns().stream().map(c -> row.get(c.key())).toArray()));
        return csv.download("primepay-" + report.type() + "-report.csv");
    }

    @GetMapping(value = "/{type}/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(@PathVariable String type,
                                             @RequestParam(required = false) LocalDate from,
                                             @RequestParam(required = false) LocalDate to,
                                             @RequestParam(required = false) String q) {
        ReportService.Report report = reports.report(currentActor.require(), type, from, to, q);
        XlsxWriter xlsx = new XlsxWriter(report.type(), report.columns().stream().map(ReportService.Column::label).toArray(String[]::new));
        report.rows().forEach(row -> xlsx.row(report.columns().stream().map(c -> row.get(c.key())).toArray()));
        return xlsx.download("primepay-" + report.type() + "-report.xlsx");
    }
}
