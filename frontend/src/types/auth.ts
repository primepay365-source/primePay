export const ROLES = ['ADMIN', 'SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'] as const
export type Role = (typeof ROLES)[number]

/** Body of POST /api/v1/auth/login (returned unwrapped until Phase 3). */
/** Sign-in step 1 result: the password was right and a one-time code was sent. */
export type OtpChannel = 'EMAIL' | 'SMS'

export interface LoginChallenge {
  challengeId: string
  channel: OtpChannel
  destination: string
  expiresAt: string
  codeLength: number
  resendAfterSeconds: number
  resendsLeft: number
  /** Masked email on the account, if any — the "Email OTP" option is offered only when present. */
  emailMasked?: string | null
  /** Masked mobile on the account, if any — the "Mobile OTP" option is offered only when present. */
  mobileMasked?: string | null
  /** When OTP is disabled (demo), the session token is returned here and sign-in completes without a code. */
  session?: LoginResponse | null
}

export interface LoginResponse {
  accessToken: string
  tokenType: 'Bearer'
  expiresAt: string
  account: {
    id: number
    accountCode: string
    displayName: string
    role: Role
    parentId: number | null
    active: boolean
    createdAt: string
  }
}

/** data of GET /api/v1/auth/me */
export interface CurrentUser {
  accountId: number
  accountCode: string
  username: string
  displayName: string
  role: Role
  parentId: number | null
  active: boolean
  canTransact: boolean
}

export interface StoredSession {
  accessToken: string
  expiresAt: string
}
