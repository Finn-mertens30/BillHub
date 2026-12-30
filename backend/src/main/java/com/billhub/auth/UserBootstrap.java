package com.billhub.auth;

import com.billhub.category.SeedService;
import com.billhub.config.BillHubProperties;
import com.billhub.domain.User;
import com.billhub.repository.CategoryRepository;
import com.billhub.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 启动初始化（多用户）：
 * <ol>
 *   <li>把 V1 遗留的 accounts.name / categories.name 全局唯一约束迁移为 (user_id, name) 唯一索引；</li>
 *   <li>users 表为空时创建内置 admin 账号（密码取 billhub.admin-password，默认 admin123）；</li>
 *   <li>把升级前 user_id 为空的存量数据（单用户时代的交易/分类/规则等）归属给 admin；</li>
 *   <li>若该用户还没有任何分类，则灌入 23 个预置分类 + 128 条种子规则。</li>
 * </ol>
 */
@Component
public class UserBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserBootstrap.class);

    private static final List<String> LEGACY_TABLES = List.of(
            "accounts", "import_batches", "transactions", "categories",
            "category_rules", "subscriptions", "budgets");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final SeedService seedService;
    private final PasswordEncoder passwordEncoder;
    private final BillHubProperties properties;

    public UserBootstrap(JdbcTemplate jdbcTemplate,
                         TransactionTemplate transactionTemplate,
                         UserRepository userRepository,
                         CategoryRepository categoryRepository,
                         SeedService seedService,
                         PasswordEncoder passwordEncoder,
                         BillHubProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.seedService = seedService;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrateNameUniques();
        transactionTemplate.executeWithoutResult(status -> initUsersAndData());
    }

    private void initUsersAndData() {
        List<User> users = userRepository.findAll(Sort.by(Sort.Direction.ASC, "id"));
        User owner;
        if (users.isEmpty()) {
            User admin = new User();
            admin.setUsername("admin");
            admin.setDisplayName("管理员");
            admin.setPasswordHash(passwordEncoder.encode(properties.adminPassword()));
            admin.setCreatedAt(LocalDateTime.now());
            admin = userRepository.saveAndFlush(admin);
            log.info("BillHub created built-in admin user (password from BILLHUB_ADMIN_PASSWORD, default 'admin123')");
            owner = admin;
        } else {
            owner = users.stream()
                    .filter(u -> "admin".equalsIgnoreCase(u.getUsername()))
                    .findFirst()
                    .orElse(users.get(0));
        }

        int adopted = adoptOrphans(owner.getId());
        if (adopted > 0) {
            log.info("BillHub assigned {} legacy rows (user_id was NULL) to user '{}'", adopted, owner.getUsername());
        }
        if (categoryRepository.countByUserId(owner.getId()) == 0) {
            seedService.seedForUser(owner.getId());
            log.info("BillHub seeded categories and rules for user '{}'", owner.getUsername());
        }
    }

    private int adoptOrphans(long userId) {
        int total = 0;
        for (String table : LEGACY_TABLES) {
            total += jdbcTemplate.update("UPDATE " + table + " SET user_id = ? WHERE user_id IS NULL", userId);
        }
        return total;
    }

    /** V1 的 accounts.name / categories.name 是全局 UNIQUE；多用户下改为 (user_id, name) 唯一索引（幂等）。 */
    private void migrateNameUniques() {
        for (String table : List.of("accounts", "categories")) {
            List<String> constraints = jdbcTemplate.queryForList(
                    "SELECT tc.constraint_name FROM information_schema.table_constraints tc "
                            + "JOIN information_schema.key_column_usage kcu "
                            + "ON tc.constraint_name = kcu.constraint_name "
                            + "AND tc.table_schema = kcu.table_schema AND tc.table_name = kcu.table_name "
                            + "WHERE lower(tc.table_name) = ? AND tc.constraint_type = 'UNIQUE' "
                            + "AND lower(tc.table_schema) NOT IN ('information_schema', 'pg_catalog') "
                            + "GROUP BY tc.constraint_name "
                            + "HAVING count(*) = 1 AND max(lower(kcu.column_name)) = 'name'",
                    String.class, table);
            for (String constraint : constraints) {
                jdbcTemplate.execute("ALTER TABLE " + table + " DROP CONSTRAINT \"" + constraint + "\"");
                log.info("BillHub dropped legacy unique constraint {} on {}", constraint, table);
            }
            try {
                jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uq_" + table
                        + "_user_name ON " + table + " (user_id, name)");
            } catch (DataAccessException ex) {
                log.warn("BillHub could not create uq_{}_user_name: {}", table, ex.getMessage());
            }
        }
    }
}
