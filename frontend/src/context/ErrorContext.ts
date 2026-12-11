import { createContext } from 'react'

export interface ErrorContextValue {
  /** Show the app-wide error popup for any error (API, network or unexpected). Safe to call from a catch block. */
  reportError: (error: unknown) => void
}

export const ErrorContext = createContext<ErrorContextValue | null>(null)
