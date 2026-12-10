import { Alert, Box, Button, ButtonBase, Checkbox, Chip, FormControlLabel, MenuItem, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from '@mui/material'
import CheckRounded from '@mui/icons-material/CheckRounded'
import { useEffect, useState } from 'react'
import { Link as RouterLink, useNavigate, useParams } from 'react-router-dom'
import { useAuth } from '../../hooks/useAuth'
import type { Role } from '../../types/auth'
import { ROLE_LABELS } from '../../utils/roles'
import { PageHeader } from '../../components/common/PageHeader'
import { Facts, Section } from '../../components/common/Section'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api } from '../../services/api'
import { apiClient } from '../../services/apiClient'
import { colors } from '../../theme/tokens'

/*
 * Step-by-step registration of a new account by the level above it (API: /api/v1/distributors): a Platform Admin
 * registers a Super Distributor, Master Distributor, Distributor or Retailer; a Super Distributor the last three; a
 * Master Distributor a Distributor or Retailer; a Distributor a Retailer. Every step is saved on the server as soon as
 * it is done, so a reload or another device continues where it stopped. All verifications
 * (email / mobile / Aadhaar codes, PAN, IFSC, bank account) are simulated by the backend for now.
 */

const STEPS = ['Personal info', 'KYC', 'Bank details', 'Limits & commission', 'Agreement & submit']
const MOBILE = /^(?:\+?91|0)?[6-9]\d{9}$/
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/
const mobileOk = (v: string) => MOBILE.test(v.replace(/[\s-]/g, ''))
const multipart = { headers: { 'Content-Type': 'multipart/form-data' } }

/** Who may register whom here (the same rule as the backend; Platform Admins are not registered here). */
const REGISTRABLE: Record<Role, Role[]> = {
  ADMIN: ['SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  SUPER_DISTRIBUTOR: ['MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  MASTER_DISTRIBUTOR: ['DISTRIBUTOR', 'RETAILER'],
  DISTRIBUTOR: ['RETAILER'],
  RETAILER: [],
}
const article = (r: Role) => (r === 'ADMIN' ? 'an' : 'a')

type RegStatus = 'DRAFT' | 'PERSONAL_INFO_COMPLETED' | 'KYC_COMPLETED' | 'BANK_DETAILS_COMPLETED' | 'VELOCITY_SETTINGS_COMPLETED'
  | 'AGREEMENT_PENDING' | 'AGREEMENT_ACCEPTED' | 'SUBMITTED' | 'APPROVED' | 'REJECTED'

const STATUS_LABEL: Record<RegStatus, string> = {
  DRAFT: 'Draft', PERSONAL_INFO_COMPLETED: 'Personal info done', KYC_COMPLETED: 'KYC done', BANK_DETAILS_COMPLETED: 'Bank done',
  VELOCITY_SETTINGS_COMPLETED: 'Limits done', AGREEMENT_PENDING: 'Agreement pending', AGREEMENT_ACCEPTED: 'Ready to submit',
  SUBMITTED: 'Waiting for approval', APPROVED: 'Approved', REJECTED: 'Rejected',
}

interface Limits { minTransactionAmount: number; maxTransactionLimit: number; dailyVolumeLimit: number; monthlyVolumeLimit: number }
interface Details {
  id: number; registrationRef: string; role: Role; status: RegStatus; parentAccountCode: string; distributorCode: string | null
  personal: { firstName: string; lastName: string; email: string; emailVerified: boolean; mobile: string; mobileVerified: boolean
    alternateMobile: string | null; businessName: string; businessAddress: string; hasProfilePhoto: boolean }
  kyc: { aadhaarMasked: string; nameOnAadhaar: string; dateOfBirth: string; aadhaarVerified: boolean; panMasked: string
    nameOnPan: string; panVerified: boolean; verificationMode: string } | null
  bank: { accountMasked: string; ifsc: string; accountType: string; holderName: string; bankName: string; branch: string; city: string
    ifscVerified: boolean; accountVerified: boolean } | null
  velocityLimits: Array<{ direction: 'PAYIN' | 'PAYOUT' } & Limits>
  commissions: Array<{ serviceCode: string; commissionType: 'PERCENT' | 'FLAT'; value: number }>
  agreement: { version: string; acceptedAt: string } | null
}
interface Steps { personalInfo: boolean; emailVerified: boolean; mobileVerified: boolean; kyc: boolean; aadhaarVerified: boolean
  panVerified: boolean; bank: boolean; velocity: boolean; commission: boolean; agreement: boolean }
interface StatusView { status: RegStatus; steps: Steps; nextStep: string; distributorCode: string | null
  history: Array<{ fromStatus: RegStatus | null; toStatus: RegStatus; note: string | null; changedAt: string }> }
interface Summary { id: number; registrationRef: string; role: Role; fullName: string; businessName: string; mobileMasked: string; status: RegStatus
  distributorCode: string | null; createdAt: string }
interface Submitted { distributorCode: string; username: string; initialPassword: string; accountId: number }

const tone = (s: RegStatus) => (s === 'APPROVED' ? 'success' : s === 'REJECTED' ? 'error' : s === 'SUBMITTED' ? 'info' : 'default') as 'success' | 'error' | 'info' | 'default'

/** The first step that still has something to do. */
function firstOpenStep(s: Steps | undefined): number {
  if (!s || !s.personalInfo) return 0
  if (!s.kyc) return 1
  if (!s.bank) return 2
  if (!s.velocity || !s.commission) return 3
  return 4
}

function Done({ ok, children }: { ok: boolean; children: React.ReactNode }) {
  return <Typography variant="body2" sx={{ color: ok ? 'success.main' : 'text.secondary', fontWeight: ok ? 600 : 400 }}>{ok ? '✓ ' : ''}{children}</Typography>
}

/** Send a code, type it, verify it. */
function CodeBox({ label, sent, onSend, onVerify, disabled }: { label: string; sent: string | null; onSend: () => Promise<void>; onVerify: (code: string) => Promise<void>; disabled?: boolean }) {
  const [code, setCode] = useState('')
  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 0.75 }}>
      <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
        <Button variant="outlined" color="inherit" disabled={disabled} onClick={async () => { setCode(''); await onSend() }} sx={{ whiteSpace: 'nowrap' }}>
          {sent ? 'Resend code' : `Send ${label} code`}
        </Button>
        {sent && (
          <>
            <TextField size="small" label={`${label} code`} value={code} inputProps={{ inputMode: 'numeric', autoComplete: 'one-time-code' }}
              onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))} sx={{ flex: 1, minWidth: 0 }} />
            <Button variant="contained" disabled={code.length !== 6} onClick={() => onVerify(code)} sx={{ whiteSpace: 'nowrap' }}>Verify</Button>
          </>
        )}
      </Box>
      {sent && <Typography variant="body2" color="text.secondary">{sent}</Typography>}
    </Box>
  )
}

