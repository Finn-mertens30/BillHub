package com.billhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 认证：注册 / 登录 / 登出 / 当前用户 / 修改密码 / 静态 token 兼容。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthApiTest {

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

    private MvcResult register(String body) throws Exception {
        return mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
    }

    @Test
    void registerSeedsBookAndSessionThenLogoutInvalidatesToken() throws Exception {
        MvcResult res = register("{\"username\":\"alice\",\"password\":\"secret123\",\"displayName\":\"Alice\"}");
        JsonNode body = json(res);
        String token = body.get("token").asText();
        assertThat(token).hasSize(64);
        assertThat(body.get("user").get("username").asText()).isEqualTo("alice");
        assertThat(body.get("user").get("displayName").asText()).isEqualTo("Alice");
        String setCookie = res.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("billhub_session=" + token).contains("HttpOnly").contains("SameSite=Lax");

        // 新用户自带一套种子账本
        JsonNode cats = json(mockMvc.perform(get("/api/categories").header(AUTH, "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertThat(cats.size()).isEqualTo(23);
        JsonNode rules = json(mockMvc.perform(get("/api/rules").header(AUTH, "Bearer " + token))
                .andExpect(status().isOk()).andReturn());
        assertThat(rules.size()).isEqualTo(128);

        // /api/auth/me 支持 Cookie 与 Bearer
        mockMvc.perform(get("/api/auth/me").header(AUTH, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("alice"));
        mockMvc.perform(get("/api/auth/me").cookie(new Cookie("billhub_session", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("alice"));

        // 未登录访问业务接口 / me → 401
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        // 登出后 token / cookie 失效
        mockMvc.perform(post("/api/auth/logout").header(AUTH, "Bearer " + token))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions").header(AUTH, "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(new Cookie("billhub_session", token)))
                .andExpect(status().isUnauthorized());

        // 重新登录：正确密码成功；错误密码 / 不存在用户 401
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"wrong-pass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody\",\"password\":\"secret123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
        MvcResult login = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ALICE\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode loginBody = json(login);
        assertThat(loginBody.get("user").get("username").asText()).isEqualTo("alice");
        assertThat(loginBody.get("token").asText()).hasSize(64);
        mockMvc.perform(get("/api/transactions").header(AUTH, "Bearer " + loginBody.get("token").asText()))
                .andExpect(status().isOk());
    }

    @Test
    void registerValidatesInputAndRejectsDuplicateUsername() throws Exception {
        register("{\"username\":\"bob\",\"password\":\"secret123\"}");

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"bob\",\"password\":\"another123\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_EXISTS"));
        // 大小写不同也算重名
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"BOB\",\"password\":\"another123\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_EXISTS"));

        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\",\"password\":\"secret123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"bad name\",\"password\":\"secret123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"carol\",\"password\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAM"));
    }

    @Test
    void changePasswordRequiresOldPasswordAndAffectsNextLogin() throws Exception {
        String token = json(register("{\"username\":\"carol\",\"password\":\"secret123\"}")).get("token").asText();

        mockMvc.perform(post("/api/auth/password").header(AUTH, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"wrong-old\",\"newPassword\":\"newpass456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OLD_PASSWORD_INCORRECT"));

        mockMvc.perform(post("/api/auth/password").header(AUTH, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"secret123\",\"newPassword\":\"newpass456\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"carol\",\"password\":\"secret123\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"carol\",\"password\":\"newpass456\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void staticTokenMapsToBuiltInAdmin() throws Exception {
        mockMvc.perform(get("/api/auth/me").header(AUTH, "Bearer test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("admin"));
        mockMvc.perform(get("/api/auth/me").header(AUTH, "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
