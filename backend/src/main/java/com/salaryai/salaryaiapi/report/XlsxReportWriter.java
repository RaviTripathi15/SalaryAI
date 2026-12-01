package com.salaryai.salaryaiapi.report;

import com.salaryai.salaryaiapi.report.dto.AttendanceDailyReportRow;
import com.salaryai.salaryaiapi.report.dto.EmployeeReportRow;
import com.salaryai.salaryaiapi.report.dto.PayrollRecordReportRow;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** Builds bounded XLSX workbooks with typed cells and formula-injection-safe strings. */
@Component
public class XlsxReportWriter {

    public static final String CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private static final int MONEY_SCALE = 2;
    private static final String MONEY_FORMAT = "#,##0.00";
    /** Excel numeric cells keep 15 significant digits; two of them are the cents. */
    private static final int EXCEL_MAX_SIGNIFICANT_DIGITS = 15;
    private static final BigDecimal EXACT_NUMERIC_LIMIT =
            BigDecimal.TEN.pow(EXCEL_MAX_SIGNIFICANT_DIGITS - MONEY_SCALE);

    private static final List<String> EMPLOYEE_HEADERS = List.of(
            "ID", "Employee Code", "Full Name", "Work Email", "Department",
            "Designation", "Employment Status", "Joining Date");
    private static final List<String> ATTENDANCE_HEADERS = List.of(
            "Work Date", "Employee Code", "Full Name", "Status",
            "Worked Minutes", "Late Minutes", "Break Minutes", "Calculation Policy");
    private static final List<String> PAYROLL_HEADERS = List.of(
            "Employee Code", "Employee Name", "Status", "Gross Amount",
            "Total Deductions", "Net Amount", "Currency", "Payroll Period Status");

