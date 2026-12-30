package com.billhub.billimport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

/**
 * 微信支付 / 支付宝账单解析器：
 * 1) 支持 CSV、Excel 表格（.xlsx，旧版 .xls 也可）以及包含它们的未加密 ZIP；
 * 2) CSV 自动识别 UTF-8 / GB18030；表格文件把第一个工作表逐行转成 CSV 文本后走同一套表头/行解析；
 * 3) 按前导说明行或表头定位列；逐行解析，坏行只记录错误不影响其余行。
 */
@Component
public class BillParser {

    public static final int MAX_FILE_BYTES = 20 * 1024 * 1024;

    private static final DateTimeFormatter[] TIME_FORMATS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    };

    public ParseResult parse(byte[] data) {
        byte[] payload = unzipIfNeeded(data);
        if (payload.length > MAX_FILE_BYTES) {
            throw new BillParseException("FILE_TOO_LARGE", "账单文件超过 20MB 限制");
        }
        if (looksLikeSpreadsheet(payload)) {
            return parseSpreadsheet(payload);
        }
        String text = decode(payload);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        BillFormat format = sniff(text);
        return parseRows(text, format);
    }

    private static boolean looksLikeZip(byte[] data) {
        return data.length >= 4 && data[0] == 'P' && data[1] == 'K';
    }

    /** .xls 或带打开密码的 .xlsx 是 OLE2 复合文档（D0 CF 11 E0） */
    private static boolean looksLikeOle2(byte[] data) {
        return data.length >= 8
                && (data[0] & 0xFF) == 0xD0 && (data[1] & 0xFF) == 0xCF
                && (data[2] & 0xFF) == 0x11 && (data[3] & 0xFF) == 0xE0;
    }

    /** .xlsx 本质是 zip，区别在于内部有 xl/ 目录；普通账单 zip 里装的是 csv / xlsx 文件 */
    private static boolean isXlsxZip(byte[] data) {
        if (!looksLikeZip(data)) {
            return false;
        }
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().startsWith("xl/")) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            // 损坏或加密的 zip 交给后续流程报错
        }
        return false;
    }

    private static boolean looksLikeSpreadsheet(byte[] data) {
        return looksLikeOle2(data) || isXlsxZip(data);
    }

    /**
     * 解析 Excel 表格：取第一个工作表，用 DataFormatter 把每个单元格转成显示文本，拼成 CSV 文本后复用 CSV 的表头定位与逐行解析。
     * 行号保持与表格行号一致（空行也占一行），方便异常行定位。
     */
    private static ParseResult parseSpreadsheet(byte[] bytes) {
        String text;
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BillParseException("BAD_SPREADSHEET", "表格里没有工作表");
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.CHINA);
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            StringBuilder sb = new StringBuilder();
            int lastRow = sheet.getLastRowNum();
            for (int r = 0; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    sb.append('\n');
                    continue;
                }
                int lastCell = Math.max(row.getLastCellNum(), 0);
                List<String> cells = new ArrayList<>(lastCell);
                for (int c = 0; c < lastCell; c++) {
                    Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                    String value = cell == null ? "" : formatter.formatCellValue(cell, evaluator);
                    cells.add(value == null ? "" : value);
                }
                sb.append(toCsvLine(cells)).append('\n');
            }
            text = sb.toString();
        } catch (BillParseException ex) {
            throw ex;
        } catch (EncryptedDocumentException ex) {
            throw new BillParseException("FILE_ENCRYPTED", "表格文件已加密，请先解除打开密码后再上传");
        } catch (IOException | RuntimeException ex) {
            throw new BillParseException("BAD_SPREADSHEET", "表格文件无法读取（仅支持 .xlsx / .xls 表格）：" + ex.getMessage());
        }
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            text = text.substring(1);
        }
        BillFormat format = sniff(text);
        return parseRows(text, format);
    }

    private static String toCsvLine(List<String> cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String value = cells.get(i) == null ? "" : cells.get(i);
            value = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
            if (value.contains(",") || value.contains("\"") || value.startsWith(" ") || value.endsWith(" ")) {
                sb.append('"').append(value.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(value);
            }
        }
        return sb.toString();
    }

    private static byte[] unzipIfNeeded(byte[] data) {
        if (!looksLikeZip(data) || isXlsxZip(data)) {
            return data;
        }
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            byte[] best = null;
            String bestName = null;
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                byte[] bytes = readLimited(zis);
                boolean isCsv = entry.getName().toLowerCase().endsWith(".csv");
                boolean bestIsCsv = bestName != null && bestName.toLowerCase().endsWith(".csv");
                if (best == null || (isCsv && !bestIsCsv)) {
                    best = bytes;
                    bestName = entry.getName();
                }
            }
            if (best == null) {
                throw new BillParseException("BAD_ZIP", "ZIP 内没有可读取的文件");
            }
            return best;
        } catch (ZipException ex) {
            throw new BillParseException("ZIP_ENCRYPTED", "ZIP 无法读取（可能已加密），请先在本地解压，再上传里面的 CSV");
        } catch (IOException ex) {
            throw new BillParseException("BAD_ZIP", "ZIP 文件读取失败: " + ex.getMessage());
        }
    }

    private static byte[] readLimited(ZipInputStream zis) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = zis.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_FILE_BYTES) {
                throw new BillParseException("FILE_TOO_LARGE", "账单文件超过 20MB 限制");
            }
        }
        return out.toByteArray();
    }

    static String decode(byte[] data) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data))
                    .toString();
        } catch (CharacterCodingException ignored) {
            // 继续尝试 GB18030（支付宝导出默认编码）
        }
        try {
            return Charset.forName("GB18030").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new BillParseException("BAD_ENCODING", "文件编码无法识别，请上传微信/支付宝导出的原始 CSV");
        }
    }

    private static BillFormat sniff(String text) {
        String head = text.length() > 4000 ? text.substring(0, 4000) : text;
        String squeezed = head.replaceAll("\\s+", "");
        if (squeezed.contains("微信支付账单")) {
            return BillFormat.WECHAT;
        }
        if (squeezed.contains("支付宝")) {
            return BillFormat.ALIPAY;
        }
        String[] lines = text.split("\\r?\\n", -1);
        int checked = 0;
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }
            if (++checked > 60) {
                break;
            }
            List<String> norm = new ArrayList<>();
            for (String cell : Csv.parseLine(line)) {
                norm.add(normalizeHeader(cell));
            }
            if (norm.contains("交易时间")) {
                if (norm.contains("交易分类") || norm.contains("交易订单号")) {
                    return BillFormat.ALIPAY;
                }
                if (norm.contains("金额(元)") || norm.contains("交易类型")) {
                    return BillFormat.WECHAT;
                }
            }
        }
        throw new BillParseException("UNKNOWN_SOURCE", "无法识别账单来源，目前只支持微信支付和支付宝导出的 CSV");
    }

    private static ParseResult parseRows(String text, BillFormat format) {
        List<ParsedRow> rows = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        Map<String, Integer> cols = null;
        int total = 0;
        String[] lines = text.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNo = i + 1;
            String line = lines[i];
            if (cols == null) {
                cols = matchHeader(line, format);
                continue;
            }
            if (line.isBlank()) {
                continue;
            }
            List<String> cells = Csv.parseLine(line);
            String first = cells.isEmpty() ? "" : clean(cells.get(0));
            if (first.startsWith("---") || first.contains("交易记录明细列表结束")) {
                break;
            }
            boolean allEmpty = true;
            for (String cell : cells) {
                if (!clean(cell).isEmpty()) {
                    allEmpty = false;
                    break;
                }
            }
            if (allEmpty) {
                continue;
            }
            total++;
            try {
                rows.add(toRow(cells, cols));
            } catch (RuntimeException ex) {
                String message = ex.getMessage() == null ? "解析失败" : ex.getMessage();
                errors.add(new RowError(lineNo, message, truncate(line, 200)));
            }
        }
        if (cols == null) {
            throw new BillParseException("NO_HEADER", "没有找到账单表头（交易时间 / 金额 / 收/支）");
        }
        return new ParseResult(format, rows, errors, total);
    }

    private static Map<String, Integer> matchHeader(String line, BillFormat format) {
        List<String> cells = Csv.parseLine(line);
        List<String> norm = new ArrayList<>(cells.size());
        boolean hasTime = false;
        for (String cell : cells) {
            String header = normalizeHeader(cell);
            norm.add(header);
            if ("交易时间".equals(header)) {
                hasTime = true;
            }
        }
        if (!hasTime) {
            return null;
        }
        Map<String, Integer> cols = new HashMap<>();
        format.layout().forEach((key, header) -> {
            int pos = norm.indexOf(header);
            if (pos >= 0) {
                cols.put(key, pos);
            }
        });
        if (cols.containsKey("time") && cols.containsKey("amount") && cols.containsKey("direction")) {
            return cols;
        }
        return null;
    }

    private static ParsedRow toRow(List<String> cells, Map<String, Integer> cols) {
        LocalDateTime occurredAt = parseTime(cell(cells, cols, "time"));
        long signedCents = parseAmountCents(cell(cells, cols, "amount"));
        String rawDirection = clean(cell(cells, cols, "direction"));
        String direction = switch (rawDirection) {
            case "支出" -> "expense";
            case "收入" -> "income";
            case "", "不计收支", "中性交易" -> "neutral";
            default -> throw new IllegalArgumentException("无法识别的收支方向: " + rawDirection);
        };
        return new ParsedRow(
                occurredAt,
                direction,
                Math.abs(signedCents),
                clean(cell(cells, cols, "merchant")),
                clean(cell(cells, cols, "product")),
                clean(cell(cells, cols, "payMethod")),
                clean(cell(cells, cols, "status")),
                cleanId(cell(cells, cols, "externalId")),
                cleanId(cell(cells, cols, "merchantOrderId")),
                clean(cell(cells, cols, "note")),
                clean(cell(cells, cols, "transType")));
    }

    private static LocalDateTime parseTime(String raw) {
        String t = clean(raw);
        if (t.isEmpty()) {
            throw new IllegalArgumentException("交易时间为空");
        }
        for (DateTimeFormatter fmt : TIME_FORMATS) {
            try {
                return LocalDateTime.parse(t, fmt);
            } catch (DateTimeParseException ignored) {
                // 尝试下一个格式
            }
        }
        throw new IllegalArgumentException("交易时间无法解析: " + raw);
    }

    static long parseAmountCents(String raw) {
        String t = clean(raw)
                .replace("¥", "")
                .replace("￥", "")
                .replace("元", "")
                .replace(",", "")
                .replace(" ", "")
                .replace('−', '-');
        if (t.isEmpty()) {
            throw new IllegalArgumentException("金额为空");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(t);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("金额无法解析: " + raw);
        }
        return value.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String t = value.replace("\uFEFF", "").replace("\u200B", "").replace('\u3000', ' ').replace('\u00A0', ' ').strip();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            t = t.substring(1, t.length() - 1).strip();
        }
        if ("/".equals(t) || "-".equals(t)) {
            return "";
        }
        return t;
    }

    static String cleanId(String value) {
        String t = clean(value).replaceAll("\\s+", "");
        while (t.startsWith("'")) {
            t = t.substring(1);
        }
        return t.isEmpty() ? null : t;
    }

    static String normalizeHeader(String cell) {
        if (cell == null) {
            return "";
        }
        String t = cell.replace("\uFEFF", "").replace("\u200B", "")
                .replace('（', '(').replace('）', ')')
                .replace('\u3000', ' ').replace('\u00A0', ' ')
                .strip();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            t = t.substring(1, t.length() - 1);
        }
        return t.replaceAll("\\s+", "");
    }

    private static String cell(List<String> cells, Map<String, Integer> cols, String key) {
        Integer idx = cols.get(key);
        if (idx == null || idx >= cells.size()) {
            return "";
        }
        return cells.get(idx);
    }

    static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
