package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
 * W3b 订阅扣款识别：周期判定（weekly/biweekly/monthly/quarterly/yearly）、置信度、
 * 用户状态保持、过期自动结束、候选清理。
 */
@SpringBootTest
@AutoConfigureMockMvc
class SubscriptionApiTest {

    private static final String AUTH = "Authorization";
    private static final String BEARER = "Bearer test-token";

    private static final String WECHAT_HEAD = """
            微信支付账单明细
            微信昵称：[小明]
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            """;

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
        jdbcTemplate.execute("DELETE FROM subscriptions");
        jdbcTemplate.execute("DELETE FROM budgets");
        jdbcTemplate.execute("UPDATE transactions SET related_tx_id = NULL");
        jdbcTemplate.execute("DELETE FROM transactions");
        jdbcTemplate.execute("DELETE FROM import_batches");
        jdbcTemplate.execute("DELETE FROM accounts");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void importWechat(String fileName, String... rows) throws Exception {
        String csv = WECHAT_HEAD + String.join("\n", rows) + "\n";
        MockMultipartFile file = new MockMultipartFile("file", fileName, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/imports").file(file).header(AUTH, BEARER))
                .andExpect(status().isCreated());
    }

    private JsonNode listSubs(String... query) throws Exception {
        MockHttpServletRequestBuilder req = get("/api/subscriptions").header(AUTH, BEARER);
        for (int i = 0; i + 1 < query.length; i += 2) {
            req.param(query[i], query[i + 1]);
        }
        return json(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode patchStatus(long id, String status) throws Exception {
        MvcResult res = mockMvc.perform(patch("/api/subscriptions/" + id)
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return json(res);
    }

    private JsonNode detect() throws Exception {
        return json(mockMvc.perform(post("/api/subscriptions/detect").header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andReturn());
    }

    private static JsonNode byMerchant(JsonNode items, String merchant) {
        for (JsonNode item : items) {
            if (merchant.equals(item.get("merchantKey").asText())) {
                return item;
            }
        }
        throw new AssertionError("未找到商户的订阅: " + merchant);
    }

    @Test
    void detectsMonthlySubscriptionAndKeepsUserStatus() throws Exception {
        importWechat("sub_monthly.csv",
                "2024-03-05 10:00:00,商户消费,网易云音乐,黑胶VIP,支出,¥15.00,零钱,支付成功,S-W1,M1,/",
                "2024-04-05 10:00:00,商户消费,网易云音乐,黑胶VIP,支出,¥15.00,零钱,支付成功,S-W2,M2,/",
                "2024-05-05 10:00:00,商户消费,网易云音乐,黑胶VIP,支出,¥15.00,零钱,支付成功,S-W3,M3,/",
                "2024-06-05 10:00:00,商户消费,网易云音乐,黑胶VIP,支出,¥15.00,零钱,支付成功,S-W4,M4,/",
                "2024-05-10 12:00:00,商户消费,美团外卖,午餐,支出,¥30.00,零钱,支付成功,S-W5,M5,/",
                "2024-03-15 12:00:00,商户消费,不规律小店,消费,支出,¥50.00,零钱,支付成功,S-W6,M6,/",
                "2024-05-20 12:00:00,商户消费,不规律小店,消费,支出,¥50.00,零钱,支付成功,S-W7,M7,/");

        // 导入后自动检测：4 次月付识别为候选；单次消费与间隔 66 天的两次不出现
        JsonNode list = listSubs();
        assertThat(list.get("items").size()).isEqualTo(1);
        JsonNode sub = list.get("items").get(0);
        assertThat(sub.get("merchantKey").asText()).isEqualTo("网易云音乐");
        assertThat(sub.get("amountCents").asInt()).isEqualTo(1500);
        assertThat(sub.get("cycle").asText()).isEqualTo("monthly");
        assertThat(sub.get("status").asText()).isEqualTo("candidate");
        assertThat(sub.get("chargeCount").asInt()).isEqualTo(4);
        assertThat(sub.get("firstChargedOn").asText()).isEqualTo("2024-03-05");
        assertThat(sub.get("lastChargedOn").asText()).isEqualTo("2024-06-05");
        assertThat(sub.get("nextExpectedOn").asText()).isEqualTo("2024-07-05");
        assertThat(sub.get("confidence").asDouble()).isBetween(0.8, 0.9);
        assertThat(sub.get("categoryName").asText()).isEqualTo("娱乐");
        assertThat(list.get("summary").get("candidateCount").asInt()).isEqualTo(1);
        assertThat(list.get("summary").get("activeCount").asInt()).isZero();
        assertThat(list.get("summary").get("monthlyCostCents").asLong()).isZero();

        long id = sub.get("id").asLong();

        // 确认后计入月均 / 年化开销
        JsonNode confirmed = patchStatus(id, "active");
        assertThat(confirmed.get("status").asText()).isEqualTo("active");
        JsonNode afterConfirm = listSubs();
        assertThat(afterConfirm.get("summary").get("activeCount").asInt()).isEqualTo(1);
        assertThat(afterConfirm.get("summary").get("monthlyCostCents").asLong()).isEqualTo(1500);
        assertThat(afterConfirm.get("summary").get("yearlyCostCents").asLong()).isEqualTo(18000);

        // 重新检测幂等：不改用户状态，也没有字段变化
        JsonNode rerun = detect();
        assertThat(rerun.get("detected").asInt()).isEqualTo(1);
        assertThat(rerun.get("created").asInt()).isZero();
        assertThat(rerun.get("updated").asInt()).isZero();
        assertThat(rerun.get("removed").asInt()).isZero();
        assertThat(rerun.get("ended").asInt()).isZero();
        assertThat(listSubs().get("items").get(0).get("status").asText()).isEqualTo("active");

        // 忽略后不再计入月均开销
        patchStatus(id, "ignored");
        JsonNode afterIgnore = listSubs();
        assertThat(afterIgnore.get("summary").get("activeCount").asInt()).isZero();
        assertThat(afterIgnore.get("summary").get("ignoredCount").asInt()).isEqualTo(1);
        assertThat(afterIgnore.get("summary").get("monthlyCostCents").asLong()).isZero();

        // 按状态过滤
        assertThat(listSubs("status", "ignored").get("items").size()).isEqualTo(1);
        assertThat(listSubs("status", "active").get("items").size()).isZero();

        // 非法状态 / 不存在的订阅
        mockMvc.perform(patch("/api/subscriptions/" + id)
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"bogus\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(patch("/api/subscriptions/999999")
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"active\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_FOUND"));
    }

    @Test
    void detectsAllCyclesAndSplitsByAmount() throws Exception {
        importWechat("sub_cycles.csv",
                // 年付：367 天
                "2023-01-10 09:00:00,商户消费,云盘年费,年度会员,支出,¥198.00,零钱,支付成功,C-Y1,M1,/",
                "2024-01-12 09:00:00,商户消费,云盘年费,年度会员,支出,¥198.00,零钱,支付成功,C-Y2,M2,/",
                // 周付：3 次 7 天
                "2024-04-01 07:00:00,商户消费,健身周卡,周卡,支出,¥6.00,零钱,支付成功,C-W1,M1,/",
                "2024-04-08 07:00:00,商户消费,健身周卡,周卡,支出,¥6.00,零钱,支付成功,C-W2,M2,/",
                "2024-04-15 07:00:00,商户消费,健身周卡,周卡,支出,¥6.00,零钱,支付成功,C-W3,M3,/",
                // 双周：14 天
                "2024-05-01 09:00:00,商户消费,保洁阿姨,保洁,支出,¥100.00,零钱,支付成功,C-B1,M1,/",
                "2024-05-15 09:00:00,商户消费,保洁阿姨,保洁,支出,¥100.00,零钱,支付成功,C-B2,M2,/",
                // 季付：91 天（跨 2024 闰年 2 月）
                "2023-12-01 09:00:00,商户消费,云存储季付,季度会员,支出,¥30.00,零钱,支付成功,C-Q1,M1,/",
                "2024-03-01 09:00:00,商户消费,云存储季付,季度会员,支出,¥30.00,零钱,支付成功,C-Q2,M2,/",
                // 同商户不同金额分开识别
                "2024-03-01 09:00:00,商户消费,视频会员,月卡,支出,¥25.00,零钱,支付成功,C-V1,M1,/",
                "2024-04-01 09:00:00,商户消费,视频会员,月卡,支出,¥25.00,零钱,支付成功,C-V2,M2,/",
                "2024-05-01 09:00:00,商户消费,视频会员,月卡,支出,¥25.00,零钱,支付成功,C-V3,M3,/",
                "2024-03-02 09:00:00,商户消费,视频会员,联合会员,支出,¥35.00,零钱,支付成功,C-V4,M4,/",
                "2024-04-02 09:00:00,商户消费,视频会员,联合会员,支出,¥35.00,零钱,支付成功,C-V5,M5,/",
                // 间隔不稳定（10 天、40 天）→ 不识别
                "2024-03-01 09:00:00,商户消费,不稳定小店,消费,支出,¥20.00,零钱,支付成功,C-I1,M1,/",
                "2024-03-11 09:00:00,商户消费,不稳定小店,消费,支出,¥20.00,零钱,支付成功,C-I2,M2,/",
                "2024-04-20 09:00:00,商户消费,不稳定小店,消费,支出,¥20.00,零钱,支付成功,C-I3,M3,/",
                // 单次消费
                "2024-05-05 09:00:00,商户消费,只买一次,商品,支出,¥66.00,零钱,支付成功,C-S1,M1,/");

        JsonNode items = listSubs().get("items");
        assertThat(items.size()).isEqualTo(6);

        JsonNode yearly = byMerchant(items, "云盘年费");
        assertThat(yearly.get("cycle").asText()).isEqualTo("yearly");
        assertThat(yearly.get("nextExpectedOn").asText()).isEqualTo("2025-01-12");
        assertThat(yearly.get("confidence").asDouble()).isBetween(0.54, 0.56);

        JsonNode weekly = byMerchant(items, "健身周卡");
        assertThat(weekly.get("cycle").asText()).isEqualTo("weekly");
        assertThat(weekly.get("chargeCount").asInt()).isEqualTo(3);
        assertThat(weekly.get("nextExpectedOn").asText()).isEqualTo("2024-04-22");
        assertThat(weekly.get("confidence").asDouble()).isBetween(0.74, 0.76);

        JsonNode biweekly = byMerchant(items, "保洁阿姨");
        assertThat(biweekly.get("cycle").asText()).isEqualTo("biweekly");
        assertThat(biweekly.get("nextExpectedOn").asText()).isEqualTo("2024-05-29");

        JsonNode quarterly = byMerchant(items, "云存储季付");
        assertThat(quarterly.get("cycle").asText()).isEqualTo("quarterly");
        assertThat(quarterly.get("nextExpectedOn").asText()).isEqualTo("2024-06-01");

        List<Integer> videoAmounts = new ArrayList<>();
        for (JsonNode item : items) {
            if ("视频会员".equals(item.get("merchantKey").asText())) {
                assertThat(item.get("cycle").asText()).isEqualTo("monthly");
                videoAmounts.add(item.get("amountCents").asInt());
            }
        }
        assertThat(videoAmounts).containsExactlyInAnyOrder(2500, 3500);
    }

    @Test
    void endsStaleActiveSubscription() throws Exception {
        importWechat("sub_stale.csv",
                "2024-01-05 09:00:00,商户消费,视频网站,月卡,支出,¥20.00,零钱,支付成功,E-1,M1,/",
                "2024-02-05 09:00:00,商户消费,视频网站,月卡,支出,¥20.00,零钱,支付成功,E-2,M2,/",
                "2024-06-20 09:00:00,商户消费,便利店,零食,支出,¥10.00,零钱,支付成功,E-3,M3,/");

        JsonNode items = listSubs().get("items");
        assertThat(items.size()).isEqualTo(1);
        long id = items.get(0).get("id").asLong();
        assertThat(items.get(0).get("nextExpectedOn").asText()).isEqualTo("2024-03-05");
        patchStatus(id, "active");

        // 数据基准日 2024-06-20 已超过「下次预计 2024-03-05 + 14 天宽限期」→ 自动结束
        JsonNode result = detect();
        assertThat(result.get("ended").asInt()).isEqualTo(1);
        assertThat(listSubs().get("items").get(0).get("status").asText()).isEqualTo("ended");
        assertThat(listSubs().get("summary").get("endedCount").asInt()).isEqualTo(1);
        assertThat(listSubs().get("summary").get("activeCount").asInt()).isZero();

        // 再跑一次不重复计结束
        assertThat(detect().get("ended").asInt()).isZero();
    }

    @Test
    void removesCandidateWhenTransactionsNoLongerFormCycle() throws Exception {
        importWechat("sub_candidate_remove.csv",
                "2024-04-01 09:00:00,商户消费,网盘,月费,支出,¥10.00,零钱,支付成功,R-1,M1,/",
                "2024-05-01 09:00:00,商户消费,网盘,月费,支出,¥10.00,零钱,支付成功,R-2,M2,/");
        JsonNode items = listSubs().get("items");
        assertThat(items.size()).isEqualTo(1);
        assertThat(items.get(0).get("cycle").asText()).isEqualTo("monthly");

        // 把第二笔改成内部转账（手动锁定 kind）→ 不再构成周期扣款，候选被移除
        JsonNode txs = json(mockMvc.perform(get("/api/transactions").param("q", "网盘").header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andReturn());
        long secondId = 0;
        for (JsonNode tx : txs.get("items")) {
            if (tx.get("occurredAt").asText().startsWith("2024-05-01")) {
                secondId = tx.get("id").asLong();
            }
        }
        assertThat(secondId).isPositive();
        mockMvc.perform(patch("/api/transactions/" + secondId)
                        .header(AUTH, BEARER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"transfer\"}"))
                .andExpect(status().isOk());

        JsonNode result = detect();
        assertThat(result.get("removed").asInt()).isEqualTo(1);
        assertThat(listSubs().get("items").size()).isZero();
    }

    @Test
    void emptyDatabaseAndInvalidStatusFilter() throws Exception {
        JsonNode list = listSubs();
        assertThat(list.get("items").size()).isZero();
        assertThat(list.get("summary").get("activeCount").asInt()).isZero();
        assertThat(list.get("summary").get("candidateCount").asInt()).isZero();
        assertThat(list.get("summary").get("monthlyCostCents").asLong()).isZero();

        JsonNode result = detect();
        assertThat(result.get("detected").asInt()).isZero();
        assertThat(result.get("created").asInt()).isZero();
        assertThat(result.get("updated").asInt()).isZero();
        assertThat(result.get("removed").asInt()).isZero();
        assertThat(result.get("ended").asInt()).isZero();

        mockMvc.perform(get("/api/subscriptions").param("status", "bogus").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
    }
}
