package com.salaryai.salaryaiapi.payroll.controller;

import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.payroll.PayrollRequestContext;
import com.salaryai.salaryaiapi.payroll.SalaryConfigurationService;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationRequest;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationResponse;
import com.salaryai.salaryaiapi.payroll.dto.SalaryConfigurationUpdateRequest;
import com.salaryai.salaryaiapi.payroll.dto.PayrollVersionRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/organizations/payroll/salary-configurations")
public class PayrollConfigurationController {

    private final SalaryConfigurationService service;

    public PayrollConfigurationController(SalaryConfigurationService service) {
        this.service = service;
    }

    @PostMapping
    public SalaryConfigurationResponse create(
            Authentication authentication,
            @RequestBody SalaryConfigurationRequest request) {

        return service.create(PayrollRequestContext.organizationId(authentication), request);
    }

    @GetMapping
    public PageResponse<SalaryConfigurationResponse> list(
            Authentication authentication,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        return service.list(
                PayrollRequestContext.organizationId(authentication), employeeId, page, size);
    }

    @GetMapping("/{configurationId}")
    public SalaryConfigurationResponse get(
            Authentication authentication,
            @PathVariable Long configurationId) {

        return service.get(
                PayrollRequestContext.organizationId(authentication), configurationId);
    }

    @PutMapping("/{configurationId}")
    public SalaryConfigurationResponse update(
            Authentication authentication,
            @PathVariable Long configurationId,
            @RequestBody SalaryConfigurationUpdateRequest request) {

        return service.update(
                PayrollRequestContext.organizationId(authentication), configurationId, request);
    }

    @PostMapping("/{configurationId}/deactivate")
    public SalaryConfigurationResponse deactivate(
            Authentication authentication,
            @PathVariable Long configurationId,
            @RequestBody PayrollVersionRequest request) {

        return service.deactivate(
                PayrollRequestContext.organizationId(authentication),
                configurationId,
                request == null ? null : request.version());
    }
}
