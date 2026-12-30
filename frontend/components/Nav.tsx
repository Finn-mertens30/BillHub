'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import { useEffect, useRef } from 'react';
import type { User } from '@/lib/api';

const TABS = [
  { href: '/', label: '月度概览' },
  { href: '/transactions', label: '交易明细' },
  { href: '/subscriptions', label: '订阅' },
  { href: '/budgets', label: '预算' },
  { href: '/import', label: '导入账单' },
  { href: '/categories', label: '分类与规则' },
];

export default function Nav({ user, onLogout }: { user: User; onLogout: () => void }) {
  const pathname = usePathname();
  const name = user.displayName || user.username;
  const navRef = useRef<HTMLElement>(null);

  // 手机端标签栏可横向滚动：切换页面时把当前标签滚到可见位置
  useEffect(() => {
    const nav = navRef.current;
    if (!nav) return;
    const active = nav.querySelector<HTMLElement>('.tab-active');
    if (!active) return;
    const navRect = nav.getBoundingClientRect();
    const tabRect = active.getBoundingClientRect();
    if (tabRect.left < navRect.left || tabRect.right > navRect.right) {
      nav.scrollLeft += tabRect.left - navRect.left - (navRect.width - tabRect.width) / 2;
    }
  }, [pathname]);

  return (
    <header className="topbar">
      <Link href="/" className="brand">
        <span className="brand-mark" aria-hidden="true" />
        BillHub
        <span className="brand-sub">个人账单中台</span>
      </Link>
      <nav className="tabs" aria-label="主导航" ref={navRef}>
        {TABS.map((tab) => {
          const active = tab.href === '/' ? pathname === '/' : pathname.startsWith(tab.href);
          return (
            <Link key={tab.href} href={tab.href} className={active ? 'tab tab-active' : 'tab'}>
              {tab.label}
            </Link>
          );
        })}
      </nav>
      <div className="userbox">
        <Link href="/account" className="user-chip" title="账号与密码">
          <span className="user-avatar" aria-hidden="true">
            {name.slice(0, 1).toUpperCase()}
          </span>
          <span className="user-name">{name}</span>
        </Link>
        <button type="button" className="btn btn-sm btn-ghost" onClick={onLogout}>
          退出
        </button>
      </div>
    </header>
  );
}
