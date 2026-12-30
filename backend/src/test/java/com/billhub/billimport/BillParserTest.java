package com.billhub.billimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class BillParserTest {

    private final BillParser parser = new BillParser();

    private byte[] fixture(String name) throws IOException {
        try (var in = BillParserTest.class.getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture: " + name);
            }
            return in.readAllBytes();
        }
    }

    @Test
    void parsesWechatBill() throws IOException {
        ParseResult result = parser.parse(fixture("wechat_202406.csv"));

        assertThat(result.format()).isEqualTo(BillFormat.WECHAT);
        assertThat(result.totalRows()).isEqualTo(8);
        assertThat(result.errors()).isEmpty();
        assertThat(result.rows()).hasSize(8);

        ParsedRow first = result.rows().get(0);
        assertThat(first.occurredAt()).isEqualTo(LocalDateTime.of(2024, 6, 3, 8, 12, 30));
        assertThat(first.direction()).isEqualTo("expense");
        assertThat(first.amountCents()).isEqualTo(1800L);
        assertThat(first.merchant()).isEqualTo("瑞幸咖啡(中关村店)");
        assertThat(first.product()).isEqualTo("生椰拿铁");
        assertThat(first.externalId()).isEqualTo("4200002201202406030000000001");

        // 带逗号的字段（CSV 引号包裹）被正确解析
        assertThat(result.rows().get(1).product()).isEqualTo("黄焖鸡套餐,含配送费");
        // "/" 归一化为空；商户单号 "/" 归一化为 null
        assertThat(result.rows().get(2).product()).isEmpty();
        assertThat(result.rows().get(2).merchantOrderId()).isNull();
        assertThat(result.rows().get(2).note()).isEqualTo("还饭钱");

        assertThat(result.rows().stream().filter(r -> "expense".equals(r.direction())).count()).isEqualTo(6);
        assertThat(result.rows().stream().filter(r -> "expense".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(89030L);
        assertThat(result.rows().stream().filter(r -> "income".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(20000L);
        assertThat(result.rows().stream().filter(r -> "neutral".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(50000L);
    }

    @Test
    void parsesAlipayBillWithGbkEncoding() throws IOException {
        ParseResult result = parser.parse(fixture("alipay_202406.csv"));

        assertThat(result.format()).isEqualTo(BillFormat.ALIPAY);
        assertThat(result.totalRows()).isEqualTo(7);
        assertThat(result.errors()).isEmpty();
        assertThat(result.rows()).hasSize(7);

        ParsedRow first = result.rows().get(0);
        assertThat(first.occurredAt()).isEqualTo(LocalDateTime.of(2024, 6, 2, 9, 10, 0));
        assertThat(first.direction()).isEqualTo("expense");
        assertThat(first.amountCents()).isEqualTo(3300L);
        assertThat(first.merchant()).isEqualTo("星巴克咖啡");
        assertThat(first.payMethod()).isEqualTo("余额宝");
        assertThat(first.externalId()).isEqualTo("2024060222001400000000000001");

        assertThat(result.rows().stream().filter(r -> "expense".equals(r.direction())).count()).isEqualTo(4);
        assertThat(result.rows().stream().filter(r -> "expense".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(23310L);
        assertThat(result.rows().stream().filter(r -> "income".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(12860L);
        assertThat(result.rows().stream().filter(r -> "neutral".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(100000L);
    }

    @Test
    void readsCsvInsideZip() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("wechat_202406.csv"));
            zos.write(fixture("wechat_202406.csv"));
            zos.closeEntry();
        }

        ParseResult result = parser.parse(out.toByteArray());
        assertThat(result.format()).isEqualTo(BillFormat.WECHAT);
        assertThat(result.rows()).hasSize(8);
    }

    @Test
    void parsesWechatXlsxBill() throws IOException {
        ParseResult result = parser.parse(fixture("wechat_202406.xlsx"));

        assertThat(result.format()).isEqualTo(BillFormat.WECHAT);
        assertThat(result.totalRows()).isEqualTo(8);
        assertThat(result.errors()).isEmpty();
        assertThat(result.rows()).hasSize(8);

        ParsedRow first = result.rows().get(0);
        assertThat(first.occurredAt()).isEqualTo(LocalDateTime.of(2024, 6, 3, 8, 12, 30));
        assertThat(first.amountCents()).isEqualTo(1800L);
        assertThat(first.merchant()).isEqualTo("瑞幸咖啡(中关村店)");
        assertThat(first.externalId()).isEqualTo("4200002201202406030000000001");
        // 含逗号的商品名经「表格 → CSV 文本 → 行解析」后仍正确
        assertThat(result.rows().get(1).product()).isEqualTo("黄焖鸡套餐,含配送费");
        // 与 CSV 版本口径一致
        assertThat(result.rows().stream().filter(r -> "expense".equals(r.direction())).mapToLong(ParsedRow::amountCents).sum())
                .isEqualTo(89030L);
    }

    @Test
    void readsXlsxInsideZip() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("wechat_202406.xlsx"));
            zos.write(fixture("wechat_202406.xlsx"));
            zos.closeEntry();
        }

        ParseResult result = parser.parse(out.toByteArray());
        assertThat(result.format()).isEqualTo(BillFormat.WECHAT);
        assertThat(result.rows()).hasSize(8);
    }

    @Test
    void parsesXlsxWithNumericAmountCell() throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("账单");
            sheet.createRow(0).createCell(0).setCellValue("微信支付账单明细");
            String[] headers = {"交易时间", "交易类型", "交易对方", "商品", "收/支", "金额(元)", "支付方式", "当前状态", "交易单号", "商户单号", "备注"};
            Row head = sheet.createRow(1);
            for (int i = 0; i < headers.length; i++) {
                head.createCell(i).setCellValue(headers[i]);
            }
            Row data = sheet.createRow(2);
            data.createCell(0).setCellValue("2024-06-01 12:00:00");
            data.createCell(1).setCellValue("商户消费");
            data.createCell(2).setCellValue("测试商户");
            data.createCell(3).setCellValue("测试商品");
            data.createCell(4).setCellValue("支出");
            data.createCell(5).setCellValue(12.5); // 数值型金额单元格
            data.createCell(6).setCellValue("零钱");
            data.createCell(7).setCellValue("支付成功");
            data.createCell(8).setCellValue("XLSX-NUM-1");
            data.createCell(9).setCellValue("");
            data.createCell(10).setCellValue("/");
            wb.write(out);

            ParseResult result = parser.parse(out.toByteArray());

            assertThat(result.format()).isEqualTo(BillFormat.WECHAT);
            assertThat(result.totalRows()).isEqualTo(1);
            assertThat(result.rows()).hasSize(1);
            assertThat(result.rows().get(0).amountCents()).isEqualTo(1250L);
            assertThat(result.rows().get(0).merchant()).isEqualTo("测试商户");
        }
    }

    @Test
    void rejectsUnknownSource() {
        byte[] data = "name,age\nfoo,1\n".getBytes(StandardCharsets.UTF_8);
        BillParseException ex = catchThrowableOfType(() -> parser.parse(data), BillParseException.class);
        assertThat(ex).isNotNull();
        assertThat(ex.code()).isEqualTo("UNKNOWN_SOURCE");
        assertThat(ex.getMessage()).contains("无法识别账单来源");
    }

    @Test
    void keepsGoodRowsWhenOneRowIsBroken() throws IOException {
        String csv = new String(fixture("wechat_202406.csv"), StandardCharsets.UTF_8)
                + "not-a-date,商户消费,某商户,商品,支出,¥10.00,零钱,支付成功,X1,X2,\n";

        ParseResult result = parser.parse(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(result.totalRows()).isEqualTo(9);
        assertThat(result.rows()).hasSize(8);
        assertThat(result.errors()).hasSize(1);
        assertThat(result.errors().get(0).message()).contains("交易时间");
        // 12 行前导说明 + 1 行表头 + 8 行数据之后，坏行位于第 22 行
        assertThat(result.errors().get(0).lineNo()).isEqualTo(22);
    }
}
