import { useState } from 'react'
import { Lock, Shield, User, X } from 'lucide-react'
import { authApi } from '../api/client'
import type { AuthResponse } from '../types'

interface AuthModalProps {
  open: boolean
  onClose: () => void
  onSuccess: (auth: AuthResponse) => void
}

export function AuthModal({ open, onClose, onSuccess }: AuthModalProps) {
  const [mode, setMode] = useState<'login' | 'register'>('login')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  if (!open) return null

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    setLoading(true)
    try {
      const res =
        mode === 'login'
          ? await authApi.login(username.trim(), password)
          : await authApi.register(username.trim(), password, displayName.trim() || username.trim())
      onSuccess(res)
      onClose()
    } catch (err) {
      setError(err instanceof Error ? err.message : '操作失敗')
    } finally {
      setLoading(false)
    }
  }

  const quickLogin = async (u: string, p: string) => {
    setError(null)
    setLoading(true)
    try {
      const res = await authApi.login(u, p)
      onSuccess(res)
      onClose()
    } catch (err) {
      setError(err instanceof Error ? err.message : '登入失敗')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 p-4 backdrop-blur-sm">
      <div className="relative w-full max-w-md overflow-hidden rounded-2xl border border-zinc-800 bg-zinc-900 shadow-2xl">
        <button
          onClick={onClose}
          className="absolute right-4 top-4 rounded-full p-1.5 text-zinc-400 transition hover:bg-zinc-800 hover:text-white"
        >
          <X className="h-4 w-4" />
        </button>

        <div className="p-6 sm:p-7">
          <div className="mb-6">
            <h2 className="text-xl font-bold text-white">
              {mode === 'login' ? '歡迎回到 FlashTrade' : '建立你的票務帳號'}
            </h2>
            <p className="mt-1 text-sm text-zinc-400">
              {mode === 'login'
                ? '登入後即可搶購演出票券、管理電子票與候補隊列'
                : '註冊立即體驗完整購票、優惠碼與 QR Code 核銷流程'}
            </p>
          </div>

          <div className="mb-5 grid grid-cols-2 rounded-xl border border-zinc-800 bg-zinc-950 p-1">
            <button
              type="button"
              onClick={() => {
                setMode('login')
                setError(null)
              }}
              className={`rounded-lg py-2 text-xs font-semibold transition ${
                mode === 'login' ? 'bg-zinc-800 text-white' : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              帳號登入
            </button>
            <button
              type="button"
              onClick={() => {
                setMode('register')
                setError(null)
              }}
              className={`rounded-lg py-2 text-xs font-semibold transition ${
                mode === 'register' ? 'bg-zinc-800 text-white' : 'text-zinc-400 hover:text-zinc-200'
              }`}
            >
              註冊新帳號
            </button>
          </div>

          <form onSubmit={submit} className="space-y-4">
            <div>
              <label className="mb-1.5 block text-xs font-medium text-zinc-400">用戶名</label>
              <div className="relative">
                <User className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
                <input
                  required
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  placeholder="例如 alice"
                  className="w-full rounded-xl border border-zinc-800 bg-zinc-950 py-2.5 pl-10 pr-3 text-sm text-white placeholder-zinc-600 outline-none transition focus:border-emerald-500/70"
                />
              </div>
            </div>

            {mode === 'register' && (
              <div>
                <label className="mb-1.5 block text-xs font-medium text-zinc-400">顯示暱稱</label>
                <input
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  placeholder="可選，例如 阿虎"
                  className="w-full rounded-xl border border-zinc-800 bg-zinc-950 px-3.5 py-2.5 text-sm text-white placeholder-zinc-600 outline-none transition focus:border-emerald-500/70"
                />
              </div>
            )}

            <div>
              <label className="mb-1.5 block text-xs font-medium text-zinc-400">密碼</label>
              <div className="relative">
                <Lock className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
                <input
                  required
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="輸入密碼"
                  className="w-full rounded-xl border border-zinc-800 bg-zinc-950 py-2.5 pl-10 pr-3 text-sm text-white placeholder-zinc-600 outline-none transition focus:border-emerald-500/70"
                />
              </div>
            </div>

            {error && (
              <div className="rounded-xl border border-rose-500/30 bg-rose-500/10 px-3.5 py-2.5 text-xs text-rose-300">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-xl bg-emerald-400 py-2.5 text-sm font-semibold text-zinc-950 transition hover:bg-emerald-300 disabled:opacity-50"
            >
              {loading ? '處理中...' : mode === 'login' ? '立即登入' : '註冊並登入'}
            </button>
          </form>

          <div className="mt-6 border-t border-zinc-800 pt-5">
            <p className="mb-2.5 text-center text-[11px] font-medium uppercase tracking-wider text-zinc-500">
              一鍵體驗演示帳號
            </p>
            <div className="grid grid-cols-2 gap-2.5">
              <button
                type="button"
                disabled={loading}
                onClick={() => quickLogin('alice', 'alice123')}
                className="flex items-center justify-center gap-1.5 rounded-xl border border-zinc-800 bg-zinc-950 py-2 text-xs font-medium text-zinc-300 transition hover:border-emerald-500/50 hover:text-emerald-300"
              >
                <User className="h-3.5 w-3.5" />
                <span>買家 Alice</span>
              </button>
              <button
                type="button"
                disabled={loading}
                onClick={() => quickLogin('admin', 'admin123')}
                className="flex items-center justify-center gap-1.5 rounded-xl border border-zinc-800 bg-zinc-950 py-2 text-xs font-medium text-zinc-300 transition hover:border-violet-500/50 hover:text-violet-300"
              >
                <Shield className="h-3.5 w-3.5" />
                <span>管理員 Admin</span>
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  )
}
