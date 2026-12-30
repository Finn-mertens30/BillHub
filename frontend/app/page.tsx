'use client';

import Link from 'next/link';
import { useCallback, useEffect, useRef, useState } from 'react';
import BudgetBar from '@/components/BudgetBar';
import ShareDonut from '@/components/ShareDonut';
import TrendChart from '@/components/TrendChart';
import { api, errorMessage, shiftMonth, yuan } from '@/lib/api';
import type { BudgetResponse, MonthlyReport, TrendPoint, TrendResponse } from '@/lib/api';

export default function DashboardPage() {
  const [month, setMonth] = useState<string | null>(null);
  const [report, setReport] = useState<MonthlyReport | null>(null);
  const [trend, setTrend] = useState<TrendPoint[]>([]);
  const [budget, setBudget] = useState<BudgetResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const reqSeq = useRef(0);
  const loadedFor = useRef<string | null>(null);

  const load = useCallback(async (target: string | null) => {
    const seq = ++reqSeq.current;
    setLoading(true);
    setError(null);
    try {
      const r = await api<MonthlyReport>(target ? `/api/reports/monthly?month=${target}` : '/api/reports/monthly');
      if (seq !== reqSeq.current) return;
      const [t, b] = await Promise.all([
        api<TrendResponse>(`/api/reports/trend?months=12&endMonth=${r.month}`),
        api<BudgetResponse>(`/api/budgets?month=${r.month}`),
      ]);
      if (seq !== reqSeq.current) return;
      loadedFor.current = r.month;
      setMonth(r.month);
      setReport(r);
      setTrend(t.months);
      setBudget(b);
    } catch (e) {
      if (seq === reqSeq.current) setError(errorMessage(e));
    } finally {
      if (seq === reqSeq.current) setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (month !== null && loadedFor.current === month) return;
    void load(month);
  }, [month, load]);

  useEffect(() => {
    return () => {
      reqSeq.current += 1;
    };
  }, []);

  const summary = report?.summary;
  const isEmpty =
    report !== null &&
    report.expenseCategories.length === 0 &&
    report.incomeCategories.length === 0 &&
    (summary?.expenseGrossCents ?? 0) === 0 &&
    (summary?.incomeCents ?? 0) === 0;

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>月度概览</h1>
          <p>按净额口径统计：已全额退款与内部转账不计入，退款入账按原支出的月份与分类冲减。</p>
        </div>
        <div className="monthbar" aria-label="切换月份">
          <button type="button" aria-label="上一月" onClick={() => month && setMonth(shiftMonth(month, -1))}>
            ‹
          </button>
          <input
            type="month"
            aria-label="选择月份"
            value={month ?? ''}
            onChange={(e) => {
              if (e.target.value) setMonth(e.target.value);
            }}
          />
          <button type="button" aria-label="下一月" onClick={() => month && setMonth(shiftMonth(month, 1))}>
            ›
          </button>
        </div>
      </div>

      {error && <div className="msg msg-error">{error}</div>}
      {loading && !report && <div className="loading">加载中…</div>}

      {report && summary && !isEmpty && (
        <>
          <div className="grid cols-4" style={{ marginBottom: 14 }}>
            <div className="stat">
              <div className="stat-label">净支出</div>
              <div className="stat-value">{yuan(summary.expenseNetCents)}</div>
              <div className="stat-sub">
                毛额 {yuan(summary.expenseGrossCents)} − 退款冲减 {yuan(summary.refundOffsetCents)}
              </div>
            </div>
            <div className="stat">
              <div className="stat-label">收入</div>
              <div className="stat-value">{yuan(summary.incomeCents)}</div>
              <div className="stat-sub">不含退款入账与内部转账</div>
            </div>
            <div className={summary.balanceCents < 0 ? 'stat stat-neg' : 'stat'}>
              <div className="stat-label">结余</div>
              <div className="stat-value">{yuan(summary.balanceCents)}</div>
              <div className="stat-sub">收入 − 净支出</div>
            </div>
            <div className="stat">
              <div className="stat-label">退款冲减</div>
              <div className="stat-value">{yuan(summary.refundOffsetCents)}</div>
              <div className="stat-sub">按原支出月份冲减</div>
            </div>
          </div>

          {budget && (budget.total.budgetCents != null || budget.categories.length > 0) && (
            <BudgetCard budget={budget} />
          )}

          <div className="grid cols-2" style={{ marginBottom: 14 }}>
            <section className="card">
              <h2>支出分类占比</h2>
              <p className="hint">子分类并入一级分类展示，未分类单独成桶。</p>
              <ShareDonut
                items={report.expenseCategories}
                centerLabel="净支出"
                centerValueCents={summary.expenseNetCents}
                emptyText="本月没有支出"
              />
            </section>
            <section className="card">
              <h2>收入构成</h2>
              <p className="hint">只统计正常收入；退款入账已用于冲减支出。</p>
              <ShareDonut
                items={report.incomeCategories}
                centerLabel="收入"
                centerValueCents={summary.incomeCents}
                emptyText="本月没有收入"
              />
            </section>
          </div>

          <section className="card">
            <h2>近 12 个月趋势</h2>
            <p className="hint">
              截至 {report.month}；柱为净支出，线为收入{loading ? ' · 更新中…' : ''}
            </p>
            <TrendChart points={trend} />
          </section>
        </>
      )}

      {report && summary && isEmpty && (
        <div className="card empty">
          <strong>这个月还没有账单数据</strong>
          <div>
            {report.month} 里没有产生收支。可以切换到其他月份，或者先把微信 / 支付宝的账单 CSV 传进来。
          </div>
          <div className="row" style={{ justifyContent: 'center', marginTop: 16 }}>
            <Link className="btn btn-primary" href="/import">
              去导入账单
            </Link>
            <Link className="btn" href="/transactions">
              查看全部交易
            </Link>
          </div>
        </div>
      )}
    </div>
  );
}

