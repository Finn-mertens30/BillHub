'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, errorMessage, fmtTime, KIND_LABELS, yuan } from '@/lib/api';
import type { Category, Tx, TxPage } from '@/lib/api';

interface Filters {
  month: string;
  direction: string;
  kind: string;
  q: string;
}

const EMPTY_FILTERS: Filters = { month: '', direction: '', kind: '', q: '' };

interface CategoryOption {
  id: number;
  label: string;
}

export default function TransactionsPage() {
  const [categories, setCategories] = useState<Category[]>([]);
  const [draft, setDraft] = useState<Filters>(EMPTY_FILTERS);
  const [filters, setFilters] = useState<Filters>(EMPTY_FILTERS);
  const [items, setItems] = useState<Tx[]>([]);
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const seq = useRef(0);

  useEffect(() => {
    void api<Category[]>('/api/categories')
      .then(setCategories)
      .catch((e) => setError(errorMessage(e)));
    return () => {
      seq.current += 1;
    };
  }, []);

  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(null), 5000);
    return () => clearTimeout(timer);
  }, [message]);

  const buildQuery = useCallback((f: Filters, cursor: string | null) => {
    const params = new URLSearchParams();
    if (f.month) params.set('month', f.month);
    if (f.direction) params.set('direction', f.direction);
    if (f.kind) params.set('kind', f.kind);
    if (f.q.trim()) params.set('q', f.q.trim());
    params.set('limit', '50');
    if (cursor) params.set('cursor', cursor);
    return params.toString();
  }, []);

  const load = useCallback(
    async (f: Filters) => {
      const mySeq = ++seq.current;
      setLoading(true);
      setError(null);
      try {
        const page = await api<TxPage>(`/api/transactions?${buildQuery(f, null)}`);
        if (mySeq !== seq.current) return;
        setItems(page.items);
        setNextCursor(page.nextCursor);
      } catch (e) {
        if (mySeq === seq.current) setError(errorMessage(e));
      } finally {
        if (mySeq === seq.current) setLoading(false);
      }
    },
    [buildQuery],
  );

  useEffect(() => {
    void load(filters);
  }, [filters, load]);

  const loadMore = async () => {
    if (!nextCursor || loadingMore) return;
    setLoadingMore(true);
    setError(null);
    try {
      const page = await api<TxPage>(`/api/transactions?${buildQuery(filters, nextCursor)}`);
      setItems((prev) => [...prev, ...page.items]);
      setNextCursor(page.nextCursor);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setLoadingMore(false);
    }
  };

  const optionsByKind = useMemo(() => {
    const make = (kind: 'expense' | 'income'): CategoryOption[] => {
      const options: CategoryOption[] = [];
      const tops = categories.filter((c) => c.kind === kind && c.parentId === null);
      for (const top of tops) {
        options.push({ id: top.id, label: top.name });
        for (const child of categories.filter((c) => c.parentId === top.id)) {
          options.push({ id: child.id, label: `└ ${child.name}` });
        }
      }
      return options;
    };
    return { expense: make('expense'), income: make('income') };
  }, [categories]);

  const patchTx = async (tx: Tx, body: Record<string, unknown>, okText: string) => {
    setBusyId(tx.id);
    setError(null);
    try {
      const updated = await api<Tx>(`/api/transactions/${tx.id}`, { method: 'PATCH', body });
      setItems((prev) => prev.map((it) => (it.id === updated.id ? updated : it)));
      setMessage(okText);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusyId(null);
    }
  };

  const changeCategory = (tx: Tx, raw: string) => {
    const categoryId = raw === '' ? null : Number(raw);
    const name = categoryId === null ? '未分类' : categories.find((c) => c.id === categoryId)?.name ?? '';
    void patchTx(tx, { categoryId }, `已把「${tx.merchant || tx.product || '这笔交易'}」的分类改为「${name}」并锁定`);
  };

  const unlockCategory = (tx: Tx) => {
    void patchTx(tx, { categoryLocked: false }, '已解锁分类，并按当前规则重新计算');
  };

  const learnRule = async (tx: Tx) => {
    setBusyId(tx.id);
    setError(null);
    try {
      const res = await api<{ rule: { keyword: string; categoryName: string | null }; reclassified: number }>(
        `/api/transactions/${tx.id}/learn-rule`,
        { method: 'POST', body: {} },
      );
      setMessage(
        `已学成规则「${res.rule.keyword}」→「${res.rule.categoryName ?? ''}」，并重算了 ${res.reclassified} 笔历史交易`,
      );
      void load(filters);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusyId(null);
    }
  };

  const unlockKind = async (tx: Tx) => {
    setBusyId(tx.id);
    setError(null);
    try {
      await api<Tx>(`/api/transactions/${tx.id}`, { method: 'PATCH', body: { kindLocked: false } });
      setMessage('已解锁口径，并重新对账');
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusyId(null);
    }
    void load(filters);
  };

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>交易明细</h1>
          <p>改分类会锁定该笔交易（规则重算不再覆盖）；「学成规则」会用这笔的商户名生成 priority 10 的规则并重算历史。</p>
        </div>
      </div>

      <form
        className="filters"
        onSubmit={(e) => {
          e.preventDefault();
          setFilters({ ...draft });
        }}
      >
        <label className="field">
          月份
          <input
            className="input"
            type="month"
            value={draft.month}
            onChange={(e) => setDraft({ ...draft, month: e.target.value })}
          />
        </label>
        <label className="field">
          收支
          <select className="input" value={draft.direction} onChange={(e) => setDraft({ ...draft, direction: e.target.value })}>
            <option value="">全部</option>
            <option value="expense">支出</option>
            <option value="income">收入</option>
            <option value="neutral">不计收支</option>
          </select>
        </label>
        <label className="field">
          口径
          <select className="input" value={draft.kind} onChange={(e) => setDraft({ ...draft, kind: e.target.value })}>
            <option value="">全部</option>
            <option value="normal">正常</option>
            <option value="transfer">内部转账</option>
            <option value="refund">退款冲减</option>
            <option value="neutral">不计收支</option>
          </select>
        </label>
        <label className="field">
          关键词
          <input
            className="input"
            value={draft.q}
            onChange={(e) => setDraft({ ...draft, q: e.target.value })}
            placeholder="商户 / 商品 / 备注"
            style={{ minWidth: 180 }}
          />
        </label>
        <button className="btn btn-primary" type="submit">
          查询
        </button>
        <button
          className="btn btn-ghost"
          type="button"
          onClick={() => {
            setDraft(EMPTY_FILTERS);
            setFilters(EMPTY_FILTERS);
          }}
        >
          清空条件
        </button>
        <span className="muted" style={{ marginLeft: 'auto', fontSize: 12.5 }}>
          {loading ? '查询中…' : `已加载 ${items.length} 笔${nextCursor ? '，还有更多' : ''}`}
        </span>
      </form>

      {error && <div className="msg msg-error">{error}</div>}
      {message && <div className="msg msg-ok">{message}</div>}

      <div className="table-wrap">
        <table className="tbl tbl-cards tbl-tx">
          <thead>
            <tr>
              <th>时间</th>
              <th>商户 / 商品</th>
              <th>分类</th>
              <th>口径</th>
              <th className="num">金额</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {items.map((tx) => {
              const neutralDir = tx.direction === 'neutral';
              const options = tx.direction === 'expense' ? optionsByKind.expense : optionsByKind.income;
              const amountClass = tx.direction === 'income' ? 'amt-in' : tx.direction === 'neutral' ? 'amt-muted' : '';
              const prefix = tx.direction === 'income' ? '+' : tx.direction === 'expense' ? '-' : '';
              const busy = busyId === tx.id;
              const hasActions = (!neutralDir && tx.categoryId !== null) || tx.categoryLocked || tx.kindLocked;
              return (
                <tr key={tx.id}>
                  <td className="nowrap tx-time">{fmtTime(tx.occurredAt)}</td>
                  <td className="tx-main">
                    <div className="tx-merchant">{tx.merchant || '—'}</div>
                    <div className="tx-sub">{tx.product || tx.note || tx.statusRaw || '—'}</div>
                  </td>
                  <td className="tx-cat">
                    {neutralDir ? (
                      <span className="muted">—</span>
                    ) : (
                      <select
                        className="input input-sm"
                        aria-label="修改分类"
                        value={tx.categoryId ?? ''}
                        disabled={busy}
                        onChange={(e) => changeCategory(tx, e.target.value)}
                      >
                        <option value="">未分类</option>
                        {options.map((o) => (
                          <option key={o.id} value={o.id}>
                            {o.label}
                          </option>
                        ))}
                      </select>
                    )}
                  </td>
                  <td className="tx-kind">
                    <span className={`badge badge-${tx.kind}`}>{KIND_LABELS[tx.kind] ?? tx.kind}</span>
                    {!neutralDir && tx.categoryLocked && (
                      <span className="badge badge-locked" title="分类为手动指定，规则重算不会覆盖">
                        分类已锁定
                      </span>
                    )}
                    {tx.kindLocked && (
                      <span className="badge badge-locked" title="口径为手动指定，自动对账不会覆盖">
                        口径已锁定
                      </span>
                    )}
                  </td>
                  <td className={`num ${amountClass} tx-amount`}>
                    {prefix}
                    {yuan(tx.amountCents)}
                  </td>
                  <td className="tx-actions">
                    {hasActions && (
                      <div className="row tx-action-row">
                        {!neutralDir && tx.categoryId !== null && (
                          <button
                            type="button"
                            className="btn btn-sm btn-ghost"
                            disabled={busy}
                            onClick={() => void learnRule(tx)}
                            title="用这笔交易的商户名生成规则（priority 10），并重算历史"
                          >
                            学成规则
                          </button>
                        )}
                        {tx.categoryLocked && (
                          <button
                            type="button"
                            className="btn btn-sm btn-ghost"
                            disabled={busy}
                            onClick={() => unlockCategory(tx)}
                            title="解锁后按当前规则重新分类"
                          >
                            解锁分类
                          </button>
                        )}
                        {tx.kindLocked && (
                          <button
                            type="button"
                            className="btn btn-sm btn-ghost"
                            disabled={busy}
                            onClick={() => void unlockKind(tx)}
                            title="解锁后参与自动对账"
                          >
                            解锁口径
                          </button>
                        )}
                      </div>
                    )}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
        {!loading && items.length === 0 && <div className="empty">没有符合条件的交易</div>}
      </div>

      {nextCursor && (
        <div className="row" style={{ justifyContent: 'center', marginTop: 16 }}>
          <button type="button" className="btn" onClick={() => void loadMore()} disabled={loadingMore}>
            {loadingMore ? '加载中…' : '加载更多'}
          </button>
        </div>
      )}
    </div>
  );
}
