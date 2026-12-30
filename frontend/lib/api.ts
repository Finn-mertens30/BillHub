export type Direction = 'expense' | 'income' | 'neutral';
export type CategoryKind = 'expense' | 'income';

export interface Category {
  id: number;
  name: string;
  kind: CategoryKind;
  parentId: number | null;
  sort: number;
}

export interface Rule {
  id: number;
  keyword: string;
  field: string;
  categoryId: number;
  categoryName: string | null;
  categoryKind: string | null;
  priority: number;
  origin: string;
}

export interface Tx {
  id: number;
  batchId: number;
  accountId: number;
  externalId: string | null;
  occurredAt: string;
  direction: Direction;
  amountCents: number;
  merchant: string;
  product: string;
  payMethod: string;
  statusRaw: string;
  note: string;
  categoryId: number | null;
  kind: string;
  transferGroupId: string | null;
  relatedTxId: number | null;
  kindLocked: boolean;
  categoryName: string | null;
  categoryLocked: boolean;
}

export interface TxPage {
  items: Tx[];
  nextCursor: string | null;
  limit: number;
}

export interface Account {
  id: number;
  name: string;
  type: string;
  archived: boolean;
}

export interface Summary {
  expenseGrossCents: number;
  refundOffsetCents: number;
  expenseNetCents: number;
  incomeCents: number;
  balanceCents: number;
}

export interface CategoryShare {
  categoryId: number | null;
  name: string;
  amountCents: number;
  percent: number;
  children: CategoryShare[];
}

export interface MonthlyReport {
  month: string;
  summary: Summary;
  expenseCategories: CategoryShare[];
  incomeCategories: CategoryShare[];
}

export interface TrendPoint {
  month: string;
  expenseGrossCents: number;
  refundOffsetCents: number;
  expenseNetCents: number;
  incomeCents: number;
  balanceCents: number;
}

export interface TrendResponse {
  months: TrendPoint[];
}

export interface RowError {
  lineNo: number;
  message: string;
  raw: string;
}

export interface PreviewRow {
  occurredAt: string;
  direction: Direction;
  amountCents: number;
  merchant: string;
  product: string;
  payMethod: string;
  statusRaw: string;
  externalId: string | null;
  categoryId: number | null;
  kind: string;
}

export interface ImportPreview {
  source: string;
  fileName: string;
  fileHash: string;
  alreadyImported: boolean;
  totalRows: number;
  newRows: number;
  duplicateRows: number;
  errorRows: number;
  periodStart: string | null;
  periodEnd: string | null;
  errors: RowError[];
  sample: PreviewRow[];
}

export interface ImportResult {
  batchId: number;
  accountId: number;
  source: string;
  totalRows: number;
  insertedRows: number;
  duplicateRows: number;
  errorRows: number;
  categorizedRows: number;
  transferRows: number;
  refundRows: number;
}

export interface Subscription {
  id: number;
  merchantKey: string;
  amountCents: number;
  cycle: string;
  firstChargedOn: string | null;
  lastChargedOn: string | null;
  nextExpectedOn: string | null;
  chargeCount: number;
  confidence: number;
  status: string;
  categoryId: number | null;
  categoryName: string | null;
}

export interface SubscriptionSummary {
  activeCount: number;
  candidateCount: number;
  ignoredCount: number;
  endedCount: number;
  monthlyCostCents: number;
  yearlyCostCents: number;
}

export interface SubscriptionList {
  items: Subscription[];
  summary: SubscriptionSummary;
}

export interface DetectResult {
  detected: number;
  created: number;
  updated: number;
  removed: number;
  ended: number;
}

export interface BudgetItem {
  categoryId: number | null;
  name: string;
  budgetCents: number | null;
  spentCents: number;
  remainingCents: number | null;
  percent: number | null;
  over: boolean;
}

export interface BudgetResponse {
  month: string;
  total: BudgetItem;
  categories: BudgetItem[];
}

export interface User {
  id: number;
  username: string;
  displayName: string;
}

export interface AuthResponse {
  token: string;
  user: User;
}

export interface MeResponse {
  user: User;
}

export class ApiError extends Error {
  status: number;
  code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

interface ApiOptions {
  method?: string;
  body?: unknown;
  formData?: FormData;
}

export async function api<T>(path: string, options: ApiOptions = {}): Promise<T> {
  const init: RequestInit = { method: options.method ?? 'GET', cache: 'no-store' };
  if (options.formData) {
    init.body = options.formData;
  } else if (options.body !== undefined) {
    init.body = JSON.stringify(options.body);
    init.headers = { 'content-type': 'application/json' };
  }
  let res: Response;
  try {
    res = await fetch(path, init);
  } catch {
    throw new ApiError(0, 'NETWORK', '无法连接服务，请确认后端已在 http://localhost:8080 运行');
  }
  const text = await res.text();
  let data: unknown = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }
  if (!res.ok) {
    const err = (data ?? {}) as { code?: string; message?: string };
    // 会话失效（未登录 / 过期）：跳到登录页；登录接口本身返回 401 时（账号密码错误）不跳转
    if (res.status === 401 && typeof window !== 'undefined' && !window.location.pathname.startsWith('/login')) {
      window.location.assign('/login');
    }
    throw new ApiError(res.status, err.code ?? 'ERROR', err.message ?? `请求失败（HTTP ${res.status}）`);
  }
  return data as T;
}

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

export function yuan(cents: number): string {
  const negative = cents < 0;
  const value = Math.abs(cents) / 100;
  return `${negative ? '-' : ''}¥${value.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export function fmtTime(iso: string | null | undefined): string {
  return iso ? iso.replace('T', ' ').slice(0, 16) : '-';
}

export function shiftMonth(ym: string, delta: number): string {
  const [y, m] = ym.split('-').map(Number);
  const d = new Date(Date.UTC(y, m - 1 + delta, 1));
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}`;
}

export const KIND_LABELS: Record<string, string> = {
  normal: '正常',
  transfer: '内部转账',
  refund: '退款冲减',
  repay: '还款',
  neutral: '不计收支',
};

export const FIELD_LABELS: Record<string, string> = {
  any: '全部字段',
  merchant: '商户',
  product: '商品',
  note: '备注',
  status: '交易状态',
};

export const SOURCE_LABELS: Record<string, string> = {
  wechat: '微信支付',
  alipay: '支付宝',
};

export const DIRECTION_LABELS: Record<string, string> = {
  expense: '支出',
  income: '收入',
  neutral: '不计收支',
};

export const CYCLE_LABELS: Record<string, string> = {
  weekly: '每周',
  biweekly: '每两周',
  monthly: '每月',
  quarterly: '每季度',
  yearly: '每年',
};

export const SUB_STATUS_LABELS: Record<string, string> = {
  candidate: '待确认',
  active: '已确认',
  ignored: '已忽略',
  ended: '已结束',
};