export function DistributorRegistrationPage() {
  const { id } = useParams()
  return id ? <Wizard key={id} id={Number(id)} /> : <Landing />
}

/** Your registrations, and starting a new one. */
function Landing() {
  const { user } = useAuth()
  const [starting, setStarting] = useState<Role | null>(null)
  const list = useApiData(() => api.page<Summary>('/distributors', { size: 50 }), [])
  if (starting) return <Wizard id={null} newRole={starting} />
  const rows = list.data?.items ?? []
  const roles = user ? REGISTRABLE[user.role] : []
  return (
    <>
      <PageHeader eyebrow="Network" title="Add a user"
        subtitle="Five steps: personal info, KYC, bank, limits & commission, agreement. Each step is saved as you go, and the new account starts once a Platform Admin approves." />
      <Section title="Start a new registration">
        {roles.length === 0 ? <Typography color="text.secondary">Your role can't add users.</Typography> : (
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1 }}>
            {roles.map((r) => <Button key={r} variant="contained" onClick={() => setStarting(r)}>Register {article(r)} {ROLE_LABELS[r]}</Button>)}
          </Box>
        )}
      </Section>
      <Section title="Your registrations">
        {list.error && <Alert severity="error">{list.error}</Alert>}
        {!list.loading && rows.length === 0 && <Typography color="text.secondary">No registrations yet. Start one with a button above.</Typography>}
        {rows.length > 0 && (
          <Table size="small">
            <TableHead><TableRow><TableCell>Reference</TableCell><TableCell>Role</TableCell><TableCell>Name</TableCell><TableCell>Business</TableCell><TableCell>Mobile</TableCell><TableCell>Status</TableCell><TableCell>Account ID</TableCell><TableCell /></TableRow></TableHead>
            <TableBody>
              {rows.map((r) => (
                <TableRow key={r.id}>
                  <TableCell>{r.registrationRef}</TableCell>
                  <TableCell>{ROLE_LABELS[r.role]}</TableCell>
                  <TableCell>{r.fullName}</TableCell>
                  <TableCell>{r.businessName}</TableCell>
                  <TableCell>{r.mobileMasked}</TableCell>
                  <TableCell><Chip size="small" color={tone(r.status)} label={STATUS_LABEL[r.status]} /></TableCell>
                  <TableCell>{r.distributorCode ?? '—'}</TableCell>
                  <TableCell align="right">
                    <Button size="small" component={RouterLink} to={`/distributors/register/${r.id}`}>
                      {['SUBMITTED', 'APPROVED', 'REJECTED'].includes(r.status) ? 'View' : 'Continue'}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Section>
    </>
  )
}

function Wizard({ id, newRole }: { id: number | null; newRole?: Role }) {
  const navigate = useNavigate()
  const details = useApiData(() => (id ? api.get<Details>(`/distributors/${id}`) : Promise.resolve(null)), [id])
  const status = useApiData(() => (id ? api.get<StatusView>(`/distributors/${id}/registration-status`) : Promise.resolve(null)), [id])
  const [step, setStep] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [submitted, setSubmitted] = useState<Submitted | null>(null)

  const d = details.data
  const s = status.data
  const open = firstOpenStep(s?.steps)
  const current = step ?? open
  const locked = !!s && ['SUBMITTED', 'APPROVED', 'REJECTED'].includes(s.status)
  const role: Role = d?.role ?? newRole ?? 'DISTRIBUTOR'
  const label = ROLE_LABELS[role]

  const refresh = () => { details.reload(); status.reload() }

  /** Runs one server call; shows its error, or its message, and reloads the registration. */
  async function run<T>(work: () => Promise<{ data: T; message?: string }>, after?: (data: T) => void) {
    setError(null)
    setNotice(null)
    try {
      const { data, message } = await work()
      if (message) setNotice(message)
      after?.(data)
      refresh()
      return true
    } catch (e) {
      setError(errorMessage(e))
      return false
    }
  }

  if (submitted) {
    return (
      <>
        <PageHeader eyebrow={`Network · register ${article(role)} ${label}`} title="Submitted for approval" />
        <Section>
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5, alignItems: 'flex-start' }}>
            <Typography>{label} <b>{submitted.distributorCode}</b> was created for {d?.personal.firstName} {d?.personal.lastName}. Its status is <b>Waiting for approval</b>: a Platform Admin reviews it next, and you get a notification when they decide.</Typography>
            <Alert severity="info">Once approved, they sign in with username <b>{submitted.username}</b> and temporary password <b>{submitted.initialPassword}</b>. Share these privately; they won't be shown again.</Alert>
            <Box sx={{ display: 'flex', gap: 1 }}>
              <Button variant="contained" component={RouterLink} to="/distributors/register">Your registrations</Button>
              <Button variant="outlined" color="inherit" component={RouterLink} to="/approvals">My applications</Button>
            </Box>
          </Box>
        </Section>
      </>
    )
  }

  if (id && (details.error || status.error)) {
    return (<><PageHeader eyebrow="Network" title="Add a user" /><Alert severity="error">{details.error ?? status.error}</Alert></>)
  }
  if (id && (!d || !s)) return <PageHeader eyebrow="Network" title="Add a user" subtitle="Loading…" />

  return (
    <>
      <PageHeader eyebrow={`Network · register ${article(role)} ${label}${d ? ` · ${d.registrationRef}` : ''}`}
        title={d ? `${d.personal.firstName} ${d.personal.lastName}` : `New ${label}`}
        subtitle={d ? `Status: ${STATUS_LABEL[d.status]}${s && !locked ? ` · Next: ${s.nextStep}` : ''}` : 'Every step is saved on the server as you complete it.'}
        actions={<Button variant="outlined" color="inherit" component={RouterLink} to="/distributors/register">All registrations</Button>} />

      <Alert severity="info">Verification is simulated in this version: codes are not really sent (they appear in the server's development log), and Aadhaar, PAN, IFSC and bank checks don't contact any provider.</Alert>

      <Box component="ol" aria-label="Registration steps" sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 1.25 }}>
        {STEPS.map((label, i) => {
          const isDone = locked || i < open
          const here = i === current
          const reachable = locked || i <= open
          return (
            <li key={label}>
              <ButtonBase disabled={!reachable} onClick={() => setStep(i)} aria-current={here ? 'step' : undefined}
                sx={{ width: '100%', minHeight: 60, justifyContent: 'flex-start', gap: 1.25, px: 1.5, borderRadius: 3, opacity: reachable ? 1 : 0.55, border: `1px solid ${here ? colors.indigo600 : colors.border}`, bgcolor: here ? colors.indigo50 : 'background.paper' }}>
                <Box sx={{ width: 30, height: 30, flex: 'none', borderRadius: '50%', display: 'flex', alignItems: 'center', justifyContent: 'center', fontWeight: 700, fontSize: 13, bgcolor: isDone ? colors.success : here ? colors.indigo600 : '#EEF1F6', color: isDone || here ? '#fff' : colors.textSecondary }}>
                  {isDone ? <CheckRounded sx={{ fontSize: 18 }} /> : i + 1}
                </Box>
                <Box sx={{ textAlign: 'left' }}><Typography variant="caption" color="text.secondary">Step {i + 1}</Typography><Typography sx={{ fontWeight: 600, fontSize: 14 }}>{label}</Typography></Box>
              </ButtonBase>
            </li>
          )
        })}
      </Box>

      <Section title={STEPS[current]}>
        {locked && d && <SubmittedView d={d} s={s!} label={label} />}
        {!locked && current === 0 && <PersonalStep d={d} role={role} run={run} onCreated={(newId) => navigate(`/distributors/register/${newId}`, { replace: true })} />}
        {!locked && current === 1 && d && <KycStep d={d} run={run} />}
        {!locked && current === 2 && d && <BankStep d={d} run={run} />}
        {!locked && current === 3 && d && <LimitsStep d={d} label={label} run={run} />}
        {!locked && current === 4 && d && s && <AgreementStep d={d} s={s} label={label} run={run} onSubmitted={setSubmitted} />}

        {notice && !error && <Alert severity="success">{notice}</Alert>}
        {error && <Alert severity="error">{error}</Alert>}
        {!locked && (
          <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1, borderTop: `1px solid ${colors.border}`, pt: 2 }}>
            <Button variant="outlined" color="inherit" disabled={current === 0} onClick={() => { setError(null); setNotice(null); setStep(current - 1) }}>Back</Button>
            {current < 4 && (
              <Button variant="contained" disabled={current >= open} onClick={() => { setError(null); setNotice(null); setStep(current + 1) }}>Continue</Button>
            )}
          </Box>
        )}
      </Section>
    </>
  )
}

