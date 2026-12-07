import { zodResolver } from '@hookform/resolvers/zod'
import { Alert, Box, Button, Checkbox, FormControlLabel, IconButton, InputAdornment, Link, TextField, ToggleButton, ToggleButtonGroup, Typography } from '@mui/material'
import MailOutlineRounded from '@mui/icons-material/MailOutlineRounded'
import SmsOutlined from '@mui/icons-material/SmsOutlined'
import VisibilityOffOutlined from '@mui/icons-material/VisibilityOffOutlined'
import VisibilityOutlined from '@mui/icons-material/VisibilityOutlined'
import { useEffect, useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { Link as RouterLink, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../hooks/useAuth'
import { useError } from '../../hooks/useError'
import { AuthLayout } from '../../layouts/AuthLayout'
import { sessionStore } from '../../services/sessionStore'
import type { LoginChallenge, OtpChannel } from '../../types/auth'
import { loginSchema, type LoginForm } from '../../validation/authSchemas'

/**
 * Two-step sign-in. Step 1: email or mobile number + password. Step 2: a one-time code the user can receive by
 * email or by SMS — whichever they choose on the screen. The dashboard opens only after the code is verified.
 * Errors surface through the app-wide error popup; only inline field validation stays on the form.
 */
export function LoginPage() {
  const { startLogin, signOutReason, loginWithSession } = useAuth()
  const { reportError } = useError()
  const navigate = useNavigate()
  const location = useLocation()
  const [showPassword, setShowPassword] = useState(false)
  const [challenge, setChallenge] = useState<LoginChallenge | null>(null)

  const {
    control,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginForm>({
    resolver: zodResolver(loginSchema),
    defaultValues: { identifier: sessionStore.rememberedUsername(), password: '', remember: !!sessionStore.rememberedUsername() },
  })

  const onSubmit = handleSubmit(async (values) => {
    try {
      const result = await startLogin(values.identifier, values.password, values.remember)
      if (result.session) {
        // OTP disabled (demo): the token came back with step 1, so sign in directly.
        await loginWithSession(result.session)
        const from = (location.state as { from?: string } | null)?.from
        navigate(from && from !== '/login' ? from : '/dashboard', { replace: true })
      } else {
        setChallenge(result)
      }
    } catch (error) {
      reportError(error) // shown in the app-wide error popup
    }
  })

  if (challenge) {
    return <OtpStep challenge={challenge} onChallenge={setChallenge} onBack={() => setChallenge(null)} />
  }

  return (
    <AuthLayout>
      <Box component="form" noValidate onSubmit={onSubmit} sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
        <Box>
          <Typography variant="h1" sx={{ fontSize: 28 }}>
            Sign in
          </Typography>
          <Typography color="text.secondary" sx={{ mt: 0.75 }}>
            Use the email address or mobile number on your account. We'll send a one-time code to it.
          </Typography>
        </Box>

        {signOutReason === 'expired' && <Alert severity="warning">Your session ended. Sign in again to continue.</Alert>}

        <Controller
          name="identifier"
          control={control}
          render={({ field }) => (
            <TextField
              {...field}
              id="identifier"
              label="Email or mobile number"
              placeholder="name@company.com or 98765 43210"
              autoComplete="username"
              autoFocus
              fullWidth
              error={!!errors.identifier}
              helperText={errors.identifier?.message}
            />
          )}
        />
        <Controller
          name="password"
          control={control}
          render={({ field }) => (
            <TextField
              {...field}
              id="password"
              label="Password"
              type={showPassword ? 'text' : 'password'}
              autoComplete="current-password"
              fullWidth
              error={!!errors.password}
              helperText={errors.password?.message}
              slotProps={{
                input: {
                  endAdornment: (
                    <InputAdornment position="end">
                      <IconButton
                        aria-label={showPassword ? 'Hide password' : 'Show password'}
                        onClick={() => setShowPassword((value) => !value)}
                        edge="end"
                        sx={{ width: 44, height: 44 }}
                      >
                        {showPassword ? <VisibilityOffOutlined /> : <VisibilityOutlined />}
                      </IconButton>
                    </InputAdornment>
                  ),
                },
              }}
            />
          )}
        />
        <Controller
          name="remember"
          control={control}
          render={({ field }) => (
            <FormControlLabel
              control={<Checkbox checked={field.value} onChange={(event) => field.onChange(event.target.checked)} />}
              label="Remember my email or mobile on this device"
            />
          )}
        />
        <Button type="submit" variant="contained" size="large" fullWidth disabled={isSubmitting}>
          {isSubmitting ? 'Checking…' : 'Continue'}
        </Button>
        <Typography variant="body2" color="text.secondary">
          <Link component={RouterLink} to="/forgot-password">Forgot your password?</Link>
        </Typography>
        {/* <Typography variant="body2" color="text.secondary">
          New to PrimePay? <Link component={RouterLink} to="/register">Create an account</Link>
        </Typography> */}
      </Box>
    </AuthLayout>
  )
}

const CHANNEL_LABEL: Record<OtpChannel, string> = { EMAIL: 'Email', SMS: 'Mobile' }

function OtpStep({ challenge, onChallenge, onBack }: { challenge: LoginChallenge; onChallenge: (c: LoginChallenge) => void; onBack: () => void }) {
  const { completeLogin, resendLoginCode, sendLoginCode } = useAuth()
  const { reportError } = useError()
  const navigate = useNavigate()
  const location = useLocation()
  const [channel, setChannel] = useState<OtpChannel>(challenge.channel)
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [sending, setSending] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const [wait, setWait] = useState(challenge.resendAfterSeconds)

  const hasEmail = !!challenge.emailMasked
  const hasMobile = !!challenge.mobileMasked
  const bothChannels = hasEmail && hasMobile
  const activeChannel = challenge.channel // where a live code currently is
  const codeIsHere = channel === activeChannel // the selected channel already has a code
  const maskedFor = (c: OtpChannel) => (c === 'EMAIL' ? challenge.emailMasked : challenge.mobileMasked) ?? (c === 'EMAIL' ? 'your email' : 'your mobile')
  const complete = code.length === challenge.codeLength
  const noMoreCodes = challenge.resendsLeft <= 0

  useEffect(() => {
    if (wait <= 0) return
    const timer = window.setTimeout(() => setWait((w) => w - 1), 1000)
    return () => window.clearTimeout(timer)
  }, [wait])

  async function send(target: OtpChannel) {
    setSending(true)
    setNotice(null)
    try {
      const next = await sendLoginCode(challenge.challengeId, target)
      onChallenge(next)
      setChannel(next.channel)
      setWait(next.resendAfterSeconds)
      setCode('')
      setNotice(target !== next.channel
        ? `Mobile OTP isn't set up yet, so your code was emailed to ${next.destination} instead.`
        : `A code was sent ${next.channel === 'EMAIL' ? 'by email' : 'by SMS'} to ${next.destination}.`)
    } catch (error) {
      reportError(error)
    } finally {
      setSending(false)
    }
  }

  async function verify(event?: React.FormEvent) {
    event?.preventDefault()
    if (!complete) return
    setBusy(true)
    try {
      await completeLogin(challenge.challengeId, code)
      const from = (location.state as { from?: string } | null)?.from
      navigate(from && from !== '/login' ? from : '/dashboard', { replace: true })
    } catch (error) {
      setCode('') // the popup shows why; let them re-enter
      reportError(error)
    } finally {
      setBusy(false)
    }
  }

  async function resend() {
    setSending(true)
    setNotice(null)
    try {
      const next = await resendLoginCode(challenge.challengeId)
      onChallenge(next)
      setWait(next.resendAfterSeconds)
      setNotice(`A new code was sent to ${next.destination}.`)
    } catch (error) {
      reportError(error)
    } finally {
      setSending(false)
    }
  }

  return (
    <AuthLayout>
      <Box component="form" noValidate onSubmit={verify} sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
        <Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, color: 'primary.main', mb: 1 }}>
            {channel === 'EMAIL' ? <MailOutlineRounded aria-hidden /> : <SmsOutlined aria-hidden />}
            <Typography variant="overline" sx={{ fontWeight: 700 }}>Step 2 of 2</Typography>
          </Box>
          <Typography variant="h1" sx={{ fontSize: 28 }}>
            Verify it's you
          </Typography>
          <Typography color="text.secondary" sx={{ mt: 0.75 }}>
            Choose how to receive your one-time code, then enter it below.
          </Typography>
        </Box>

        {bothChannels && (
          <ToggleButtonGroup
            exclusive
            fullWidth
            value={channel}
            onChange={(_event, value: OtpChannel | null) => {
              if (value) {
                setChannel(value)
                setNotice(null)
              }
            }}
            aria-label="Choose how to receive the code"
          >
            <ToggleButton value="EMAIL" sx={{ textTransform: 'none', gap: 1, py: 1.25 }}>
              <MailOutlineRounded fontSize="small" /> Email OTP
            </ToggleButton>
            <ToggleButton value="SMS" sx={{ textTransform: 'none', gap: 1, py: 1.25 }}>
              <SmsOutlined fontSize="small" /> Mobile OTP
            </ToggleButton>
          </ToggleButtonGroup>
        )}

        <Typography variant="body2" color="text.secondary">
          {codeIsHere ? (
            <>We sent a {challenge.codeLength}-digit code {channel === 'EMAIL' ? 'by email to' : 'by SMS to'} <b>{maskedFor(channel)}</b>. It expires in a few minutes.</>
          ) : (
            <>Get a {challenge.codeLength}-digit code {channel === 'EMAIL' ? 'by email at' : 'by SMS at'} <b>{maskedFor(channel)}</b>.</>
          )}
        </Typography>

        {notice && <Alert severity="success">{notice}</Alert>}

        {codeIsHere ? (
          <>
            <TextField
              id="otp"
              label="One-time code"
              value={code}
              onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, challenge.codeLength))}
              autoFocus
              fullWidth
              autoComplete="one-time-code"
              slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: challenge.codeLength, style: { letterSpacing: '0.5em', fontSize: 22, fontWeight: 700 } } }}
            />
            <Button type="submit" variant="contained" size="large" fullWidth disabled={busy || !complete}>
              {busy ? 'Verifying…' : 'Verify and sign in'}
            </Button>
            <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
              <Button variant="text" onClick={onBack} disabled={busy || sending}>Use a different account</Button>
              <Button variant="text" onClick={resend} disabled={busy || sending || wait > 0 || noMoreCodes}>
                {noMoreCodes ? 'No more codes' : sending ? 'Sending…' : wait > 0 ? `Resend code in ${wait}s` : 'Resend code'}
              </Button>
            </Box>
          </>
        ) : (
          <>
            <Button variant="contained" size="large" fullWidth onClick={() => send(channel)} disabled={sending || noMoreCodes}>
              {sending ? 'Sending…' : noMoreCodes ? 'No more codes for this sign-in' : `Send ${CHANNEL_LABEL[channel]} OTP`}
            </Button>
            <Button variant="text" onClick={onBack} disabled={sending}>Use a different account</Button>
          </>
        )}
        <Typography variant="caption" color="text.secondary">
          Never share this code. PrimePay staff will never ask for it.
        </Typography>
      </Box>
    </AuthLayout>
  )
}
