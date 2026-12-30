package com.billhub.reconcile;

/**
 * 一次对账的结果统计。
 *
 * @param transferGroups 配成的内部转账组数
 * @param transferRows   本轮标记为 transfer 的行数（= 组数 × 2）
 * @param refundRows     本轮标记为 refund 的行数（全额退款支出 + 挂接到原支出的退款入账）
 * @param resetRows      对账开始时清掉的旧自动标记行数（幂等重算的中间量）
 */
public record ReconcileResult(int transferGroups, int transferRows, int refundRows, int resetRows) {
}
