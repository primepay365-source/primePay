import { Alert, Box, Button, ButtonBase, Checkbox, FormControlLabel, MenuItem, TextField, Typography } from '@mui/material'
import CheckRounded from '@mui/icons-material/CheckRounded'
import { useEffect, useMemo, useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { useAuth } from '../../hooks/useAuth'
import { apiClient } from '../../services/apiClient'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { Role } from '../../types/auth'
import type { UserRow } from '../../types/domain'
import { CREATABLE, PARENT_ROLES, agreementVersionFor, parentText, suggestCode } from '../../utils/hierarchy'
import { ROLE_LABELS } from '../../utils/roles'

const STEPS = ['Personal info', 'KYC', 'Bank details', 'Limits & commission', 'Agreement']
const DRAFT_KEY = 'primepay.onboardingDraft'
// Kept in this browser tab only, so a reload doesn't lose them. The photo is stored if it fits (sessionStorage ~5 MB).
const PHOTO_KEY = 'primepay.onboardingPhoto'
const ROLE_KEY = 'primepay.onboardingRole'

function savePhoto(file: File | null) {
  try {
    if (!file) { sessionStorage.removeItem(PHOTO_KEY); return }
    const reader = new FileReader()
    reader.onload = () => {
      try {
        sessionStorage.setItem(PHOTO_KEY, JSON.stringify({ name: file.name, type: file.type, data: reader.result }))
      } catch {
        sessionStorage.removeItem(PHOTO_KEY) // too large to keep; the user re-uploads after a reload
      }
    }
    reader.readAsDataURL(file)
  } catch {
    // storage unavailable
  }
}

async function readPhoto(): Promise<File | null> {
  try {
    const saved = JSON.parse(sessionStorage.getItem(PHOTO_KEY) ?? 'null') as { name: string; type: string; data: string } | null
    if (!saved) return null
    const blob = await (await fetch(saved.data)).blob()
    return new File([blob], saved.name, { type: saved.type })
  } catch {
    return null
  }
}

function clearSavedWizard() {
  for (const k of [DRAFT_KEY, PHOTO_KEY, ROLE_KEY]) {
    try { sessionStorage.removeItem(k) } catch { /* storage unavailable */ }
  }
}
// Same rules as the backend (ContactNormalizer): a 10-digit Indian mobile, optionally with +91 / 91 / 0 in front.
const MOBILE = /^(?:\+?91|0)?[6-9]\d{9}$/
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/
const mobileOk = (v: string) => MOBILE.test(v.replace(/[\s-]/g, ''))

type Channel = 'SMS' | 'EMAIL'
interface OtpState { sent: string | null; code: string; verified: boolean }
const NO_OTP: OtpState = { sent: null, code: '', verified: false }

/** Send / enter / verify a one-time code for one contact (mobile or email). */
function OtpRow({ label, state, onCode, onVerify }: { label: string; state: OtpState; onCode: (c: string) => void; onVerify: () => void }) {
  if (state.verified || state.sent === null) return null
  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.75 }}>
      <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
        <TextField label={`${label} code`} value={state.code} inputProps={{ inputMode: 'numeric', autoComplete: 'one-time-code' }}
          onChange={(e) => onCode(e.target.value.replace(/\D/g, '').slice(0, 6))} sx={{ flex: 1, minWidth: 0 }} />
        <Button variant="contained" onClick={onVerify} disabled={state.code.length !== 6} sx={{ whiteSpace: 'nowrap' }}>Verify {label.toLowerCase()}</Button>
      </Box>
      <Typography variant="body2" color="text.secondary">{state.sent}</Typography>
    </Box>
  )
}

interface Draft {
  accountCode: string; fullName: string; mobile: string; email: string; address: string
  kycDocumentType: string; kycNumber: string
  bankAccountHolder: string; bankName: string; bankIfsc: string; accountNumber: string; confirmAccount: string
  velocityPerTransaction: string; velocityDaily: string; commissionPayin: string; commissionPayout: string; commissionBillPayment: string
}

const EMPTY: Draft = {
  accountCode: '', fullName: '', mobile: '', email: '', address: '', kycDocumentType: 'PAN', kycNumber: '',
  bankAccountHolder: '', bankName: '', bankIfsc: '', accountNumber: '', confirmAccount: '',
  velocityPerTransaction: '200000', velocityDaily: '1000000', commissionPayin: '0', commissionPayout: '0.20', commissionBillPayment: '0',
}