type Run = <T>(work: () => Promise<{ data: T; message?: string }>, after?: (data: T) => void) => Promise<boolean>
const grid = { display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 } as const

function PersonalStep({ d, role, run, onCreated }: { d: Details | null; role: Role; run: Run; onCreated: (id: number) => void }) {
  const p = d?.personal
  const initial = { firstName: p?.firstName ?? '', lastName: p?.lastName ?? '', email: p?.email ?? '', mobile: p?.mobile ?? '',
    alternateMobile: p?.alternateMobile ?? '', businessName: p?.businessName ?? '', businessAddress: p?.businessAddress ?? '' }
  const [f, setF] = useState(initial)
  const [photo, setPhoto] = useState<File | null>(null)
  const [sent, setSent] = useState<{ EMAIL: string | null; MOBILE: string | null }>({ EMAIL: null, MOBILE: null })
  useEffect(() => { setF(initial) }, [d?.personal]) // eslint-disable-line react-hooks/exhaustive-deps

  const dirty = !d || photo !== null || (Object.keys(initial) as Array<keyof typeof initial>).some((k) => f[k] !== initial[k])
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement>) => setF({ ...f, [k]: e.target.value })
  const problems = [
    !f.firstName.trim() && 'first name', !f.lastName.trim() && 'last name', !EMAIL.test(f.email.trim()) && 'a valid email',
    !mobileOk(f.mobile) && 'a valid 10-digit mobile', f.alternateMobile.trim() !== '' && !mobileOk(f.alternateMobile) && 'a valid alternative mobile',
    !f.businessName.trim() && 'business name', f.businessAddress.trim().length < 10 && 'the business address (at least 10 characters)',
    !d && !photo && 'a profile photo',
  ].filter(Boolean) as string[]

  async function save() {
    const body = new FormData()
    body.append('request', new Blob([JSON.stringify({ ...f, alternateMobile: f.alternateMobile.trim() || null, role })], { type: 'application/json' }))
    if (photo) body.append('photo', photo)
    if (!d) {
      await run(async () => {
        const { data } = await apiClient.post<{ data: Details; message?: string }>('/distributors/personal-info', body, multipart)
        return { data: data.data, message: data.message }
      }, (created) => onCreated(created.id))
    } else {
      const ok = await run(async () => {
        const { data } = await apiClient.put<{ data: Details; message?: string }>(`/distributors/${d.id}`, body, multipart)
        return { data: data.data, message: data.message }
      })
      if (ok) { setPhoto(null); setSent({ EMAIL: null, MOBILE: null }) }
    }
  }

  const send = (which: 'EMAIL' | 'MOBILE') => async () => {
    await run(() => api.post<{ message: string }>(`/distributors/${d!.id}/send-${which === 'EMAIL' ? 'email' : 'mobile'}-otp`),
      (r) => setSent((s) => ({ ...s, [which]: r.message })))
  }
  const verify = (which: 'EMAIL' | 'MOBILE') => async (code: string) => {
    const ok = await run(() => api.post(`/distributors/${d!.id}/verify-${which === 'EMAIL' ? 'email' : 'mobile'}-otp`, { code }))
    if (ok) setSent((s) => ({ ...s, [which]: null }))
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      <Box sx={grid}>
        <TextField required label="First name" value={f.firstName} onChange={set('firstName')} />
        <TextField required label="Last name" value={f.lastName} onChange={set('lastName')} />
        <TextField required label="Email address" type="email" value={f.email} onChange={set('email')}
          helperText={p?.emailVerified && f.email === p.email ? '✓ Verified' : 'Verified with a code after saving'} FormHelperTextProps={{ sx: { color: p?.emailVerified && f.email === p.email ? 'success.main' : undefined } }} />
        <TextField required label="Mobile number" value={f.mobile} onChange={set('mobile')} inputProps={{ inputMode: 'tel' }}
          helperText={p?.mobileVerified && f.mobile === p.mobile ? '✓ Verified' : '10-digit Indian mobile, verified with an OTP after saving'} FormHelperTextProps={{ sx: { color: p?.mobileVerified && f.mobile === p.mobile ? 'success.main' : undefined } }} />
        <TextField label="Alternative mobile number" value={f.alternateMobile} onChange={set('alternateMobile')} inputProps={{ inputMode: 'tel' }} helperText="Optional; must differ from the mobile number" />
        <TextField required label="Business name" value={f.businessName} onChange={set('businessName')} />
        <TextField required label="Business address" value={f.businessAddress} onChange={set('businessAddress')} multiline minRows={2} sx={{ gridColumn: '1 / -1' }} />
        <Box sx={{ gridColumn: '1 / -1', display: 'flex', alignItems: 'center', gap: 1.5 }}>
          <Button variant="outlined" color="inherit" component="label">
            {photo ? `Photo: ${photo.name}` : p?.hasProfilePhoto ? 'Replace profile photo' : 'Upload profile photo'}
            <input hidden type="file" accept="image/jpeg,image/png,image/webp" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} />
          </Button>
          <Typography variant="body2" color={p?.hasProfilePhoto ? 'success.main' : 'text.secondary'}>{p?.hasProfilePhoto && !photo ? '✓ Photo saved' : 'JPG, PNG or WebP, up to 5 MB'}</Typography>
        </Box>
      </Box>
      {problems.length > 0 && <Typography variant="body2" color="text.secondary">To save, enter {problems.join(', ')}.</Typography>}
      <Box><Button variant="contained" disabled={problems.length > 0 || !dirty} onClick={save}>{d ? 'Save changes' : 'Save and continue to verification'}</Button></Box>

      {d && !dirty && (
        <Box sx={grid}>
          <Box>
            <Typography sx={{ fontWeight: 600, mb: 0.75 }}>Email OTP</Typography>
            {p!.emailVerified ? <Done ok>Email verified</Done> : <CodeBox label="email" sent={sent.EMAIL} onSend={send('EMAIL')} onVerify={verify('EMAIL')} />}
          </Box>
          <Box>
            <Typography sx={{ fontWeight: 600, mb: 0.75 }}>Mobile OTP</Typography>
            {p!.mobileVerified ? <Done ok>Mobile verified</Done> : <CodeBox label="mobile" sent={sent.MOBILE} onSend={send('MOBILE')} onVerify={verify('MOBILE')} />}
          </Box>
        </Box>
      )}
      {d && dirty && <Typography variant="body2" color="warning.main">Save your changes first; a changed email or mobile must be verified again.</Typography>}
    </Box>
  )
}

