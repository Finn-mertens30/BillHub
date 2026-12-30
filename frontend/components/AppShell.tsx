'use client';

import { usePathname, useRouter } from 'next/navigation';
import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import Nav from '@/components/Nav';
import { api } from '@/lib/api';
import type { MeResponse, User } from '@/lib/api';

interface AuthState {
  user: User;
  refresh: () => Promise<void>;
}

const AuthContext = createContext<AuthState | null>(null);

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth 只能在已登录页面内使用');
  }
  return ctx;
}

export function isAuthPage(pathname: string): boolean {
  return pathname === '/login' || pathname.startsWith('/login/');
}

/**
 * 应用外壳：未登录（/api/auth/me 401）时跳转 /login；已登录时渲染导航与当前用户信息。
 * /login 页面不渲染导航栏。
 */
export default function AppShell({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const authPage = isAuthPage(pathname);
  const [user, setUser] = useState<User | null>(null);
  const [checking, setChecking] = useState(true);

  const refresh = useCallback(async () => {
    const res = await api<MeResponse>('/api/auth/me');
    setUser(res.user);
  }, []);

  useEffect(() => {
    if (authPage) {
      setChecking(false);
      return;
    }
    let cancelled = false;
    setChecking(true);
    api<MeResponse>('/api/auth/me')
      .then((res) => {
        if (!cancelled) setUser(res.user);
      })
      .catch(() => {
        if (cancelled) return;
        setUser(null);
        router.replace('/login');
      })
      .finally(() => {
        if (!cancelled) setChecking(false);
      });
    return () => {
      cancelled = true;
    };
  }, [authPage, router]);

  const logout = async () => {
    try {
      await api<null>('/api/auth/logout', { method: 'POST' });
    } catch {
      // 即使后端报错也回到登录页
    }
    setUser(null);
    router.replace('/login');
  };

  if (authPage) {
    return <>{children}</>;
  }
  if (checking) {
    return <div className="loading">加载中…</div>;
  }
  if (!user) {
    return <div className="loading">正在跳转到登录页…</div>;
  }
  return (
    <AuthContext.Provider value={{ user, refresh }}>
      <Nav user={user} onLogout={() => void logout()} />
      {children}
    </AuthContext.Provider>
  );
}
