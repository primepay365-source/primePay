import ErrorOutlineRounded from '@mui/icons-material/ErrorOutlineRounded'
import WifiOffRounded from '@mui/icons-material/WifiOffRounded'
import { Box, Button, Dialog, DialogActions, DialogContent, DialogTitle, Typography } from '@mui/material'
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { ErrorContext } from '../../context/ErrorContext'
import { ApiError, setApiErrorHandler } from '../../services/apiClient'

type Shown = { title: string; message: string; network: boolean }

/** Turns any error into a short, user-friendly message. Technical detail is logged, never shown. */
function friendly(error: unknown): Shown {
  if (error instanceof ApiError) {
    if (error.status === 0 || error.code === 'NETWORK_ERROR') {
      return { title: 'Connection problem', message: error.message || "Can't reach PrimePay. Check your connection and try again.", network: true }
    }
    if (error.status >= 500) {
      return { title: 'Something went wrong', message: error.message || 'The server ran into a problem. Please try again in a moment.', network: false }
    }
    // 400/401/403/404/409/422 etc. — the backend already sends a user-friendly message.
    return { title: 'Please check', message: error.message || 'Your request could not be completed.', network: false }
  }
  return { title: 'Something went wrong', message: 'An unexpected error occurred. Please try again.', network: false }
}

/**
 * Shows one consistent popup for every error in the app: API errors (with the backend's message), network
 * problems, and unexpected exceptions. Nothing fails silently; technical details go to the console only.
 */
export function ErrorProvider({ children }: { children: ReactNode }) {
  const [error, setError] = useState<Shown | null>(null)
  const last = useRef<{ message: string; at: number }>({ message: '', at: 0 })

  const reportError = useCallback((err: unknown) => {
    const shown = friendly(err)
    const now = Date.now()
    if (shown.message === last.current.message && now - last.current.at < 800) return // de-dupe rapid duplicates
    last.current = { message: shown.message, at: now }
    console.error('[PrimePay]', err) // debug detail, not shown to the user
    setError(shown)
  }, [])

  useEffect(() => {
    setApiErrorHandler(reportError)
    // ApiErrors are already surfaced by the axios interceptor; here we catch everything else.
    const onRejection = (e: PromiseRejectionEvent) => {
      if (e.reason instanceof ApiError) return
      reportError(e.reason)
    }
    const onError = (e: ErrorEvent) => reportError(e.error ?? e.message)
    window.addEventListener('unhandledrejection', onRejection)
    window.addEventListener('error', onError)
    return () => {
      setApiErrorHandler(null)
      window.removeEventListener('unhandledrejection', onRejection)
      window.removeEventListener('error', onError)
    }
  }, [reportError])

  return (
    <ErrorContext.Provider value={{ reportError }}>
      {children}
      <Dialog open={!!error} onClose={() => setError(null)} aria-labelledby="app-error-title" maxWidth="xs" fullWidth>
        <DialogTitle id="app-error-title" sx={{ display: 'flex', alignItems: 'center', gap: 1.25, fontWeight: 700 }}>
          <Box sx={{ display: 'flex', color: error?.network ? 'warning.main' : 'error.main' }}>
            {error?.network ? <WifiOffRounded /> : <ErrorOutlineRounded />}
          </Box>
          {error?.title}
        </DialogTitle>
        <DialogContent>
          <Typography color="text.secondary">{error?.message}</Typography>
        </DialogContent>
        <DialogActions sx={{ px: 3, pb: 2 }}>
          <Button onClick={() => setError(null)} variant="contained" autoFocus>
            OK
          </Button>
        </DialogActions>
      </Dialog>
    </ErrorContext.Provider>
  )
}
