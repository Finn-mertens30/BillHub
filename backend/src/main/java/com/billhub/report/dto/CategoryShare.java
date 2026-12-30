package com.billhub.report.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 分类占比项。一级分类（或未分类，categoryId=null）为顶层节点，其子分类放在 children 里；
 * percent 为占该方向总额（支出净额 / 收入）的百分比，保留两位小数。
 */
public record CategoryShare(
        Long categoryId,
        String name,
        long amountCents,
        BigDecimal percent,
        List<CategoryShare> children) {
}
