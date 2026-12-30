'use client';

import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import type { FormEvent } from 'react';
import { useAuth } from '@/components/AppShell';
import { api, errorMessage } from '@/lib/api';

export default function AccountPage() {
  const { user } = useAuth();
  const router = useRouter();
  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const changePassword = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    if (!oldPassword || !newPassword) {
      setError('请填写当前密码和新密码');
      return;
    }
    if (newPassword.length < 6) {
      setError('新密码至少 6 位');
      return;
    }
    if (newPassword !== confirm) {
      setError('两次输入的新密码不一致');
      return;
    }
    setBusy(true);
    try {
      await api<null>('/api/auth/password', { method: 'POST', body: { oldPassword, newPassword } });
      setOldPassword('');
      setNewPassword('');
      setConfirm('');
      setMessage('密码已修改，下次登录请使用新密码');
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const logout = async () => {
    try {
      await api<null>('/api/auth/logout', { method: 'POST' });
    } catch {
      // 忽略
    }
    router.replace('/login');
  };

  return (
    <div>
      <div className="page-head">
        <div>
          <h1>账号</h1>
          <p>你的账单、分类、规则、订阅与预算只属于当前账号，其他账号看不到也改不了。</p>
        </div>
        <div className="row">
          <Link className="btn" href="/">
            返回月度概览
          </Link>
          <button type="button" className="btn" onClick={() => void logout()}>
            退出登录
          </button>
        </div>
      </div>

      <div className="grid cols-2" style={{ alignItems: 'start' }}>
        <section className="card">
          <h2>账号信息</h2>
          <p className="hint">用户名用于登录，不能修改；显示名用于页面展示。</p>
          <div className="kv-list">
            <div className="kv">
              <span>用户名</span>
              <strong>{user.username}</strong>
            </div>
            <div className="kv">
              <span>显示名</span>
              <strong>{user.displayName || user.username}</strong>
            </div>
          </div>
        </section>

        <section className="card">
          <h2>修改密码</h2>
          <p className="hint">修改后，用旧密码将无法再登录；当前已登录的会话保持有效。</p>
          {error && <div className="msg msg-error">{error}</div>}
          {message && <div className="msg msg-ok">{message}</div>}
          <form onSubmit={changePassword}>
            <div className="field" style={{ marginBottom: 10 }}>
              当前密码
              <input
                className="input"
                type="password"
                value={oldPassword}
                onChange={(e) => setOldPassword(e.target.value)}
                autoComplete="current-password"
              />
            </div>
            <div className="field" style={{ marginBottom: 10 }}>
              新密码
              <input
                className="input"
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                autoComplete="new-password"
                placeholder="至少 6 位"
              />
            </div>
            <div className="field" style={{ marginBottom: 14 }}>
              确认新密码
              <input
                className="input"
                type="password"
                value={confirm}
                onChange={(e) => setConfirm(e.target.value)}
                autoComplete="new-password"
              />
            </div>
            <button className="btn btn-primary" type="submit" disabled={busy}>
              {busy ? '保存中…' : '修改密码'}
            </button>
          </form>
        </section>
      </div>
    </div>
  );
}
