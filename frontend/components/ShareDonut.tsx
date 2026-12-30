'use client';

import { yuan, type CategoryShare } from '@/lib/api';

const COLORS = [
  'var(--c1)',
  'var(--c2)',
  'var(--c3)',
  'var(--c4)',
  'var(--c5)',
  'var(--c6)',
  'var(--c7)',
  'var(--c8)',
  'var(--c9)',
  'var(--c10)',
];

function colorFor(item: CategoryShare, index: number): string {
  if (item.categoryId === null) {
    return 'var(--c-muted)';
  }
  return COLORS[index % COLORS.length];
}

interface Props {
  items: CategoryShare[];
  centerLabel: string;
  centerValueCents: number;
  emptyText?: string;
}

export default function ShareDonut({ items, centerLabel, centerValueCents, emptyText }: Props) {
  const positive = items.filter((item) => item.amountCents > 0);
  if (positive.length === 0) {
    return <div className="empty">{emptyText ?? '暂无数据'}</div>;
  }

  const total = positive.reduce((sum, item) => sum + item.amountCents, 0);
  const radius = 64;
  const circumference = 2 * Math.PI * radius;
  let cursor = 0;
  const segments = positive.map((item, index) => {
    const length = (item.amountCents / total) * circumference;
    const segment = { item, index, length, gap: circumference - length, offset: cursor };
    cursor += length;
    return segment;
  });

  return (
    <div className="share">
      <svg className="share-svg" viewBox="0 0 180 180" role="img" aria-label={`${centerLabel}分类占比环形图`}>
        <g transform="rotate(-90 90 90)">
          <circle cx="90" cy="90" r={radius} fill="none" stroke="var(--panel-2)" strokeWidth="24" />
          {segments.map((seg) => (
            <circle
              key={seg.item.name}
              cx="90"
              cy="90"
              r={radius}
              fill="none"
              stroke={colorFor(seg.item, seg.index)}
              strokeWidth="24"
              strokeDasharray={`${seg.length} ${seg.gap}`}
              strokeDashoffset={-seg.offset}
              strokeLinecap="butt"
            >
              <title>{`${seg.item.name} ${yuan(seg.item.amountCents)}（${seg.item.percent.toFixed(2)}%）`}</title>
            </circle>
          ))}
        </g>
        <text x="90" y="85" textAnchor="middle" style={{ fontSize: 11, fill: 'var(--sub)' }}>
          {centerLabel}
        </text>
        <text
          x="90"
          y="107"
          textAnchor="middle"
          style={{ fontSize: 16, fontWeight: 650, fill: 'var(--ink)', fontVariantNumeric: 'tabular-nums' }}
        >
          {yuan(centerValueCents)}
        </text>
      </svg>

      <div className="share-legend">
        {segments.map((seg) => (
          <div key={seg.item.name}>
            <div className="legend-row">
              <span className="legend-dot" style={{ background: colorFor(seg.item, seg.index) }} />
              <span className="legend-name">{seg.item.name}</span>
              <span className="legend-amt">{yuan(seg.item.amountCents)}</span>
              <span className="legend-pct">{seg.item.percent.toFixed(2)}%</span>
            </div>
            {seg.item.children.length > 0 && (
              <div className="legend-children">
                {seg.item.children.map((child) => (
                  <div key={child.name} className="legend-child">
                    <span className="legend-name">{child.name}</span>
                    <span className="legend-amt">{yuan(child.amountCents)}</span>
                    <span className="legend-pct">{child.percent.toFixed(2)}%</span>
                  </div>
                ))}
              </div>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
