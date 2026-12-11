import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { AuthContext, type AuthContextValue, type AuthStatus, type SignOutReason } from '../../context/AuthContext'
import { setUnauthorizedHandler } from '../../services/apiClient'
import { authService } from '../../services/authService'
import { sessionStore } from '../../services/sessionStore'
import type { CurrentUser, LoginResponse } from '../../types/auth'

const RETURN_KEY = 'primepay.returnSession'
function readReturnLabel(): string | null {
  try {
    const raw = sessionStorage.getItem(RETURN_KEY)
    return raw ? (JSON.parse(raw).label ?? 'your account') : null
  } catch {
    return null
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>(() => (sessionStore.read() ? 'loading' : 'anonymous'))
  const [user, setUser] = useState<CurrentUser | null>(null)
  const [signOutReason, setSignOutReason] = useState<SignOutReason | null>(null)
  const [impersonating, setImpersonating] = useState<string | null>(() => readReturnLabel())

  const logout = useCallback((reason: SignOutReason = 'manual') => {
    sessionStore.clear()
    try { sessionStorage.removeItem(RETURN_KEY) } catch { /* storage may be unavailable */ }
    setImpersonating(null)
    setUser(null)
    setStatus('anonymous')
    setSignOutReason(reason)
  }, [])

  useEffect(() => {
    setUnauthorizedHandler(() => logout('expired'))
    return () => setUnauthorizedHandler(null)
  }, [logout])

  // Restore a session left in this tab: the server confirms the token and the account is still active.
  useEffect(() => {
    if (status !== 'loading') return
    let cancelled = false
    authService
      .me(true)
      .then((me) => {
        if (cancelled) return
        setUser(me)
        setStatus('authenticated')
      })
      .catch(() => {
        if (cancelled) return
        sessionStore.clear()
        setStatus('anonymous')
      })
    return () => {
      cancelled = true
    }
  }, [status])

  const startLogin = useCallback(async (identifier: string, password: string, remember: boolean) => {
    const challenge = await authService.startLogin(identifier.trim(), password)
    sessionStore.setRememberedUsername(remember ? identifier.trim() : null)
    return challenge
  }, [])

  const resendLoginCode = useCallback((challengeId: string) => authService.resendLoginCode(challengeId), [])

  const sendLoginCode = useCallback((challengeId: string, channel: Parameters<typeof authService.sendLoginCode>[1]) => authService.sendLoginCode(challengeId, channel), [])

  const completeLogin = useCallback(async (challengeId: string, otp: string) => {
    const result = await authService.verifyLogin(challengeId, otp)
    sessionStore.write({ accessToken: result.accessToken, expiresAt: result.expiresAt })
    try {
      const me = await authService.me()
      setUser(me)
      setStatus('authenticated')
      setSignOutReason(null)
      return me
    } catch (error) {
      sessionStore.clear()
      throw error
    }
  }, [])

  const switchTo = useCallback(async (accountId: number, adminLabel: string) => {
    const current = sessionStore.read()
    if (current) {
      try {
        sessionStorage.setItem(RETURN_KEY, JSON.stringify({ accessToken: current.accessToken, expiresAt: current.expiresAt, label: adminLabel }))
      } catch { /* storage may be unavailable */ }
    }
    const result = await authService.switchAccount(accountId)
    sessionStore.write({ accessToken: result.accessToken, expiresAt: result.expiresAt })
    const me = await authService.me()
    setUser(me)
    setStatus('authenticated')
    setSignOutReason(null)
    setImpersonating(adminLabel)
    return me
  }, [])

  const returnToSelf = useCallback(async () => {
    let saved: { accessToken: string; expiresAt: string } | null = null
    try {
      const raw = sessionStorage.getItem(RETURN_KEY)
      saved = raw ? JSON.parse(raw) : null
    } catch { /* storage may be unavailable */ }
    if (!saved) {
      logout('manual')
      return
    }
    sessionStore.write({ accessToken: saved.accessToken, expiresAt: saved.expiresAt })
    try { sessionStorage.removeItem(RETURN_KEY) } catch { /* ignore */ }
    setImpersonating(null)
    const me = await authService.me()
    setUser(me)
    setStatus('authenticated')
  }, [logout])

  const loginWithSession = useCallback(async (session: LoginResponse) => {
    sessionStore.write({ accessToken: session.accessToken, expiresAt: session.expiresAt })
    const me = await authService.me()
    setUser(me)
    setStatus('authenticated')
    setSignOutReason(null)
    return me
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({ status, user, signOutReason, startLogin, completeLogin, loginWithSession, resendLoginCode, sendLoginCode, logout, switchTo, returnToSelf, impersonating }),
    [status, user, signOutReason, startLogin, completeLogin, loginWithSession, resendLoginCode, sendLoginCode, logout, switchTo, returnToSelf, impersonating],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
