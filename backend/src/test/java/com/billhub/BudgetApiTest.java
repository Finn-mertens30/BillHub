package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * W3b 月度预算：总预算与一级支出分类预算，已用金额复用月度报表的净额口径（子分类并入、退款冲减）。
 */
@SpringBootTest
@AutoConfigureMockMvc
class BudgetApiTest {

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
        jdbcTemplate.execute("DELETE FROM budgets");
        jdbcTemplate.execute("DELETE FROM subscriptions");
        jdbcTemplate.execute("UPDATE transactions SET related_tx_id = NULL");
        jdbcTemplate.execute("DELETE FROM transactions");
        jdbcTemplate.execute("DELETE FROM import_batches");
        jdbcTemplate.execute("DELETE FROM accounts");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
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

    private long categoryId(String name) throws Exception {
        JsonNode cats = json(mockMvc.perform(get("/api/categories").header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andReturn());
        for (JsonNode c : cats) {
            if (name.equals(c.get("name").asText())) {
                return c.get("id").asLong();
            }
        }
        throw new AssertionError("分类不存在: " + name);
    }

    private JsonNode getBudget(String... query) throws Exception {
        MockHttpServletRequestBuilder req = get("/api/budgets").header(AUTH, BEARER);
        for (int i = 0; i + 1 < query.length; i += 2) {
            req.param(query[i], query[i + 1]);
        }
        return json(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode putBudget(Map<String, Object> body) throws Exception {
        MvcResult res = mockMvc.perform(put("/api/budgets")
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn();
        return json(res);
    }

    private void expectPutError(Map<String, Object> body, int httpStatus, String code) throws Exception {
        mockMvc.perform(put("/api/budgets")
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static Map<String, Object> item(long categoryId, long amountCents) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("categoryId", categoryId);
        m.put("amountCents", amountCents);
        return m;
    }

    @Test
    void budgetsUseReportNetAmountsAndFlagOverBudget() throws Exception {
        importFixture("wechat_202406.csv");
        importFixture("alipay_202406.csv");
        long diningId = categoryId("餐饮");
        long shoppingId = categoryId("购物");
        long dailyId = categoryId("日用百货");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("month", "2024-06");
        body.put("totalAmountCents", 100000L);
        body.put("categories", List.of(
                item(diningId, 10000),
                item(shoppingId, 30000),
                item(dailyId, 12000)));
        JsonNode res = putBudget(body);

        assertThat(res.get("month").asText()).isEqualTo("2024-06");
        JsonNode total = res.get("total");
        assertThat(total.get("categoryId").isNull()).isTrue();
        assertThat(total.get("name").asText()).isEqualTo("总预算");
        assertThat(total.get("budgetCents").asLong()).isEqualTo(100000L);
        assertThat(total.get("spentCents").asLong()).isEqualTo(69580L);
        assertThat(total.get("remainingCents").asLong()).isEqualTo(30420L);
        assertThat(total.get("percent").asDouble()).isEqualTo(69.58);
        assertThat(total.get("over").asBoolean()).isFalse();

        // 使用率降序：购物 133% > 餐饮 83.50% > 日用百货 83.33%
        JsonNode cats = res.get("categories");
        assertThat(cats.size()).isEqualTo(3);

        JsonNode shopping = cats.get(0);
        assertThat(shopping.get("name").asText()).isEqualTo("购物");
        assertThat(shopping.get("budgetCents").asLong()).isEqualTo(30000L);
        assertThat(shopping.get("spentCents").asLong()).isEqualTo(39900L);
        assertThat(shopping.get("remainingCents").asLong()).isEqualTo(-9900L);
        assertThat(shopping.get("percent").asDouble()).isEqualTo(133.00);
        assertThat(shopping.get("over").asBoolean()).isTrue();

        // 餐饮：咖啡茶饮 51.00 + 外卖 32.50（子分类并入一级）
        JsonNode dining = cats.get(1);
        assertThat(dining.get("name").asText()).isEqualTo("餐饮");
        assertThat(dining.get("spentCents").asLong()).isEqualTo(8350L);
        assertThat(dining.get("percent").asDouble()).isEqualTo(83.50);
        assertThat(dining.get("remainingCents").asLong()).isEqualTo(1650L);
        assertThat(dining.get("over").asBoolean()).isFalse();

        // 日用百货：128.60 − 28.60 退款 = 100.00（复用报表净额口径）
        JsonNode daily = cats.get(2);
        assertThat(daily.get("name").asText()).isEqualTo("日用百货");
        assertThat(daily.get("spentCents").asLong()).isEqualTo(10000L);
        assertThat(daily.get("percent").asDouble()).isEqualTo(83.33);
        assertThat(daily.get("over").asBoolean()).isFalse();

        // GET 结果一致；不传 month 默认取最新交易所在月
        JsonNode got = getBudget("month", "2024-06");
        assertThat(got.get("total").get("spentCents").asLong()).isEqualTo(69580L);
        assertThat(got.get("categories").size()).isEqualTo(3);
        assertThat(got.get("categories").get(0).get("over").asBoolean()).isTrue();
        assertThat(getBudget().get("month").asText()).isEqualTo("2024-06");
    }

    @Test
    void putReplacesMonthBudgetsAndMonthsAreIndependent() throws Exception {
        importFixture("wechat_202406.csv");
        importFixture("alipay_202406.csv");
        long diningId = categoryId("餐饮");
        long shoppingId = categoryId("购物");

        Map<String, Object> first = new LinkedHashMap<>();
        first.put("month", "2024-06");
        first.put("totalAmountCents", 100000L);
        first.put("categories", List.of(item(diningId, 10000), item(shoppingId, 30000)));
        putBudget(first);

        // 整体替换：去掉总预算，只保留餐饮 200.00
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("month", "2024-06");
        second.put("categories", List.of(item(diningId, 20000)));
        JsonNode replaced = putBudget(second);

        JsonNode total = replaced.get("total");
        assertThat(total.get("budgetCents").isNull()).isTrue();
        assertThat(total.get("remainingCents").isNull()).isTrue();
        assertThat(total.get("percent").isNull()).isTrue();
        assertThat(total.get("over").asBoolean()).isFalse();
        assertThat(total.get("spentCents").asLong()).isEqualTo(69580L);
        assertThat(replaced.get("categories").size()).isEqualTo(1);
        JsonNode dining = replaced.get("categories").get(0);
        assertThat(dining.get("budgetCents").asLong()).isEqualTo(20000L);
        assertThat(dining.get("spentCents").asLong()).isEqualTo(8350L);
        assertThat(dining.get("remainingCents").asLong()).isEqualTo(11650L);
        assertThat(dining.get("percent").asDouble()).isEqualTo(41.75);

        // 另一月份互不影响：2024-07 无交易，已用为 0
        Map<String, Object> julyBody = new LinkedHashMap<>();
        julyBody.put("month", "2024-07");
        julyBody.put("totalAmountCents", 50000L);
        julyBody.put("categories", List.of());
        JsonNode july = putBudget(julyBody);
        assertThat(july.get("total").get("spentCents").asLong()).isZero();
        assertThat(july.get("total").get("remainingCents").asLong()).isEqualTo(50000L);
        assertThat(july.get("total").get("percent").asDouble()).isZero();
        assertThat(july.get("categories").size()).isZero();

        assertThat(getBudget("month", "2024-06").get("categories").get(0).get("budgetCents").asLong()).isEqualTo(20000L);
        assertThat(getBudget("month", "2024-07").get("total").get("budgetCents").asLong()).isEqualTo(50000L);
    }

    @Test
    void rejectsInvalidBudgetRequests() throws Exception {
        long diningId = categoryId("餐饮");
        long takeoutId = categoryId("外卖");
        long salaryId = categoryId("工资");

        // month 缺失 / 格式错误
        Map<String, Object> noMonth = new LinkedHashMap<>();
        noMonth.put("totalAmountCents", 100000L);
        expectPutError(noMonth, 400, "BAD_MONTH");
        expectPutError(body("2024-6", null, List.of()), 400, "BAD_MONTH");

        // 二级分类、收入分类、不存在的分类
        expectPutError(body("2024-06", null, List.of(item(takeoutId, 1000))), 400, "BUDGET_CATEGORY_INVALID");
        expectPutError(body("2024-06", null, List.of(item(salaryId, 1000))), 400, "BUDGET_CATEGORY_INVALID");
        expectPutError(body("2024-06", null, List.of(item(999999L, 1000))), 404, "CATEGORY_NOT_FOUND");

        // 金额非法
        expectPutError(body("2024-06", null, List.of(item(diningId, 0))), 400, "INVALID_PARAM");
        expectPutError(body("2024-06", null, List.of(item(diningId, -5))), 400, "INVALID_PARAM");
        expectPutError(body("2024-06", null, List.of(item(diningId, 1_000_000_001L))), 400, "INVALID_PARAM");
        expectPutError(body("2024-06", 0L, List.of()), 400, "INVALID_PARAM");
        expectPutError(body("2024-06", null, List.of(item(diningId, 1000), item(diningId, 2000))), 400, "INVALID_PARAM");

        // 校验失败不落库
        JsonNode after = getBudget("month", "2024-06");
        assertThat(after.get("total").get("budgetCents").isNull()).isTrue();
        assertThat(after.get("categories").size()).isZero();
    }

    @Test
    void emptyDataWorksAndBudgetBlocksCategoryDelete() throws Exception {
        JsonNode empty = getBudget();
        assertThat(empty.get("month").asText()).matches("\\d{4}-\\d{2}");
        assertThat(empty.get("total").get("budgetCents").isNull()).isTrue();
        assertThat(empty.get("total").get("spentCents").asLong()).isZero();
        assertThat(empty.get("categories").size()).isZero();

        // 新建一个没被规则 / 交易引用的分类并设预算
        MvcResult created = mockMvc.perform(post("/api/categories")
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"宠物\",\"kind\":\"expense\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long petId = json(created).get("id").asLong();
        putBudget(body("2024-06", null, List.of(item(petId, 5000))));

        mockMvc.perform(delete("/api/categories/" + petId).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"))
                .andExpect(jsonPath("$.message").value(containsString("预算")));

        // 移除预算后即可删除分类
        putBudget(body("2024-06", null, List.of()));
        mockMvc.perform(delete("/api/categories/" + petId).header(AUTH, BEARER))
                .andExpect(status().isNoContent());
    }

    private static Map<String, Object> body(String month, Long totalAmountCents, List<Map<String, Object>> categories) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", month);
        if (totalAmountCents != null) {
            m.put("totalAmountCents", totalAmountCents);
        }
        m.put("categories", categories);
        return m;
    }
}
