import axios, { AxiosError } from 'axios'
import type { ApiEnvelope, ApiFieldMessage } from '../types/api'
import { sessionStore } from './sessionStore'

export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api/v1'

/** Error thrown by every API call, carrying the server's error code and field messages. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fields: ApiFieldMessage[]
  readonly requestId?: string

  constructor(status: number, code: string, message: string, fields: ApiFieldMessage[] = [], requestId?: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fields = fields
    this.requestId = requestId
  }
}

export const apiClient = axios.create({
  baseURL: API_BASE_URL,
  timeout: 20_000,
  headers: { 'Content-Type': 'application/json' },
})

let onUnauthorized: (() => void) | null = null

/** The auth provider registers this so an expired or revoked token signs the user out everywhere. */
export function setUnauthorizedHandler(handler: (() => void) | null) {
  onUnauthorized = handler
}

let onApiError: ((error: ApiError) => void) | null = null

/** The ErrorProvider registers this so every API/network error surfaces in one consistent popup. */
export function setApiErrorHandler(handler: ((error: ApiError) => void) | null) {
  onApiError = handler
}

const isLoginUrl = (url?: string) => /\/auth\/login(\/verify|\/resend|\/send)?$/.test(url ?? '')

apiClient.interceptors.request.use((config) => {
  const session = sessionStore.read()
  if (session) config.headers.set('Authorization', `Bearer ${session.accessToken}`)
  return config
})

apiClient.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiEnvelope<unknown>>) => {
    const apiError = toApiError(error)
    // Surface every failure in the global popup, except an expired mid-session token (handled as a sign-out)
    // and calls that opt out with `skipGlobalError` (e.g. the silent session-restore check).
    const handledAsLogout = apiError.status === 401 && !isLoginUrl(error.config?.url)
    const skip = (error.config as { skipGlobalError?: boolean } | undefined)?.skipGlobalError === true
    if (!handledAsLogout && !skip) onApiError?.(apiError)
    throw apiError
  },
)

export function toApiError(error: AxiosError<ApiEnvelope<unknown>>): ApiError {
  if (!error.response) {
    return new ApiError(0, 'NETWORK_ERROR', "Can't reach PrimePay. Check your connection and try again.")
  }
  const { status, data } = error.response
  if (status === 401 && !isLoginUrl(error.config?.url)) onUnauthorized?.()
  const body = data?.error
  return new ApiError(
    status,
    body?.code ?? 'HTTP_' + status,
    body?.message ?? 'Request failed (' + status + ').',
    body?.fields ?? [],
    data?.requestId,
  )
}

/** Unwraps the standard envelope's data field. */
export function unwrap<T>(envelope: ApiEnvelope<T>): T {
  if (!envelope.success || envelope.data === undefined) {
    throw new ApiError(200, envelope.error?.code ?? 'EMPTY_RESPONSE', envelope.error?.message ?? 'Empty response.')
  }
  return envelope.data
}
