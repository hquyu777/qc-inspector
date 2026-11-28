package com.qcinspector.service.excel;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 受理单对话数据 Excel 解析。
 * 列映射约定：表头「单号」→ docId，「对话文本」→ text；其余非空列全部进 metadata（如 业务分类/业务场景）。
 * 首个 sheet 的第一行视为表头。
 */
@Component
public class ExcelDialogueParser {

    public static final String COL_DOC_ID = "单号";
    public static final String COL_TEXT = "对话文本";

    private static final Set<String> REQUIRED_COLUMNS = Set.of(COL_DOC_ID, COL_TEXT);
    private static final Set<String> MAPPED_COLUMNS = Set.of(COL_DOC_ID, COL_TEXT, "title");

    private final DataFormatter formatter = new DataFormatter();

    /** 解析结果行：rowNumber 为 1-based Excel 行号（含表头偏移） */
    public record ParsedRow(int rowNumber, String docId, String text, Map<String, Object> metadata) {
    }

    public List<ParsedRow> parse(InputStream in) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            int headerIdx = sheet.getFirstRowNum();
            Row header = sheet.getRow(headerIdx);
            if (header == null) {
                throw new IllegalArgumentException("Excel 首行为空，缺少表头");
            }

            Map<String, Integer> columns = new LinkedHashMap<>();
            for (Cell cell : header) {
                String name = formatter.formatCellValue(cell).trim();
                if (!name.isEmpty() && !columns.containsKey(name)) {
                    columns.put(name, cell.getColumnIndex());
                }
            }
            for (String required : REQUIRED_COLUMNS) {
                if (!columns.containsKey(required)) {
                    throw new IllegalArgumentException("缺少必需列: " + required + "，实际表头: " + columns.keySet());
                }
            }

            List<ParsedRow> rows = new ArrayList<>();
            for (int r = headerIdx + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                String docId = cellText(row, columns.get(COL_DOC_ID));
                String text = cellText(row, columns.get(COL_TEXT));
                if (docId.isEmpty() && text.isEmpty()) {
                    continue; // 整行为空，跳过
                }

                Map<String, Object> metadata = new LinkedHashMap<>();
                for (Map.Entry<String, Integer> e : columns.entrySet()) {
                    if (MAPPED_COLUMNS.contains(e.getKey())) {
                        continue;
                    }
                    String value = cellText(row, e.getValue());
                    if (!value.isEmpty()) {
                        metadata.put(e.getKey(), value);
                    }
                }
                rows.add(new ParsedRow(r + 1, docId, text, metadata));
            }
            return rows;
        }
    }

    private String cellText(Row row, Integer columnIndex) {
        if (columnIndex == null) {
            return "";
        }
        Cell cell = row.getCell(columnIndex);
        if (cell == null) {
            return "";
        }
        // DataFormatter 按 Excel 显示值取数，保留「单号」的前导零
        return formatter.formatCellValue(cell).trim();
    }
}
