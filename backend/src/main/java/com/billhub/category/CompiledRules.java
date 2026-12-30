package com.billhub.category;

import java.util.List;
import java.util.Locale;

/**
 * 已按 priority 升序、id 升序排好的规则快照，供批量分类使用。
 * 匹配规则：规则关键词（不区分大小写）包含于交易对应字段即命中；field=any 时匹配 商户/商品/备注/交易状态 任一字段。规则所选分类的 kind 必须与交易方向一致
 * （支出类分类只匹配支出交易，收入类分类只匹配收入交易），因此同一关键词可以分别在支出侧和收入侧各配一条规则。
 */
public final class CompiledRules {

    public record Rule(long id, String keywordLower, String field, long categoryId, String categoryKind, int priority) {
    }

    private final List<Rule> rules;

    public CompiledRules(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public int size() {
        return rules.size();
    }

    /**
     * @param direction expense / income / neutral
     * @return 命中的分类 id；未命中返回 null
     */
    public Long match(String direction, String merchant, String product, String note, String statusRaw) {
        if (direction == null || "neutral".equals(direction)) {
            return null;
        }
        String m = lower(merchant);
        String p = lower(product);
        String n = lower(note);
        String s = lower(statusRaw);
        for (Rule rule : rules) {
            if (!rule.categoryKind().equals(direction)) {
                continue;
            }
            String kw = rule.keywordLower();
            boolean hit = switch (rule.field()) {
                case "merchant" -> m.contains(kw);
                case "product" -> p.contains(kw);
                case "note" -> n.contains(kw);
                case "status" -> s.contains(kw);
                default -> m.contains(kw) || p.contains(kw) || n.contains(kw) || s.contains(kw);
            };
            if (hit) {
                return rule.categoryId();
            }
        }
        return null;
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