function readDraft(): Draft {
  try {
    return { ...EMPTY, ...JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') }
  } catch {
    return EMPTY
  }
}

/**
 * Create any user through the full onboarding: pick the role and the parent it sits under, then the five steps
 * (Personal info + OTP + photo, KYC, Bank, Limits & commission, Agreement). Every account goes in as Pending
 * approval, whoever creates it. Answers are kept in this browser tab while moving between steps.
 */
export function OnboardingPage() {
  const { user } = useAuth()
  // Every role you may create, including another Platform Admin when you are one (it has no parent account).
  // A Master Distributor registers Distributors on the step-by-step page instead (Aadhaar/PAN/bank checks).
  const mdRegistersDistributors = user?.role === 'MASTER_DISTRIBUTOR'
  const creatableRoles = user ? CREATABLE[user.role].filter((r) => !(mdRegistersDistributors && r === 'DISTRIBUTOR')) : []
  const [role, setRole] = useState<Role>(() => {
    const saved = sessionStorage.getItem(ROLE_KEY) as Role | null
    return saved && creatableRoles.includes(saved) ? saved : creatableRoles.find((r) => r !== 'ADMIN') ?? creatableRoles[0] ?? 'RETAILER'
  })
  const [parentId, setParentId] = useState<number | ''>('')
  const [step, setStep] = useState(0)
  const [d, setD] = useState<Draft>(() => {
    const draft = readDraft()
    return draft.accountCode ? draft : { ...draft, accountCode: suggestCode(creatableRoles.find((r) => r !== 'ADMIN') ?? creatableRoles[0] ?? 'RETAILER') }
  })
  const [photo, setPhotoState] = useState<File | null>(null)
  const setPhoto = (file: File | null) => { setPhotoState(file); savePhoto(file) }
  const [otp, setOtp] = useState<Record<Channel, OtpState>>({ SMS: NO_OTP, EMAIL: NO_OTP })
  const patchOtp = (c: Channel, v: Partial<OtpState>) => setOtp((o) => ({ ...o, [c]: { ...o[c], ...v } }))
  const needsParent = role !== 'ADMIN'
  const [accepted, setAccepted] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState<{ accountCode: string; username: string; initialPassword: string; distributorAccountId: number } | null>(null)

  const candidates = useApiData(() => api.get<UserRow[]>('/users', { status: 'ACTIVE' }), [])
  const agreementVersion = agreementVersionFor(role)

  // Candidate parents for the chosen role: the signed-in user if its level is allowed, plus active accounts of an
  // allowed parent level in the user's network.
  const parents = useMemo(() => {
    if (!user) return [] as Array<{ id: number; code: string; name: string; role: Role; you: boolean }>
    const allowed = PARENT_ROLES[role]
    const own = allowed.includes(user.role) ? [{ id: user.accountId, code: user.accountCode, name: user.displayName, role: user.role, you: true }] : []
    return own.concat((candidates.data ?? []).filter((u) => allowed.includes(u.role)).map((u) => ({ id: u.id, code: u.accountCode, name: u.displayName, role: u.role, you: false })))
  }, [candidates.data, role, user])

  useEffect(() => {
    const own = parents.find((p) => p.you)
    setParentId(own ? own.id : parents.length === 1 ? parents[0].id : '')
  }, [parents])

  useEffect(() => {
    try {
      // Only non-sensitive fields are kept in the draft: no KYC or bank numbers.
      const { kycNumber: _k, accountNumber: _a, confirmAccount: _c, ...safe } = d
      sessionStorage.setItem(DRAFT_KEY, JSON.stringify(safe))
    } catch {
      // storage unavailable; the draft lives only in memory
    }
  }, [d])

  useEffect(() => {
    try { sessionStorage.setItem(ROLE_KEY, role) } catch { /* storage unavailable */ }
  }, [role])

  // After a reload: bring back the photo, and ask the server which contacts are still verified (valid for 30 minutes
  // after verifying), so the user doesn't need new codes.
  useEffect(() => {
    let cancelled = false
    readPhoto().then((file) => { if (!cancelled && file) setPhotoState(file) })
    const { mobile, email } = readDraft()
    if (mobile || email) {
      apiClient.post<{ mobileVerified: boolean; emailVerified: boolean }>('/onboarding/distributors/otp/status', { mobile, email: email.trim() })
        .then(({ data }) => {
          if (cancelled) return
          setOtp((o) => ({
            SMS: data.mobileVerified ? { ...NO_OTP, verified: true } : o.SMS,
            EMAIL: data.emailVerified ? { ...NO_OTP, verified: true } : o.EMAIL,
          }))
        })
        .catch(() => { /* not verified, or offline: the user verifies again */ })
    }
    return () => { cancelled = true }
  }, [])

  const set = (k: keyof Draft) => (e: React.ChangeEvent<HTMLInputElement>) => setD({ ...d, [k]: e.target.value })

  const stepProblems: string[][] = [
    [
      !role && 'Choose the role to create',
      needsParent && !parentId && 'Choose the parent account',
      !/^[A-Za-z0-9_-]{3,40}$/.test(d.accountCode) && 'User ID: 3–40 letters, numbers, - or _',
      !d.fullName.trim() && 'Enter the full name',
      !mobileOk(d.mobile) && 'Enter a valid 10-digit Indian mobile number',
      !EMAIL.test(d.email.trim()) && 'Enter a valid email',
      !d.address.trim() && 'Enter the business address',
      !photo && 'Upload a photo (JPG, PNG or WebP, up to 5 MB)',
      !otp.SMS.verified && 'Verify the mobile number with a code',
      !otp.EMAIL.verified && 'Verify the email address with a code',
    ].filter(Boolean) as string[],
    [!(d.kycNumber.replace(/\s/g, '').length >= 4) && 'Enter the document number'].filter(Boolean) as string[],
    [
      !d.bankAccountHolder.trim() && 'Enter the account holder name',
      !d.bankName.trim() && 'Enter the bank name',
      !/^[A-Za-z]{4}0[A-Za-z0-9]{6}$/.test(d.bankIfsc) && 'Enter a valid IFSC',
      !/^[0-9]{9,18}$/.test(d.accountNumber) && 'Account number must be 9–18 digits',
      d.accountNumber !== d.confirmAccount && 'Account numbers do not match',
    ].filter(Boolean) as string[],
    [
      !(Number(d.velocityPerTransaction) > 0) && 'Enter the max per transfer',
      Number(d.velocityDaily) < Number(d.velocityPerTransaction) && 'Daily limit must be at least the per-transaction limit',
      ...(['commissionPayin', 'commissionPayout', 'commissionBillPayment'] as const).map((k) => {
        const v = Number(d[k])
        return (d[k] === '' || !(v >= 0 && v <= 100)) && 'Commission rates must be between 0 and 100%'
      }),
    ].filter((p, i, all) => p && all.indexOf(p) === i) as string[],
    [!accepted && 'Accept the agreement'].filter(Boolean) as string[],
  ]

  async function requestOtp(channel: Channel) {
    setError(null)
    try {
      const { data } = await apiClient.post<{ message: string }>('/onboarding/distributors/otp/request', { channel, mobile: d.mobile, email: d.email.trim() })
      // A new code replaces the old one, so clear whatever was typed for the old code.
      patchOtp(channel, { sent: data.message, code: '', verified: false })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function verifyOtp(channel: Channel) {
    setError(null)
    try {
      await apiClient.post('/onboarding/distributors/otp/verify', { channel, mobile: d.mobile, email: d.email.trim(), code: otp[channel].code })
      patchOtp(channel, { verified: true, code: '' })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  /** Editing a verified contact means it must be verified again. */
  const setContact = (k: 'mobile' | 'email', channel: Channel) => (e: React.ChangeEvent<HTMLInputElement>) => {
    setD({ ...d, [k]: e.target.value })
    if (otp[channel].sent !== null || otp[channel].verified) patchOtp(channel, NO_OTP)
  }

  async function submit() {
    if (!photo) return
    setBusy(true)
    setError(null)
    try {
      const body = new FormData()
      body.append('request', new Blob([JSON.stringify({
        role, parentId: needsParent ? parentId : null,
        accountCode: d.accountCode.trim(), fullName: d.fullName.trim(), mobile: d.mobile, email: d.email.trim(), address: d.address.trim(),
        kycDocumentType: d.kycDocumentType, kycLastFour: d.kycNumber.replace(/\s/g, '').slice(-4),
        bankAccountHolder: d.bankAccountHolder, bankName: d.bankName, bankIfsc: d.bankIfsc.toUpperCase(), bankAccountLastFour: d.accountNumber.slice(-4),
        velocityPerTransaction: Number(d.velocityPerTransaction), velocityDaily: Number(d.velocityDaily),
        commissionPayin: Number(d.commissionPayin), commissionPayout: Number(d.commissionPayout), commissionBillPayment: Number(d.commissionBillPayment),
        agreementVersion,
      })], { type: 'application/json' }))
      body.append('photo', photo)
      const { data } = await apiClient.post('/onboarding/distributors', body, { headers: { 'Content-Type': 'multipart/form-data' } })
      setDone(data)
      clearSavedWizard()
    } catch (e) {
      const message = errorMessage(e)
      // The server no longer accepts a verification (expired, or a contact was changed): verify again on step 1.
      if (/mobile verification/i.test(message)) patchOtp('SMS', NO_OTP)
      if (/email verification/i.test(message)) patchOtp('EMAIL', NO_OTP)
      if (/verification/i.test(message)) setStep(0)
      setError(message)
    } finally {
      setBusy(false)
    }
  }

  if (!user) return null

  if (done) {
    return (
      <>
        <PageHeader eyebrow="Network" title="Application submitted" />
        <Section>
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5, alignItems: 'flex-start' }}>
            <Typography>{ROLE_LABELS[role]} <b>{done.accountCode}</b> was created for {d.fullName}. Its status is <b>Pending approval</b>: a Platform Admin reviews it next, and you get a notification when they decide.</Typography>
            <Alert severity="info">Once approved, they sign in with username <b>{done.username}</b> and temporary password <b>{done.initialPassword}</b>. Share these privately; they won't be shown again.</Alert>
            <Box sx={{ display: 'flex', gap: 1 }}>
              <Button variant="contained" component={RouterLink} to="/approvals">{user.role === 'ADMIN' ? 'Review applications' : 'My applications'}</Button>
              <Button variant="outlined" color="inherit" component={RouterLink} to={`/users/${done.distributorAccountId}`}>Open account</Button>
              <Button variant="outlined" color="inherit" onClick={() => { setDone(null); setD({ ...EMPTY, accountCode: suggestCode(role) }); setStep(0); setOtp({ SMS: NO_OTP, EMAIL: NO_OTP }); setAccepted(false); setPhoto(null) }}>Add another</Button>
            </Box>
          </Box>
        </Section>
      </>
    )
  }

  return (
    <>
      <PageHeader eyebrow="Network · add a user" title={`Onboard a ${ROLE_LABELS[role]}`} subtitle="Every user is created through these steps and starts as Pending approval. KYC and bank numbers are never saved in the draft." />
      {mdRegistersDistributors && (
        <Alert severity="info" action={<Button color="inherit" size="small" component={RouterLink} to="/distributors/register">Register Distributor</Button>}>
          To add a Distributor, use <b>Register Distributor</b>: it checks Aadhaar, PAN and the bank account, and saves each step as you go.
        </Alert>
      )}
      <Box component="ol" aria-label="Onboarding steps" sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 1.25 }}>
        {STEPS.map((label, i) => {
          const isDone = i < step && stepProblems[i].length === 0
          const incomplete = i < step && stepProblems[i].length > 0
          const current = i === step
          return (
            <li key={label}>
              <ButtonBase onClick={() => setStep(i)} aria-current={current ? 'step' : undefined}
                sx={{ width: '100%', minHeight: 60, justifyContent: 'flex-start', gap: 1.25, px: 1.5, borderRadius: 3, border: `1px solid ${current ? colors.indigo600 : colors.border}`, bgcolor: current ? colors.indigo50 : 'background.paper' }}>
                <Box sx={{ width: 30, height: 30, flex: 'none', borderRadius: '50%', display: 'flex', alignItems: 'center', justifyContent: 'center', fontWeight: 700, fontSize: 13, bgcolor: isDone ? colors.success : incomplete ? colors.warning : current ? colors.indigo600 : '#EEF1F6', color: isDone || current || incomplete ? '#fff' : colors.textSecondary }}>
                  {isDone ? <CheckRounded sx={{ fontSize: 18 }} /> : incomplete ? '!' : i + 1}
                </Box>
                <Box sx={{ textAlign: 'left' }}><Typography variant="caption" color={incomplete ? 'warning.main' : 'text.secondary'}>{incomplete ? `Step ${i + 1} · needs attention` : `Step ${i + 1}`}</Typography><Typography sx={{ fontWeight: 600, fontSize: 14 }}>{label}</Typography></Box>
              </ButtonBase>
            </li>
          )
        })}
      </Box>
      <Section title={STEPS[step]}>
        {step === 0 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField select required label="Role to create" value={role} onChange={(e) => { const r = e.target.value as Role; setRole(r); setD({ ...d, accountCode: d.accountCode && !/^PP-(AD|SD|MD|DT|RT)-\d+$/.test(d.accountCode) ? d.accountCode : suggestCode(r) }) }}
              helperText={creatableRoles.length === 0 ? 'Your role cannot create users' : `You can create: ${creatableRoles.map((r) => ROLE_LABELS[r]).join(', ')}`}>
              {creatableRoles.map((r) => <MenuItem key={r} value={r}>{ROLE_LABELS[r]}</MenuItem>)}
            </TextField>
            {needsParent ? (
              <TextField select required label="Parent account" value={parentId} onChange={(e) => setParentId(Number(e.target.value))}
                helperText={parents.length === 0 ? `You need an active ${parentText(role)} first` : `A ${ROLE_LABELS[role]} belongs to a ${parentText(role)}`}>
                {parents.map((p) => <MenuItem key={p.id} value={p.id}>{p.code} · {p.name} · {ROLE_LABELS[p.role]}{p.you ? ' (you)' : ''}</MenuItem>)}
              </TextField>
            ) : (
              <TextField label="Parent account" value="None: a Platform Admin sits at the top" disabled helperText="Platform Admins have no parent account" />
            )}
            <TextField label="User ID (also the sign-in username)" value={d.accountCode} onChange={set('accountCode')} placeholder={suggestCode(role).replace(/\d+$/, '10001')} />
            <TextField label="Full name" value={d.fullName} onChange={set('fullName')} />
            <Box sx={{ display: 'flex', gap: 1, alignItems: 'flex-start' }}>
              <TextField label="Email" type="email" value={d.email} onChange={setContact('email', 'EMAIL')} sx={{ flex: 1 }}
                helperText={otp.EMAIL.verified ? '✓ Verified' : 'A code is sent to this email'} FormHelperTextProps={{ sx: { color: otp.EMAIL.verified ? 'success.main' : undefined } }} />
              <Button variant="outlined" color="inherit" onClick={() => requestOtp('EMAIL')} disabled={!EMAIL.test(d.email.trim()) || otp.EMAIL.verified} sx={{ mt: 0.25, whiteSpace: 'nowrap' }}>
                {otp.EMAIL.sent ? 'Resend code' : 'Send code'}
              </Button>
            </Box>
            <Box sx={{ display: 'flex', gap: 1, alignItems: 'flex-start' }}>
              <TextField label="Mobile" value={d.mobile} onChange={setContact('mobile', 'SMS')} sx={{ flex: 1 }} inputProps={{ inputMode: 'tel' }}
                helperText={otp.SMS.verified ? '✓ Verified' : '10-digit Indian mobile'} FormHelperTextProps={{ sx: { color: otp.SMS.verified ? 'success.main' : undefined } }} />
              <Button variant="outlined" color="inherit" onClick={() => requestOtp('SMS')} disabled={!mobileOk(d.mobile) || otp.SMS.verified} sx={{ mt: 0.25, whiteSpace: 'nowrap' }}>
                {otp.SMS.sent ? 'Resend OTP' : 'Send OTP'}
              </Button>
            </Box>
            {/* Each code box sits under its own field: email on the left, mobile on the right. */}
            {[otp.EMAIL, otp.SMS].some((o) => o.sent !== null && !o.verified) && (
              <>
                <Box><OtpRow label="Email" state={otp.EMAIL} onCode={(c) => patchOtp('EMAIL', { code: c })} onVerify={() => verifyOtp('EMAIL')} /></Box>
                <Box><OtpRow label="Mobile" state={otp.SMS} onCode={(c) => patchOtp('SMS', { code: c })} onVerify={() => verifyOtp('SMS')} /></Box>
              </>
            )}
            <TextField label="Business address" value={d.address} onChange={set('address')} multiline minRows={2} sx={{ gridColumn: '1 / -1' }} />
            <Box sx={{ gridColumn: '1 / -1' }}>
              <Button variant="outlined" color="inherit" component="label">{photo ? `Photo: ${photo.name}` : 'Upload photo'}<input hidden type="file" accept="image/jpeg,image/png,image/webp" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} /></Button>
            </Box>
          </Box>
        )}
        {step === 1 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField select label="Document" value={d.kycDocumentType} onChange={set('kycDocumentType')}>
              {['PAN', 'AADHAAR', 'PASSPORT', 'DRIVING_LICENSE'].map((k) => <MenuItem key={k} value={k}>{k.replace('_', ' ')}</MenuItem>)}
            </TextField>
            <TextField label="Document number" value={d.kycNumber} onChange={set('kycNumber')} helperText="Only the last 4 characters are sent and stored." type="password" />
            <Alert severity="info" sx={{ gridColumn: '1 / -1' }}>Development uses a mock KYC check. A real KYC provider is connected later, behind the same step.</Alert>
          </Box>
        )}
        {step === 2 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField label="Account holder name" value={d.bankAccountHolder} onChange={set('bankAccountHolder')} />
            <TextField label="Bank name" value={d.bankName} onChange={set('bankName')} />
            <TextField label="IFSC" value={d.bankIfsc} onChange={(e) => setD({ ...d, bankIfsc: e.target.value.toUpperCase() })} />
            <Box />
            <TextField label="Account number" type="password" value={d.accountNumber} onChange={(e) => setD({ ...d, accountNumber: e.target.value.replace(/\D/g, '') })} />
            <TextField label="Confirm account number" type="password" value={d.confirmAccount} onChange={(e) => setD({ ...d, confirmAccount: e.target.value.replace(/\D/g, '') })} />
          </Box>
        )}
        {step === 3 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField label="Max per transfer (₹)" type="number" value={d.velocityPerTransaction} onChange={set('velocityPerTransaction')} />
            <TextField label="Daily transfer limit (₹)" type="number" value={d.velocityDaily} onChange={set('velocityDaily')} />
            <TextField label="Payout commission (%)" type="number" value={d.commissionPayout} onChange={set('commissionPayout')} helperText="Recorded with the application; live rates come from the commission rules." />
            <TextField label="Pay-in commission (%)" type="number" value={d.commissionPayin} onChange={set('commissionPayin')} />
            <TextField label="Bill payment commission (%)" type="number" value={d.commissionBillPayment} onChange={set('commissionBillPayment')} />
          </Box>
        )}
        {step === 4 && (
          <>
            <Box tabIndex={0} aria-label={`${ROLE_LABELS[role]} agreement text`} sx={{ maxHeight: 200, overflowY: 'auto', p: 2, border: `1px solid ${colors.border}`, borderRadius: 3, bgcolor: '#F9FAFC', fontSize: 14, color: colors.textSecondary }}>
              <b style={{ color: colors.text }}>PrimePay {ROLE_LABELS[role]} Agreement · {agreementVersion}</b><br />
              [Agreement text to be supplied by your legal team. The version number and acceptance time are stored with the application.]
            </Box>
            <FormControlLabel control={<Checkbox checked={accepted} onChange={(e) => setAccepted(e.target.checked)} />} label={`I have read and accept the ${ROLE_LABELS[role]} Agreement and confirm the details are correct.`} />
            {stepProblems.slice(0, 4).some((p) => p.length) && (
              <Alert severity="warning">
                Finish these before submitting:
                <Box component="ul" sx={{ m: 0, pl: 2.5 }}>
                  {stepProblems.slice(0, 4).flatMap((problems, i) => problems.map((p) => (
                    <li key={`${i}-${p}`}><ButtonBase onClick={() => setStep(i)} sx={{ textDecoration: 'underline', fontSize: 'inherit' }}>{STEPS[i]}</ButtonBase>: {p}</li>
                  )))}
                </Box>
              </Alert>
            )}
          </>
        )}
        {stepProblems[step].length > 0 && step < 4 && <Typography variant="body2" color="text.secondary">To continue: {stepProblems[step].join('; ')}.</Typography>}
        {error && <Alert severity="error">{error}</Alert>}
        <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1, borderTop: `1px solid ${colors.border}`, pt: 2 }}>
          <Button variant="outlined" color="inherit" disabled={step === 0} onClick={() => setStep(step - 1)}>Back</Button>
          {step < 4 ? (
            <Button variant="contained" disabled={stepProblems[step].length > 0} onClick={() => setStep(step + 1)}>Save and continue</Button>
          ) : (
            <Button variant="contained" disabled={busy || stepProblems.flat().length > 0} onClick={submit}>{busy ? 'Submitting…' : 'Submit application'}</Button>
          )}
        </Box>
      </Section>
    </>
  )
}
