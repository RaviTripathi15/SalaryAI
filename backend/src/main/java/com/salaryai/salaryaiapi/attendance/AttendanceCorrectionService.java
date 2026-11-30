package com.salaryai.salaryaiapi.attendance;

import com.salaryai.salaryaiapi.attendance.dto.CorrectionRequest;
import com.salaryai.salaryaiapi.attendance.dto.CorrectionResponse;
import com.salaryai.salaryaiapi.attendance.dto.PageResponse;
import com.salaryai.salaryaiapi.attendance.exception.AttendanceConflictException;
import com.salaryai.salaryaiapi.attendance.exception.InvalidAttendanceRequestException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** Authorized corrections that preserve the original state in an append-only record. */
@Service
@Transactional
public class AttendanceCorrectionService {

    private final AttendanceCorrectionRepository correctionRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final AttendanceDomainSupport support;

    public AttendanceCorrectionService(
            AttendanceCorrectionRepository correctionRepository,
            DailyAttendanceRepository dailyAttendanceRepository,
            AttendanceDomainSupport support) {

        this.correctionRepository = correctionRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.support = support;
    }

    public CorrectionResponse correct(
            Long organizationId, String actor, CorrectionRequest request) {

        if (request == null || request.reason() == null || request.reason().isBlank()) {
            throw new InvalidAttendanceRequestException("A correction reason is required.");
        }
        AttendanceCorrectionPayload payload = validateTimes(request);

        // Acquire the shared organization freeze before reading the daily row so
        // a payroll finalization cannot commit between validation and mutation.
        support.acquireOrganizationFreeze(organizationId, false);

        DailyAttendance daily = dailyAttendanceRepository
                .findByIdAndOrganizationId(request.dailyAttendanceId(), organizationId)
                .orElseThrow(com.salaryai.salaryaiapi.attendance.exception.AttendanceNotFoundException::new);

        support.acquireLock(organizationId, "correction", daily.getEmployee().getId());
        support.validateVersion(request.expectedVersion(), daily.getVersion());

        AttendanceSettings settings = support.requireSettings(organizationId);
        boolean payrollLocked = support.isPayrollLocked(settings, daily.getWorkDate());
        support.requirePayrollUnlocked(settings, daily.getWorkDate());

        AttendanceStatus previousStatus = daily.getStatus();
        Instant previousCheckIn = daily.getFirstCheckIn();
        Instant previousCheckOut = daily.getLastCheckOut();
        Instant effectiveCheckIn = payload.checkIn() == null ? previousCheckIn : payload.checkIn();
        Instant effectiveCheckOut = payload.checkOut() == null ? previousCheckOut : payload.checkOut();
        validateCorrectedTimes(daily, payload, effectiveCheckIn, effectiveCheckOut);
        if (effectiveCheckIn != null) {
            AttendanceRequestValidator.instant(effectiveCheckIn, "Corrected check-in");
        }
        if (effectiveCheckOut != null) {
            AttendanceRequestValidator.instant(effectiveCheckOut, "Corrected check-out");
        }

        // Use the inputs captured when the day was calculated. Later settings or
        // schedule changes must not silently alter an authorized correction.
        AttendanceDomainSupport.CalculationContext context = support.contextFor(daily, settings);
        ZoneId zone = context.zone();
        AttendanceDomainSupport.ScheduleWindow window = context.window();
        int workedMinutes = daily.getWorkedMinutes();
        int lateMinutes = daily.getLateMinutes();
        boolean timesCorrected = payload.checkIn() != null || payload.checkOut() != null;
        if (timesCorrected) {
            workedMinutes = workedMinutes(
                    effectiveCheckIn, effectiveCheckOut, window.breakMinutes());
            lateMinutes = effectiveCheckIn == null
                    ? 0
                    : lateMinutes(
                            support.scheduledStart(daily.getWorkDate(), window, zone),
                            context.gracePeriodMinutes(),
                            effectiveCheckIn);
        }

        daily.applyCalculation(
                request.correctedStatus(),
                daily.getScheduledStart(),
                daily.getScheduledEnd(),
                effectiveCheckIn,
                effectiveCheckOut,
                workedMinutes,
                lateMinutes,
                timesCorrected ? window.breakMinutes() : daily.getBreakMinutes());

        DailyAttendance savedDaily;
        try {
            savedDaily = dailyAttendanceRepository.saveAndFlush(daily);
        } catch (OptimisticLockingFailureException exception) {
            throw new com.salaryai.salaryaiapi.attendance.exception.StaleAttendanceVersionException();
        }

        AttendanceCorrection correction = new AttendanceCorrection(
                support.organizationRef(organizationId),
                savedDaily,
                savedDaily.getEmployee(),
                request.reason(),
                previousStatus,
                request.correctedStatus(),
                previousCheckIn,
                previousCheckOut,
                savedDaily.getFirstCheckIn(),
                savedDaily.getLastCheckOut(),
                request.expectedVersion(),
                actor,
                payrollLocked);
        correction.recordCalculatedValues(workedMinutes, lateMinutes);

        AttendanceCorrection saved = correctionRepository.saveAndFlush(correction);
        support.audit(organizationId, "ATTENDANCE_CORRECTION", saved.getId(),
                AuditAction.CORRECTION_APPLIED, actor,
                "Corrected " + daily.getWorkDate() + " from " + previousStatus
                        + " to " + request.correctedStatus() + ".");
        return CorrectionResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<CorrectionResponse> list(
            Long organizationId, Long dailyAttendanceId, int page, int size) {

        AttendanceRequestValidator.page(page, size);
        PageRequest pageable = PageRequest.of(
                page, size, Sort.by(Sort.Direction.DESC, "correctedAt"));
        Page<CorrectionResponse> mapped = (dailyAttendanceId == null
                ? correctionRepository.findAllByOrganizationIdOrderByCorrectedAtDesc(
                        organizationId, pageable)
                : correctionRepository
                        .findAllByOrganizationIdAndDailyAttendanceIdOrderByCorrectedAtDesc(
                                organizationId, dailyAttendanceId, pageable))
                .map(CorrectionResponse::from);
        return new PageResponse<>(
                mapped.getContent(), mapped.getNumber(), mapped.getSize(),
                mapped.getTotalElements(), mapped.getTotalPages(), mapped.isFirst(), mapped.isLast());
    }

    private record AttendanceCorrectionPayload(Instant checkIn, Instant checkOut) {
    }

    private static void validateCorrectedTimes(
            DailyAttendance daily,
            AttendanceCorrectionPayload payload,
            Instant effectiveCheckIn,
            Instant effectiveCheckOut) {

        if (payload.checkIn() != null && payload.checkOut() == null
                && daily.getLastCheckOut() != null
                && payload.checkIn().isAfter(daily.getLastCheckOut())) {
            throw new InvalidAttendanceRequestException(
                    "Corrected check-in must not be after the recorded check-out.");
        }
        if (payload.checkOut() != null && payload.checkIn() == null
                && daily.getFirstCheckIn() != null
                && payload.checkOut().isBefore(daily.getFirstCheckIn())) {
            throw new InvalidAttendanceRequestException(
                    "Corrected check-out must not be before the recorded check-in.");
        }
        if (effectiveCheckIn != null && effectiveCheckOut != null
                && effectiveCheckOut.isBefore(effectiveCheckIn)) {
            throw new InvalidAttendanceRequestException(
                    "Corrected check-out must not be before corrected check-in.");
        }
    }

    private static int workedMinutes(Instant checkIn, Instant checkOut, int breakMinutes) {
        if (checkIn == null || checkOut == null || checkOut.isBefore(checkIn)) {
            return 0;
        }
        long netSeconds = Math.max(
                0, Duration.between(checkIn, checkOut).getSeconds() - (long) breakMinutes * 60);
        return AttendanceRequestValidator.boundedMinutes((netSeconds + 59) / 60, "Worked minutes");
    }

    private static int lateMinutes(
            Instant scheduledStart, int gracePeriodMinutes, Instant checkIn) {

        long lateSeconds = Duration.between(
                scheduledStart.plus(Duration.ofMinutes(gracePeriodMinutes)), checkIn).getSeconds();
        return AttendanceRequestValidator.boundedMinutes(
                Math.max(0, (lateSeconds + 59) / 60), "Late minutes");
    }

    private static AttendanceCorrectionPayload validateTimes(CorrectionRequest request) {
        if (request.correctedCheckIn() != null) {
            AttendanceRequestValidator.instant(request.correctedCheckIn(), "Corrected check-in");
        }
        if (request.correctedCheckOut() != null) {
            AttendanceRequestValidator.instant(request.correctedCheckOut(), "Corrected check-out");
        }
        if (request.correctedCheckIn() != null
                && request.correctedCheckOut() != null
                && request.correctedCheckOut().isBefore(request.correctedCheckIn())) {
            throw new InvalidAttendanceRequestException(
                    "Corrected check-out must not be before corrected check-in.");
        }
        return new AttendanceCorrectionPayload(
                request.correctedCheckIn(), request.correctedCheckOut());
    }
}
