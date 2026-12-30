'use client';

import Link from 'next/link';
import { useEffect, useRef, useState } from 'react';
import { api, errorMessage, fmtTime, KIND_LABELS, SOURCE_LABELS, yuan } from '@/lib/api';
import type { Category, ImportPreview, ImportResult } from '@/lib/api';

export default function ImportPage() {
  const [categories, setCategories] = useState<Category[]>([]);
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [result, setResult] = useState<ImportResult | null>(null);
  const [force, setForce] = useState(false);
  const [busy, setBusy] = useState<'preview' | 'commit' | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [dragOver, setDragOver] = useState(false);
  const inputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    void api<Category[]>('/api/categories')
      .then(setCategories)
      .catch(() => undefined);
  }, []);

  const catName = (id: number | null) =>
    id === null ? '未分类' : categories.find((c) => c.id === id)?.name ?? `#${id}`;

  const choose = async (f: File | null) => {
    setResult(null);
    setPreview(null);
    setError(null);
    setFile(f);
    setForce(false);
    if (!f) return;
    setBusy('preview');
    try {
      const fd = new FormData();
      fd.append('file', f);
      const p = await api<ImportPreview>('/api/imports/preview', { method: 'POST', formData: fd });
      setPreview(p);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(null);
    }
  };

  const commit = async () => {
    if (!file) return;
    setBusy('commit');
    setError(null);
    try {
      const fd = new FormData();
      fd.append('file', file);
      const res = await api<ImportResult>(`/api/imports${force ? '?force=true' : ''}`, { method: 'POST', formData: fd });
      setResult(res);
      setPreview(null);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(null);
    }
  };

  const resetAll = () => {
    setResult(null);
    setPreview(null);
    setFile(null);
    setForce(false);
    setError(null);
    if (inputRef.current) inputRef.current.value = '';
  };

  const canCommit =
    preview !== null && busy === null && (preview.alreadyImported ? force : preview.newRows > 0 || preview.errorRows > 0);

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>导入账单</h1>
          <p>支持微信支付账单（CSV / XLSX，或未加密 ZIP）与支付宝账单（CSV / XLSX），自动识别编码与表头、去重、规则分类并按口径对账。</p>
        </div>
      </div>

      {error && <div className="msg msg-error">{error}</div>}

      {!result && (
        <section className="card" style={{ marginBottom: 14 }}>
          <h2>选择账单文件</h2>
          <p className="hint">微信：我 → 服务 → 钱包 → 账单 → 常见问题 → 下载账单；支付宝：我的 → 账单 → 开具交易流水证明。导出可能是 CSV 或 XLSX（微信新版为 XLSX）；带密码的压缩包或加密表格请先解除密码。</p>
          <label
            htmlFor="bill-file"
            className={dragOver ? 'dropzone drag' : 'dropzone'}
            onDragOver={(e) => {
              e.preventDefault();
              setDragOver(true);
            }}
            onDragLeave={() => setDragOver(false)}
            onDrop={(e) => {
              e.preventDefault();
              setDragOver(false);
              const f = e.dataTransfer.files?.[0] ?? null;
              if (inputRef.current) inputRef.current.value = '';
              void choose(f);
            }}
          >
            <strong>{file ? file.name : '点击选择，或把 CSV / XLSX / ZIP 拖到这里'}</strong>
            <span>{busy === 'preview' ? '正在解析账单…' : file ? '重新选择会覆盖当前预览' : '单文件不超过 20MB'}</span>
            <input
              id="bill-file"
              ref={inputRef}
              className="hidden-input"
              type="file"
              accept=".csv,.xlsx,.xls,.zip,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-excel,application/zip"
              onChange={(e) => void choose(e.target.files?.[0] ?? null)}
            />
          </label>
        </section>
      )}

      {preview && (
        <section className="card" style={{ marginBottom: 14 }}>
          <h2>
            解析预览 · {SOURCE_LABELS[preview.source] ?? preview.source}
            <span className="muted" style={{ fontWeight: 400, fontSize: 12.5, marginLeft: 8 }}>
              {preview.fileName}
            </span>
          </h2>
          <p className="hint">
            交易时间范围：{fmtTime(preview.periodStart)} ~ {fmtTime(preview.periodEnd)}
          </p>

          <div className="grid cols-4" style={{ marginBottom: 14 }}>
            <div className="stat">
              <div className="stat-label">解析行数</div>
              <div className="stat-value">{preview.totalRows}</div>
            </div>
            <div className="stat">
              <div className="stat-label">可新增</div>
              <div className="stat-value">{preview.newRows}</div>
            </div>
            <div className="stat">
              <div className="stat-label">重复跳过</div>
              <div className="stat-value">{preview.duplicateRows}</div>
            </div>
            <div className="stat">
              <div className="stat-label">异常行</div>
              <div className="stat-value">{preview.errorRows}</div>
            </div>
          </div>

          {preview.alreadyImported && (
            <div className="msg msg-info">
              这个文件之前已经导入过。重复的交易不会再次入库；如需强制重跑解析（例如规则/口径更新后），请勾选下面的选项。
            </div>
          )}
          {!preview.alreadyImported && preview.newRows === 0 && preview.errorRows === 0 && (
            <div className="msg msg-info">没有可新增的交易：所有行都已存在或为不计收支。</div>
          )}

          {preview.sample.length > 0 && (
            <div className="table-wrap" style={{ marginBottom: 14 }}>
              <table className="tbl">
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>商户 / 商品</th>
                    <th>收支</th>
                    <th className="num">金额</th>
                    <th>预测分类</th>
                    <th>状态</th>
                  </tr>
                </thead>
                <tbody>
                  {preview.sample.map((row, idx) => (
                    <tr key={idx}>
                      <td className="nowrap">{fmtTime(row.occurredAt)}</td>
                      <td>
                        <div className="tx-merchant">{row.merchant || '—'}</div>
                        <div className="tx-sub">{row.product || '—'}</div>
                      </td>
                      <td>
                        <span className={row.direction === 'expense' ? 'badge badge-expense' : row.direction === 'income' ? 'badge badge-income' : 'badge'}>
                          {row.direction === 'expense' ? '支出' : row.direction === 'income' ? '收入' : '不计收支'}
                        </span>
                      </td>
                      <td className="num">{yuan(row.amountCents)}</td>
                      <td>{catName(row.categoryId)}</td>
                      <td className="muted">{row.statusRaw || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {preview.errors.length > 0 && (
            <details style={{ marginBottom: 14 }}>
              <summary className="muted" style={{ cursor: 'pointer', fontSize: 13 }}>
                查看 {preview.errorRows} 行解析异常（不影响其余行入库）
              </summary>
              <div className="table-wrap" style={{ marginTop: 10 }}>
                <table className="tbl">
                  <thead>
                    <tr>
                      <th>行号</th>
                      <th>原因</th>
                      <th>原始内容</th>
                    </tr>
                  </thead>
                  <tbody>
                    {preview.errors.map((err) => (
                      <tr key={err.lineNo}>
                        <td className="nowrap">{err.lineNo}</td>
                        <td>{err.message}</td>
                        <td className="mono muted">{err.raw}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </details>
          )}

          <div className="row">
            <button type="button" className="btn btn-primary" disabled={!canCommit} onClick={() => void commit()}>
              {busy === 'commit'
                ? '正在导入…'
                : preview.alreadyImported
                  ? `强制重跑（新入库 ${preview.newRows} 笔）`
                  : `确认导入 ${preview.newRows} 笔新交易`}
            </button>
            {preview.alreadyImported && (
              <label className="row" style={{ gap: 6, fontSize: 13, cursor: 'pointer' }}>
                <input type="checkbox" checked={force} onChange={(e) => setForce(e.target.checked)} />
                强制重跑（force=true）
              </label>
            )}
            <button type="button" className="btn btn-ghost" disabled={busy !== null} onClick={resetAll}>
              取消
            </button>
          </div>
        </section>
      )}

      {result && (
        <section className="card" style={{ marginBottom: 14 }}>
          <h2>导入完成</h2>
          <p className="hint">
            批次 #{result.batchId} · 来源 {SOURCE_LABELS[result.source] ?? result.source} · 共解析 {result.totalRows} 行
          </p>
          <div className="grid cols-4" style={{ marginBottom: 14 }}>
            <div className="stat">
              <div className="stat-label">新增交易</div>
              <div className="stat-value">{result.insertedRows}</div>
              <div className="stat-sub">重复跳过 {result.duplicateRows} · 异常 {result.errorRows}</div>
            </div>
            <div className="stat">
              <div className="stat-label">自动分类</div>
              <div className="stat-value">{result.categorizedRows}</div>
              <div className="stat-sub">按当前规则引擎命中</div>
            </div>
            <div className="stat">
              <div className="stat-label">内部转账</div>
              <div className="stat-value">{result.transferRows}</div>
              <div className="stat-sub">全库 transfer 行数（成对出现）</div>
            </div>
            <div className="stat">
              <div className="stat-label">退款冲减</div>
              <div className="stat-value">{result.refundRows}</div>
              <div className="stat-sub">全库 refund 行数（含全额退款支出）</div>
            </div>
          </div>
          <div className="row">
            <Link className="btn btn-primary" href="/transactions">
              去交易明细
            </Link>
            <Link className="btn" href="/">
              看月度概览
            </Link>
            <button type="button" className="btn btn-ghost" onClick={resetAll}>
              再导一个
            </button>
          </div>
        </section>
      )}

      {!preview && !result && (
        <section className="card">
          <h2>导入说明</h2>
          <p className="hint" style={{ marginBottom: 0 }}>
            支持 CSV、XLSX / XLS 表格与未加密 ZIP（表格取第一个工作表）。金额统一转为整数分；支出 / 收入 / 不计收支自动归一化；同一文件按内容哈希判重，同一笔交易按「账户 + 时间 + 金额 + 方向 + 商户 + 交易单号」去重；
            导入后自动执行规则分类与 W2.5 口径对账（全额退款、退款挂回原支出、跨账户内部转账配对），结果可在交易明细里查看。
          </p>
        </section>
      )}
    </div>
  );
}
