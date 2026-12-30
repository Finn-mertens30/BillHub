'use client';

import { useState } from 'react';
import type { FormEvent } from 'react';
import { useRouter } from 'next/navigation';
import { api, errorMessage } from '@/lib/api';
import type { AuthResponse } from '@/lib/api';

type Mode = 'login' | 'register';

export default function LoginPage() {
  const router = useRouter();
  const [mode, setMode] = useState<Mode>('login');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);
    const u = username.trim();
    if (!u || !password) {
      setError('请输入用户名和密码');
      return;
    }
    if (mode === 'register' && password.length < 6) {
      setError('密码至少 6 位');
      return;
    }
    setBusy(true);
    try {
      if (mode === 'login') {
        await api<AuthResponse>('/api/auth/login', { method: 'POST', body: { username: u, password } });
      } else {
        await api<AuthResponse>('/api/auth/register', {
          method: 'POST',
          body: { username: u, password, displayName: displayName.trim() || undefined },
        });
      }
      router.replace('/');
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const switchMode = (next: Mode) => {
    setMode(next);
    setError(null);
  };

  return (
    <div className="auth-wrap">
      <div className="auth-card card">
        <div className="auth-brand">
          <span className="brand-mark" aria-hidden="true" />
          <strong>BillHub</strong>
          <span className="brand-sub">个人账单中台</span>
        </div>
        <h1>{mode === 'login' ? '登录' : '注册新账号'}</h1>
        <p className="hint">
          {mode === 'login'
            ? '登录后只能看到自己账号下的账单，和其他人的数据完全隔离。'
            : '注册后会自动为你建一套独立的账本（23 个预置分类 + 128 条种子规则），和其他人的数据完全隔离。'}
        </p>
        {error && <div className="msg msg-error">{error}</div>}
        <form className="auth-form" onSubmit={submit}>
          <label className="field">
            用户名
            <input
              className="input"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              autoComplete="username"
              placeholder="2~32 位字母、数字、下划线或中文"
              autoFocus
            />
          </label>
          {mode === 'register' && (
            <label className="field">
              显示名（可选）
              <input
                className="input"
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                autoComplete="nickname"
                placeholder="留空则用用户名"
                maxLength={64}
              />
            </label>
          )}
          <label className="field">
            密码
            <input
              className="input"
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
              placeholder={mode === 'register' ? '至少 6 位' : ''}
            />
          </label>
          <button className="btn btn-primary auth-submit" type="submit" disabled={busy}>
            {busy ? '请稍候…' : mode === 'login' ? '登录' : '注册并进入'}
          </button>
        </form>
        <div className="auth-switch">
          {mode === 'login' ? (
            <>
              还没有账号？
              <button type="button" className="link-btn" onClick={() => switchMode('register')}>
                注册一个
              </button>
            </>
          ) : (
            <>
              已有账号？
              <button type="button" className="link-btn" onClick={() => switchMode('login')}>
                返回登录
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