function KycStep({ d, run }: { d: Details; run: Run }) {
  const k = d.kyc
  const [f, setF] = useState({ aadhaarNumber: '', nameOnAadhaar: k?.nameOnAadhaar ?? `${d.personal.firstName} ${d.personal.lastName}`,
    dateOfBirth: k?.dateOfBirth ?? '', panNumber: '', nameOnPan: k?.nameOnPan ?? `${d.personal.firstName} ${d.personal.lastName}` })
  const [sent, setSent] = useState<string | null>(null)
  const set = (key: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement>) => setF({ ...f, [key]: e.target.value })
  const problems = [
    f.aadhaarNumber.replace(/[\s-]/g, '').length !== 12 && 'the 12-digit Aadhaar number', !f.nameOnAadhaar.trim() && 'the name on Aadhaar',
    !f.dateOfBirth && 'the date of birth', !/^[A-Za-z]{5}[0-9]{4}[A-Za-z]$/.test(f.panNumber.trim()) && 'a valid PAN (e.g. ABCPE1234F)',
    !f.nameOnPan.trim() && 'the name on PAN card',
  ].filter(Boolean) as string[]

  async function save() {
    const ok = await run(() => api.post(`/distributors/${d.id}/kyc`, { ...f, panNumber: f.panNumber.trim().toUpperCase() }))
    if (ok) { setF({ ...f, aadhaarNumber: '', panNumber: '' }); setSent(null) }
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      {k && <Alert severity="info">Saved: Aadhaar <b>{k.aadhaarMasked}</b>, PAN <b>{k.panMasked}</b>. The full numbers are stored encrypted and never shown again. To change them, enter both again and save.</Alert>}
      <Box sx={grid}>
        <TextField required label="Aadhaar number" type="password" value={f.aadhaarNumber} onChange={(e) => setF({ ...f, aadhaarNumber: e.target.value.replace(/[^\d\s-]/g, '').slice(0, 14) })} inputProps={{ inputMode: 'numeric', autoComplete: 'off' }} helperText="12 digits" />
        <TextField required label="Name on Aadhaar" value={f.nameOnAadhaar} onChange={set('nameOnAadhaar')} />
        <TextField required label="Date of birth" type="date" value={f.dateOfBirth} onChange={set('dateOfBirth')} InputLabelProps={{ shrink: true }} helperText="Must be 18 or older" />
        <Box />
        <TextField required label="PAN card number" value={f.panNumber} onChange={(e) => setF({ ...f, panNumber: e.target.value.toUpperCase().slice(0, 10) })} inputProps={{ autoComplete: 'off' }} helperText="Format ABCPE1234F" />
        <TextField required label="Name on PAN card" value={f.nameOnPan} onChange={set('nameOnPan')} />
      </Box>
      {problems.length > 0 && <Typography variant="body2" color="text.secondary">To save, enter {problems.join(', ')}.</Typography>}
      <Box><Button variant="contained" disabled={problems.length > 0} onClick={save}>{k ? 'Save new KYC details' : 'Save KYC details'}</Button></Box>

      {k && (
        <Box sx={grid}>
          <Box>
            <Typography sx={{ fontWeight: 600, mb: 0.75 }}>Aadhaar OTP</Typography>
            {k.aadhaarVerified ? <Done ok>Aadhaar verified (simulated)</Done> : (
              <CodeBox label="Aadhaar" sent={sent}
                onSend={async () => { await run(() => api.post<{ message: string }>(`/distributors/${d.id}/send-aadhaar-otp`), (r) => setSent(r.message)) }}
                onVerify={async (code) => { if (await run(() => api.post(`/distributors/${d.id}/verify-aadhaar-otp`, { code }))) setSent(null) }} />
            )}
          </Box>
          <Box>
            <Typography sx={{ fontWeight: 600, mb: 0.75 }}>PAN verification</Typography>
            {k.panVerified ? <Done ok>PAN verified (simulated)</Done> : (
              <Button variant="outlined" color="inherit" onClick={() => run(() => api.post(`/distributors/${d.id}/verify-pan`))}>Verify PAN</Button>
            )}
          </Box>
        </Box>
      )}
    </Box>
  )
}

