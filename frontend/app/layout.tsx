import type { Metadata } from 'next';
import type { ReactNode } from 'react';
import AppShell from '@/components/AppShell';
import './globals.css';

export const metadata: Metadata = {
  title: 'BillHub · 个人账单中台',
  description: '微信 / 支付宝账单导入、规则分类、口径对账、月度报表与预算，支持多用户数据隔离。',
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    // 浏览器扩展（如沉浸式翻译 / Dark Reader）常在 hydration 前改写 <html> 属性，这里只忽略该元素属性差异
    <html lang="zh-CN" suppressHydrationWarning>
      <body>
        <div className="shell">
          <AppShell>
            <main className="main">{children}</main>
          </AppShell>
          <footer className="foot">BillHub · 本地自托管 · 数据只在自己手里</footer>
        </div>
      </body>
    </html>
  );
}