function BudgetCard({ budget }: { budget: BudgetResponse }) {
  const overItems = budget.categories.filter((c) => c.over);
  const totalOver = budget.total.over;
  return (
    <section className="card" style={{ marginBottom: 14 }}>
      <div className="card-head">
        <div>
          <h2>预算执行</h2>
          <p className="hint" style={{ marginBottom: 0 }}>
            {budget.month}；已用金额 = 净支出，超限项会标红。
          </p>
        </div>
        <Link className="btn btn-sm" href="/budgets">
          管理预算
        </Link>
      </div>
      {(overItems.length > 0 || totalOver) && (
        <div className="msg msg-error" style={{ margin: '12px 0 8px' }}>
          本月有 {overItems.length + (totalOver ? 1 : 0)} 项超出预算：
          {[
            ...(totalOver ? [`总预算（超支 ${yuan(Math.abs(budget.total.remainingCents ?? 0))}）`] : []),
            ...overItems.map((c) => `${c.name}（超支 ${yuan(Math.abs(c.remainingCents ?? 0))}）`),
          ].join('、')}
        </div>
      )}
      <div style={{ marginTop: 10 }}>
        {budget.total.budgetCents != null && (
          <div className="budget-row">
            <span className="budget-name">总预算</span>
            <div>
              <BudgetBar percent={budget.total.percent ?? 0} over={budget.total.over} />
              <div className="tx-sub">
                已用 {yuan(budget.total.spentCents)} / 预算 {yuan(budget.total.budgetCents)} ·{' '}
                {budget.total.percent}%
              </div>
            </div>
            <div className="budget-nums">
              {budget.total.over ? (
                <span className="budget-over">超支 {yuan(Math.abs(budget.total.remainingCents ?? 0))}</span>
              ) : (
                <>
                  剩余 <strong>{yuan(budget.total.remainingCents ?? 0)}</strong>
                </>
              )}
            </div>
          </div>
        )}
        {budget.categories.map((c) => (
          <div className="budget-row" key={c.categoryId}>
            <span className="budget-name">{c.name}</span>
            <div>
              <BudgetBar percent={c.percent ?? 0} over={c.over} />
              <div className="tx-sub">
                已用 {yuan(c.spentCents)} / 预算 {yuan(c.budgetCents ?? 0)} · {c.percent}%
              </div>
            </div>
            <div className="budget-nums">
              {c.over ? (
                <span className="budget-over">超支 {yuan(Math.abs(c.remainingCents ?? 0))}</span>
              ) : (
                <>
                  剩余 <strong>{yuan(c.remainingCents ?? 0)}</strong>
                </>
              )}
            </div>
          </div>
        ))}
      </div>
    </section>
  );
}