function BankStep({ d, run }: { d: Details; run: Run }) {
  const b = d.bank
  const [f, setF] = useState({ accountNumber: '', confirmAccountNumber: '', ifsc: b?.ifsc ?? '', accountType: b?.accountType ?? 'SAVINGS',
    holderName: b?.holderName ?? `${d.personal.firstName} ${d.personal.lastName}` })
  const [branch, setBranch] = useState<{ ifsc: string; bankName: string; branch: string; city: string } | null>(b ? { ifsc: b.ifsc, bankName: b.bankName, branch: b.branch, city: b.city } : null)
  const ifscOk = /^[A-Z]{4}0[A-Z0-9]{6}$/.test(f.ifsc)
  const branchMatches = branch?.ifsc === f.ifsc
  const problems = [
    !ifscOk && 'a valid IFSC', ifscOk && !branchMatches && 'verify the IFSC', !/^\d{9,18}$/.test(f.accountNumber) && 'the account number (9–18 digits)',
    f.accountNumber !== f.confirmAccountNumber && 'the same account number twice', !f.holderName.trim() && "the account holder's name",
  ].filter(Boolean) as string[]

  async function save() {
    const ok = await run(() => api.post(`/distributors/${d.id}/bank-information`, f))
    if (ok) setF({ ...f, accountNumber: '', confirmAccountNumber: '' })
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      {b && <Alert severity="success">Saved and verified (simulated): account <b>{b.accountMasked}</b> ({b.accountType.toLowerCase()}) at {b.bankName}, {b.branch}. To change it, enter the details again.</Alert>}
      <Box sx={grid}>
        <Box sx={{ display: 'flex', gap: 1, alignItems: 'flex-start' }}>
          <TextField required label="IFSC code" value={f.ifsc} onChange={(e) => setF({ ...f, ifsc: e.target.value.toUpperCase().replace(/\s/g, '').slice(0, 11) })} sx={{ flex: 1 }}
            helperText={branchMatches ? '✓ IFSC verified (simulated)' : 'e.g. HDFC0001234'} FormHelperTextProps={{ sx: { color: branchMatches ? 'success.main' : undefined } }} />
          <Button variant="outlined" color="inherit" disabled={!ifscOk || branchMatches} sx={{ mt: 0.25, whiteSpace: 'nowrap' }}
            onClick={() => run(() => api.post<{ ifsc: string; bankName: string; branch: string; city: string }>('/distributors/verify-ifsc', { ifsc: f.ifsc }), setBranch)}>Verify IFSC</Button>
        </Box>
        <TextField select required label="Bank account type" value={f.accountType} onChange={(e) => setF({ ...f, accountType: e.target.value })}>
          <MenuItem value="SAVINGS">Savings</MenuItem><MenuItem value="CURRENT">Current</MenuItem>
        </TextField>
        <TextField label="Bank name" value={branchMatches ? branch!.bankName : ''} InputProps={{ readOnly: true }} helperText="Filled in from the IFSC" />
        <TextField label="Branch" value={branchMatches ? branch!.branch : ''} InputProps={{ readOnly: true }} />
        <TextField label="City" value={branchMatches ? branch!.city : ''} InputProps={{ readOnly: true }} />
        <TextField required label="Account holder name" value={f.holderName} onChange={(e) => setF({ ...f, holderName: e.target.value })} />
        <TextField required label="Account number" type="password" value={f.accountNumber} onChange={(e) => setF({ ...f, accountNumber: e.target.value.replace(/\D/g, '').slice(0, 18) })} inputProps={{ inputMode: 'numeric', autoComplete: 'off' }} />
        <TextField required label="Confirm account number" type="password" value={f.confirmAccountNumber} onChange={(e) => setF({ ...f, confirmAccountNumber: e.target.value.replace(/\D/g, '').slice(0, 18) })} inputProps={{ inputMode: 'numeric', autoComplete: 'off' }} />
      </Box>
      {problems.length > 0 && <Typography variant="body2" color="text.secondary">To save: {problems.join(', ')}.</Typography>}
      <Box><Button variant="contained" disabled={problems.length > 0} onClick={save}>{b ? 'Save new bank details' : 'Save bank details'}</Button></Box>
    </Box>
  )
}

