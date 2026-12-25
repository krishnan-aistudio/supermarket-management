package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.common.error.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/** Reads the first sheet of an Excel file, or a CSV file, into rows keyed by column name. */
final class ProductSheet {

    static final int MAX_ROWS = 5000;

    /** @param number as the spreadsheet shows it, so that people can find the row */
    record SheetRow(int number, Map<String, String> cells) {
    }

    private ProductSheet() {
    }

    static List<SheetRow> read(byte[] file) {
        try {
            // Excel files are zip archives (xlsx) or OLE documents (xls). Anything else is read as text.
            boolean excel = file.length > 4 && ((file[0] == 'P' && file[1] == 'K') || (file[0] & 0xFF) == 0xD0);
            return excel ? readExcel(file) : readCsv(file);
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException known) {
                throw known;
            }
            throw ApiException.badRequest("UNREADABLE_FILE", "This file could not be read. Upload an Excel or CSV file.");
        }
    }

    private static List<SheetRow> readExcel(byte[] file) throws IOException {
        List<SheetRow> rows = new ArrayList<>();
        var formatter = new DataFormatter(Locale.ROOT);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(file))) {
            Sheet sheet = workbook.getSheetAt(0);
            List<String> header = null;
            for (Row row : sheet) {
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < Math.min(row.getLastCellNum(), 100); i++) {
                    cells.add(text(row.getCell(i), formatter));
                }
                if (header == null) {
                    header = cells.stream().map(ProductSheet::columnName).toList();
                } else {
                    add(rows, row.getRowNum() + 1, header, cells);
                }
            }
        }
        return rows;
    }

    /** Barcodes typed as numbers must come out as 8901234567890, not 8.90123E+12. */
    private static String text(Cell cell, DataFormatter formatter) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case NUMERIC -> java.math.BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
            case STRING -> cell.getStringCellValue();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> type == CellType.ERROR ? "" : formatter.formatCellValue(cell);
        };
    }

    private static List<SheetRow> readCsv(byte[] file) throws IOException {
        List<SheetRow> rows = new ArrayList<>();
        try (var parser = CSVFormat.DEFAULT.parse(new InputStreamReader(new ByteArrayInputStream(file), StandardCharsets.UTF_8))) {
            List<String> header = null;
            for (CSVRecord line : parser) {
                if (header == null) {
                    header = line.toList().stream().map(ProductSheet::columnName).toList();
                } else {
                    add(rows, (int) line.getRecordNumber(), header, line.toList());
                }
            }
        }
        return rows;
    }

    private static void add(List<SheetRow> rows, int number, List<String> header, List<String> cells) {
        Map<String, String> named = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(header.size(), cells.size()); i++) {
            String value = cells.get(i).trim();
            if (!value.isEmpty()) {
                named.put(header.get(i), value);
            }
        }
        if (named.isEmpty()) {
            return;
        }
        if (rows.size() >= MAX_ROWS) {
            throw ApiException.badRequest("TOO_MANY_ROWS", "Import at most " + MAX_ROWS + " rows at a time.");
        }
        rows.add(new SheetRow(number, named));
    }

    /** "Selling Price" and "selling_price" are the same column. Excel puts an invisible mark at the start of its CSV files. */
    private static String columnName(String header) {
        return header.replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }
}
