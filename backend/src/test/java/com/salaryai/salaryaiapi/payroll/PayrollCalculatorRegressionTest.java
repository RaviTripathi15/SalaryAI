package com.salaryai.salaryaiapi.payroll;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Regression coverage for the audited v2.0 payroll arithmetic. */
class PayrollCalculatorRegressionTest {

    @Test
    void formulaVersionIsTwo() {
        assertThat(PayrollCalculator.FORMULA_VERSION).isEqualTo("2.0");
    }

    @Test
    void proratesBasicAndConfiguredComponentsPerSegment() {
        PayrollCalculator.Result result = PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        new BigDecimal("22000.00"),
                        22,
                        new BigDecimal("11.00"),
                        new BigDecimal("10.50"),
                        new BigDecimal("0.50"),
                        List.of(new PayrollCalculator.Component(
                                "Allowance", new BigDecimal("1000.00"))),
                        List.of(new PayrollCalculator.Component(
                                "Organization-defined deduction", new BigDecimal("500.00")))));

        assertThat(result.basicSalary()).isEqualByComparingTo("11000.00");
        assertThat(result.totalEarnings()).isEqualByComparingTo("500.00");
        assertThat(result.grossEarnings()).isEqualByComparingTo("11500.00");
        assertThat(result.unpaidAbsenceDeduction()).isEqualByComparingTo("500.00");
        assertThat(result.totalDeductions()).isEqualByComparingTo("750.00");
        assertThat(result.netPayable()).isEqualByComparingTo("10750.00");
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void rejectsUnitInvariantsInsteadOfSilentlyChangingAmounts() {
        assertThatThrownBy(() -> PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        new BigDecimal("22000.00"), 22,
                        new BigDecimal("10.00"), new BigDecimal("11.00"), BigDecimal.ZERO.setScale(2),
                        List.of(), List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must equal chargeable units");

        assertThatThrownBy(() -> PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        new BigDecimal("22000.00"), 22,
                        new BigDecimal("-1.00"), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                        List.of(), List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be negative");

        assertThatThrownBy(() -> PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        new BigDecimal("22000.00"), 0,
                        BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                        List.of(), List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 31");
    }

    @Test
    void summingSegmentsDeduplicatesRepeatedWarnings() {
        PayrollCalculator.Result first = PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        BigDecimal.ZERO.setScale(2), 22,
                        new BigDecimal("23.00"), new BigDecimal("23.00"), BigDecimal.ZERO.setScale(2),
                        List.of(), List.of()));
        PayrollCalculator.Result second = PayrollCalculator.calculateProrated(
                new PayrollCalculator.SegmentInput(
                        BigDecimal.ZERO.setScale(2), 22,
                        new BigDecimal("23.00"), new BigDecimal("23.00"), BigDecimal.ZERO.setScale(2),
                        List.of(), List.of()));

        PayrollCalculator.Result sum = PayrollCalculator.sum(
                List.of(first, second),
                List.of("NEGATIVE_NET_PAYABLE", "NEGATIVE_NET_PAYABLE"));

        assertThat(sum.basicSalary()).isEqualByComparingTo("0.00");
        assertThat(sum.warnings()).containsExactly(
                "NON_POSITIVE_BASIC_SALARY",
                "PAYABLE_UNITS_EXCEED_DIVISOR",
                "CHARGEABLE_UNITS_EXCEED_DIVISOR",
                "NEGATIVE_NET_PAYABLE");
    }

    @Test
    void databaseMoneyLimitMatchesNumericPrecision() {
        assertThat(PayrollCalculator.MAX_DATABASE_MONEY.toPlainString())
                .isEqualTo("99999999999999999.99");
        assertThat(PayrollCalculator.MAX_DATABASE_UNITS.toPlainString())
                .isEqualTo("99999.99");
    }
}
