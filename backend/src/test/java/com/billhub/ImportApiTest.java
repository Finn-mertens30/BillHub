package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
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

@SpringBootTest
@AutoConfigureMockMvc
class ImportApiTest {

    private static final String AUTH = "Authorization";
    private static final String BEARER = "Bearer test-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute("UPDATE transactions SET related_tx_id = NULL");
        jdbcTemplate.execute("DELETE FROM transactions");
        jdbcTemplate.execute("DELETE FROM import_batches");
        jdbcTemplate.execute("DELETE FROM accounts");
    }

    private byte[] fixture(String name) throws IOException {
        try (var in = getClass().getResourceAsStream("/fixtures/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture: " + name);
            }
            return in.readAllBytes();
        }
    }

    private MockMultipartFile upload(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "text/csv", bytes);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode getJson(String path, String... query) throws Exception {
        MockHttpServletRequestBuilder req = get(path).header(AUTH, BEARER);
        for (int i = 0; i + 1 < query.length; i += 2) {
            req.param(query[i], query[i + 1]);
        }
        MvcResult res = mockMvc.perform(req).andExpect(status().isOk()).andReturn();
        return json(res);
    }

    private int count(String table) {
        Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void requiresBearerToken() throws Exception {
        mockMvc.perform(get("/api/transactions").header(AUTH, "Bearer wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void healthDoesNotNeedToken() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void wechatPreviewCommitAndReimport() throws Exception {
        byte[] wechat = fixture("wechat_202406.csv");

        mockMvc.perform(multipart("/api/imports/preview").file(upload("wechat_202406.csv", wechat)).header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("wechat"))
                .andExpect(jsonPath("$.alreadyImported").value(false))
                .andExpect(jsonPath("$.totalRows").value(8))
                .andExpect(jsonPath("$.newRows").value(8))
                .andExpect(jsonPath("$.duplicateRows").value(0))
                .andExpect(jsonPath("$.errorRows").value(0))
                .andExpect(jsonPath("$.periodStart").value("2024-06-03T08:12:30"))
                .andExpect(jsonPath("$.periodEnd").value("2024-06-28T10:02:11"))
                .andExpect(jsonPath("$.sample.length()").value(5))
                .andExpect(jsonPath("$.sample[0].amountCents").value(1800))
                .andExpect(jsonPath("$.sample[0].merchant").value("瑞幸咖啡(中关村店)"));

        // 预览不落库
        assertThat(count("transactions")).isZero();
        assertThat(count("accounts")).isZero();

        MvcResult commitResult = mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.csv", wechat)).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("wechat"))
                .andExpect(jsonPath("$.totalRows").value(8))
                .andExpect(jsonPath("$.insertedRows").value(8))
                .andExpect(jsonPath("$.duplicateRows").value(0))
                .andExpect(jsonPath("$.errorRows").value(0))
                .andReturn();
        assertThat(json(commitResult).get("batchId").asLong()).isPositive();
        assertThat(count("transactions")).isEqualTo(8);
        assertThat(count("accounts")).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT name FROM accounts", String.class)).isEqualTo("微信支付");

        // 同一个文件再次提交 → 409 ALREADY_IMPORTED
        mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.csv", wechat)).header(AUTH, BEARER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_IMPORTED"));

        // 再次预览：提示已导入，全部计为重复
        mockMvc.perform(multipart("/api/imports/preview").file(upload("wechat_202406.csv", wechat)).header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alreadyImported").value(true))
                .andExpect(jsonPath("$.newRows").value(0))
                .andExpect(jsonPath("$.duplicateRows").value(8));

        // force=true 重跑：不新增交易
        mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.csv", wechat)).param("force", "true").header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.insertedRows").value(0))
                .andExpect(jsonPath("$.duplicateRows").value(8));
        assertThat(count("transactions")).isEqualTo(8);

        // 导入历史（最新在前）
        JsonNode batches = getJson("/api/imports");
        assertThat(batches.size()).isEqualTo(2);
        assertThat(batches.get(0).get("insertedRows").asInt()).isZero();
        assertThat(batches.get(1).get("insertedRows").asInt()).isEqualTo(8);
    }

    @Test
    void importsAlipayAndSupportsFiltersAndCursorPaging() throws Exception {
        mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.csv", fixture("wechat_202406.csv"))).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.insertedRows").value(8));
        mockMvc.perform(multipart("/api/imports").file(upload("alipay_202406.csv", fixture("alipay_202406.csv"))).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.insertedRows").value(7));

        assertThat(count("transactions")).isEqualTo(15);
        assertThat(count("accounts")).isEqualTo(2);

        // 游标翻页走完 15 条
        Set<Long> ids = new HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            MockHttpServletRequestBuilder req = get("/api/transactions").param("limit", "3").header(AUTH, BEARER);
            if (cursor != null) {
                req.param("cursor", cursor);
            }
            JsonNode body = json(mockMvc.perform(req).andExpect(status().isOk()).andReturn());
            for (JsonNode item : body.get("items")) {
                ids.add(item.get("id").asLong());
            }
            JsonNode next = body.get("nextCursor");
            cursor = next == null || next.isNull() ? null : next.asText();
            pages++;
        } while (cursor != null && pages < 20);
        assertThat(ids).hasSize(15);
        assertThat(pages).isEqualTo(5);

        // 方向过滤与金额合计
        JsonNode expenses = getJson("/api/transactions", "direction", "expense", "limit", "100");
        assertThat(expenses.get("items").size()).isEqualTo(10);
        long expenseSum = 0;
        for (JsonNode item : expenses.get("items")) {
            expenseSum += item.get("amountCents").asLong();
        }
        assertThat(expenseSum).isEqualTo(112340L);

        assertThat(getJson("/api/transactions", "direction", "income", "limit", "100").get("items").size()).isEqualTo(3);
        assertThat(getJson("/api/transactions", "direction", "neutral", "limit", "100").get("items").size()).isEqualTo(2);

        // 月份过滤
        assertThat(getJson("/api/transactions", "month", "2024-06", "limit", "100").get("items").size()).isEqualTo(15);
        assertThat(getJson("/api/transactions", "month", "2024-05").get("items").size()).isZero();

        // 关键字（商户 / 商品 / 备注）
        assertThat(getJson("/api/transactions", "q", "京东").get("items").size()).isEqualTo(2);
        assertThat(getJson("/api/transactions", "q", "盒马").get("items").size()).isEqualTo(2);
        assertThat(getJson("/api/transactions", "q", "还饭钱").get("items").size()).isEqualTo(1);

        // 按账户过滤
        Long alipayAccountId = jdbcTemplate.queryForObject("SELECT id FROM accounts WHERE name = '支付宝'", Long.class);
        assertThat(alipayAccountId).isNotNull();
        assertThat(getJson("/api/transactions", "accountId", String.valueOf(alipayAccountId), "limit", "100").get("items").size())
                .isEqualTo(7);

        // 账户列表
        JsonNode accounts = getJson("/api/accounts");
        assertThat(accounts.size()).isEqualTo(2);
        assertThat(accounts.get(0).get("name").asText()).isEqualTo("微信支付");
        assertThat(accounts.get(1).get("name").asText()).isEqualTo("支付宝");
    }

    @Test
    void handlesZipUploadAndBrokenRows() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("wechat_202406.csv"));
            zos.write(fixture("wechat_202406.csv"));
            zos.closeEntry();
        }
        mockMvc.perform(multipart("/api/imports/preview").file(upload("bill.zip", out.toByteArray())).header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("wechat"))
                .andExpect(jsonPath("$.newRows").value(8));

        // 一行坏数据不影响其余行导入
        String withBrokenRow = new String(fixture("wechat_202406.csv"), StandardCharsets.UTF_8)
                + "not-a-date,商户消费,某商户,商品,支出,¥10.00,零钱,支付成功,BROKEN-1,X,,\n";
        byte[] bytes = withBrokenRow.getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(multipart("/api/imports").file(upload("wechat_broken.csv", bytes)).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalRows").value(9))
                .andExpect(jsonPath("$.insertedRows").value(8))
                .andExpect(jsonPath("$.errorRows").value(1));

        // 预览能带回坏行详情
        String brokenBody = new String(fixture("wechat_202406.csv"), StandardCharsets.UTF_8)
                + "not-a-date,商户消费,某商户,商品,支出,¥10.00,零钱,支付成功,BROKEN-2,X,,\n";
        mockMvc.perform(multipart("/api/imports/preview")
                        .file(upload("wechat_broken2.csv", brokenBody.getBytes(StandardCharsets.UTF_8))).header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errorRows").value(1))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("交易时间")));
    }

    @Test
    void importsWechatXlsxAndDeduplicatesAgainstCsv() throws Exception {
        byte[] xlsx = fixture("wechat_202406.xlsx");

        mockMvc.perform(multipart("/api/imports/preview").file(upload("wechat_202406.xlsx", xlsx)).header(AUTH, BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("wechat"))
                .andExpect(jsonPath("$.totalRows").value(8))
                .andExpect(jsonPath("$.newRows").value(8))
                .andExpect(jsonPath("$.errorRows").value(0))
                .andExpect(jsonPath("$.sample[0].amountCents").value(1800))
                .andExpect(jsonPath("$.sample[0].merchant").value("瑞幸咖啡(中关村店)"));

        mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.xlsx", xlsx)).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.insertedRows").value(8))
                .andExpect(jsonPath("$.categorizedRows").value(6));

        // 同一批交易换成 CSV 再导一次：文件哈希不同但交易全部重复，不新增
        mockMvc.perform(multipart("/api/imports").file(upload("wechat_202406.csv", fixture("wechat_202406.csv"))).header(AUTH, BEARER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.insertedRows").value(0))
                .andExpect(jsonPath("$.duplicateRows").value(8));
        assertThat(count("transactions")).isEqualTo(8);
    }

    @Test
    void rejectsBadInputs() throws Exception {
        mockMvc.perform(multipart("/api/imports/preview")
                        .file(upload("unknown.csv", "name,age\nfoo,1\n".getBytes(StandardCharsets.UTF_8))).header(AUTH, BEARER))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("UNKNOWN_SOURCE"));

        mockMvc.perform(multipart("/api/imports/preview").file(upload("empty.csv", new byte[0])).header(AUTH, BEARER))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("EMPTY_FILE"));

        mockMvc.perform(get("/api/transactions").param("cursor", "not-a-cursor").header(AUTH, BEARER))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BAD_CURSOR"));

        mockMvc.perform(get("/api/transactions").param("direction", "sideways").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));

        mockMvc.perform(get("/api/transactions").param("month", "2024-13").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_MONTH"));

        mockMvc.perform(get("/api/transactions").param("limit", "abc").header(AUTH, BEARER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