const LIMIT_FIELDS: Array<[keyof Limits, string]> = [
  ['minTransactionAmount', 'Minimum transaction amount (₹)'], ['maxTransactionLimit', 'Maximum transaction limit (₹)'],
  ['dailyVolumeLimit', 'Total volume per day (₹)'], ['monthlyVolumeLimit', 'Total volume per month (₹)'],
]
const DEFAULT_LIMITS: Record<keyof Limits, string> = { minTransactionAmount: '100', maxTransactionLimit: '50000', dailyVolumeLimit: '200000', monthlyVolumeLimit: '2000000' }
const SERVICES: Array<[string, string]> = [['PAYIN', 'Pay-ins'], ['PAYOUT', 'Pay-outs'], ['BILL_PAYMENT', 'Bill payments']]

function LimitsStep({ d, label, run }: { d: Details; label: string; run: Run }) {
  const saved = (dir: 'PAYIN' | 'PAYOUT') => {
    const v = d.velocityLimits.find((l) => l.direction === dir)
    return v ? Object.fromEntries(LIMIT_FIELDS.map(([k]) => [k, String(v[k])])) as Record<keyof Limits, string> : DEFAULT_LIMITS
  }
  const [lim, setLim] = useState({ PAYIN: saved('PAYIN'), PAYOUT: saved('PAYOUT') })
  const [com, setCom] = useState(() => Object.fromEntries(SERVICES.map(([code]) => {
    const c = d.commissions.find((x) => x.serviceCode === code)
    return [code, { type: c?.commissionType ?? 'PERCENT', value: c ? String(c.value) : code === 'BILL_PAYMENT' ? '' : '0.20' }]
  })) as Record<string, { type: 'PERCENT' | 'FLAT'; value: string }>)

  const limitProblems = (['PAYIN', 'PAYOUT'] as const).flatMap((dir) => {
    const n = Object.fromEntries(LIMIT_FIELDS.map(([k]) => [k, Number(lim[dir][k])])) as Record<keyof Limits, number>
    const label = dir === 'PAYIN' ? 'Pay-ins' : 'Pay-outs'
    if (LIMIT_FIELDS.some(([k]) => !(n[k] > 0))) return [`${label}: every amount must be more than 0`]
    return [
      n.minTransactionAmount > n.maxTransactionLimit && `${label}: minimum can't be more than the maximum`,
      n.maxTransactionLimit > n.dailyVolumeLimit && `${label}: daily volume must be at least the maximum transaction`,
      n.dailyVolumeLimit > n.monthlyVolumeLimit && `${label}: monthly volume must be at least the daily volume`,
    ].filter(Boolean) as string[]
  })
  const commissionProblems = SERVICES.flatMap(([code, label]) => {
    const c = com[code]
    if (c.value === '' && code === 'BILL_PAYMENT') return []
    const v = Number(c.value)
    if (c.value === '' || !(v >= 0)) return [`${label}: enter a commission`]
    if (c.type === 'PERCENT' && v > 100) return [`${label}: a percentage can't be over 100`]
    if (c.type === 'FLAT' && v > 10000) return [`${label}: a flat commission can't be over ₹10,000`]
    return []
  })

  const saveLimits = () => run(() => api.post(`/distributors/${d.id}/velocity-checks`, Object.fromEntries((['PAYIN', 'PAYOUT'] as const).map((dir) => [
    dir === 'PAYIN' ? 'payins' : 'payouts', Object.fromEntries(LIMIT_FIELDS.map(([k]) => [k, Number(lim[dir][k])]))]))))
  const saveCommission = () => run(() => api.post(`/distributors/${d.id}/commission-settings`, {
    settings: SERVICES.filter(([code]) => com[code].value !== '').map(([code]) => ({ serviceCode: code, commissionType: com[code].type, value: Number(com[code].value) })),
  }))

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2.5 }}>
      <Typography variant="body2" color="text.secondary">Velocity checks: limits can't be higher than your own. On approval they become this {label}'s transaction limits.</Typography>
      {(['PAYIN', 'PAYOUT'] as const).map((dir) => (
        <Box key={dir}>
          <Typography sx={{ fontWeight: 600, mb: 1 }}>{dir === 'PAYIN' ? 'PAYINS' : 'PAYOUTS'}</Typography>
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr', md: 'repeat(4, 1fr)' }, gap: 2 }}>
            {LIMIT_FIELDS.map(([k, label]) => (
              <TextField key={k} label={label} type="number" value={lim[dir][k]} onChange={(e) => setLim({ ...lim, [dir]: { ...lim[dir], [k]: e.target.value } })} />
            ))}
          </Box>
        </Box>
      ))}
      {limitProblems.length > 0 && <Typography variant="body2" color="text.secondary">{limitProblems.join('; ')}.</Typography>}
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
        <Button variant="contained" disabled={limitProblems.length > 0} onClick={saveLimits}>Save velocity limits</Button>
        <Done ok={d.velocityLimits.length === 2}>{d.velocityLimits.length === 2 ? 'Limits saved' : 'Not saved yet'}</Done>
      </Box>

      <Box sx={{ borderTop: `1px solid ${colors.border}`, pt: 2 }}>
        <Typography sx={{ fontWeight: 600, mb: 1 }}>Commission settings</Typography>
        <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5 }}>
          {SERVICES.map(([code, label]) => (
            <Box key={code} sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '160px 180px 1fr' }, gap: 1.5, alignItems: 'center' }}>
              <Typography>{label}{code === 'BILL_PAYMENT' ? ' (optional)' : ''}</Typography>
              <TextField select size="small" label="Type" value={com[code].type} onChange={(e) => setCom({ ...com, [code]: { ...com[code], type: e.target.value as 'PERCENT' | 'FLAT' } })}>
                <MenuItem value="PERCENT">Percentage (%)</MenuItem><MenuItem value="FLAT">Flat (₹ per transaction)</MenuItem>
              </TextField>
              <TextField size="small" label={com[code].type === 'PERCENT' ? 'Commission %' : 'Commission ₹'} type="number" value={com[code].value} onChange={(e) => setCom({ ...com, [code]: { ...com[code], value: e.target.value } })} />
            </Box>
          ))}
        </Box>
        {commissionProblems.length > 0 && <Typography variant="body2" color="text.secondary" sx={{ mt: 1 }}>{commissionProblems.join('; ')}.</Typography>}
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mt: 1.5 }}>
          <Button variant="contained" disabled={commissionProblems.length > 0 || d.velocityLimits.length < 2} onClick={saveCommission}>Save commission settings</Button>
          <Done ok={d.commissions.length > 0}>{d.commissions.length > 0 ? 'Commission saved' : d.velocityLimits.length < 2 ? 'Save the limits first' : 'Not saved yet'}</Done>
        </Box>
      </Box>
    </Box>
  )
}

