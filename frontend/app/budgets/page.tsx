'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import BudgetBar from '@/components/BudgetBar';
import { api, errorMessage, shiftMonth, yuan } from '@/lib/api';
import type { BudgetResponse, Category } from '@/lib/api';

function centsToInput(cents: number): string {
  return (cents / 100).toFixed(2).replace(/\.00$/, '');
}

function parseYuan(raw: string): number | null {
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) return null;
  const cents = Math.round(n * 100);
  return cents > 0 ? cents : null;
}

export default function BudgetsPage() {
  const [month, setMonth] = useState<string | null>(null);
  const [data, setData] = useState<BudgetResponse | null>(null);
  const [categories, setCategories] = useState<Category[]>([]);
  const [inputs, setInputs] = useState<Record<string, string>>({});
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const reqSeq = useRef(0);
  const loadedFor = useRef<string | null>(null);

  const topExpense = useMemo(
    () => categories.filter((c) => c.kind === 'expense' && c.parentId === null),
    [categories],
  );

  const syncInputs = (b: BudgetResponse, tops: Category[]) => {
    const next: Record<string, string> = {
      total: b.total.budgetCents != null ? centsToInput(b.total.budgetCents) : '',
    };
    for (const c of tops) {
      const found = b.categories.find((x) => x.categoryId === c.id);
      next[`cat-${c.id}`] = found && found.budgetCents != null ? centsToInput(found.budgetCents) : '';
    }
    setInputs(next);
  };

  const load = useCallback(async (target: string | null) => {
    const seq = ++reqSeq.current;
    setLoading(true);
    setError(null);
    try {
      const [b, cats] = await Promise.all([
        api<BudgetResponse>(target ? `/api/budgets?month=${target}` : '/api/budgets'),
        api<Category[]>('/api/categories'),
      ]);
      if (seq !== reqSeq.current) return;
      const tops = cats.filter((c) => c.kind === 'expense' && c.parentId === null);
      loadedFor.current = b.month;
      setCategories(cats);
      setData(b);
      setMonth(b.month);
      syncInputs(b, tops);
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
    if (!message) return;
    const timer = setTimeout(() => setMessage(null), 6000);
    return () => clearTimeout(timer);
  }, [message]);

  useEffect(() => {
    return () => {
      reqSeq.current += 1;
    };
  }, []);

  const save = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!month) return;
    setError(null);
    setMessage(null);

    let totalAmountCents: number | null = null;
    const totalRaw = (inputs.total ?? '').trim();
    if (totalRaw !== '') {
      const cents = parseYuan(totalRaw);
      if (cents === null) {
        setError('总预算金额格式不正确（需为大于 0 的数字，单位：元）');
        return;
      }
      totalAmountCents = cents;
    }

    const items: { categoryId: number; amountCents: number }[] = [];
    for (const c of topExpense) {
      const raw = (inputs[`cat-${c.id}`] ?? '').trim();
      if (raw === '') continue;
      const cents = parseYuan(raw);
      if (cents === null) {
        setError(`「${c.name}」的预算金额格式不正确（需为大于 0 的数字，单位：元）`);
        return;
      }
      items.push({ categoryId: c.id, amountCents: cents });
    }

    setSaving(true);
    try {
      const res = await api<BudgetResponse>('/api/budgets', {
        method: 'PUT',
        body: { month, totalAmountCents, categories: items },
      });
      setData(res);
      syncInputs(res, topExpense);
      setMessage(
        `已保存 ${res.month} 的预算：总预算${res.total.budgetCents != null ? ' ' + yuan(res.total.budgetCents) : '未设置'}，分类预算 ${res.categories.length} 项`,
      );
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const overItems = data ? data.categories.filter((c) => c.over) : [];
  const totalOver = data?.total.over ?? false;
  const hasAnyBudget = data != null && (data.total.budgetCents != null || data.categories.length > 0);

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>月度预算</h1>
          <p>
            总预算与一级支出分类预算；已用金额复用月度报表的净额口径（子分类并入一级、退款按原支出冲减），超出预算的项会标红提醒。
          </p>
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
      {message && <div className="msg msg-ok">{message}</div>}
      {loading && !data && <div className="loading">加载中…</div>}

      {data && (
        <>
          {(overItems.length > 0 || totalOver) && (
            <div className="msg msg-error">
              {data.month} 已超预算：
              {[
                ...(totalOver ? [`总预算（超支 ${yuan(Math.abs(data.total.remainingCents ?? 0))}）`] : []),
                ...overItems.map((c) => `${c.name}（超支 ${yuan(Math.abs(c.remainingCents ?? 0))}）`),
              ].join('、')}
            </div>
          )}

          <div className="grid cols-2" style={{ alignItems: 'start' }}>
            <section className="card">
              <h2>预算使用情况</h2>
              <p className="hint">{data.month}；已用金额 = 当月净支出（毛额 − 退款冲减）。</p>
              {!hasAnyBudget && (
                <div className="empty" style={{ padding: '22px 8px' }}>
                  <strong>本月还没有设置预算</strong>
                  <div>在右侧填写总预算或分类预算，保存后这里会显示进度与超限提醒。</div>
                </div>
              )}
              {hasAnyBudget && (
                <div>
                  {data.total.budgetCents != null && (
                    <div className="budget-row">
                      <span className="budget-name">总预算</span>
                      <div>
                        <BudgetBar percent={data.total.percent ?? 0} over={data.total.over} />
                        <div className="tx-sub">
                          已用 {yuan(data.total.spentCents)} / 预算 {yuan(data.total.budgetCents)} ·{' '}
                          {data.total.percent}%
                        </div>
                      </div>
                      <div className="budget-nums">
                        {data.total.over ? (
                          <span className="budget-over">
                            超支 {yuan(Math.abs(data.total.remainingCents ?? 0))}
                          </span>
                        ) : (
                          <>
                            剩余 <strong>{yuan(data.total.remainingCents ?? 0)}</strong>
                          </>
                        )}
                      </div>
                    </div>
                  )}
                  {data.categories.map((c) => (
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
                          <span className="budget-over">
                            超支 {yuan(Math.abs(c.remainingCents ?? 0))}
                          </span>
                        ) : (
                          <>
                            剩余 <strong>{yuan(c.remainingCents ?? 0)}</strong>
                          </>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className="card">
              <h2>设置 {data.month} 预算</h2>
              <p className="hint">
                保存会整体替换该月预算：清空某项即取消该项预算；金额单位为元，可带小数。只支持一级支出分类，子分类支出自动并入所属一级分类。
              </p>
              <form onSubmit={save}>
                <div className="field" style={{ marginBottom: 12 }}>
                  <span>总预算（元）</span>
                  <input
                    className="input"
                    inputMode="decimal"
                    placeholder="如 3000"
                    value={inputs.total ?? ''}
                    onChange={(e) => setInputs({ ...inputs, total: e.target.value })}
                  />
                </div>
                <div className="budget-form-grid">
                  {topExpense.map((c) => (
                    <label className="field" key={c.id}>
                      {c.name}
                      <input
                        className="input"
                        inputMode="decimal"
                        placeholder="不设留空"
                        value={inputs[`cat-${c.id}`] ?? ''}
                        onChange={(e) => setInputs({ ...inputs, [`cat-${c.id}`]: e.target.value })}
                      />
                    </label>
                  ))}
                </div>
                <div className="row" style={{ marginTop: 14 }}>
                  <button className="btn btn-primary" type="submit" disabled={saving}>
                    {saving ? '保存中…' : '保存预算'}
                  </button>
                </div>
              </form>
            </section>
          </div>
        </>
      )}
    </div>
  );
}