    public byte[] writeEmployees(List<EmployeeReportRow> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Employees");
            CellStyle dateStyle = dateStyle(workbook);
            writeHeaders(sheet, EMPLOYEE_HEADERS);

            int rowIndex = 1;
            for (EmployeeReportRow row : rows) {
                Row current = sheet.createRow(rowIndex++);
                writeNumeric(current, 0, row.id());
                writeString(current, 1, row.employeeCode());
                writeString(current, 2, row.fullName());
                writeString(current, 3, row.workEmail());
                writeString(current, 4, row.department());
                writeString(current, 5, row.designation());
                writeString(current, 6, row.employmentStatus());
                writeDate(current, 7, row.joiningDate(), dateStyle, workbook.isDate1904());
            }
            return toBytes(workbook);
        }
    }

    public byte[] writeAttendance(List<AttendanceDailyReportRow> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Attendance");
            CellStyle dateStyle = dateStyle(workbook);
            writeHeaders(sheet, ATTENDANCE_HEADERS);

            int rowIndex = 1;
            for (AttendanceDailyReportRow row : rows) {
                Row current = sheet.createRow(rowIndex++);
                writeDate(current, 0, row.workDate(), dateStyle, workbook.isDate1904());
                writeString(current, 1, row.employeeCode());
                writeString(current, 2, row.fullName());
                writeString(current, 3, row.status());
                writeNumeric(current, 4, row.workedMinutes());
                writeNumeric(current, 5, row.lateMinutes());
                writeNumeric(current, 6, row.breakMinutes());
                writeString(current, 7, row.calculationPolicy());
            }
            return toBytes(workbook);
        }
    }

    public byte[] writePayroll(List<PayrollRecordReportRow> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Payroll");
            CellStyle moneyStyle = moneyStyle(workbook);
            writeHeaders(sheet, PAYROLL_HEADERS);

            int rowIndex = 1;
            for (PayrollRecordReportRow row : rows) {
                Row current = sheet.createRow(rowIndex++);
                writeString(current, 0, row.employeeCode());
                writeString(current, 1, row.employeeName());
                writeString(current, 2, row.status());
                writeMoney(current, 3, row.grossAmount(), moneyStyle);
                writeMoney(current, 4, row.totalDeductions(), moneyStyle);
                writeMoney(current, 5, row.netAmount(), moneyStyle);
                writeString(current, 6, row.currency());
                writeString(current, 7, row.payrollPeriodStatus());
            }
            return toBytes(workbook);
        }
    }

    private static void writeHeaders(Sheet sheet, List<String> headers) {
        Row header = sheet.createRow(0);
        int column = 0;
        for (String value : headers) {
            writeString(header, column++, value);
        }
    }

    private static CellStyle dateStyle(XSSFWorkbook workbook) {
        DataFormat format = workbook.createDataFormat();
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(format.getFormat("yyyy-mm-dd"));
        return style;
    }

    private static CellStyle moneyStyle(XSSFWorkbook workbook) {
        DataFormat format = workbook.createDataFormat();
        CellStyle style = workbook.createCellStyle();
        style.setDataFormat(format.getFormat(MONEY_FORMAT));
        return style;
    }

    private static void writeString(Row row, int column, String value) {
        Cell cell = row.createCell(column, CellType.STRING);
        cell.setCellValue(sanitize(value));
    }

    private static void writeNumeric(Row row, int column, Number value) {
        Cell cell = row.createCell(column, CellType.NUMERIC);
        cell.setCellValue(value == null ? 0D : value.doubleValue());
    }

    /**
     * Writes cents as a formatted number only while the two-decimal value fits Excel's
     * 15-significant-digit range. Larger values become plain text so their cents survive.
     */
    private static void writeMoney(Row row, int column, String money, CellStyle moneyStyle) {
        BigDecimal value = (money == null ? BigDecimal.ZERO : new BigDecimal(money))
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        if (value.abs().compareTo(EXACT_NUMERIC_LIMIT) < 0) {
            Cell cell = row.createCell(column, CellType.NUMERIC);
            cell.setCellValue(value.doubleValue());
            cell.setCellStyle(moneyStyle);
        } else {
            Cell cell = row.createCell(column, CellType.STRING);
            cell.setCellValue(value.toPlainString());
        }
    }

    /**
     * Uses POI's LocalDate serial conversion so the exported calendar day is
     * independent of the JVM default time zone.
     */
    private static void writeDate(
            Row row, int column, LocalDate value, CellStyle style, boolean use1904Dates) {

        Cell cell = row.createCell(column, org.apache.poi.ss.usermodel.CellType.NUMERIC);
        cell.setCellStyle(style);
        if (value != null) {
            cell.setCellValue(DateUtil.getExcelDate(value, use1904Dates));
        }
    }

    /** A leading apostrophe makes spreadsheet software treat the value as text. */
    static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int first = firstSignificantIndex(value);
        if (first == value.length()) {
            return value;
        }
        char leading = value.charAt(first);
        if (leading == '=' || leading == '@' || isFormulaSignWithPayload(value, first)) {
            return "'" + value;
        }
        return value;
    }

    /** Skips spaces, tabs, CR/LF and other control characters before payload inspection. */
    private static int firstSignificantIndex(String value) {
        int index = 0;
        while (index < value.length() && isIgnorablePrefix(value.charAt(index))) {
            index++;
        }
        return index;
    }

    private static boolean isIgnorablePrefix(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c);
    }

    /**
     * A sign is dangerous only when immediately followed by formula/digit-like content.
     * A space after the sign marks ordinary text such as "- Deduction adjustment".
     * A letter directly after the sign ("-formula", "+SUM(...)") remains sanitized for
     * compatibility with the existing export safety assertions.
     */
    private static boolean isFormulaSignWithPayload(String value, int signIndex) {
        char sign = value.charAt(signIndex);
        if (sign != '+' && sign != '-') {
            return false;
        }
        int next = signIndex + 1;
        if (next >= value.length()) {
            return false;
        }
        char payload = value.charAt(next);
        if (isIgnorablePrefix(payload)) {
            return false;
        }
        if (Character.isDigit(payload) || Character.isLetter(payload)
                || payload == '(' || payload == '+' || payload == '-'
                || payload == '=' || payload == '@' || payload == '$') {
            return true;
        }
        return payload == '.' && next + 1 < value.length()
                && Character.isDigit(value.charAt(next + 1));
    }

    private static byte[] toBytes(XSSFWorkbook workbook) throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            workbook.write(output);
            return output.toByteArray();
        }
    }
}
