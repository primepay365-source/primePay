import { useContext } from 'react'
import { ErrorContext, type ErrorContextValue } from '../context/ErrorContext'

export function useError(): ErrorContextValue {
  const context = useContext(ErrorContext)
  if (!context) throw new Error('useError must be used inside ErrorProvider')
  return context
}
