package com.salaryai.salaryaiapi.payroll;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PayrollCalculatorTest {

    @Test
    void calculatesTransparentFormulaWithoutStatutoryRules() {
        PayrollCalculator.Result result = PayrollCalculator.calculate(
                new PayrollCalculator.Input(
                        new BigDecimal("22000.00"),
                        22,
                        new BigDecimal("20.50"),
                        new BigDecimal("1.50"),
                        List.of(new PayrollCalculator.Component(
                                "Allowance", new BigDecimal("1000.00"))),
                        List.of(new PayrollCalculator.Component(
                                "Organization-defined deduction", new BigDecimal("500.00")))));

        assertThat(result.basicSalary()).isEqualByComparingTo("22000.00");
        assertThat(result.totalEarnings()).isEqualByComparingTo("1000.00");
        assertThat(result.grossEarnings()).isEqualByComparingTo("23000.00");
        assertThat(result.unpaidAbsenceDeduction()).isEqualByComparingTo("1500.00");
        assertThat(result.totalDeductions()).isEqualByComparingTo("2000.00");
        assertThat(result.netPayable()).isEqualByComparingTo("21000.00");
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void roundsMoneyHalfUpAtTwoDecimalPlaces() {
        PayrollCalculator.Result result = PayrollCalculator.calculate(
                new PayrollCalculator.Input(
                        new BigDecimal("1000.00"),
                        3,
                        BigDecimal.ZERO,
                        BigDecimal.ONE,
                        List.of(new PayrollCalculator.Component(
                                "Small earning", new BigDecimal("0.005"))),
                        List.of()));

        assertThat(result.totalEarnings()).isEqualByComparingTo("0.01");
        assertThat(result.grossEarnings()).isEqualByComparingTo("1000.01");
        assertThat(result.unpaidAbsenceDeduction()).isEqualByComparingTo("333.33");
        assertThat(result.netPayable()).isEqualByComparingTo("666.68");
    }

    @Test
    void reportsRiskConditionsWithoutHidingNegativeNet() {
        PayrollCalculator.Result result = PayrollCalculator.calculate(
                new PayrollCalculator.Input(
                        BigDecimal.ZERO,
                        22,
                        new BigDecimal("30.00"),
                        new BigDecimal("2.00"),
                        List.of(),
                        List.of(new PayrollCalculator.Component(
                                "Deduction", new BigDecimal("10.00")))));

        assertThat(result.netPayable()).isEqualByComparingTo("-10.00");
        assertThat(result.warnings()).contains(
                "NON_POSITIVE_BASIC_SALARY",
                "PAYABLE_UNITS_EXCEED_DIVISOR",
                "NEGATIVE_NET_PAYABLE");
    }

    @Test
    void halfDayAbsenceIsProratedAndNeverDoubleDeducted() {
        PayrollCalculator.Result full = PayrollCalculator.calculate(
                new PayrollCalculator.Input(
                        new BigDecimal("22000.00"), 22, BigDecimal.ZERO, BigDecimal.ONE,
                        List.of(), List.of()));
        PayrollCalculator.Result half = PayrollCalculator.calculate(
                new PayrollCalculator.Input(
                        new BigDecimal("22000.00"), 22, BigDecimal.ZERO, new BigDecimal("0.5"),
                        List.of(), List.of()));

        assertThat(full.unpaidAbsenceDeduction()).isEqualByComparingTo("1000.00");
        assertThat(half.unpaidAbsenceDeduction()).isEqualByComparingTo("500.00");
    }
}
