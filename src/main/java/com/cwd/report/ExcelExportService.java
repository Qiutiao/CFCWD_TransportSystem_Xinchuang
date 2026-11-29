package com.cwd.report;

import com.cwd.service.ConfigService;
import com.cwd.util.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Excel 导出（Apache POI）
 * 报表列结构完全由模板（sys_config.report.template，v2）驱动：
 * 一班（DAY）/二班（NIGHT）各一张 sheet，两级表头，数值字段按模板 sum 标记出合计行。
 */
@Service
public class ExcelExportService {

    private final ConfigService config;

    public ExcelExportService(ConfigService config) {
        this.config = config;
    }

    /** 现在车（车站运输数据日报表）导出：summary=false 明细，true 按日期汇总 */
    @SuppressWarnings("unchecked")
    public byte[] buildReportsWorkbook(Object rowsObj, boolean summary) throws Exception {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) rowsObj;
        JsonNode tpl = JsonUtil.MAPPER.readTree(config.getReportTemplateJson());

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);
            writeShiftSheet(wb, st, tpl, "DAY", "一班", rows, summary, "白班");
            writeShiftSheet(wb, st, tpl, "NIGHT", "二班", rows, summary, "夜班");
            if (wb.getNumberOfSheets() == 0) {
                wb.createSheet("无数据");
            }
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    @SuppressWarnings("unchecked")
    private void writeShiftSheet(Workbook wb, Styles st, JsonNode tpl, String shiftKey, String sheetName,
                                 List<Map<String, Object>> rows, boolean summary, String shiftLabel)
            throws Exception {
        List<Map<String, Object>> data = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            if (shiftKey.equals(r.get("shift"))) {
                data.add(r);
            }
        }
        if (data.isEmpty()) {
            return;
        }
        // 运输表每张子表（到达/发出）行数按数据中 _rows_<tableKey> 的最大值展开（默认 1，最多 99）
        Map<String, Integer> rowsByTable = new LinkedHashMap<>();
        for (Map<String, Object> r : data) {
            Object m = r.get("data");
            if (m instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) m).entrySet()) {
                    String k = String.valueOf(e.getKey());
                    if (k.startsWith("_rows_")) {
                        int v = e.getValue() instanceof Number ? ((Number) e.getValue()).intValue() : 1;
                        String t = k.substring("_rows_".length());
                        int old = rowsByTable.getOrDefault(t, 1);
                        rowsByTable.put(t, Math.min(99, Math.max(old, Math.max(1, v))));
                    }
                }
            }
        }
        List<Col> cols = flatten(tpl.path("shifts").path(shiftKey), rowsByTable);
        Sheet sheet = wb.createSheet(sheetName);

        int fixed = summary ? 1 : 3; // 汇总: 日期 ; 明细: 车站/日期/修改人
        Row h0 = sheet.createRow(0);
        Row h1 = sheet.createRow(1);
        if (summary) {
            cell(h0, 0, st.head).setCellValue("日期");
            cell(h1, 0, st.head).setCellValue("日期");
            sheet.addMergedRegion(new CellRangeAddress(0, 1, 0, 0));
        } else {
            String[] fx = {"车站", "日期", "修改人"};
            for (int i = 0; i < fixed; i++) {
                cell(h0, i, st.head).setCellValue(fx[i]);
                cell(h1, i, st.head).setCellValue(fx[i]);
                sheet.addMergedRegion(new CellRangeAddress(0, 1, i, i));
            }
        }

        // 两级表头：连续相同分组合并
        int c = fixed;
        int i = 0;
        while (i < cols.size()) {
            int j = i;
            while (j + 1 < cols.size() && eq(cols.get(j + 1).group, cols.get(i).group)) {
                j++;
            }
            cell(h0, c, st.head).setCellValue(cols.get(i).group == null ? "" : cols.get(i).group);
            if (j > i) {
                sheet.addMergedRegion(new CellRangeAddress(0, 0, c, c + (j - i)));
            }
            for (int k = i; k <= j; k++) {
                cell(h1, c + (k - i), st.head).setCellValue(cols.get(k).label);
            }
            c += (j - i + 1);
            i = j + 1;
        }

        h0.setHeightInPoints(30f);
        h1.setHeightInPoints(30f);
        int r = 2;
        if (summary) {
            // 按日期汇总数值字段
            List<String> dates = new ArrayList<>();
            Map<String, double[]> sums = new LinkedHashMap<>();
            for (Map<String, Object> rec : data) {
                String d = str(rec.get("reportDate"));
                if (!sums.containsKey(d)) {
                    dates.add(d);
                    sums.put(d, new double[cols.size()]);
                }
                Map<String, Object> m = rec.get("data") instanceof Map ? (Map<String, Object>) rec.get("data")
                        : new LinkedHashMap<>();
                double[] arr = sums.get(d);
                for (int k = 0; k < cols.size(); k++) {
                    if (cols.get(k).numeric) {
                        arr[k] += toDouble(m.get(cols.get(k).key));
                    }
                }
            }
            for (String d : dates) {
                Row row = sheet.createRow(r++);
                cell(row, 0, st.text).setCellValue(d);
                double[] arr = sums.get(d);
                for (int k = 0; k < cols.size(); k++) {
                    if (cols.get(k).numeric) {
                        cell(row, fixed + k, st.num).setCellValue(arr[k]);
                    } else {
                        cell(row, fixed + k, st.text).setCellValue("");
                    }
                }
            }
        } else {
            for (Map<String, Object> rec : data) {
                Row row = sheet.createRow(r++);
                cell(row, 0, st.text).setCellValue(str(rec.get("stationName")));
                cell(row, 1, st.text).setCellValue(str(rec.get("reportDate")));
                cell(row, 2, st.text).setCellValue(str(rec.get("updateBy")));
                Map<String, Object> m = rec.get("data") instanceof Map ? (Map<String, Object>) rec.get("data")
                        : new LinkedHashMap<>();
                int maxLines = 1;
                for (int k = 0; k < cols.size(); k++) {
                    Col col = cols.get(k);
                    Object v = m.get(col.key);
                    if (col.numeric) {
                        cell(row, fixed + k, st.num).setCellValue(toDouble(v));
                    } else {
                        String text = v == null ? "" : String.valueOf(v);
                        // 文本自动换行，避免长文本挤在一格里
                        cell(row, fixed + k, st.textWrap).setCellValue(text);
                        maxLines = Math.max(maxLines, textLines(text, 24));
                    }
                }
                if (maxLines > 1) {
                    row.setHeightInPoints(Math.min(180f, 16f * maxLines));
                }
            }
            // 合计行（仅模板标记 sum 的字段）
            boolean anySum = false;
            for (Col col : cols) {
                if (col.sum) {
                    anySum = true;
                    break;
                }
            }
            if (anySum && data.size() > 1) {
                Row row = sheet.createRow(r);
                cell(row, 0, st.head).setCellValue("合计");
                sheet.addMergedRegion(new CellRangeAddress(r, r, 0, fixed - 1));
                for (int k = 0; k < cols.size(); k++) {
                    Col col = cols.get(k);
                    if (col.sum) {
                        double total = 0;
                        for (Map<String, Object> rec : data) {
                            Map<String, Object> m = rec.get("data") instanceof Map
                                    ? (Map<String, Object>) rec.get("data") : new LinkedHashMap<>();
                            total += toDouble(m.get(col.key));
                        }
                        cell(row, fixed + k, st.num).setCellValue(total);
                    }
                }
            }
        }

        sheet.createFreezePane(summary ? 1 : 3, 2);
        for (int k = 0; k < fixed; k++) {
            sheet.setColumnWidth(k, (k == 1 ? 12 : 14) * 256);
        }
        for (int k = 0; k < cols.size(); k++) {
            // 数值列窄、文本列宽；并按内容长度适度加宽（上限 46 字符）
            if (cols.get(k).numeric) {
                sheet.setColumnWidth(fixed + k, 11 * 256);
            } else {
                int w = 26;
                if (cols.get(k).label != null && cols.get(k).label.length() > 10) {
                    w = 30;
                }
                sheet.setColumnWidth(fixed + k, w * 256);
            }
        }
        sheet.setColumnWidth(0, 14 * 256);
        // 标注班次
        Row note = sheet.createRow(r + (summary ? 0 : (data.size() > 1 ? 1 : 0)) + 1);
        cell(note, 0, st.text).setCellValue("班次：" + shiftLabel);
    }

    /** 把某个班次的模板摊平成列清单（顺序即导出顺序）；rowsByTable=运输表各子表实际行数 */
    private List<Col> flatten(JsonNode shiftNode, Map<String, Integer> rowsByTable) {
        List<Col> cols = new ArrayList<>();
        for (JsonNode s : shiftNode.path("sections")) {
            String type = s.path("type").asText("");
            String sectionLabel = s.path("label").asText("");
            if ("matrix".equals(type)) {
                for (JsonNode table : s.path("tables")) {
                    String tableKey = table.path("key").asText("");
                    String tableLabel = table.path("label").asText("");
                    int rows = Math.max(1, rowsByTable.getOrDefault(tableKey, 1));
                    for (int n = 1; n <= rows; n++) {
                        for (JsonNode col : table.path("columns")) {
                            String g = col.path("group").asText("");
                            for (JsonNode f : col.path("fields")) {
                                Col c = new Col();
                                c.key = f.path("key").asText("").replace("{n}", String.valueOf(n));
                                c.label = f.path("label").asText("") + "·" + n;
                                c.group = sectionLabel + "-" + tableLabel + (g.isEmpty() ? "" : "-" + g);
                                c.numeric = "number".equals(f.path("type").asText("number"));
                                c.sum = f.path("sum").asBoolean(false);
                                cols.add(c);
                            }
                        }
                    }
                }
            } else if ("balance".equals(type)) {
                for (JsonNode row : s.path("rows")) {
                    String rowLabel = row.path("label").asText("");
                    for (JsonNode g : s.path("groups")) {
                        String groupLabel = g.path("label").asText("");
                        for (JsonNode col : g.path("columns")) {
                            String key = row.path("keys").path(col.path("key").asText("")).asText("");
                            if (key.isEmpty()) {
                                continue;
                            }
                            Col c = new Col();
                            c.key = key;
                            c.label = rowLabel + "-" + col.path("label").asText("");
                            c.group = sectionLabel + "-" + groupLabel;
                            c.numeric = "number".equals(col.path("type").asText("number"));
                            c.sum = col.path("sum").asBoolean(false);
                            cols.add(c);
                        }
                    }
                }
            } else if ("fields".equals(type)) {
                if (s.has("groups")) {
                    for (JsonNode g : s.path("groups")) {
                        for (JsonNode f : g.path("fields")) {
                            cols.add(fieldCol(f, sectionLabel + "-" + g.path("label").asText("")));
                        }
                    }
                } else {
                    for (JsonNode f : s.path("fields")) {
                        cols.add(fieldCol(f, sectionLabel));
                    }
                }
            } else if ("text".equals(type)) {
                Col c = new Col();
                c.key = s.path("key").asText("");
                c.label = s.path("label").asText("");
                c.group = sectionLabel;
                cols.add(c);
            }
        }
        return cols;
    }

    private Col fieldCol(JsonNode f, String group) {
        Col c = new Col();
        c.key = f.path("key").asText("");
        c.label = f.path("label").asText("");
        c.group = group;
        c.numeric = "number".equals(f.path("type").asText("number"));
        c.sum = f.path("sum").asBoolean(false);
        return c;
    }

    /** 命令签收情况导出（结构不变） */
    public byte[] buildReceiptsWorkbook(Map<String, Object> cmd, List<Map<String, Object>> receipts)
            throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Styles st = new Styles(wb);
            Sheet sheet = wb.createSheet("签收情况");

            Row r0 = sheet.createRow(0);
            cell(r0, 0, st.title).setCellValue("命令签收情况");
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 5));

            String[][] meta = {
                    {"命令标题", str(cmd.get("title"))},
                    {"文号", str(cmd.get("docNo"))},
                    {"来源单位", str(cmd.get("sourceUnit"))},
                    {"命令日期", str(cmd.get("cmdDate"))},
                    {"上传人 / 时间", str(cmd.get("uploadBy")) + "  " + str(cmd.get("uploadTime"))},
                    {"附件", str(cmd.get("fileName"))},
            };
            for (int i = 0; i < meta.length; i++) {
                Row row = sheet.createRow(i + 1);
                cell(row, 0, st.head).setCellValue(meta[i][0]);
                cell(row, 1, st.text).setCellValue(meta[i][1]);
                sheet.addMergedRegion(new CellRangeAddress(i + 1, i + 1, 1, 5));
            }

            int hr = meta.length + 2;
            Row head = sheet.createRow(hr);
            String[] heads = {"序号", "车站", "签收状态", "签收人", "签收时间", "备注"};
            for (int i = 0; i < heads.length; i++) {
                cell(head, i, st.head).setCellValue(heads[i]);
            }
            int r = hr + 1;
            int signed = 0;
            for (Map<String, Object> rc : receipts) {
                Row row = sheet.createRow(r);
                boolean isSigned = rc.get("signTime") != null;
                if (isSigned) {
                    signed++;
                }
                CellStyle bodyStyle = isSigned ? st.num : st.warn;
                cell(row, 0, bodyStyle).setCellValue(r - hr);
                cell(row, 1, bodyStyle).setCellValue(str(rc.get("stationName")));
                cell(row, 2, bodyStyle).setCellValue(isSigned ? "已签收" : "未签收");
                cell(row, 3, bodyStyle).setCellValue(str(rc.get("signUser")));
                cell(row, 4, bodyStyle).setCellValue(str(rc.get("signTime")));
                cell(row, 5, bodyStyle).setCellValue(str(rc.get("remark")));
                r++;
            }
            Row foot = sheet.createRow(r);
            cell(foot, 0, st.head).setCellValue("已签收 " + signed + " / 下发 " + receipts.size());
            sheet.addMergedRegion(new CellRangeAddress(r, r, 0, 5));

            int[] widths = {8, 18, 12, 14, 20, 24};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    // ---------- 通用 ----------

    private Cell cell(Row row, int col, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellStyle(style);
        return c;
    }

    private boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    private double toDouble(Object v) {
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v != null) {
            try {
                return Double.parseDouble(String.valueOf(v).trim());
            } catch (Exception ignore) {
                // 非数字按 0 计
            }
        }
        return 0;
    }

    private String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    /** 估算文本在给定列宽下需要显示几行（用于设置行高） */
    private int textLines(String text, int charsPerLine) {
        if (text == null || text.isEmpty()) {
            return 1;
        }
        int lines = 0;
        String[] segs = text.split("\n", -1);
        for (String seg : segs) {
            int len = 0;
            for (int i = 0; i < seg.length(); i++) {
                len += (seg.charAt(i) > 127 ? 2 : 1);   // 中文按 2 个字符宽估算
            }
            lines += Math.max(1, (len + charsPerLine * 2 - 1) / (charsPerLine * 2));
        }
        return Math.max(1, lines);
    }

    private static class Col {
        String key;
        String label;
        String group;
        boolean numeric;
        boolean sum;
    }

    private static class Styles {
        final CellStyle head;
        final CellStyle num;
        final CellStyle text;
        final CellStyle textWrap;
        final CellStyle warn;
        final CellStyle title;

        Styles(Workbook wb) {
            head = wb.createCellStyle();
            head.setFont(bold(wb));
            border(head);
            head.setAlignment(HorizontalAlignment.CENTER);
            head.setVerticalAlignment(VerticalAlignment.CENTER);
            head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            num = border(wb.createCellStyle());
            num.setAlignment(HorizontalAlignment.RIGHT);

            text = border(wb.createCellStyle());
            text.setAlignment(HorizontalAlignment.LEFT);

            textWrap = border(wb.createCellStyle());
            textWrap.setAlignment(HorizontalAlignment.LEFT);
            textWrap.setVerticalAlignment(VerticalAlignment.TOP);
            textWrap.setWrapText(true);

            warn = border(wb.createCellStyle());
            warn.setFillForegroundColor(IndexedColors.LEMON_CHIFFON.getIndex());
            warn.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            title = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            f.setFontHeightInPoints((short) 14);
            title.setFont(f);
            title.setAlignment(HorizontalAlignment.CENTER);
        }

        private Font bold(Workbook wb) {
            Font f = wb.createFont();
            f.setBold(true);
            return f;
        }

        private CellStyle border(CellStyle s) {
            s.setBorderTop(BorderStyle.THIN);
            s.setBorderBottom(BorderStyle.THIN);
            s.setBorderLeft(BorderStyle.THIN);
            s.setBorderRight(BorderStyle.THIN);
            return s;
        }
    }
}
