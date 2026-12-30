'use client';

import { yuan, type TrendPoint } from '@/lib/api';

const W = 820;
const H = 270;
const LEFT = 62;
const RIGHT = 18;
const TOP = 18;
const BOTTOM = 34;

function niceCeil(value: number): number {
  if (value <= 0) {
    return 100;
  }
  const power = Math.pow(10, Math.floor(Math.log10(value)));
  const n = value / power;
  const step = n <= 1 ? 1 : n <= 2 ? 2 : n <= 2.5 ? 2.5 : n <= 5 ? 5 : 10;
  return step * power;
}

function axisYuan(cents: number): string {
  const value = cents / 100;
  if (value >= 10000) {
    return `¥${(value / 10000).toLocaleString('zh-CN', { maximumFractionDigits: 1 })}万`;
  }
  return `¥${value.toLocaleString('zh-CN', { maximumFractionDigits: 0 })}`;
}

export default function TrendChart({ points }: { points: TrendPoint[] }) {
  if (points.length === 0) {
    return <div className="empty">暂无趋势数据</div>;
  }

  const plotW = W - LEFT - RIGHT;
  const plotH = H - TOP - BOTTOM;
  const maxVal = Math.max(
    10000,
    ...points.map((p) => Math.max(p.expenseNetCents, p.incomeCents, 0)),
  );
  const niceMax = niceCeil(maxVal);
  const ticks = [0, 0.25, 0.5, 0.75, 1].map((t) => Math.round(niceMax * t));
  const slot = plotW / points.length;
  const barW = Math.min(26, slot * 0.46);
  const cx = (i: number) => LEFT + slot * i + slot / 2;
  const y = (v: number) => TOP + plotH - (v / niceMax) * plotH;
  const baseline = y(0);
  const incomeLine = points
    .map((p, i) => `${i === 0 ? 'M' : 'L'}${cx(i).toFixed(1)},${y(p.incomeCents).toFixed(1)}`)
    .join(' ');

  return (
    <div>
      <div className="chart-legend">
        <span>
          <i style={{ background: 'var(--c1)' }} />
          净支出
        </span>
        <span>
          <i className="line" style={{ background: 'var(--c2)' }} />
          收入
        </span>
        <span>悬停柱子可看当月明细</span>
      </div>
      <svg className="trend-svg" viewBox={`0 0 ${W} ${H}`} role="img" aria-label="近 12 个月净支出与收入趋势">
        {ticks.map((tick, i) => (
          <g key={i}>
            <line
              x1={LEFT}
              y1={y(tick)}
              x2={W - RIGHT}
              y2={y(tick)}
              stroke="var(--line)"
              strokeWidth="1"
              strokeDasharray={tick === 0 ? undefined : '3 4'}
            />
            <text x={LEFT - 8} y={y(tick) + 4} textAnchor="end" style={{ fontSize: 11, fill: 'var(--sub)' }}>
              {axisYuan(tick)}
            </text>
          </g>
        ))}

        {points.map((p, i) => {
          const barTop = y(Math.max(p.expenseNetCents, 0));
          const barH = Math.max(0, baseline - barTop);
          return (
            <g key={p.month}>
              <rect x={cx(i) - barW / 2} y={barTop} width={barW} height={barH} rx={4} fill="var(--c1)" opacity={0.9}>
                <title>
                  {`${p.month}\n净支出 ${yuan(p.expenseNetCents)}（毛额 ${yuan(p.expenseGrossCents)}，退款冲减 ${yuan(p.refundOffsetCents)}）\n收入 ${yuan(p.incomeCents)}\n结余 ${yuan(p.balanceCents)}`}
                </title>
              </rect>
              <text x={cx(i)} y={H - 12} textAnchor="middle" style={{ fontSize: 11, fill: 'var(--sub)' }}>
                {p.month.slice(2).replace('-', '/')}
              </text>
            </g>
          );
        })}

        <path d={incomeLine} fill="none" stroke="var(--c2)" strokeWidth="2" strokeLinejoin="round" strokeLinecap="round" />
        {points.map((p, i) => (
          <circle
            key={p.month}
            cx={cx(i)}
            cy={y(p.incomeCents)}
            r={3.2}
            fill="var(--panel)"
            stroke="var(--c2)"
            strokeWidth="2"
          >
            <title>{`${p.month} 收入 ${yuan(p.incomeCents)}`}</title>
          </circle>
        ))}

        <line x1={LEFT} y1={baseline} x2={W - RIGHT} y2={baseline} stroke="var(--line-strong)" strokeWidth="1" />
      </svg>
    </div>
  );
}
