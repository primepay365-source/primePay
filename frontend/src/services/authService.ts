import type { ApiEnvelope } from '../types/api'
import type { CurrentUser, LoginChallenge, LoginResponse, OtpChannel } from '../types/auth'
import { apiClient, unwrap } from './apiClient'

/** Sign-in is two steps: email or mobile + password (a code is sent), then the code (the session token is issued). */
export const authService = {
  async startLogin(identifier: string, password: string): Promise<LoginChallenge> {
    const { data } = await apiClient.post<ApiEnvelope<LoginChallenge>>('/auth/login', { identifier, password })
    return unwrap(data)
  },

  async verifyLogin(challengeId: string, otp: string): Promise<LoginResponse> {
    const { data } = await apiClient.post<LoginResponse>('/auth/login/verify', { challengeId, otp })
    return data
  },

  async resendLoginCode(challengeId: string): Promise<LoginChallenge> {
    const { data } = await apiClient.post<ApiEnvelope<LoginChallenge>>('/auth/login/resend', { challengeId })
    return unwrap(data)
  },

  /** Sends the one-time code to a chosen channel (email or mobile) for an existing challenge. */
  async sendLoginCode(challengeId: string, channel: OtpChannel): Promise<LoginChallenge> {
    const { data } = await apiClient.post<ApiEnvelope<LoginChallenge>>('/auth/login/send', { challengeId, channel })
    return unwrap(data)
  },

  /** Platform Admin: get a session token for one of its accounts (impersonation). */
  async switchAccount(accountId: number): Promise<LoginResponse> {
    const { data } = await apiClient.post<LoginResponse>('/auth/switch', { accountId })
    return data
  },

  async me(silent = false): Promise<CurrentUser> {
    // The silent session-restore check on page load must not pop up an error if there is no valid session.
    const config = silent ? { skipGlobalError: true } : undefined
    const { data } = await apiClient.get<ApiEnvelope<CurrentUser>>('/auth/me', config as never)
    return unwrap(data)
  },
}

/** Public self-registration: name + mobile, verify the code sent, then set a password to finish. */
export interface RegistrationChallenge {
  challengeRef: string
  channel: string
  destinationMasked: string
  codeLength: number
  expiresAt: string
  resendAfterSeconds: number
  resendsLeft: number
}

export interface RegistrationResult {
  accountCode: string
  status: string
}

export const registrationService = {
  async start(fullName: string, mobile: string, email: string | undefined): Promise<RegistrationChallenge> {
    const { data } = await apiClient.post<ApiEnvelope<RegistrationChallenge>>('/registration/start', { fullName, mobile, email: email || undefined })
    return unwrap(data)
  },

  async verify(challengeRef: string, code: string): Promise<void> {
    await apiClient.post('/registration/verify', { challengeRef, code })
  },

  async resend(challengeRef: string): Promise<RegistrationChallenge> {
    const { data } = await apiClient.post<ApiEnvelope<RegistrationChallenge>>('/registration/resend', { challengeRef })
    return unwrap(data)
  },

  async complete(challengeRef: string, password: string): Promise<RegistrationResult> {
    const { data } = await apiClient.post<ApiEnvelope<RegistrationResult>>('/registration/complete', { challengeRef, password })
    return unwrap(data)
  },
}
