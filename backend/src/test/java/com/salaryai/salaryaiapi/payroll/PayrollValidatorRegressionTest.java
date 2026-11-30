package com.salaryai.salaryaiapi.payroll;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Regression coverage for request bounds that protect persisted precision. */
class PayrollValidatorRegressionTest {

    @Test
    void rejectsMoneyAboveDatabasePrecision() {
        assertThatThrownBy(() -> PayrollValidator.amount(
                PayrollCalculator.MAX_DATABASE_MONEY.add(new BigDecimal("0.01")),
                "Basic salary"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Basic salary exceeds supported precision.");
    }

    @Test
    void acceptsLargestSupportedMoneyValue() {
        assertThat(PayrollValidator.amount(
                PayrollCalculator.MAX_DATABASE_MONEY, "Basic salary"))
                .isEqualByComparingTo(PayrollCalculator.MAX_DATABASE_MONEY);
    }

    @Test
    void rejectsMoreThanTwoDecimalPlaces() {
        assertThatThrownBy(() -> PayrollValidator.amount(
                new BigDecimal("1.001"), "Component amount"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("at most two decimal places");
    }

    @Test
    void dateHelpersKeepOptionalEndDateAndRejectOutOfRangeValues() {
        assertThatCode(() -> PayrollValidator.optionalDate(null, "Effective to"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> PayrollValidator.boundedDate(
                LocalDate.of(1999, 12, 31), "Effective from"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("must be between");
    }
}
