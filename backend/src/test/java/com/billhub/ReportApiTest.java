package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * W3 报表：月度汇总与分类占比、月度趋势（按 W2.5 口径：退款冲减按原支出的月份与分类归属）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTest {

    private static final String AUTH = "Authorization";
    private static final String BEARER = "Bearer test-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanBefore() {
        cleanup();
    }

    @AfterEach
    void cleanAfter() {
        cleanup();
    }

    private void cleanup() {
        jdbcTemplate.execute("UPDATE transactions SET related_tx_id = NULL");
        jdbcTemplate.execute("DELETE FROM transactions");
        jdbcTemplate.execute("DELETE FROM import_batches");
        jdbcTemplate.execute("DELETE FROM accounts");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode getJson(String path, String... query) throws Exception {
        MockHttpServletRequestBuilder req = get(path).header(AUTH, BEARER);
        for (int i = 0; i + 1 < query.length; i += 2) {
            req.param(query[i], query[i + 1]);
        }
        return json(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private void importFixture(String name) throws Exception {
        byte[] bytes;
        try (var in = getClass().getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture: " + name);
            }
            bytes = in.readAllBytes();
        }
        MockMultipartFile file = new MockMultipartFile("file", name, "text/csv", bytes);
        mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated());
    }

    @Test
    void monthlyReportAppliesNetRulesAndBuildsTwoLevelShares() throws Exception {
        importFixture("wechat_202406.csv");
        importFixture("alipay_202406.csv");

        JsonNode report = getJson("/api/reports/monthly", "month", "2024-06");
        assertThat(report.get("month").asText()).isEqualTo("2024-06");

        // 口径：全额退款支出不计毛额；28.60 退款冲减原支出；退款入账不计收入；transfer/neutral 不计
        JsonNode summary = report.get("summary");
        assertThat(summary.get("expenseGrossCents").asLong()).isEqualTo(72440L);
        assertThat(summary.get("refundOffsetCents").asLong()).isEqualTo(2860L);
        assertThat(summary.get("expenseNetCents").asLong()).isEqualTo(69580L);
        assertThat(summary.get("incomeCents").asLong()).isEqualTo(30000L);
        assertThat(summary.get("balanceCents").asLong()).isEqualTo(-39580L);

        JsonNode expense = report.get("expenseCategories");
        assertThat(expense.size()).isEqualTo(6);
        List<String> names = new ArrayList<>();
        long sum = 0;
        for (JsonNode item : expense) {
            names.add(item.get("name").asText());
            sum += item.get("amountCents").asLong();
        }
        assertThat(names).containsExactly("购物", "日用百货", "餐饮", "通讯", "交通", "娱乐");
        assertThat(sum).isEqualTo(69580L);

        // 购物（一级）：网购 399.00 子项并入，子项同名
        JsonNode shopping = expense.get(0);
        assertThat(shopping.get("amountCents").asLong()).isEqualTo(39900L);
        assertThat(shopping.get("percent").asDouble()).isEqualTo(57.34);
        assertThat(shopping.get("children").size()).isEqualTo(1);
        assertThat(shopping.get("children").get(0).get("name").asText()).isEqualTo("网购");
        assertThat(shopping.get("children").get(0).get("amountCents").asLong()).isEqualTo(39900L);

        // 日用百货：128.60 − 28.60 退款 = 100.00（一级叶子，无子项）
        JsonNode daily = expense.get(1);
        assertThat(daily.get("name").asText()).isEqualTo("日用百货");
        assertThat(daily.get("amountCents").asLong()).isEqualTo(10000L);
        assertThat(daily.get("percent").asDouble()).isEqualTo(14.37);
        assertThat(daily.get("children").size()).isZero();

        // 餐饮（一级）：咖啡茶饮 51.00 + 外卖 32.50 = 83.50
        JsonNode dining = expense.get(2);
        assertThat(dining.get("name").asText()).isEqualTo("餐饮");
        assertThat(dining.get("amountCents").asLong()).isEqualTo(8350L);
        assertThat(dining.get("percent").asDouble()).isEqualTo(12.00);
        assertThat(dining.get("children").size()).isEqualTo(2);
        assertThat(dining.get("children").get(0).get("name").asText()).isEqualTo("咖啡茶饮");
        assertThat(dining.get("children").get(0).get("amountCents").asLong()).isEqualTo(5100L);
        assertThat(dining.get("children").get(0).get("percent").asDouble()).isEqualTo(7.33);
        assertThat(dining.get("children").get(1).get("name").asText()).isEqualTo("外卖");
        assertThat(dining.get("children").get(1).get("amountCents").asLong()).isEqualTo(3250L);
        assertThat(dining.get("children").get(1).get("percent").asDouble()).isEqualTo(4.67);

        // 收入：未分类（张三 200.00）+ 转账收入（李四 100.00）；退款入账 28.60 不计收入
        JsonNode income = report.get("incomeCategories");
        assertThat(income.size()).isEqualTo(2);
        assertThat(income.get(0).get("name").asText()).isEqualTo("未分类");
        assertThat(income.get(0).get("categoryId").isNull()).isTrue();
        assertThat(income.get(0).get("amountCents").asLong()).isEqualTo(20000L);
        assertThat(income.get(0).get("percent").asDouble()).isEqualTo(66.67);
        assertThat(income.get(1).get("name").asText()).isEqualTo("转账收入");
        assertThat(income.get(1).get("amountCents").asLong()).isEqualTo(10000L);
        assertThat(income.get(1).get("percent").asDouble()).isEqualTo(33.33);

        // 不传 month 默认取最新一笔交易所在月
        assertThat(getJson("/api/reports/monthly").get("month").asText()).isEqualTo("2024-06");
    }

    @Test
    void trendIsZeroFilledAndDefaultsToLatestDataMonth() throws Exception {
        importFixture("wechat_202406.csv");
        importFixture("alipay_202406.csv");

        JsonNode months = getJson("/api/reports/trend", "months", "3", "endMonth", "2024-06").get("months");
        assertThat(months.size()).isEqualTo(3);
        assertThat(months.get(0).get("month").asText()).isEqualTo("2024-04");
        assertThat(months.get(1).get("month").asText()).isEqualTo("2024-05");
        for (int i = 0; i < 2; i++) {
            for (String field : List.of("expenseGrossCents", "refundOffsetCents", "expenseNetCents", "incomeCents", "balanceCents")) {
                assertThat(months.get(i).get(field).asLong()).as("month %d %s", i, field).isZero();
            }
        }
        JsonNode june = months.get(2);
        assertThat(june.get("month").asText()).isEqualTo("2024-06");
        assertThat(june.get("expenseGrossCents").asLong()).isEqualTo(72440L);
        assertThat(june.get("refundOffsetCents").asLong()).isEqualTo(2860L);
        assertThat(june.get("expenseNetCents").asLong()).isEqualTo(69580L);
        assertThat(june.get("incomeCents").asLong()).isEqualTo(30000L);
        assertThat(june.get("balanceCents").asLong()).isEqualTo(-39580L);

        // 不传 endMonth → 以最新一笔交易所在月（2024-06）为终点
        JsonNode defaults = getJson("/api/reports/trend", "months", "2").get("months");
        assertThat(defaults.size()).isEqualTo(2);
        assertThat(defaults.get(0).get("month").asText()).isEqualTo("2024-05");
        assertThat(defaults.get(1).get("month").asText()).isEqualTo("2024-06");
        assertThat(defaults.get(1).get("expenseNetCents").asLong()).isEqualTo(69580L);

        // months 默认 12：2023-07 ~ 2024-06
        JsonNode twelve = getJson("/api/reports/trend", "endMonth", "2024-06").get("months");
        assertThat(twelve.size()).isEqualTo(12);
        assertThat(twelve.get(0).get("month").asText()).isEqualTo("2023-07");
        assertThat(twelve.get(11).get("month").asText()).isEqualTo("2024-06");
        // 前 11 个月全为 0
        for (int i = 0; i < 11; i++) {
            assertThat(twelve.get(i).get("expenseNetCents").asLong()).isZero();
            assertThat(twelve.get(i).get("incomeCents").asLong()).isZero();
        }
    }

    @Test
    void refundOffsetIsAttributedToOriginalExpenseMonthAndUncategorizedBucket() throws Exception {
        String alipayCsv = """
                支付宝交易明细查询
                账号：[demo@example.com]
                ---------------------------------交易记录明细列表------------------------------------
                交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
                2024-06-28 10:00:00,日用百货,盒马鲜生,,食材采购,支出,100.00,余额宝,交易成功,RX-1,,,
                2024-07-03 10:00:00,退款,盒马鲜生,,食材采购,收入,40.00,余额宝,退款成功,RX-2,,,
                2024-06-15 10:00:00,其他,未知商户,,神秘消费,支出,50.00,余额宝,交易成功,RX-3,,,
                """;
        MockMultipartFile file = new MockMultipartFile("file", "alipay_cross_month.csv", "text/csv",
                alipayCsv.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated());

        // 6 月：原支出 100 在 6 月，7 月才发生的 40 退款仍冲减 6 月 → 净 60；另有 50 元未分类支出
        JsonNode june = getJson("/api/reports/monthly", "month", "2024-06");
        assertThat(june.get("summary").get("expenseGrossCents").asLong()).isEqualTo(15000L);
        assertThat(june.get("summary").get("refundOffsetCents").asLong()).isEqualTo(4000L);
        assertThat(june.get("summary").get("expenseNetCents").asLong()).isEqualTo(11000L);
        assertThat(june.get("summary").get("incomeCents").asLong()).isZero();
        assertThat(june.get("summary").get("balanceCents").asLong()).isEqualTo(-11000L);

        JsonNode cats = june.get("expenseCategories");
        assertThat(cats.size()).isEqualTo(2);
        assertThat(cats.get(0).get("name").asText()).isEqualTo("日用百货");
        assertThat(cats.get(0).get("amountCents").asLong()).isEqualTo(6000L);
        assertThat(cats.get(0).get("percent").asDouble()).isEqualTo(54.55);
        assertThat(cats.get(1).get("name").asText()).isEqualTo("未分类");
        assertThat(cats.get(1).get("categoryId").isNull()).isTrue();
        assertThat(cats.get(1).get("amountCents").asLong()).isEqualTo(5000L);
        assertThat(cats.get(1).get("percent").asDouble()).isEqualTo(45.45);

        // 7 月：退款行既不进收入、也不在 7 月冲减
        JsonNode july = getJson("/api/reports/monthly", "month", "2024-07");
        assertThat(july.get("summary").get("expenseGrossCents").asLong()).isZero();
        assertThat(july.get("summary").get("refundOffsetCents").asLong()).isZero();
        assertThat(july.get("summary").get("incomeCents").asLong()).isZero();
        assertThat(july.get("expenseCategories").size()).isZero();
        assertThat(july.get("incomeCategories").size()).isZero();

        // 趋势同样把退款算回 6 月，7 月为零
        JsonNode months = getJson("/api/reports/trend", "months", "2", "endMonth", "2024-07").get("months");
        assertThat(months.get(0).get("month").asText()).isEqualTo("2024-06");
        assertThat(months.get(0).get("expenseGrossCents").asLong()).isEqualTo(15000L);
        assertThat(months.get(0).get("refundOffsetCents").asLong()).isEqualTo(4000L);
        assertThat(months.get(0).get("expenseNetCents").asLong()).isEqualTo(11000L);
        assertThat(months.get(1).get("month").asText()).isEqualTo("2024-07");
        assertThat(months.get(1).get("expenseNetCents").asLong()).isZero();
        assertThat(months.get(1).get("incomeCents").asLong()).isZero();
    }

    @Test
    void reportRejectsInvalidParamsAndWorksOnEmptyData() throws Exception {
        // 空库：默认月份为当前月，汇总为 0、分类为空
        JsonNode empty = getJson("/api/reports/monthly");
        assertThat(empty.get("month").asText()).matches("\\d{4}-\\d{2}");
        assertThat(empty.get("summary").get("expenseNetCents").asLong()).isZero();
        assertThat(empty.get("summary").get("incomeCents").asLong()).isZero();
        assertThat(empty.get("expenseCategories").size()).isZero();
        assertThat(empty.get("incomeCategories").size()).isZero();

        JsonNode emptyTrend = getJson("/api/reports/trend", "months", "2").get("months");
        assertThat(emptyTrend.size()).isEqualTo(2);
        assertThat(emptyTrend.get(0).get("month").asText()).matches("\\d{4}-\\d{2}");
        assertThat(emptyTrend.get(1).get("expenseNetCents").asLong()).isZero();

        mockMvc.perform(get("/api/reports/monthly").param("month", "2024-13").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_MONTH"));
        mockMvc.perform(get("/api/reports/monthly").param("month", "2024-6").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_MONTH"));
        mockMvc.perform(get("/api/reports/trend").param("months", "0").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(get("/api/reports/trend").param("months", "37").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(get("/api/reports/trend").param("endMonth", "bad").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_MONTH"));
    }
}
