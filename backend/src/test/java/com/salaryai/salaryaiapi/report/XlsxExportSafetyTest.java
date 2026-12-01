package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.report.dto.AttendanceDailyReportRow;
import com.salaryai.salaryaiapi.report.dto.EmployeeReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollRecordReportRow;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
class XlsxExportSafetyTest {

    private final XlsxReportWriter writer = new XlsxReportWriter();

    @Test
    void employeeWorkbookHasHeadersTypedDateAndSanitizedStrings() throws Exception {
        byte[] bytes = writer.writeEmployees(List.of(new EmployeeReportRow(
                7L,
                "=1+1",
                "+SUM(A1:A9)",
                "@admin@example.com",
                "Engineering",
                "Engineer",
                "ACTIVE",
                LocalDate.of(2026, 6, 15))));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row header = workbook.getSheetAt(0).getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("ID");
            assertThat(header.getCell(1).getStringCellValue()).isEqualTo("Employee Code");
            assertThat(header.getCell(7).getStringCellValue()).isEqualTo("Joining Date");

            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(0).getNumericCellValue()).isEqualTo(7D);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("'=1+1");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("'+SUM(A1:A9)");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("'@admin@example.com");

            Cell dateCell = row.getCell(7);
            assertThat(dateCell.getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(dateCell.getDateCellValue()).isNotNull();
            assertThat(dateCell.getCellStyle().getDataFormatString()).contains("yyyy");
        }
    }

    @Test
    void attendanceWorkbookUsesNumericMinuteAndDateCells() throws Exception {
        byte[] bytes = writer.writeAttendance(List.of(new AttendanceDailyReportRow(
                LocalDate.of(2026, 6, 1),
                "ATT-1",
                "Safe Name",
                "PRESENT",
                480,
                15,
                60,
                "STRICT")));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row header = workbook.getSheetAt(0).getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("Work Date");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("Worked Minutes");

            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(0).getDateCellValue()).isInstanceOf(Date.class);
            assertThat(row.getCell(4).getNumericCellValue()).isEqualTo(480D);
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(15D);
            assertThat(row.getCell(6).getNumericCellValue()).isEqualTo(60D);
        }
    }

    @Test
    void payrollWorkbookUsesNumericMoneyCellsAndSanitizesStatus() throws Exception {
        byte[] bytes = writer.writePayroll(List.of(new PayrollRecordReportRow(
                "PAY-1",
                "-formula",
                "@manual",
                "1234.50",
                "234.50",
                "1000.00",
                "USD",
                "FINALIZED")));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row header = workbook.getSheetAt(0).getRow(0);
            assertThat(header.getCell(3).getStringCellValue()).isEqualTo("Gross Amount");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("Net Amount");

            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(1234.5D);
            assertThat(row.getCell(4).getNumericCellValue()).isEqualTo(234.5D);
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(1000D);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("'-formula");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("'@manual");
        }
    }

    @Test
    void dateCellsKeepTheirCalendarDayInNonUtcTimeZones() throws Exception {
        TimeZone original = TimeZone.getDefault();
        LocalDate workDate = LocalDate.of(2026, 6, 15);
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            byte[] bytes = writer.writeAttendance(List.of(new AttendanceDailyReportRow(
                    workDate, "ATT-TZ", "Safe Name", "PRESENT", 480, 0, 0, "STRICT")));

            try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                Cell cell = workbook.getSheetAt(0).getRow(1).getCell(0);
                assertThat(cell.getNumericCellValue())
                        .isEqualTo(DateUtil.getExcelDate(workDate));
                assertThat(DateUtil.toLocalDateTime(cell.getDateCellValue()).toLocalDate())
                        .isEqualTo(workDate);
            }
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void emptyWorkbookStillContainsHeaders() throws Exception {
        byte[] bytes = writer.writePayroll(List.of());

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(1);
            assertThat(workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue())
                    .isEqualTo("Employee Code");
        }
    }

    @Test
    void formulaPrefixesAreSanitizedIncludingTabsAndCarriageReturns() {
        assertThat(XlsxReportWriter.sanitize("=HYPERLINK(\"x\")"))
                .isEqualTo("'=HYPERLINK(\"x\")");
        assertThat(XlsxReportWriter.sanitize("+1")).isEqualTo("'+1");
        assertThat(XlsxReportWriter.sanitize("-1")).isEqualTo("'-1");
        assertThat(XlsxReportWriter.sanitize("@SUM")).isEqualTo("'@SUM");
        assertThat(XlsxReportWriter.sanitize("\t=1")).isEqualTo("'\t=1");
        assertThat(XlsxReportWriter.sanitize("\r=1")).isEqualTo("'\r=1");
        assertThat(XlsxReportWriter.sanitize("Safe")).isEqualTo("Safe");
        assertThat(XlsxReportWriter.sanitize(null)).isEmpty();
    }

    @Test
    void formulaPayloadsAfterWhitespaceAndControlCharactersAreSanitized() {
        assertThat(XlsxReportWriter.sanitize("=1+1")).isEqualTo("'=1+1");
        assertThat(XlsxReportWriter.sanitize("+1+1")).isEqualTo("'+1+1");
        assertThat(XlsxReportWriter.sanitize("@SUM(A1:A2)")).isEqualTo("'@SUM(A1:A2)");
        assertThat(XlsxReportWriter.sanitize(" =1+1")).isEqualTo("' =1+1");
        assertThat(XlsxReportWriter.sanitize("\t=1+1")).isEqualTo("'\t=1+1");
        assertThat(XlsxReportWriter.sanitize("\r=1+1")).isEqualTo("'\r=1+1");
        assertThat(XlsxReportWriter.sanitize("\n=1+1")).isEqualTo("'\n=1+1");
        assertThat(XlsxReportWriter.sanitize(" \t\r\n@SUM(A1:A2)"))
                .isEqualTo("' \t\r\n@SUM(A1:A2)");
        assertThat(XlsxReportWriter.sanitize("\t+1+1")).isEqualTo("'\t+1+1");
        assertThat(XlsxReportWriter.sanitize("\r\n-1")).isEqualTo("'\r\n-1");
    }

    @Test
    void legitimateNegativeNamesAndDescriptionsAreNotSanitized() {
        assertThat(XlsxReportWriter.sanitize("-formula")).isEqualTo("'-formula");
        assertThat(XlsxReportWriter.sanitize("- 5 days overdue")).isEqualTo("- 5 days overdue");
        assertThat(XlsxReportWriter.sanitize("- Deduction adjustment"))
                .isEqualTo("- Deduction adjustment");
        assertThat(XlsxReportWriter.sanitize(" - Night shift")).isEqualTo(" - Night shift");
        assertThat(XlsxReportWriter.sanitize("Net -150.00 adjustment"))
                .isEqualTo("Net -150.00 adjustment");
        assertThat(XlsxReportWriter.sanitize("Employee - Night Shift"))
                .isEqualTo("Employee - Night Shift");
    }

    @Test
    void payrollMoneyCellsUseTwoDecimalFormatForCents() throws Exception {
        byte[] bytes = writer.writePayroll(List.of(new PayrollRecordReportRow(
                "PAY-CENTS", "Safe Name", "FINALIZED",
                "0.01", "1234.50", "9999999999999.99", "USD", "FINALIZED")));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(0.01D);
            assertThat(row.getCell(3).getCellStyle().getDataFormatString())
                    .isEqualTo("#,##0.00");
            assertThat(row.getCell(4).getNumericCellValue()).isEqualTo(1234.5D);
            assertThat(row.getCell(4).getCellStyle().getDataFormatString())
                    .isEqualTo("#,##0.00");
            assertThat(row.getCell(5).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(9999999999999.99D);
            assertThat(row.getCell(5).getCellStyle().getDataFormatString())
                    .isEqualTo("#,##0.00");
        }
    }

    @Test
    void payrollWritesMoneyPastExcelNumericRangeAsExactPlainText() throws Exception {
        byte[] bytes = writer.writePayroll(List.of(new PayrollRecordReportRow(
                "PAY-LARGE", "Safe Name", "FINALIZED",
                "10000000000000.00", "12345678901234567890.12",
                "-10000000000000.01", "USD", "FINALIZED")));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("10000000000000.00");
            assertThat(row.getCell(4).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("12345678901234567890.12");
            assertThat(row.getCell(5).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("-10000000000000.01");
        }
    }
}
