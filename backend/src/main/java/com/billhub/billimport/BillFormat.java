package com.billhub.billimport;

import java.util.Map;

/**
 * 支持的账单来源及其列名布局（列名均按 normalizeHeader 归一化后的形式）。
 */
public enum BillFormat {

    WECHAT("wechat", "微信支付", "wechat", Map.ofEntries(
            Map.entry("time", "交易时间"),
            Map.entry("transType", "交易类型"),
            Map.entry("merchant", "交易对方"),
            Map.entry("product", "商品"),
            Map.entry("direction", "收/支"),
            Map.entry("amount", "金额(元)"),
            Map.entry("payMethod", "支付方式"),
            Map.entry("status", "当前状态"),
            Map.entry("externalId", "交易单号"),
            Map.entry("merchantOrderId", "商户单号"),
            Map.entry("note", "备注"))),

    ALIPAY("alipay", "支付宝", "alipay", Map.ofEntries(
            Map.entry("time", "交易时间"),
            Map.entry("transType", "交易分类"),
            Map.entry("merchant", "交易对方"),
            Map.entry("product", "商品说明"),
            Map.entry("direction", "收/支"),
            Map.entry("amount", "金额"),
            Map.entry("payMethod", "收/付款方式"),
            Map.entry("status", "交易状态"),
            Map.entry("externalId", "交易订单号"),
            Map.entry("merchantOrderId", "商家订单号"),
            Map.entry("note", "备注")));

    private final String code;
    private final String accountName;
    private final String accountType;
    private final Map<String, String> layout;

    BillFormat(String code, String accountName, String accountType, Map<String, String> layout) {
        this.code = code;
        this.accountName = accountName;
        this.accountType = accountType;
        this.layout = layout;
    }

    public String code() {
        return code;
    }

    public String accountName() {
        return accountName;
    }

    public String accountType() {
        return accountType;
    }

    public Map<String, String> layout() {
        return layout;
    }
}
