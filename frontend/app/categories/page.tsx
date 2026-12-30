'use client';

import { useCallback, useEffect, useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { api, errorMessage, FIELD_LABELS } from '@/lib/api';
import type { Category, CategoryKind, Rule } from '@/lib/api';

const FIELD_OPTIONS = ['any', 'merchant', 'product', 'note', 'status'];
const RULE_PAGE = 20;

export default function CategoriesPage() {
  const [categories, setCategories] = useState<Category[]>([]);
  const [rules, setRules] = useState<Rule[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  // 新增分类表单
  const [catName, setCatName] = useState('');
  const [catKind, setCatKind] = useState<CategoryKind>('expense');
  const [catParent, setCatParent] = useState('');
  const [catSort, setCatSort] = useState('');

  // 新增规则表单
  const [ruleKeyword, setRuleKeyword] = useState('');
  const [ruleField, setRuleField] = useState('any');
  const [ruleCategoryId, setRuleCategoryId] = useState('');
  const [rulePriority, setRulePriority] = useState('10');

  // 规则筛选
  const [originFilter, setOriginFilter] = useState<'all' | 'user' | 'seed'>('all');
  const [ruleQuery, setRuleQuery] = useState('');
  const [ruleLimit, setRuleLimit] = useState(RULE_PAGE);

  const reloadCats = useCallback(async () => {
    setCategories(await api<Category[]>('/api/categories'));
  }, []);
  const reloadRules = useCallback(async () => {
    setRules(await api<Rule[]>('/api/rules'));
  }, []);

  useEffect(() => {
    Promise.all([reloadCats(), reloadRules()]).catch((e) => setError(errorMessage(e)));
  }, [reloadCats, reloadRules]);

  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(() => setMessage(null), 5000);
    return () => clearTimeout(timer);
  }, [message]);

  const topCategories = useMemo(
    () => categories.filter((c) => c.kind === catKind && c.parentId === null),
    [categories, catKind],
  );

  const optionGroups = useMemo(() => {
    const flat = (kind: CategoryKind) =>
      categories
        .filter((c) => c.kind === kind && c.parentId === null)
        .flatMap((top) => [
          { id: top.id, label: top.name },
          ...categories.filter((c) => c.parentId === top.id).map((ch) => ({ id: ch.id, label: `└ ${ch.name}` })),
        ]);
    return { expense: flat('expense'), income: flat('income') };
  }, [categories]);

  const filteredRules = useMemo(() => {
    const q = ruleQuery.trim().toLowerCase();
    return rules.filter((r) => {
      if (originFilter !== 'all' && r.origin !== originFilter) return false;
      if (q && !r.keyword.toLowerCase().includes(q) && !(r.categoryName ?? '').toLowerCase().includes(q)) return false;
      return true;
    });
  }, [rules, originFilter, ruleQuery]);

  // 筛选条件变化时回到第一页
  useEffect(() => {
    setRuleLimit(RULE_PAGE);
  }, [originFilter, ruleQuery]);

  const visibleRules = useMemo(() => filteredRules.slice(0, ruleLimit), [filteredRules, ruleLimit]);

  const addCategory = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);
    const name = catName.trim();
    if (!name) {
      setError('请填写分类名称');
      return;
    }
    try {
      await api<Category>('/api/categories', {
        method: 'POST',
        body: {
          name,
          kind: catKind,
          parentId: catParent ? Number(catParent) : null,
          sort: catSort.trim() === '' ? undefined : Number(catSort),
        },
      });
      setCatName('');
      setCatSort('');
      await reloadCats();
      setMessage(`已新增分类「${name}」`);
    } catch (err) {
      setError(errorMessage(err));
    }
  };

  const removeCategory = async (cat: Category) => {
    setError(null);
    try {
      await api<null>(`/api/categories/${cat.id}`, { method: 'DELETE' });
      await Promise.all([reloadCats(), reloadRules()]);
      setMessage(`已删除分类「${cat.name}」`);
    } catch (err) {
      setError(errorMessage(err));
    }
  };

  const addRule = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);
    const keyword = ruleKeyword.trim();
    if (!keyword) {
      setError('请填写规则关键词');
      return;
    }
    if (!ruleCategoryId) {
      setError('请选择规则命中的分类');
      return;
    }
    try {
      const created = await api<Rule>('/api/rules', {
        method: 'POST',
        body: {
          keyword,
          field: ruleField,
          categoryId: Number(ruleCategoryId),
          priority: rulePriority.trim() === '' ? undefined : Number(rulePriority),
        },
      });
      setRuleKeyword('');
      await reloadRules();
      setMessage(
        `已新增规则「${created.keyword}」→「${created.categoryName ?? ''}」，priority ${created.priority}，未锁定的历史交易已重算`,
      );
    } catch (err) {
      setError(errorMessage(err));
    }
  };

  const removeRule = async (rule: Rule) => {
    setError(null);
    try {
      await api<null>(`/api/rules/${rule.id}`, { method: 'DELETE' });
      await reloadRules();
      setMessage(`已删除规则「${rule.keyword}」，未锁定的历史交易已重算`);
    } catch (err) {
      setError(errorMessage(err));
    }
  };

  const renderCatTree = (kind: CategoryKind, title: string) => {
    const tops = categories.filter((c) => c.kind === kind && c.parentId === null);
    return (
      <div className="cat-block">
        <div className="cat-kind">
          {title} · {categories.filter((c) => c.kind === kind).length} 个
        </div>
        {tops.map((top) => (
          <div key={top.id}>
            <div className="cat-row">
              <span className="cat-name">{top.name}</span>
              <button type="button" className="btn btn-sm btn-danger" onClick={() => void removeCategory(top)}>
                删除
              </button>
            </div>
            {categories
              .filter((c) => c.parentId === top.id)
              .map((child) => (
                <div key={child.id} className="cat-row cat-child">
                  <span className="cat-name">{child.name}</span>
                  <button type="button" className="btn btn-sm btn-danger" onClick={() => void removeCategory(child)}>
                    删除
                  </button>
                </div>
              ))}
          </div>
        ))}
      </div>
    );
  };

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>分类与规则</h1>
          <p>
            分类分支出 / 收入两套、最多两级；规则关键词命中后按 priority 从小到大取第一条（你的规则默认 10，种子规则 100），任何增删改都会自动重算未锁定的历史交易。
          </p>
        </div>
      </div>

      {error && <div className="msg msg-error">{error}</div>}
      {message && <div className="msg msg-ok">{message}</div>}

      <div className="grid cols-2" style={{ alignItems: 'start', marginBottom: 14 }}>
        <section className="card">
          <h2>分类管理</h2>
          <p className="hint">被规则或交易引用、或下面还挂着子分类的分类不允许删除。</p>
          <form className="form-grid" onSubmit={addCategory} style={{ marginBottom: 14 }}>
            <label className="field grow">
              名称
              <input
                className="input"
                value={catName}
                onChange={(e) => setCatName(e.target.value)}
                placeholder="如：宠物"
                maxLength={64}
              />
            </label>
            <label className="field">
              类型
              <select
                className="input"
                value={catKind}
                onChange={(e) => {
                  setCatKind(e.target.value as CategoryKind);
                  setCatParent('');
                }}
              >
                <option value="expense">支出</option>
                <option value="income">收入</option>
              </select>
            </label>
            <label className="field">
              父分类
              <select className="input" value={catParent} onChange={(e) => setCatParent(e.target.value)}>
                <option value="">无（一级）</option>
                {topCategories.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="field" style={{ maxWidth: 86 }}>
              排序
              <input
                className="input"
                type="number"
                value={catSort}
                onChange={(e) => setCatSort(e.target.value)}
                placeholder="可选"
              />
            </label>
            <button className="btn btn-primary" type="submit">
              新增分类
            </button>
          </form>
          {renderCatTree('expense', '支出分类')}
          {renderCatTree('income', '收入分类')}
        </section>

        <section className="card">
          <h2>新增规则</h2>
          <p className="hint">
            关键词包含于所选字段即命中（不区分大小写）；分类的收支类型必须与交易方向一致才会命中，所以同一关键词可以在支出侧、收入侧各配一条规则。
          </p>
          <form className="form-grid" onSubmit={addRule}>
            <label className="field grow">
              关键词
              <input
                className="input"
                value={ruleKeyword}
                onChange={(e) => setRuleKeyword(e.target.value)}
                placeholder="如：瑞幸"
                maxLength={64}
              />
            </label>
            <label className="field">
              字段
              <select className="input" value={ruleField} onChange={(e) => setRuleField(e.target.value)}>
                {FIELD_OPTIONS.map((f) => (
                  <option key={f} value={f}>
                    {FIELD_LABELS[f]}
                  </option>
                ))}
              </select>
            </label>
            <label className="field grow">
              分类
              <select className="input" value={ruleCategoryId} onChange={(e) => setRuleCategoryId(e.target.value)}>
                <option value="">选择分类</option>
                <optgroup label="支出">
                  {optionGroups.expense.map((o) => (
                    <option key={o.id} value={o.id}>
                      {o.label}
                    </option>
                  ))}
                </optgroup>
                <optgroup label="收入">
                  {optionGroups.income.map((o) => (
                    <option key={o.id} value={o.id}>
                      {o.label}
                    </option>
                  ))}
                </optgroup>
              </select>
            </label>
            <label className="field" style={{ maxWidth: 92 }}>
              优先级
              <input className="input" type="number" value={rulePriority} onChange={(e) => setRulePriority(e.target.value)} />
            </label>
            <button className="btn btn-primary" type="submit">
              新增规则
            </button>
          </form>
          <p className="hint" style={{ marginTop: 12, marginBottom: 0 }}>
            字段含义：全部字段 = 商户 + 商品 + 备注 + 交易状态；交易状态可用于识别「退款成功」「已全额退款」这类信息。
          </p>
        </section>
      </div>

      <section className="card">
        <h2>规则列表</h2>
        <p className="hint">
          共 {filteredRules.length} / {rules.length} 条（当前显示 {Math.min(ruleLimit, filteredRules.length)} 条）；
          priority 数值越小越优先，同优先级按创建顺序取第一条。
        </p>
        <div className="filters">
          <label className="field">
            来源
            <select
              className="input"
              value={originFilter}
              onChange={(e) => setOriginFilter(e.target.value as 'all' | 'user' | 'seed')}
            >
              <option value="all">全部</option>
              <option value="user">我的规则</option>
              <option value="seed">种子规则</option>
            </select>
          </label>
          <label className="field">
            筛选
            <input
              className="input"
              value={ruleQuery}
              onChange={(e) => setRuleQuery(e.target.value)}
              placeholder="关键词或分类名"
              style={{ minWidth: 200 }}
            />
          </label>
        </div>
        <div className="table-wrap">
          <table className="tbl tbl-cards tbl-rules">
            <thead>
              <tr>
                <th>优先级</th>
                <th>关键词</th>
                <th>匹配字段</th>
                <th>分类</th>
                <th>来源</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {visibleRules.map((rule) => (
                <tr key={rule.id}>
                  <td className="rule-meta" data-label="优先级">
                    {rule.priority}
                  </td>
                  <td className="rule-keyword">{rule.keyword}</td>
                  <td className="rule-meta" data-label="匹配字段">
                    {FIELD_LABELS[rule.field] ?? rule.field}
                  </td>
                  <td className="rule-meta" data-label="分类">
                    {rule.categoryName ?? '—'}
                  </td>
                  <td className="rule-origin">
                    <span className={rule.origin === 'user' ? 'badge badge-income' : 'badge'}>
                      {rule.origin === 'user' ? '我的' : rule.origin === 'seed' ? '种子' : rule.origin}
                    </span>
                  </td>
                  <td className="rule-actions">
                    <button type="button" className="btn btn-sm btn-danger" onClick={() => void removeRule(rule)}>
                      删除
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {filteredRules.length === 0 && <div className="empty">没有匹配的规则</div>}
        </div>
        {filteredRules.length > ruleLimit && (
          <div className="row" style={{ justifyContent: 'center', marginTop: 12 }}>
            <button type="button" className="btn" onClick={() => setRuleLimit((n) => n + RULE_PAGE)}>
              显示更多（还有 {filteredRules.length - ruleLimit} 条）
            </button>
          </div>
        )}
      </section>
    </div>
  );
}
