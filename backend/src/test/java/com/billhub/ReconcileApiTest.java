package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/**
 * W2.5 口径对账：全额退款（statusRaw）、退款入账挂原支出、内部转账反向同额配对。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReconcileApiTest {

    private static final String AUTH = "Authorization";
    private static final String BEARER = "Bearer test-token";

    private static final String WECHAT_HEAD = """
            微信支付账单明细
            微信昵称：[小明]
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            """;

    private static final String ALIPAY_HEAD = """
            支付宝交易明细查询
            账号：[demo@example.com]
            ---------------------------------交易记录明细列表------------------------------------
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,
            """;

    private static final String[] TRANSFER_WECHAT_ROWS = {
            "2024-07-10 09:00:00,转账,支付宝,转出到支付宝,支出,¥800.00,零钱,支付成功,TX-W1,M1,/",
            "2024-07-10 12:30:00,商户消费,美团外卖,午餐,支出,¥30.00,零钱,支付成功,TX-W2,M2,/",
            "2024-07-12 08:00:00,转账,支付宝,转出到支付宝,支出,¥300.00,零钱,支付成功,TX-W3,M3,/",
            "2024-07-20 08:00:00,转账,支付宝,转出到支付宝,支出,¥650.00,零钱,支付成功,TX-W4,M4,/",
            "2024-07-10 10:00:00,转账,王五,/,收入,¥800.00,/,已收钱,TX-W5,M5,还钱"
    };

    private static final String[] TRANSFER_ALIPAY_ROWS = {
            "2024-07-10 09:30:00,转账红包,微信转账,,转入,收入,800.00,余额,交易成功,TX-A1,,,",
            "2024-07-14 20:00:00,转账红包,微信转账,,转入,收入,300.00,余额,交易成功,TX-A2,,,",
            "2024-07-24 09:00:00,转账红包,微信转账,,转入,收入,650.00,余额,交易成功,TX-A3,,,"
    };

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

    // ---------- helpers ----------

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

    private JsonNode patchJson(String path, String body) throws Exception {
        return json(mockMvc.perform(patch(path).header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode commit(String fileName, String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", fileName, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        return json(mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated()).andReturn());
    }

    private JsonNode commitWechat(String... rows) throws Exception {
        return commit("wechat_extra.csv", WECHAT_HEAD + String.join("\n", rows) + "\n");
    }

    private JsonNode commitAlipay(String... rows) throws Exception {
        return commit("alipay_extra.csv", ALIPAY_HEAD + String.join("\n", rows) + "\n");
    }

    private Map<String, JsonNode> byExternalId() throws Exception {
        JsonNode items = getJson("/api/transactions", "limit", "100").get("items");
        Map<String, JsonNode> map = new HashMap<>();
        for (JsonNode item : items) {
            map.put(item.get("externalId").asText(), item);
        }
        return map;
    }

    private static String relatedExt(JsonNode item, Map<String, JsonNode> byExt) {
        JsonNode rel = item.get("relatedTxId");
        if (rel == null || rel.isNull()) {
            return null;
        }
        long id = rel.asLong();
        for (JsonNode tx : byExt.values()) {
            if (tx.get("id").asLong() == id) {
                return tx.get("externalId").asText();
            }
        }
        return null;
    }

    // ---------- tests ----------

    @Test
    void fullyRefundedExpenseIsMarkedByStatusText() throws Exception {
        JsonNode res = commitWechat(
                "2024-07-01 10:00:00,商户消费,京东商城,耳机,支出,¥199.00,零钱,支付成功,TX-R1,M1,/",
                "2024-07-02 11:00:00,商户消费,京东商城,耳机,支出,¥199.00,零钱,已全额退款,TX-R2,M2,/",
                "2024-07-03 12:00:00,商户消费,瑞幸咖啡,生椰拿铁,支出,¥18.00,零钱,支付成功,TX-R3,M3,/");

        assertThat(res.get("insertedRows").asInt()).isEqualTo(3);
        assertThat(res.get("refundRows").asInt()).isEqualTo(1);
        assertThat(res.get("transferRows").asInt()).isZero();

        Map<String, JsonNode> tx = byExternalId();
        JsonNode refunded = tx.get("TX-R2");
        assertThat(refunded.get("kind").asText()).isEqualTo("refund");
        assertThat(refunded.get("relatedTxId").isNull()).isTrue();
        assertThat(refunded.get("transferGroupId").isNull()).isTrue();
        // 分类不受 kind 影响
        assertThat(refunded.get("categoryName").asText()).isEqualTo("网购");

        assertThat(tx.get("TX-R1").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-R3").get("kind").asText()).isEqualTo("normal");
        assertThat(getJson("/api/transactions", "kind", "refund").get("items").size()).isEqualTo(1);
        assertThat(getJson("/api/transactions", "kind", "normal").get("items").size()).isEqualTo(2);
    }

    @Test
    void refundIncomesLinkToBestOriginalExpenseByMerchantAmountAndWindow() throws Exception {
        JsonNode res = commitAlipay(
                // 两笔盒马原支出
                "2024-07-05 10:00:00,日用百货,盒马鲜生,,食材采购,支出,200.00,余额宝,交易成功,TX-B1,,,",
                "2024-07-10 10:00:00,日用百货,盒马鲜生,,食材采购,支出,80.00,余额宝,交易成功,TX-B2,,,",
                // 退款入账（按时间顺序处理）
                "2024-07-08 10:00:00,退款,盒马鲜生,,食材采购,收入,50.00,余额宝,退款成功,TX-B3,,,",
                "2024-07-20 10:00:00,退款,盒马鲜生,,食材采购,收入,60.00,余额宝,退款成功,TX-B4,,,",
                "2024-07-25 10:00:00,退款,盒马鲜生,,食材采购,收入,90.00,余额宝,退款成功,TX-B5,,,",
                "2024-07-26 10:00:00,退款,盒马鲜生,,食材采购,收入,100.00,余额宝,退款成功,TX-B6,,,",
                // 缺同商户原支出 → 不挂接
                "2024-07-09 10:00:00,退款,星巴克咖啡,,燕麦拿铁,收入,20.00,余额宝,退款成功,TX-B7,,,",
                // 原支出超过 180 天窗口 → 不挂接
                "2024-01-01 10:00:00,日用百货,永辉超市,,采购,支出,100.00,余额宝,交易成功,TX-B8,,,",
                "2024-07-20 10:00:00,退款,永辉超市,,采购,收入,30.00,余额宝,退款成功,TX-B9,,,");

        assertThat(res.get("refundRows").asInt()).isEqualTo(3);
        assertThat(res.get("transferRows").asInt()).isZero();

        Map<String, JsonNode> tx = byExternalId();
        // R1(50) → A1：A2 发生在退款之后不能用
        assertThat(tx.get("TX-B3").get("kind").asText()).isEqualTo("refund");
        assertThat(relatedExt(tx.get("TX-B3"), tx)).isEqualTo("TX-B1");
        // R2(60) → 优先更近的 A2（07-10）
        assertThat(tx.get("TX-B4").get("kind").asText()).isEqualTo("refund");
        assertThat(relatedExt(tx.get("TX-B4"), tx)).isEqualTo("TX-B2");
        // R3(90) → A2 剩余 20 不够，回到 A1（剩余 150）
        assertThat(tx.get("TX-B5").get("kind").asText()).isEqualTo("refund");
        assertThat(relatedExt(tx.get("TX-B5"), tx)).isEqualTo("TX-B1");
        // R4(100) → A1 剩余 60、A2 剩余 20，都不够 → 保持 normal
        assertThat(tx.get("TX-B6").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-B6").get("relatedTxId").isNull()).isTrue();
        // 不同商户 / 超窗 → 不挂接
        assertThat(tx.get("TX-B7").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-B9").get("kind").asText()).isEqualTo("normal");

        // 原支出保持 normal（净额由关联退款冲减）
        assertThat(tx.get("TX-B1").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-B2").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-B1").get("relatedTxId").isNull()).isTrue();
    }

    @Test
    void internalTransfersPairAcrossAccountsWithin72HoursAndReconcileIsIdempotent() throws Exception {
        JsonNode wechatRes = commitWechat(TRANSFER_WECHAT_ROWS);
        assertThat(wechatRes.get("transferRows").asInt()).isZero();

        JsonNode alipayRes = commitAlipay(TRANSFER_ALIPAY_ROWS);
        assertThat(alipayRes.get("transferRows").asInt()).isEqualTo(4);
        assertThat(alipayRes.get("refundRows").asInt()).isZero();

        Map<String, JsonNode> tx = byExternalId();
        // W1(800, 微信) ↔ A1(800, 支付宝, 0.5h 后)
        assertThat(tx.get("TX-W1").get("kind").asText()).isEqualTo("transfer");
        assertThat(tx.get("TX-A1").get("kind").asText()).isEqualTo("transfer");
        String g1 = tx.get("TX-W1").get("transferGroupId").asText();
        assertThat(g1).isNotBlank().isEqualTo(tx.get("TX-A1").get("transferGroupId").asText());
        // W3(300) ↔ A2(300, 60h 后)
        assertThat(tx.get("TX-W3").get("kind").asText()).isEqualTo("transfer");
        String g2 = tx.get("TX-W3").get("transferGroupId").asText();
        assertThat(g2).isNotBlank().isNotEqualTo(g1)
                .isEqualTo(tx.get("TX-A2").get("transferGroupId").asText());
        // W4(650) 与 A3(650) 相差 97 小时 > 72 小时 → 不配对
        assertThat(tx.get("TX-W4").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-A3").get("kind").asText()).isEqualTo("normal");
        // 普通消费不受影响；同账户的同额反向（W5 vs W1）不配对
        assertThat(tx.get("TX-W2").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-W2").get("categoryName").asText()).isEqualTo("外卖");
        assertThat(tx.get("TX-W5").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-W5").get("transferGroupId").isNull()).isTrue();

        assertThat(getJson("/api/transactions", "kind", "transfer", "limit", "100").get("items").size()).isEqualTo(4);
        assertThat(getJson("/api/transactions", "kind", "normal", "limit", "100").get("items").size()).isEqualTo(4);

        // 幂等：再跑一次全量对账，配对关系保持一致
        JsonNode again = json(mockMvc.perform(post("/api/reconcile").header(AUTH, BEARER))
                .andExpect(status().isOk()).andReturn());
        assertThat(again.get("transferGroups").asInt()).isEqualTo(2);
        assertThat(again.get("transferRows").asInt()).isEqualTo(4);
        assertThat(again.get("refundRows").asInt()).isZero();
        assertThat(again.get("resetRows").asInt()).isEqualTo(4);

        Map<String, JsonNode> after = byExternalId();
        assertThat(after.get("TX-W1").get("transferGroupId").asText())
                .isEqualTo(after.get("TX-A1").get("transferGroupId").asText());
        assertThat(after.get("TX-W3").get("transferGroupId").asText())
                .isEqualTo(after.get("TX-A2").get("transferGroupId").asText());
        assertThat(after.get("TX-W4").get("kind").asText()).isEqualTo("normal");
        assertThat(after.get("TX-A3").get("kind").asText()).isEqualTo("normal");
    }

    @Test
    void manualKindLockIsRespectedAndUnlockRecomputes() throws Exception {
        commitWechat(TRANSFER_WECHAT_ROWS);
        commitAlipay(TRANSFER_ALIPAY_ROWS);
        long w1Id = byExternalId().get("TX-W1").get("id").asLong();

        // 手动把 W1 锁成 normal：该笔锁定且清掉自动挂接，配对腿 A1 被重新对账变成 normal
        JsonNode locked = patchJson("/api/transactions/" + w1Id, "{\"kind\":\"normal\"}");
        assertThat(locked.get("kind").asText()).isEqualTo("normal");
        assertThat(locked.get("kindLocked").asBoolean()).isTrue();
        assertThat(locked.get("transferGroupId").isNull()).isTrue();
        Map<String, JsonNode> tx = byExternalId();
        assertThat(tx.get("TX-A1").get("kind").asText()).isEqualTo("normal");
        assertThat(tx.get("TX-A1").get("kindLocked").asBoolean()).isFalse();

        // 再跑全量对账也不会覆盖锁定的 W1
        mockMvc.perform(post("/api/reconcile").header(AUTH, BEARER)).andExpect(status().isOk());
        assertThat(byExternalId().get("TX-W1").get("kind").asText()).isEqualTo("normal");

        // 解锁 kind → 重新对账，W1 与 A1 重新配对
        JsonNode unlocked = patchJson("/api/transactions/" + w1Id, "{\"kindLocked\":false}");
        assertThat(unlocked.get("kind").asText()).isEqualTo("transfer");
        assertThat(unlocked.get("kindLocked").asBoolean()).isFalse();
        tx = byExternalId();
        assertThat(tx.get("TX-W1").get("transferGroupId").asText())
                .isNotBlank()
                .isEqualTo(tx.get("TX-A1").get("transferGroupId").asText());

        // 手动把 W1 锁成 refund：对账时保持 refund，A1 回到 normal
        JsonNode lockRefund = patchJson("/api/transactions/" + w1Id, "{\"kind\":\"refund\"}");
        assertThat(lockRefund.get("kind").asText()).isEqualTo("refund");
        assertThat(lockRefund.get("kindLocked").asBoolean()).isTrue();
        JsonNode reconcile = json(mockMvc.perform(post("/api/reconcile").header(AUTH, BEARER))
                .andExpect(status().isOk()).andReturn());
        assertThat(reconcile.get("transferGroups").asInt()).isEqualTo(1);
        assertThat(reconcile.get("transferRows").asInt()).isEqualTo(2);
        tx = byExternalId();
        assertThat(tx.get("TX-W1").get("kind").asText()).isEqualTo("refund");
        assertThat(tx.get("TX-A1").get("kind").asText()).isEqualTo("normal");

        // 解锁后恢复为 transfer 配对
        JsonNode back = patchJson("/api/transactions/" + w1Id, "{\"kindLocked\":false}");
        assertThat(back.get("kind").asText()).isEqualTo("transfer");
    }
}
