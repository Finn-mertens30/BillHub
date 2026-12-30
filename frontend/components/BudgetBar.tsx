export default function BudgetBar({ percent, over }: { percent: number; over: boolean }) {
  const width = Math.max(0, Math.min(100, percent));
  return (
    <div className={over ? 'progress over' : 'progress'} aria-hidden="true">
      <span style={{ width: `${width}%` }} />
    </div>
  );
}
