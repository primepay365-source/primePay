import { Alert, Box, Button, Link, TextField, Typography } from '@mui/material'
import MarkEmailReadOutlined from '@mui/icons-material/MarkEmailReadOutlined'
import SmsOutlined from '@mui/icons-material/SmsOutlined'
import { useEffect, useState } from 'react'
import { Link as RouterLink, useNavigate } from 'react-router-dom'
import { useError } from '../../hooks/useError'
import { AuthLayout } from '../../layouts/AuthLayout'
import { registrationService, type RegistrationChallenge } from '../../services/authService'

type Step = 'details' | 'otp' | 'password' | 'done'

/**
 * Public self-registration. Step 1 collects a name and mobile number (email optional) and sends a one-time code;
 * step 2 verifies the code; step 3 sets a password and creates the account (pending a Platform Admin's approval).
 * The account is never created until the code is verified. Errors surface through the app-wide error popup.
 */
export function RegisterPage() {
  const { reportError } = useError()
  const navigate = useNavigate()
  const [step, setStep] = useState<Step>('details')

  const [fullName, setFullName] = useState('')
  const [mobile, setMobile] = useState('')
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')

  const [challenge, setChallenge] = useState<RegistrationChallenge | null>(null)
  const [busy, setBusy] = useState(false)
  const [wait, setWait] = useState(0)

  useEffect(() => {
    if (wait <= 0) return
    const timer = window.setTimeout(() => setWait((w) => w - 1), 1000)
    return () => window.clearTimeout(timer)
  }, [wait])

  async function startRegistration(event: React.FormEvent) {
    event.preventDefault()
    setBusy(true)
    try {
      const next = await registrationService.start(fullName, mobile, email)
      setChallenge(next)
      setWait(next.resendAfterSeconds)
      setCode('')
      setStep('otp')
    } catch (error) {
      reportError(error)
    } finally {
      setBusy(false)
    }
  }

  async function verifyCode(event: React.FormEvent) {
    event.preventDefault()
    if (!challenge || code.length !== challenge.codeLength) return
    setBusy(true)
    try {
      await registrationService.verify(challenge.challengeRef, code)
      setStep('password')
    } catch (error) {
      setCode('')
      reportError(error)
    } finally {
      setBusy(false)
    }
  }

  async function resend() {
    if (!challenge) return
    setBusy(true)
    try {
      const next = await registrationService.resend(challenge.challengeRef)
      setChallenge(next)
      setWait(next.resendAfterSeconds)
      setCode('')
    } catch (error) {
      reportError(error)
    } finally {
      setBusy(false)
    }
  }

  async function finish(event: React.FormEvent) {
    event.preventDefault()
    if (!challenge) return
    if (password.length < 8) {
      reportError(new Error('Choose a password of at least 8 characters.'))
      return
    }
    if (password !== confirm) {
      reportError(new Error('The passwords do not match.'))
      return
    }
    setBusy(true)
    try {
      await registrationService.complete(challenge.challengeRef, password)
      setStep('done')
    } catch (error) {
      reportError(error)
    } finally {
      setBusy(false)
    }
  }

  if (step === 'done') {
    return (
      <AuthLayout>
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
          <Typography variant="h1" sx={{ fontSize: 28 }}>You're all set</Typography>
          <Alert severity="success">
            Your account has been created and is <b>pending approval</b> by a Platform Admin. You'll be able to sign in once it's approved.
          </Alert>
          <Button variant="contained" size="large" fullWidth onClick={() => navigate('/login', { replace: true })}>
            Go to sign in
          </Button>
        </Box>
      </AuthLayout>
    )
  }

  if (step === 'otp' && challenge) {
    const complete = code.length === challenge.codeLength
    const byMobile = challenge.channel === 'SMS'
    return (
      <AuthLayout>
        <Box component="form" noValidate onSubmit={verifyCode} sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, color: 'primary.main' }}>
            {byMobile ? <SmsOutlined aria-hidden /> : <MarkEmailReadOutlined aria-hidden />}
            <Typography variant="overline" sx={{ fontWeight: 700 }}>Step 2 of 3</Typography>
          </Box>
          <Typography variant="h1" sx={{ fontSize: 28 }}>Verify your number</Typography>
          <Typography color="text.secondary">
            Enter the {challenge.codeLength}-digit code sent {byMobile ? 'by SMS to' : 'by email to'} <b>{challenge.destinationMasked}</b>.
          </Typography>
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
            {busy ? 'Verifying…' : 'Verify'}
          </Button>
          <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1, flexWrap: 'wrap' }}>
            <Button variant="text" onClick={() => setStep('details')} disabled={busy}>Change details</Button>
            <Button variant="text" onClick={resend} disabled={busy || wait > 0 || challenge.resendsLeft <= 0}>
              {challenge.resendsLeft <= 0 ? 'No more codes' : wait > 0 ? `Resend in ${wait}s` : 'Resend code'}
            </Button>
          </Box>
        </Box>
      </AuthLayout>
    )
  }

  if (step === 'password') {
    return (
      <AuthLayout>
        <Box component="form" noValidate onSubmit={finish} sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
          <Typography variant="overline" sx={{ fontWeight: 700, color: 'primary.main' }}>Step 3 of 3</Typography>
          <Typography variant="h1" sx={{ fontSize: 28 }}>Set your password</Typography>
          <Typography color="text.secondary">Choose a password to finish creating your account.</Typography>
          <TextField label="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoFocus fullWidth autoComplete="new-password" helperText="At least 8 characters" />
          <TextField label="Confirm password" type="password" value={confirm} onChange={(e) => setConfirm(e.target.value)} fullWidth autoComplete="new-password" />
          <Button type="submit" variant="contained" size="large" fullWidth disabled={busy}>
            {busy ? 'Creating account…' : 'Create account'}
          </Button>
        </Box>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout>
      <Box component="form" noValidate onSubmit={startRegistration} sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
        <Box>
          <Typography variant="overline" sx={{ fontWeight: 700, color: 'primary.main' }}>Step 1 of 3</Typography>
          <Typography variant="h1" sx={{ fontSize: 28 }}>Create your account</Typography>
          <Typography color="text.secondary" sx={{ mt: 0.75 }}>
            We'll send a one-time code to verify your mobile number.
          </Typography>
        </Box>
        <TextField label="Full name" value={fullName} onChange={(e) => setFullName(e.target.value)} autoFocus fullWidth autoComplete="name" />
        <TextField label="Mobile number" placeholder="98765 43210" value={mobile} onChange={(e) => setMobile(e.target.value)} fullWidth autoComplete="tel" inputMode="tel" />
        <TextField label="Email (optional)" placeholder="name@company.com" value={email} onChange={(e) => setEmail(e.target.value)} fullWidth autoComplete="email" helperText="Used for sign-in and to receive your code if SMS isn't available." />
        <Button type="submit" variant="contained" size="large" fullWidth disabled={busy}>
          {busy ? 'Sending code…' : 'Send verification code'}
        </Button>
        <Typography variant="body2" color="text.secondary">
          Already have an account? <Link component={RouterLink} to="/login">Sign in</Link>
        </Typography>
      </Box>
    </AuthLayout>
  )
}