function AgreementStep({ d, s, label, run, onSubmitted }: { d: Details; s: StatusView; label: string; run: Run; onSubmitted: (r: Submitted) => void }) {
  const agreement = useApiData(() => api.get<{ version: string; title: string; text: string }>('/distributors/agreement', { role: d.role }), [d.role])
  const [ticked, setTicked] = useState(!!d.agreement)
  const accepted = !!d.agreement && d.agreement.version === agreement.data?.version
  const ready = s.status === 'AGREEMENT_ACCEPTED'

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      <Box tabIndex={0} aria-label="Agreement text" sx={{ maxHeight: 220, overflowY: 'auto', p: 2, border: `1px solid ${colors.border}`, borderRadius: 3, bgcolor: '#F9FAFC', fontSize: 14, color: colors.textSecondary, whiteSpace: 'pre-line' }}>
        <b style={{ color: colors.text }}>{agreement.data?.title ?? 'Agreement'} · {agreement.data?.version}</b>{'\n'}{agreement.data?.text}
      </Box>
      <FormControlLabel control={<Checkbox checked={ticked} disabled={accepted} onChange={(e) => setTicked(e.target.checked)} />}
        label={`I have read and accept the ${label} Agreement and confirm the details are correct.`} />
      <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5 }}>
        <Button variant="outlined" color="inherit" disabled={!ticked || accepted || !agreement.data}
          onClick={() => run(() => api.post(`/distributors/${d.id}/agreement`, { agreementVersion: agreement.data!.version, accepted: true }))}>Accept agreement</Button>
        <Done ok={accepted}>{accepted ? `Accepted ${new Date(d.agreement!.acceptedAt).toLocaleString()}` : 'Not accepted yet'}</Done>
      </Box>

      <Box sx={{ borderTop: `1px solid ${colors.border}`, pt: 2 }}>
        <Typography sx={{ fontWeight: 600, mb: 1 }}>Review</Typography>
        <Review d={d} />
      </Box>
      {!ready && <Alert severity="warning">Before submitting: {s.nextStep}.</Alert>}
      <Box>
        <Button variant="contained" disabled={!ready} onClick={() => run(() => api.post<Submitted>(`/distributors/${d.id}/submit`), onSubmitted)}>Submit registration</Button>
      </Box>
    </Box>
  )
}

