package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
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

@SpringBootTest
@AutoConfigureMockMvc
class CategoryRuleApiTest {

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
        jdbcTemplate.execute("DELETE FROM category_rules WHERE origin = 'user'");
        jdbcTemplate.execute("DELETE FROM categories WHERE name LIKE '测试%'");
    }

    // ---------- helpers ----------

    private byte[] fixture(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture: " + name);
            }
            return in.readAllBytes();
        }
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

    private JsonNode postJson(String path, String body, int expectedStatus) throws Exception {
        MvcResult res = mockMvc.perform(post(path).header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus)).andReturn();
        return json(res);
    }

    private JsonNode patchJson(String path, String body) throws Exception {
        return json(mockMvc.perform(patch(path).header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn());
    }

    private void deleteOk(String path) throws Exception {
        mockMvc.perform(delete(path).header(AUTH, BEARER)).andExpect(status().isNoContent());
    }

    private Map<String, JsonNode> categoriesByName() throws Exception {
        Map<String, JsonNode> map = new HashMap<>();
        for (JsonNode c : getJson("/api/categories")) {
            map.put(c.get("name").asText(), c);
        }
        return map;
    }

    private long categoryId(String name) throws Exception {
        JsonNode found = categoriesByName().get(name);
        assertThat(found).as("分类「" + name + "」应存在").isNotNull();
        return found.get("id").asLong();
    }

    private void importWechat() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "wechat_202406.csv", "text/csv", fixture("wechat_202406.csv"));
        mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated());
    }

    private void importAlipay() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "alipay_202406.csv", "text/csv", fixture("alipay_202406.csv"));
        mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated());
    }

    // ---------- tests ----------

    @Test
    void seedsAreAvailableOnStartup() throws Exception {
        Map<String, JsonNode> cats = categoriesByName();
        assertThat(cats.keySet()).contains("餐饮", "外卖", "咖啡茶饮", "网购", "数码", "工资", "转账收入", "退款");
        assertThat(cats).hasSize(23);
        assertThat(cats.get("外卖").get("kind").asText()).isEqualTo("expense");
        assertThat(cats.get("外卖").get("parentId").asLong()).isEqualTo(cats.get("餐饮").get("id").asLong());
        assertThat(cats.get("餐饮").get("parentId").isNull()).isTrue();
        assertThat(cats.get("工资").get("kind").asText()).isEqualTo("income");

        JsonNode rules = getJson("/api/rules");
        assertThat(rules.size()).isGreaterThanOrEqualTo(120);
        JsonNode first = rules.get(0);
        assertThat(first.get("priority").asInt()).isEqualTo(100);
        assertThat(first.get("origin").asText()).isEqualTo("seed");
        assertThat(first.get("field").asText()).isEqualTo("any");
        assertThat(first.get("categoryName").asText()).isNotBlank();
        // 「红包」在支出侧（人情往来）和收入侧（转账收入）各有一条
        long hongbaoToRenqing = 0;
        long hongbaoToTransfer = 0;
        for (JsonNode r : rules) {
            if ("红包".equals(r.get("keyword").asText())) {
                if ("人情往来".equals(r.get("categoryName").asText())) {
                    hongbaoToRenqing++;
                }
                if ("转账收入".equals(r.get("categoryName").asText())) {
                    hongbaoToTransfer++;
                }
            }
        }
        assertThat(hongbaoToRenqing).isEqualTo(1);
        assertThat(hongbaoToTransfer).isEqualTo(1);
    }

    @Test
    void importAutoClassifiesByRules() throws Exception {
        long coffeeId = categoryId("咖啡茶饮");
        long takeoutId = categoryId("外卖");
        long shoppingId = categoryId("网购");

        // 预览就带有预测分类
        MockMultipartFile previewFile = new MockMultipartFile("file", "wechat_202406.csv", "text/csv", fixture("wechat_202406.csv"));
        JsonNode preview = json(mockMvc.perform(multipart("/api/imports/preview").file(previewFile).header(AUTH, BEARER))
                .andExpect(status().isOk()).andReturn());
        assertThat(preview.get("sample").get(0).get("categoryId").asLong()).isEqualTo(coffeeId);
        assertThat(preview.get("sample").get(1).get("categoryId").asLong()).isEqualTo(takeoutId);
        assertThat(preview.get("sample").get(2).get("categoryId").isNull()).isTrue();
        assertThat(preview.get("sample").get(3).get("categoryId").asLong()).isEqualTo(shoppingId);

        MockMultipartFile file = new MockMultipartFile("file", "wechat_202406.csv", "text/csv", fixture("wechat_202406.csv"));
        JsonNode result = json(mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated()).andReturn());
        assertThat(result.get("insertedRows").asInt()).isEqualTo(8);
        // 8 行里：1 行未命中（张三）、1 行不计收支，其余 6 行被规则分类
        assertThat(result.get("categorizedRows").asInt()).isEqualTo(6);

        // 各笔按规则命中
        JsonNode luckin = getJson("/api/transactions", "q", "瑞幸").get("items").get(0);
        assertThat(luckin.get("categoryName").asText()).isEqualTo("咖啡茶饮");
        assertThat(luckin.get("categoryLocked").asBoolean()).isFalse();

        JsonNode jd = getJson("/api/transactions", "q", "京东").get("items");
        assertThat(jd.size()).isEqualTo(2);
        for (JsonNode item : jd) {
            assertThat(item.get("categoryName").asText()).isEqualTo("网购");
        }

        assertThat(getJson("/api/transactions", "q", "网易云音乐").get("items").get(0).get("categoryName").asText())
                .isEqualTo("娱乐");
        assertThat(getJson("/api/transactions", "q", "滴滴").get("items").get(0).get("categoryName").asText())
                .isEqualTo("打车");

        // 中性交易与未命中交易不分类
        JsonNode neutral = getJson("/api/transactions", "direction", "neutral").get("items");
        assertThat(neutral.size()).isEqualTo(1);
        assertThat(neutral.get(0).get("categoryId").isNull()).isTrue();

        JsonNode zhang = getJson("/api/transactions", "q", "张三").get("items");
        assertThat(zhang.size()).isEqualTo(1);
        assertThat(zhang.get(0).get("categoryId").isNull()).isTrue();
        assertThat(zhang.get(0).get("categoryName").isNull()).isTrue();

        // 按分类过滤
        assertThat(getJson("/api/transactions", "categoryId", String.valueOf(shoppingId), "limit", "100").get("items").size())
                .isEqualTo(2);
    }

    @Test
    void alipayRefundIncomeClassifiedAsRefundByStatus() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "alipay_202406.csv", "text/csv", fixture("alipay_202406.csv"));
        JsonNode result = json(mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated()).andReturn());
        // 7 行：6 行被分类（含靠「交易状态=退款成功」命中的退款），1 行不计收支
        assertThat(result.get("categorizedRows").asInt()).isEqualTo(6);

        // 退款是收入方向，只能命中收入类分类「退款」
        JsonNode refund = getJson("/api/transactions", "direction", "income", "q", "盒马").get("items");
        assertThat(refund.size()).isEqualTo(1);
        assertThat(refund.get(0).get("categoryName").asText()).isEqualTo("退款");

        // 同一关键词「盒马」在支出侧命中的是「日用百货」
        JsonNode buy = getJson("/api/transactions", "direction", "expense", "q", "盒马").get("items");
        assertThat(buy.size()).isEqualTo(1);
        assertThat(buy.get(0).get("categoryName").asText()).isEqualTo("日用百货");

        // 显式 field=status 的规则可用（关键词只在状态里出现）
        long otherIncomeId = categoryId("其他收入");
        postJson("/api/rules", "{\"keyword\":\"退款成功\",\"field\":\"status\",\"categoryId\":" + otherIncomeId + "}", 201);
        assertThat(getJson("/api/transactions", "direction", "income", "q", "盒马").get("items").get(0).get("categoryName").asText())
                .isEqualTo("其他收入");
    }

    @Test
    void patchLocksCategoryAndUnlockRecomputes() throws Exception {
        importWechat();
        long digitalId = categoryId("数码");
        long shoppingId = categoryId("网购");

        JsonNode jdItems = getJson("/api/transactions", "q", "京东").get("items");
        // 倒序：第一条是 06-28 的，第二条是 06-10 的「机械键盘」
        long txId = jdItems.get(1).get("id").asLong();
        assertThat(jdItems.get(1).get("categoryName").asText()).isEqualTo("网购");

        // 手动改成「数码」→ 被锁定
        JsonNode patched = patchJson("/api/transactions/" + txId, "{\"categoryId\":" + digitalId + ",\"note\":\"生日礼物\",\"kind\":\"refund\"}");
        assertThat(patched.get("categoryName").asText()).isEqualTo("数码");
        assertThat(patched.get("categoryLocked").asBoolean()).isTrue();
        assertThat(patched.get("note").asText()).isEqualTo("生日礼物");
        assertThat(patched.get("kind").asText()).isEqualTo("refund");

        // 新建规则触发重算：已锁定的交易不受影响，另一笔京东仍是网购
        long petId = postJson("/api/categories", "{\"name\":\"测试-宠物\",\"kind\":\"expense\"}", 201).get("id").asLong();
        postJson("/api/rules", "{\"keyword\":\"京东\",\"categoryId\":" + petId + "}", 201);
        JsonNode afterRule = getJson("/api/transactions", "q", "京东").get("items");
        for (JsonNode item : afterRule) {
            if (item.get("id").asLong() == txId) {
                assertThat(item.get("categoryName").asText()).isEqualTo("数码");
                assertThat(item.get("categoryLocked").asBoolean()).isTrue();
            } else {
                assertThat(item.get("categoryName").asText()).isEqualTo("测试-宠物");
                assertThat(item.get("categoryLocked").asBoolean()).isFalse();
            }
        }

        // 解锁 → 按当前规则重算（最高优先级的是「京东→测试-宠物」）
        JsonNode unlocked = patchJson("/api/transactions/" + txId, "{\"categoryLocked\":false}");
        assertThat(unlocked.get("categoryName").asText()).isEqualTo("测试-宠物");
        assertThat(unlocked.get("categoryLocked").asBoolean()).isFalse();
        assertThat(unlocked.get("note").asText()).isEqualTo("生日礼物");

        // 分类类型与方向不一致
        JsonNode zhang = getJson("/api/transactions", "q", "张三").get("items").get(0);
        mockMvc.perform(patch("/api/transactions/" + zhang.get("id").asLong()).header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"categoryId\":" + digitalId + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CATEGORY_KIND_MISMATCH"));

        // 不存在的交易 / 非法 kind
        mockMvc.perform(patch("/api/transactions/999999").header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TX_NOT_FOUND"));
        mockMvc.perform(patch("/api/transactions/" + txId).header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"weird\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        assertThat(shoppingId).isPositive();
    }

    @Test
    void learnRuleAppliesToHistory() throws Exception {
        importWechat();
        long digitalId = categoryId("数码");

        JsonNode jdItems = getJson("/api/transactions", "q", "京东").get("items");
        long txId = jdItems.get(1).get("id").asLong();   // 06-10 机械键盘
        long otherJdTxId = jdItems.get(0).get("id").asLong(); // 06-28 机械键盘

        // 用户把「京东商城」的机械键盘改成「数码」
        patchJson("/api/transactions/" + txId, "{\"categoryId\":" + digitalId + "}");

        // 从这笔交易学成规则：关键词默认取商户名，priority 默认 10
        JsonNode learned = postJson("/api/transactions/" + txId + "/learn-rule", "{}", 200);
        JsonNode rule = learned.get("rule");
        assertThat(rule.get("keyword").asText()).isEqualTo("京东商城");
        assertThat(rule.get("field").asText()).isEqualTo("merchant");
        assertThat(rule.get("categoryId").asLong()).isEqualTo(digitalId);
        assertThat(rule.get("priority").asInt()).isEqualTo(10);
        assertThat(rule.get("origin").asText()).isEqualTo("user");
        // 另一笔同商户的京东交易（未锁定）被新规则重算为「数码」
        assertThat(learned.get("reclassified").asInt()).isEqualTo(1);

        JsonNode after = getJson("/api/transactions", "q", "京东").get("items");
        for (JsonNode item : after) {
            assertThat(item.get("categoryName").asText()).isEqualTo("数码");
        }
        for (JsonNode item : after) {
            boolean locked = item.get("id").asLong() == txId;
            assertThat(item.get("categoryLocked").asBoolean()).isEqualTo(locked);
        }
        assertThat(otherJdTxId).isNotEqualTo(txId);

        // 规则列表：用户规则（priority 10）排在种子规则（100）前面
        JsonNode rules = getJson("/api/rules");
        assertThat(rules.get(0).get("keyword").asText()).isEqualTo("京东商城");
        assertThat(rules.get(0).get("priority").asInt()).isEqualTo(10);

        // 重复学同一规则 → 409
        mockMvc.perform(post("/api/transactions/" + txId + "/learn-rule").header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RULE_EXISTS"));

        // 未分类交易学规则 → 422 CATEGORY_REQUIRED
        long zhangId = getJson("/api/transactions", "q", "张三").get("items").get(0).get("id").asLong();
        mockMvc.perform(post("/api/transactions/" + zhangId + "/learn-rule").header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CATEGORY_REQUIRED"));

        // 中性交易学规则 → 422 NEUTRAL_TRANSACTION
        long neutralId = getJson("/api/transactions", "direction", "neutral").get("items").get(0).get("id").asLong();
        mockMvc.perform(post("/api/transactions/" + neutralId + "/learn-rule").header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NEUTRAL_TRANSACTION"));

        // 显式指定关键词和字段
        long zhangTransferIncomeId = categoryId("转账收入");
        patchJson("/api/transactions/" + zhangId, "{\"categoryId\":" + zhangTransferIncomeId + "}");
        JsonNode explicit = postJson("/api/transactions/" + zhangId + "/learn-rule",
                "{\"keyword\":\"还饭钱\",\"field\":\"note\",\"priority\":5}", 200);
        assertThat(explicit.get("rule").get("keyword").asText()).isEqualTo("还饭钱");
        assertThat(explicit.get("rule").get("field").asText()).isEqualTo("note");
        assertThat(explicit.get("rule").get("priority").asInt()).isEqualTo(5);
    }

    @Test
    void ruleCrudReclassifiesAndCategoryCrudWorks() throws Exception {
        importWechat();

        // 新建分类 + 新建规则（优先级 10 覆盖种子规则）
        long musicId = postJson("/api/categories", "{\"name\":\"测试-音乐会员\",\"kind\":\"expense\"}", 201).get("id").asLong();
        JsonNode created = postJson("/api/rules", "{\"keyword\":\"网易云音乐\",\"categoryId\":" + musicId + "}", 201);
        long ruleId = created.get("id").asLong();
        assertThat(created.get("priority").asInt()).isEqualTo(10);
        assertThat(created.get("origin").asText()).isEqualTo("user");
        assertThat(created.get("field").asText()).isEqualTo("any");
        assertThat(created.get("categoryName").asText()).isEqualTo("测试-音乐会员");

        // 新规则立即作用于历史交易
        assertThat(getJson("/api/transactions", "q", "网易云音乐").get("items").get(0).get("categoryName").asText())
                .isEqualTo("测试-音乐会员");

        // 修改规则
        JsonNode updated = patchJson("/api/rules/" + ruleId, "{\"field\":\"merchant\",\"priority\":5}");
        assertThat(updated.get("field").asText()).isEqualTo("merchant");
        assertThat(updated.get("priority").asInt()).isEqualTo(5);

        // 删除规则 → 历史交易回退到种子规则「娱乐」
        deleteOk("/api/rules/" + ruleId);
        assertThat(getJson("/api/transactions", "q", "网易云音乐").get("items").get(0).get("categoryName").asText())
                .isEqualTo("娱乐");

        // 分类 CRUD
        long travelId = postJson("/api/categories", "{\"name\":\"测试-旅行\",\"kind\":\"expense\",\"sort\":200}", 201).get("id").asLong();
        postJson("/api/categories", "{\"name\":\"测试-旅行\"}", 409);
        postJson("/api/categories", "{\"name\":\"测试-坏类型\",\"kind\":\"foo\"}", 400);
        JsonNode child = postJson("/api/categories",
                "{\"name\":\"测试-机票\",\"kind\":\"expense\",\"parentId\":" + travelId + "}", 201);
        long childId = child.get("id").asLong();
        assertThat(child.get("parentId").asLong()).isEqualTo(travelId);
        // 三级分类不允许
        postJson("/api/categories", "{\"name\":\"测试-三级\",\"parentId\":" + childId + "}", 400);

        JsonNode renamed = patchJson("/api/categories/" + childId, "{\"name\":\"测试-火车票\",\"sort\":2}");
        assertThat(renamed.get("name").asText()).isEqualTo("测试-火车票");

        // 有子分类不能删
        mockMvc.perform(delete("/api/categories/" + travelId).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_HAS_CHILDREN"));
        deleteOk("/api/categories/" + childId);
        deleteOk("/api/categories/" + travelId);

        // 被规则或交易引用的分类不能删
        long inUseId = postJson("/api/categories", "{\"name\":\"测试-在用\",\"kind\":\"expense\"}", 201).get("id").asLong();
        long inUseRuleId = postJson("/api/rules", "{\"keyword\":\"测试-在用规则\",\"categoryId\":" + inUseId + "}", 201).get("id").asLong();
        mockMvc.perform(delete("/api/categories/" + inUseId).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"));
        deleteOk("/api/rules/" + inUseRuleId);
        deleteOk("/api/categories/" + inUseId);
        mockMvc.perform(delete("/api/categories/" + categoryId("餐饮")).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_HAS_CHILDREN"));
        mockMvc.perform(delete("/api/categories/" + categoryId("工资")).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"));
        deleteOk("/api/categories/" + musicId);

        // 规则校验
        postJson("/api/rules", "{\"keyword\":\"京东\",\"categoryId\":" + categoryId("网购") + "}", 409);
        postJson("/api/rules", "{\"keyword\":\"测试规则\",\"categoryId\":999999}", 404);
        postJson("/api/rules", "{\"keyword\":\"测试规则\",\"field\":\"bad\",\"categoryId\":" + categoryId("网购") + "}", 400);
        mockMvc.perform(post("/api/rules").header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"keyword\":\"\",\"categoryId\":" + categoryId("网购") + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(delete("/api/rules/999999").header(AUTH, BEARER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RULE_NOT_FOUND"));
    }
}
