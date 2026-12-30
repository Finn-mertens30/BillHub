package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
 * 多用户隔离：两个用户各自的交易、导入、分类、规则、订阅、预算、报表互相不可见；
 * 访问别人的资源返回 404；同一文件两个用户都可以导入。
 */
@SpringBootTest
@AutoConfigureMockMvc
class MultiUserApiTest {

    private static final String AUTH = "Authorization";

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
        Long adminId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE LOWER(username) = 'admin'", Long.class);
        jdbcTemplate.execute("UPDATE transactions SET related_tx_id = NULL");
        jdbcTemplate.execute("DELETE FROM transactions");
        jdbcTemplate.execute("DELETE FROM import_batches");
        jdbcTemplate.execute("DELETE FROM accounts");
        jdbcTemplate.execute("DELETE FROM subscriptions");
        jdbcTemplate.execute("DELETE FROM budgets");
        jdbcTemplate.update("DELETE FROM category_rules WHERE user_id <> ?", adminId);
        // 分类有 parent_id 自引用外键：先删子分类，再删一级分类
        jdbcTemplate.update("DELETE FROM categories WHERE user_id <> ? AND parent_id IS NOT NULL", adminId);
        jdbcTemplate.update("DELETE FROM categories WHERE user_id <> ?", adminId);
        jdbcTemplate.execute("DELETE FROM user_sessions");
        jdbcTemplate.update("DELETE FROM users WHERE id <> ?", adminId);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String register(String username) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"secret123\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return json(res).get("token").asText();
    }

    private JsonNode getJson(String token, String path, String... query) throws Exception {
        MockHttpServletRequestBuilder req = get(path).header(AUTH, bearer(token));
        for (int i = 0; i + 1 < query.length; i += 2) {
            req.param(query[i], query[i + 1]);
        }
        return json(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode postJson(String token, String path, String body, int expectedStatus) throws Exception {
        return json(mockMvc.perform(post(path).header(AUTH, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    private JsonNode patchJson(String token, String path, String body, int expectedStatus) throws Exception {
        return json(mockMvc.perform(patch(path).header(AUTH, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    private JsonNode putJson(String token, String path, String body) throws Exception {
        return json(mockMvc.perform(put(path).header(AUTH, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode importFixture(String token, String name, int expectedStatus) throws Exception {
        byte[] bytes;
        try (var in = getClass().getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture: " + name);
            }
            bytes = in.readAllBytes();
        }
        MockMultipartFile file = new MockMultipartFile("file", name, "text/csv", bytes);
        return json(mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, bearer(token)))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    private long categoryId(String token, String name) throws Exception {
        for (JsonNode c : getJson(token, "/api/categories")) {
            if (name.equals(c.get("name").asText())) {
                return c.get("id").asLong();
            }
        }
        throw new AssertionError("分类不存在: " + name);
    }

    @Test
    void twoUsersOnlySeeTheirOwnBills() throws Exception {
        String alice = register("alice");
        String bob = register("bob");

        assertThat(importFixture(alice, "wechat_202406.csv", 201).get("insertedRows").asInt()).isEqualTo(8);
        assertThat(importFixture(alice, "alipay_202406.csv", 201).get("insertedRows").asInt()).isEqualTo(7);
        assertThat(importFixture(alice, "wechat_subscriptions.csv", 201).get("insertedRows").asInt()).isEqualTo(21);

        // alice 看到自己的全部数据
        assertThat(getJson(alice, "/api/transactions", "limit", "100").get("items").size()).isEqualTo(36);
        assertThat(getJson(alice, "/api/imports").size()).isEqualTo(3);
        assertThat(getJson(alice, "/api/accounts").size()).isEqualTo(2);
        JsonNode aliceReport = getJson(alice, "/api/reports/monthly", "month", "2024-06");
        assertThat(aliceReport.get("summary").get("expenseNetCents").asLong()).isEqualTo(69580L);
        assertThat(aliceReport.get("summary").get("incomeCents").asLong()).isEqualTo(30000L);
        assertThat(getJson(alice, "/api/subscriptions").get("items").size()).isEqualTo(5);

        // bob 什么都看不到
        assertThat(getJson(bob, "/api/transactions").get("items").size()).isZero();
        assertThat(getJson(bob, "/api/imports").size()).isZero();
        assertThat(getJson(bob, "/api/accounts").size()).isZero();
        JsonNode bobReport = getJson(bob, "/api/reports/monthly", "month", "2024-06");
        assertThat(bobReport.get("summary").get("expenseNetCents").asLong()).isZero();
        assertThat(bobReport.get("summary").get("incomeCents").asLong()).isZero();
        assertThat(bobReport.get("expenseCategories").size()).isZero();
        assertThat(getJson(bob, "/api/subscriptions").get("items").size()).isZero();
        JsonNode bobBudget = getJson(bob, "/api/budgets", "month", "2024-06");
        assertThat(bobBudget.get("total").get("spentCents").asLong()).isZero();
        assertThat(bobBudget.get("total").get("budgetCents").isNull()).isTrue();
        assertThat(bobBudget.get("categories").size()).isZero();
        // bob 的默认月份是自己的数据（没有交易 → 当前月），不受 alice 的 2024-06 影响
        assertThat(getJson(bob, "/api/transactions", "month", "2024-06").get("items").size()).isZero();

        // 预算也隔离：alice 设了预算，bob 那边还是空的
        long shopping = categoryId(alice, "购物");
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("month", "2024-06");
        budget.put("totalAmountCents", 80000L);
        budget.put("categories", List.of(Map.of("categoryId", shopping, "amountCents", 30000)));
        JsonNode saved = putJson(alice, "/api/budgets", objectMapper.writeValueAsString(budget));
        assertThat(saved.get("total").get("spentCents").asLong()).isEqualTo(69580L);
        assertThat(saved.get("total").get("over").asBoolean()).isFalse();
        assertThat(saved.get("categories").get(0).get("over").asBoolean()).isTrue();
        assertThat(getJson(bob, "/api/budgets", "month", "2024-06").get("total").get("budgetCents").isNull()).isTrue();

        // 订阅确认状态也是各自独立的
        long aliceSubId = getJson(alice, "/api/subscriptions").get("items").get(0).get("id").asLong();
        patchJson(alice, "/api/subscriptions/" + aliceSubId, "{\"status\":\"active\"}", 200);
        assertThat(getJson(bob, "/api/subscriptions").get("summary").get("activeCount").asInt()).isZero();
    }

    @Test
    void userCannotTouchAnotherUsersResources() throws Exception {
        String alice = register("alice");
        String bob = register("bob");

        importFixture(alice, "wechat_202406.csv", 201);
        long aliceTxId = getJson(alice, "/api/transactions").get("items").get(0).get("id").asLong();

        // bob 改 / 学规则 alice 的交易 → 404
        patchJson(bob, "/api/transactions/" + aliceTxId, "{\"note\":\"hacked\"}", 404);
        postJson(bob, "/api/transactions/" + aliceTxId + "/learn-rule", "{}", 404);

        // 分类：alice 建的「宠物」bob 看不到也改不了；bob 可以建自己的同名分类
        long alicePet = postJson(alice, "/api/categories", "{\"name\":\"宠物\",\"kind\":\"expense\"}", 201)
                .get("id").asLong();
        assertThat(getJson(bob, "/api/categories").findValuesAsText("name")).doesNotContain("宠物");
        patchJson(bob, "/api/categories/" + alicePet, "{\"name\":\"改名\"}", 404);
        mockMvc.perform(delete("/api/categories/" + alicePet).header(AUTH, bearer(bob)))
                .andExpect(status().isNotFound());
        assertThat(postJson(bob, "/api/categories", "{\"name\":\"宠物\",\"kind\":\"expense\"}", 201)
                .get("name").asText()).isEqualTo("宠物");

        // 规则：bob 不能用 alice 的分类建规则；看不到 alice 的规则（bob 仍是 128 条种子）
        postJson(bob, "/api/rules", "{\"keyword\":\"测试关键词\",\"categoryId\":" + alicePet + "}", 404);
        postJson(alice, "/api/rules", "{\"keyword\":\"测试关键词\",\"categoryId\":" + alicePet + "}", 201);
        assertThat(getJson(bob, "/api/rules").findValuesAsText("keyword")).doesNotContain("测试关键词");

        // 订阅：bob 改不了 alice 的订阅
        importFixture(alice, "wechat_subscriptions.csv", 201);
        long aliceSubId = getJson(alice, "/api/subscriptions").get("items").get(0).get("id").asLong();
        patchJson(bob, "/api/subscriptions/" + aliceSubId, "{\"status\":\"active\"}", 404);

        // 预算：bob 不能用 alice 的分类设预算
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("month", "2024-06");
        budget.put("categories", List.of(Map.of("categoryId", alicePet, "amountCents", 1000)));
        mockMvc.perform(put("/api/budgets").header(AUTH, bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(budget)))
                .andExpect(status().isNotFound());
    }

    @Test
    void sameFileCanBeImportedIndependentlyByEachUser() throws Exception {
        String alice = register("alice");
        String bob = register("bob");

        assertThat(importFixture(alice, "wechat_202406.csv", 201).get("insertedRows").asInt()).isEqualTo(8);
        // 同一个文件，bob 也能导入（判重按用户）
        assertThat(importFixture(bob, "wechat_202406.csv", 201).get("insertedRows").asInt()).isEqualTo(8);
        // alice 再导一次 → 自己的重复
        JsonNode again = importFixture(alice, "wechat_202406.csv", 409);
        assertThat(again.get("code").asText()).isEqualTo("ALREADY_IMPORTED");
        assertThat(getJson(alice, "/api/transactions").get("items").size()).isEqualTo(8);
        assertThat(getJson(bob, "/api/transactions").get("items").size()).isEqualTo(8);
    }
}
