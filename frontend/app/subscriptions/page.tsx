'use client';

import Link from 'next/link';
import { useCallback, useEffect, useState } from 'react';
import { api, CYCLE_LABELS, errorMessage, yuan } from '@/lib/api';
import type { DetectResult, Subscription, SubscriptionList } from '@/lib/api';

const GROUPS: { status: string; title: string; hint: string }[] = [
  {
    status: 'candidate',
    title: '待确认候选',
    hint: '按「同商户 + 同金额 + 稳定周期」推导；确认后计入月均开销，忽略后不再提示。',
  },
  {
    status: 'active',
    title: '已确认订阅',
    hint: '超过预计扣款日 + 宽限期仍未扣款，重新检测时会自动标记为已结束。',
  },
  {
    status: 'ignored',
    title: '已忽略',
    hint: '不计入月均开销，也不会被自动结束。',
  },
  {
    status: 'ended',
    title: '已结束',
    hint: '若之后又有新扣款，重新检测会自动恢复为已确认。',
  },
];

export default function SubscriptionsPage() {
  const [data, setData] = useState<SubscriptionList | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setData(await api<SubscriptionList>('/api/subscriptions'));
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(null), 6000);
    return () => clearTimeout(timer);
  }, [message]);

  const redetect = async () => {
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      const r = await api<DetectResult>('/api/subscriptions/detect', { method: 'POST' });
      await load();
      setMessage(
        `重新检测完成：识别 ${r.detected} 个周期扣款（新增 ${r.created}，更新 ${r.updated}，移除 ${r.removed}，结束 ${r.ended}）`,
      );
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  const changeStatus = async (sub: Subscription, status: string, okText: string) => {
    setError(null);
    setMessage(null);
    try {
      await api<Subscription>(`/api/subscriptions/${sub.id}`, { method: 'PATCH', body: { status } });
      await load();
      setMessage(okText);
    } catch (e) {
      setError(errorMessage(e));
    }
  };

  const renderActions = (s: Subscription) => {
    if (s.status === 'candidate') {
      return (
        <>
          <button
            type="button"
            className="btn btn-sm btn-primary"
            onClick={() => void changeStatus(s, 'active', `已确认「${s.merchantKey}」，计入月均开销`)}
          >
            确认
          </button>{' '}
          <button
            type="button"
            className="btn btn-sm"
            onClick={() => void changeStatus(s, 'ignored', `已忽略「${s.merchantKey}」`)}
          >
            忽略
          </button>
        </>
      );
    }
    if (s.status === 'active') {
      return (
        <>
          <button
            type="button"
            className="btn btn-sm"
            onClick={() => void changeStatus(s, 'ignored', `已忽略「${s.merchantKey}」，不再计入月均开销`)}
          >
            忽略
          </button>{' '}
          <button
            type="button"
            className="btn btn-sm"
            onClick={() => void changeStatus(s, 'ended', `已结束「${s.merchantKey}」`)}
          >
            结束
          </button>
        </>
      );
    }
    if (s.status === 'ignored') {
      return (
        <button
          type="button"
          className="btn btn-sm"
          onClick={() => void changeStatus(s, 'active', `已恢复确认「${s.merchantKey}」`)}
        >
          恢复确认
        </button>
      );
    }
    return (
      <button
        type="button"
        className="btn btn-sm"
        onClick={() => void changeStatus(s, 'active', `已重新确认「${s.merchantKey}」`)}
      >
        重新确认
      </button>
    );
  };

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>订阅扣款</h1>
          <p>
            从正常支出里识别「同商户、同金额、间隔稳定」的周期扣款（每周 / 每两周 / 每月 / 每季度 / 每年）。
            确认后计入月均开销；已确认的订阅超过预计扣款日 + 宽限期仍无扣款会自动结束。
          </p>
        </div>
        <div className="row">
          <Link className="btn" href="/import">
            导入账单
          </Link>
          <button type="button" className="btn btn-primary" disabled={busy} onClick={() => void redetect()}>
            {busy ? '检测中…' : '重新检测'}
          </button>
        </div>
      </div>

      {error && <div className="msg msg-error">{error}</div>}
      {message && <div className="msg msg-ok">{message}</div>}

      {loading && !data && <div className="loading">加载中…</div>}

      {data && (
        <>
          <div className="grid cols-4" style={{ marginBottom: 14 }}>
            <div className="stat">
              <div className="stat-label">已确认订阅</div>
              <div className="stat-value">{data.summary.activeCount}</div>
              <div className="stat-sub">
                待确认 {data.summary.candidateCount} · 已忽略 {data.summary.ignoredCount} · 已结束{' '}
                {data.summary.endedCount}
              </div>
            </div>
            <div className="stat">
              <div className="stat-label">月均开销</div>
              <div className="stat-value">{yuan(data.summary.monthlyCostCents)}</div>
              <div className="stat-sub">只统计已确认订阅，按周期折算</div>
            </div>
            <div className="stat">
              <div className="stat-label">年化开销</div>
              <div className="stat-value">{yuan(data.summary.yearlyCostCents)}</div>
              <div className="stat-sub">月均 × 12</div>
            </div>
            <div className="stat">
              <div className="stat-label">待确认候选</div>
              <div className="stat-value">{data.summary.candidateCount}</div>
              <div className="stat-sub">确认或忽略后不再提示</div>
            </div>
          </div>

          {data.items.length === 0 && (
            <div className="card empty">
              <strong>还没有识别到周期扣款</strong>
              <div>
                至少需要同一商户、同一金额的 2 笔正常支出，且间隔稳定（例如每月一次）。先导入更多月份的账单再试试。
              </div>
              <div className="row" style={{ justifyContent: 'center', marginTop: 16 }}>
                <Link className="btn btn-primary" href="/import">
                  去导入账单
                </Link>
              </div>
            </div>
          )}

          {GROUPS.map((g) => {
            const items = data.items.filter((s) => s.status === g.status);
            if (items.length === 0) return null;
            return (
              <section className="card" key={g.status} style={{ marginBottom: 14 }}>
                <h2>
                  {g.title} · {items.length}
                </h2>
                <p className="hint">{g.hint}</p>
                <div className="table-wrap">
                  <table className="tbl tbl-cards tbl-sub">
                    <thead>
                      <tr>
                        <th>商户 / 分类</th>
                        <th className="num">金额</th>
                        <th>周期</th>
                        <th className="num">扣款次数</th>
                        <th>上次扣款</th>
                        <th>下次预计</th>
                        <th className="num">置信度</th>
                        <th>操作</th>
                      </tr>
                    </thead>
                    <tbody>
                      {items.map((s) => (
                        <tr key={s.id}>
                          <td className="sub-main">
                            <div className="tx-merchant">{s.merchantKey}</div>
                            <div className="tx-sub">{s.categoryName ?? '未分类'}</div>
                          </td>
                          <td className="num sub-amount">{yuan(s.amountCents)}</td>
                          <td className="nowrap sub-meta" data-label="周期">
                            {CYCLE_LABELS[s.cycle] ?? s.cycle}
                          </td>
                          <td className="num sub-meta" data-label="扣款次数">
                            {s.chargeCount}
                          </td>
                          <td className="nowrap sub-meta" data-label="上次扣款">
                            {s.lastChargedOn ?? '—'}
                            <div className="tx-sub">首次 {s.firstChargedOn ?? '—'}</div>
                          </td>
                          <td className="nowrap sub-meta" data-label="下次预计">
                            {s.nextExpectedOn ?? '—'}
                          </td>
                          <td className="num sub-meta" data-label="置信度">
                            {Math.round(s.confidence * 100)}%
                          </td>
                          <td className="nowrap sub-actions">{renderActions(s)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            );
          })}
        </>
      )}
    </div>
  );
}
