package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.report.exception.InvalidReportRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportValidatorTest {

    @Test
    void pageNumberHasDefensibleBound() {
        assertThat(ReportValidator.MAX_PAGE_NUMBER).isEqualTo(10_000);

        assertThatCode(() -> {
            ReportValidator.page(0, ReportValidator.DEFAULT_PAGE_SIZE);
            ReportValidator.page(
                    ReportValidator.MAX_PAGE_NUMBER, ReportValidator.MAX_LIST_SIZE);
        }).doesNotThrowAnyException();

        assertThatThrownBy(
                        () -> ReportValidator.page(
                                ReportValidator.MAX_PAGE_NUMBER + 1, 1))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid page index.");
        assertThatThrownBy(() -> ReportValidator.page(-1, 1))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid page index.");
    }

    @Test
    void pageSizeBoundsAreUnchanged() {
        assertThat(ReportValidator.MAX_LIST_SIZE).isEqualTo(100);

        assertThatCode(() -> {
            ReportValidator.page(1, 1);
            ReportValidator.page(1, ReportValidator.MAX_LIST_SIZE);
        }).doesNotThrowAnyException();

        assertThatThrownBy(
                        () -> ReportValidator.page(0, ReportValidator.MAX_LIST_SIZE + 1))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Page size must be between 1 and 100.");
        assertThatThrownBy(() -> ReportValidator.page(0, 0))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Page size must be between 1 and 100.");
    }

    @Test
    void blankSearchIsTreatedAsNoFilter() {
        assertThat(ReportValidator.searchPattern(null)).isNull();
        assertThat(ReportValidator.searchPattern("")).isNull();
        assertThat(ReportValidator.searchPattern(" \t ")).isNull();
        assertThat(ReportValidator.searchPattern(
                        " ".repeat(ReportValidator.MAX_SEARCH_LENGTH + 1)))
                .isNull();
    }

    @Test
    void searchPatternEscapesLikeWildcardsAndBackslashes() {
        assertThat(ReportValidator.searchPattern("  A%b_c\\d  "))
                .isEqualTo("%a\\%b\\_c\\\\d%");
        assertThat(ReportValidator.searchPattern(
                        "%".repeat(ReportValidator.MAX_SEARCH_LENGTH)))
                .isEqualTo("%" + "\\%".repeat(ReportValidator.MAX_SEARCH_LENGTH) + "%");
    }

    @Test
    void searchPatternRejectsOversizedInput() {
        String tooLong = "a".repeat(ReportValidator.MAX_SEARCH_LENGTH + 1);
        assertThatThrownBy(() -> ReportValidator.searchPattern(tooLong))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid request.");

        String paddedWildcards = "  " + "%".repeat(ReportValidator.MAX_SEARCH_LENGTH + 1)
                + "  ";
        assertThatThrownBy(() -> ReportValidator.searchPattern(paddedWildcards))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid request.");
    }

    @Test
    void departmentFilterIsBoundedAndStripsInput() {
        assertThat(ReportValidator.departmentFilter(null)).isNull();
        assertThat(ReportValidator.departmentFilter(" \t ")).isNull();
        assertThat(ReportValidator.departmentFilter("  Engineering  "))
                .isEqualTo("Engineering");

        String atLimit = "D".repeat(ReportValidator.MAX_DEPARTMENT_LENGTH);
        assertThat(ReportValidator.departmentFilter(atLimit)).isEqualTo(atLimit);

        assertThatThrownBy(
                        () -> ReportValidator.departmentFilter(
                                "D".repeat(ReportValidator.MAX_DEPARTMENT_LENGTH + 1)))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid request.");
    }

    @Test
    void unknownDepartmentUsesBoundedFilter() {
        assertThat(ReportValidator.unknownDepartment("  (UNKNOWN) ")).isTrue();
        assertThat(ReportValidator.unknownDepartment("Engineering")).isFalse();

        assertThatThrownBy(
                        () -> ReportValidator.unknownDepartment(
                                "x".repeat(ReportValidator.MAX_DEPARTMENT_LENGTH + 1)))
                .isInstanceOf(InvalidReportRequestException.class)
                .hasMessage("Invalid request.");
    }
}
