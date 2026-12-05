import { CssBaseline, ThemeProvider } from '@mui/material'
import { render } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { AuthProvider } from '../app/providers/AuthProvider'
import { ErrorProvider } from '../app/providers/ErrorProvider'
import { AppRoutes } from '../app/router/AppRoutes'
import { theme } from '../theme/theme'

/** Renders the whole app (real routes, guards, error popup and auth provider) at the given URL. */
export function renderApp(path: string) {
  return render(
    <ThemeProvider theme={theme}>
      <CssBaseline />
      <ErrorProvider>
        <MemoryRouter initialEntries={[path]}>
          <AuthProvider>
            <AppRoutes />
          </AuthProvider>
        </MemoryRouter>
      </ErrorProvider>
    </ThemeProvider>,
  )
}
