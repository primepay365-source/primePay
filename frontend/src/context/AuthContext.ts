import { createContext } from 'react'
import type { CurrentUser, LoginChallenge, LoginResponse, OtpChannel } from '../types/auth'

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous'
export type SignOutReason = 'manual' | 'expired'

export interface AuthContextValue {
  status: AuthStatus
  user: CurrentUser | null
  /** Why the last session ended, so the login page can explain it. */
  signOutReason: SignOutReason | null
  /** Step 1: email or mobile + password. Returns where the one-time code was sent. */
  startLogin: (identifier: string, password: string, remember: boolean) => Promise<LoginChallenge>
  /** Step 2: the code. Signs in and returns the user. */
  completeLogin: (challengeId: string, otp: string) => Promise<CurrentUser>
  /** Sign in directly from a session token (used when OTP is disabled and step 1 returns the session). */
  loginWithSession: (session: LoginResponse) => Promise<CurrentUser>
  resendLoginCode: (challengeId: string) => Promise<LoginChallenge>
  /** Send the code to a chosen channel (email or mobile) for the current challenge. */
  sendLoginCode: (challengeId: string, channel: OtpChannel) => Promise<LoginChallenge>
  logout: (reason?: SignOutReason) => void
  /** Platform Admin: switch into (act as) one of its accounts. adminLabel is shown on the "return" banner. */
  switchTo: (accountId: number, adminLabel: string) => Promise<CurrentUser>
  /** Return from an impersonated account back to the Platform Admin. */
  returnToSelf: () => Promise<void>
  /** When set, you are viewing as another account; the value is the admin label to return to. */
  impersonating: string | null
}

export const AuthContext = createContext<AuthContextValue | null>(null)
