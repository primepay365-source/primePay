package com.primepay.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Small .xlsx builder for report downloads, with the same shape as {@link CsvWriter} (headers, rows, download).
 * Numbers (incl. BigDecimal) are written as numeric cells so totals and sorting work in the spreadsheet.
 */
public class XlsxWriter {
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final Workbook workbook = new XSSFWorkbook();
    private final Sheet sheet;
    private final CellStyle headerStyle;
    private final int columnCount;
    private int rowIndex;

    public XlsxWriter(String sheetName, String... headers) {
        this.sheet = workbook.createSheet(sheetName == null || sheetName.isBlank() ? "Sheet1" : safeName(sheetName));
        this.columnCount = headers.length;
        Font bold = workbook.createFont();
        bold.setBold(true);
        this.headerStyle = workbook.createCellStyle();
        this.headerStyle.setFont(bold);
        Row header = sheet.createRow(rowIndex++);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(headerStyle);
        }
    }

    public XlsxWriter row(Object... cells) {
        Row row = sheet.createRow(rowIndex++);
        for (int i = 0; i < cells.length; i++) {
            Cell cell = row.createCell(i);
            Object value = cells[i];
            if (value == null) {
                cell.setBlank();
            } else if (value instanceof BigDecimal d) {
                cell.setCellValue(d.doubleValue());
            } else if (value instanceof Number n) {
                cell.setCellValue(n.doubleValue());
            } else {
                cell.setCellValue(String.valueOf(value));
            }
        }
        return this;
    }

    public ResponseEntity<byte[]> download(String fileName) {
        for (int i = 0; i < columnCount; i++) {
            sheet.autoSizeColumn(i);
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.write(out);
            workbook.close();
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                    .contentType(XLSX)
                    .body(out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Excel sheet names can't exceed 31 chars or contain : \ / ? * [ ]. */
    private static String safeName(String name) {
        String cleaned = name.replaceAll("[:\\\\/?*\\[\\]]", " ").trim();
        return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
    }
}
