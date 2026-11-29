package com.salaryai.salaryaiapi.payroll.controller;

import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.payroll.PayrollPeriodService;
import com.salaryai.salaryaiapi.payroll.PayrollRequestContext;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodRequest;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPeriodResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollPreviewResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollRecordResponse;
import com.salaryai.salaryaiapi.payroll.dto.PayrollVersionRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/organizations/payroll")
public class PayrollPeriodController {

    private final PayrollPeriodService service;

    public PayrollPeriodController(PayrollPeriodService service) {
        this.service = service;
    }

    @PostMapping("/periods/preview")
    public PayrollPreviewResponse preview(
            Authentication authentication,
            @RequestBody PayrollPeriodRequest request) {

        return service.preview(PayrollRequestContext.organizationId(authentication), request);
    }

    @PostMapping("/periods/finalize")
    public PayrollPeriodResponse finalize(
            Authentication authentication,
            @RequestBody PayrollPeriodRequest request) {

        return service.finalizePeriod(
                PayrollRequestContext.organizationId(authentication),
                PayrollRequestContext.actor(authentication),
                request);
    }

    @GetMapping("/periods")
    public PageResponse<PayrollPeriodResponse> history(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return service.history(
                PayrollRequestContext.organizationId(authentication), page, size);
    }

    @GetMapping("/periods/{periodId}/records")
    public PageResponse<PayrollRecordResponse> records(
            Authentication authentication,
            @PathVariable Long periodId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return service.records(
                PayrollRequestContext.organizationId(authentication), periodId, page, size);
    }

    @PostMapping("/periods/{periodId}/mark-paid")
    public PayrollPeriodResponse markPaid(
            Authentication authentication,
            @PathVariable Long periodId,
            @RequestBody PayrollVersionRequest request) {

        return service.markPaid(
                PayrollRequestContext.organizationId(authentication),
                periodId,
                PayrollRequestContext.actor(authentication),
                request == null ? null : request.version());
    }

    @GetMapping("/records/{recordId}")
    public PayrollRecordResponse payslip(
            Authentication authentication,
            @PathVariable Long recordId) {

        return service.payslip(
                PayrollRequestContext.organizationId(authentication), recordId);
    }
}