function Review({ d }: { d: Details }) {
  const lim = (dir: string) => {
    const v = d.velocityLimits.find((l) => l.direction === dir)
    return v ? `₹${v.minTransactionAmount} – ₹${v.maxTransactionLimit} per transaction · ₹${v.dailyVolumeLimit}/day · ₹${v.monthlyVolumeLimit}/month` : '—'
  }
  return (
    <Facts items={[
      ['Name', `${d.personal.firstName} ${d.personal.lastName}`],
      ['Email', `${d.personal.email}${d.personal.emailVerified ? ' ✓' : ''}`],
      ['Mobile', `${d.personal.mobile}${d.personal.mobileVerified ? ' ✓' : ''}${d.personal.alternateMobile ? ` · alt ${d.personal.alternateMobile}` : ''}`],
      ['Business', `${d.personal.businessName}, ${d.personal.businessAddress}`],
      ['Aadhaar', d.kyc ? `${d.kyc.aadhaarMasked} · ${d.kyc.nameOnAadhaar} · born ${d.kyc.dateOfBirth}${d.kyc.aadhaarVerified ? ' ✓' : ''}` : '—'],
      ['PAN', d.kyc ? `${d.kyc.panMasked} · ${d.kyc.nameOnPan}${d.kyc.panVerified ? ' ✓' : ''}` : '—'],
      ['Bank', d.bank ? `${d.bank.accountMasked} (${d.bank.accountType.toLowerCase()}) · ${d.bank.holderName} · ${d.bank.bankName}, ${d.bank.branch}, ${d.bank.city} · ${d.bank.ifsc}` : '—'],
      ['Pay-ins', lim('PAYIN')],
      ['Pay-outs', lim('PAYOUT')],
      ['Commission', d.commissions.map((c) => `${c.serviceCode.replace('_', ' ').toLowerCase()} ${c.commissionType === 'PERCENT' ? `${c.value}%` : `₹${c.value}`}`).join(' · ') || '—'],
    ]} />
  )
}

function SubmittedView({ d, s, label }: { d: Details; s: StatusView; label: string }) {
  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
      <Alert severity={d.status === 'APPROVED' ? 'success' : d.status === 'REJECTED' ? 'error' : 'info'}>
        {d.status === 'SUBMITTED' && <>Submitted as {label} <b>{d.distributorCode}</b>. Waiting for a Platform Admin to approve it.</>}
        {d.status === 'APPROVED' && <>{label} <b>{d.distributorCode}</b> was approved and is active.</>}
        {d.status === 'REJECTED' && <>This registration was rejected. A new registration can be started with the same details.</>}
      </Alert>
      <Review d={d} />
      <Box>
        <Typography sx={{ fontWeight: 600, mb: 1 }}>History</Typography>
        {s.history.map((h, i) => (
          <Typography key={i} variant="body2" color="text.secondary">{new Date(h.changedAt).toLocaleString()} · {STATUS_LABEL[h.toStatus]}{h.note ? ` — ${h.note}` : ''}</Typography>
        ))}
      </Box>
    </Box>
  )
}
