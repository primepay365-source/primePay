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

interface Draft {
  accountCode: string; fullName: string; mobile: string; alternateMobile: string; email: string; dateOfBirth: string; address: string
  nameOnAadhaar: string; aadhaarNumber: string; nameOnPan: string; panNumber: string
  bankAccountHolder: string; bankName: string; bankIfsc: string; accountNumber: string; confirmAccount: string
  velocityPayinPerTxn: string; velocityPayinDaily: string; velocityPayoutPerTxn: string; velocityPayoutDaily: string
  commissionPayin: string; commissionPayout: string; commissionBillPayment: string
}

const EMPTY: Draft = {
  accountCode: '', fullName: '', mobile: '', alternateMobile: '', email: '', dateOfBirth: '', address: '',
  nameOnAadhaar: '', aadhaarNumber: '', nameOnPan: '', panNumber: '',
  bankAccountHolder: '', bankName: '', bankIfsc: '', accountNumber: '', confirmAccount: '',
  velocityPayinPerTxn: '200000', velocityPayinDaily: '1000000', velocityPayoutPerTxn: '100000', velocityPayoutDaily: '500000',
  commissionPayin: '0', commissionPayout: '0.20', commissionBillPayment: '0',
}

function readDraft(): Draft {
  try {
    return { ...EMPTY, ...JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') }
  } catch {
    return EMPTY
  }
}

/** Inline one-time-code widget: Send, then enter the code and Verify. Dev codes are written to the server log. */
function OtpVerify({ sendPath, sendBody, verifyPath, verifyBodyFor, verified, onVerified, disabled }: {
  sendPath: string; sendBody: object; verifyPath: string; verifyBodyFor: (code: string) => object
  verified: boolean; onVerified: () => void; disabled?: boolean
}) {
  const [sent, setSent] = useState(false)
  const [code, setCode] = useState('')
  const [msg, setMsg] = useState<string | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function send() {
    setErr(null); setBusy(true)
    try {
      const { data } = await apiClient.post<{ message: string }>(sendPath, sendBody)
      setSent(true); setMsg(data?.message ?? 'Code sent.')
    } catch (e) { setErr(errorMessage(e)) } finally { setBusy(false) }
  }
  async function verify() {
    setErr(null); setBusy(true)
    try { await apiClient.post(verifyPath, verifyBodyFor(code)); onVerified() } catch (e) { setErr(errorMessage(e)) } finally { setBusy(false) }
  }

  if (verified) return <Typography variant="body2" sx={{ color: colors.success, fontWeight: 600 }}>✓ Verified</Typography>
  return (
    <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1, alignItems: 'center' }}>
      <Button variant="outlined" color="inherit" size="small" onClick={send} disabled={disabled || busy}>{sent ? 'Resend code' : 'Send code'}</Button>
      {sent && (
        <>
          <TextField size="small" label="OTP" value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 8))} sx={{ width: 120 }} />
          <Button variant="contained" size="small" onClick={verify} disabled={busy || code.length < 4}>Verify</Button>
        </>
      )}
      {msg && <Typography variant="caption" color="text.secondary">{msg} (dev: see server log)</Typography>}
      {err && <Typography variant="caption" color="error">{err}</Typography>}
    </Box>
  )
}

/**
 * Create any user through the full onboarding: role + parent, then the five steps — Personal (email + mobile OTP,
 * DOB, alternate mobile, photo), KYC (Aadhaar name + OTP, PAN name + verify), Bank (IFSC verify), Limits (PAYIN/PAYOUT
 * velocity + commission) and Agreement. Every account starts Pending approval. Sensitive numbers never leave as more
 * than the last four; verifications are simulated.
 */
export function OnboardingPage() {
  const { user } = useAuth()
  const creatableRoles = (user ? CREATABLE[user.role] : []).filter((r) => r !== 'ADMIN')
  const [role, setRole] = useState<Role>(creatableRoles[0] ?? 'RETAILER')
  const [parentId, setParentId] = useState<number | ''>('')
  const [step, setStep] = useState(0)
  const [d, setD] = useState<Draft>(() => {
    const draft = readDraft()
    return draft.accountCode ? draft : { ...draft, accountCode: suggestCode(creatableRoles[0] ?? 'RETAILER') }
  })
  const [photo, setPhoto] = useState<File | null>(null)
  const [mobileVerified, setMobileVerified] = useState(false)
  const [emailVerified, setEmailVerified] = useState(false)
  const [aadhaarVerified, setAadhaarVerified] = useState(false)
  const [panVerified, setPanVerified] = useState(false)
  const [panMsg, setPanMsg] = useState<string | null>(null)
  const [ifscVerified, setIfscVerified] = useState(false)
  const [ifscMsg, setIfscMsg] = useState<string | null>(null)
  const [accepted, setAccepted] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState<{ accountCode: string; username: string; initialPassword: string } | null>(null)

  const candidates = useApiData(() => api.get<UserRow[]>('/users', { status: 'ACTIVE' }), [])
  const agreementVersion = agreementVersionFor(role)
  const aadhaarLast4 = d.aadhaarNumber.replace(/\s/g, '').slice(-4)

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
      // Keep only non-sensitive fields in the draft: no Aadhaar/PAN/account numbers.
      const { aadhaarNumber: _a, panNumber: _p, accountNumber: _n, confirmAccount: _c, ...safe } = d
      sessionStorage.setItem(DRAFT_KEY, JSON.stringify(safe))
    } catch {
      // storage unavailable; the draft lives only in memory
    }
  }, [d])

  const set = (k: keyof Draft) => (e: React.ChangeEvent<HTMLInputElement>) => setD({ ...d, [k]: e.target.value })

  const stepProblems: string[][] = [
    [
      !role && 'Choose the role to create',
      !parentId && 'Choose the parent account',
      !/^[A-Za-z0-9_-]{3,40}$/.test(d.accountCode) && 'User ID: 3–40 letters, numbers, - or _',
      !d.fullName.trim() && 'Enter the full name',
      !d.dateOfBirth && 'Enter the date of birth',
      !/^\S+@\S+\.\S+$/.test(d.email) && 'Enter a valid email',
      !emailVerified && 'Verify the email with OTP',
      !/^\+?[0-9]{7,15}$/.test(d.mobile) && 'Enter a valid mobile number',
      !mobileVerified && 'Verify the mobile with OTP',
      d.alternateMobile.trim() !== '' && !/^\+?[0-9]{7,15}$/.test(d.alternateMobile) && 'Alternate mobile is not valid',
      !d.address.trim() && 'Enter the business address',
      !photo && 'Upload a photo (JPG, PNG or WebP, up to 5 MB)',
    ].filter(Boolean) as string[],
    [
      !d.nameOnAadhaar.trim() && 'Enter the name on Aadhaar',
      !(aadhaarLast4.length === 4) && 'Enter the 12-digit Aadhaar number',
      !aadhaarVerified && 'Verify Aadhaar with OTP',
      !d.nameOnPan.trim() && 'Enter the name on PAN',
      !/^[A-Za-z]{5}[0-9]{4}[A-Za-z]$/.test(d.panNumber.trim()) && 'Enter a valid PAN (ABCDE1234F)',
      !panVerified && 'Verify the PAN',
    ].filter(Boolean) as string[],
    [
      !d.bankAccountHolder.trim() && 'Enter the account holder name',
      !/^[A-Za-z]{4}0[A-Za-z0-9]{6}$/.test(d.bankIfsc) && 'Enter a valid IFSC',
      !ifscVerified && 'Verify the IFSC',
      !/^[0-9]{9,18}$/.test(d.accountNumber) && 'Account number must be 9–18 digits',
      d.accountNumber !== d.confirmAccount && 'Account numbers do not match',
    ].filter(Boolean) as string[],
    [
      Number(d.velocityPayinDaily) < Number(d.velocityPayinPerTxn) && 'PAYIN daily limit must be at least its per-transaction limit',
      Number(d.velocityPayoutDaily) < Number(d.velocityPayoutPerTxn) && 'PAYOUT daily limit must be at least its per-transaction limit',
    ].filter(Boolean) as string[],
    [!accepted && 'Accept the agreement'].filter(Boolean) as string[],
  ]

  async function verifyPan() {
    setError(null); setPanMsg(null)
    try {
      const { data } = await api.post<{ valid: boolean; registeredName: string | null; reason: string | null }>(
        '/onboarding/distributors/verify-pan', { pan: d.panNumber.trim().toUpperCase(), name: d.nameOnPan.trim() })
      if (data.valid) { setPanVerified(true); setPanMsg(`✓ Verified · ${data.registeredName}`) }
      else { setPanVerified(false); setPanMsg(data.reason) }
    } catch (e) { setError(errorMessage(e)) }
  }

  async function verifyIfsc() {
    setError(null); setIfscMsg(null)
    try {
      const { data } = await api.post<{ valid: boolean; bankName: string | null; branch: string | null; reason: string | null }>(
        '/onboarding/distributors/verify-ifsc', { ifsc: d.bankIfsc.trim().toUpperCase() })
      if (data.valid) { setIfscVerified(true); setIfscMsg(`✓ ${data.bankName} · ${data.branch}`); if (!d.bankName.trim()) setD({ ...d, bankName: data.bankName ?? '' }) }
      else { setIfscVerified(false); setIfscMsg(data.reason) }
    } catch (e) { setError(errorMessage(e)) }
  }

  async function submit() {
    if (!photo) return
    setBusy(true); setError(null)
    try {
      const body = new FormData()
      body.append('request', new Blob([JSON.stringify({
        role, parentId: role === 'ADMIN' ? null : parentId,
        accountCode: d.accountCode, fullName: d.fullName, mobile: d.mobile, alternateMobile: d.alternateMobile.trim(),
        email: d.email, dateOfBirth: d.dateOfBirth, address: d.address,
        nameOnAadhaar: d.nameOnAadhaar, aadhaarLastFour: aadhaarLast4,
        nameOnPan: d.nameOnPan, panLastFour: d.panNumber.replace(/\s/g, '').slice(-4).toUpperCase(),
        bankAccountHolder: d.bankAccountHolder, bankName: d.bankName, bankIfsc: d.bankIfsc.toUpperCase(), bankAccountLastFour: d.accountNumber.slice(-4),
        velocityPayinPerTxn: Number(d.velocityPayinPerTxn), velocityPayinDaily: Number(d.velocityPayinDaily),
        velocityPayoutPerTxn: Number(d.velocityPayoutPerTxn), velocityPayoutDaily: Number(d.velocityPayoutDaily),
        commissionPayin: Number(d.commissionPayin), commissionPayout: Number(d.commissionPayout), commissionBillPayment: Number(d.commissionBillPayment),
        agreementVersion,
      })], { type: 'application/json' }))
      body.append('photo', photo)
      const { data } = await apiClient.post('/onboarding/distributors', body, { headers: { 'Content-Type': 'multipart/form-data' } })
      setDone(data)
      sessionStorage.removeItem(DRAFT_KEY)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  function reset() {
    setDone(null); setD({ ...EMPTY, accountCode: suggestCode(role) }); setStep(0)
    setMobileVerified(false); setEmailVerified(false); setAadhaarVerified(false); setPanVerified(false); setIfscVerified(false)
    setAccepted(false); setPhoto(null); setPanMsg(null); setIfscMsg(null)
  }

  if (!user) return null

  if (done) {
    return (
      <>
        <PageHeader eyebrow="Network" title="Application submitted" />
        <Section>
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5, alignItems: 'flex-start' }}>
            <Typography>{ROLE_LABELS[role]} <b>{done.accountCode}</b> was created for {d.fullName}. Its status is <b>Pending approval</b>: a Platform Admin reviews it next.</Typography>
            <Alert severity="info">Once approved, they sign in with username <b>{done.username}</b> and temporary password <b>{done.initialPassword}</b>. Share these privately; they won't be shown again.</Alert>
            <Box sx={{ display: 'flex', gap: 1 }}>
              <Button variant="contained" component={RouterLink} to="/approvals">View applications</Button>
              <Button variant="outlined" color="inherit" onClick={reset}>Add another</Button>
            </Box>
          </Box>
        </Section>
      </>
    )
  }

  return (
    <>
      <PageHeader eyebrow="Network · add a user" title={`Onboard a ${ROLE_LABELS[role]}`} subtitle="Every user is created through these steps and starts as Pending approval. KYC and bank numbers are never saved in the draft; verifications are simulated." />
      <Box component="ol" aria-label="Onboarding steps" sx={{ listStyle: 'none', m: 0, p: 0, display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 1.25 }}>
        {STEPS.map((label, i) => {
          const isDone = i < step && stepProblems[i].length === 0
          const current = i === step
          return (
            <li key={label}>
              <ButtonBase onClick={() => setStep(i)} aria-current={current ? 'step' : undefined}
                sx={{ width: '100%', minHeight: 60, justifyContent: 'flex-start', gap: 1.25, px: 1.5, borderRadius: 3, border: `1px solid ${current ? colors.indigo600 : colors.border}`, bgcolor: current ? colors.indigo50 : 'background.paper' }}>
                <Box sx={{ width: 30, height: 30, flex: 'none', borderRadius: '50%', display: 'flex', alignItems: 'center', justifyContent: 'center', fontWeight: 700, fontSize: 13, bgcolor: isDone ? colors.success : current ? colors.indigo600 : '#EEF1F6', color: isDone || current ? '#fff' : colors.textSecondary }}>
                  {isDone ? <CheckRounded sx={{ fontSize: 18 }} /> : i + 1}
                </Box>
                <Box sx={{ textAlign: 'left' }}><Typography variant="caption" color="text.secondary">Step {i + 1}</Typography><Typography sx={{ fontWeight: 600, fontSize: 14 }}>{label}</Typography></Box>
              </ButtonBase>
            </li>
          )
        })}
      </Box>
      <Section title={STEPS[step]}>
        {step === 0 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField select required label="Role to create" value={role} onChange={(e) => { const r = e.target.value as Role; setRole(r); setD({ ...d, accountCode: suggestCode(r) }) }}
              helperText={creatableRoles.length === 0 ? 'Your role cannot create users' : `You can create: ${creatableRoles.map((r) => ROLE_LABELS[r]).join(', ')}`}>
              {creatableRoles.map((r) => <MenuItem key={r} value={r}>{ROLE_LABELS[r]}</MenuItem>)}
            </TextField>
            <TextField select required label="Parent account" value={parentId} onChange={(e) => setParentId(Number(e.target.value))}
              helperText={parents.length === 0 ? `You need an active ${parentText(role)} first` : `A ${ROLE_LABELS[role]} belongs to a ${parentText(role)}`}>
              {parents.map((p) => <MenuItem key={p.id} value={p.id}>{p.code} · {p.name} · {ROLE_LABELS[p.role]}{p.you ? ' (you)' : ''}</MenuItem>)}
            </TextField>
            <TextField label="User ID (also the sign-in username)" value={d.accountCode} onChange={set('accountCode')} placeholder="PP-DT-3400" />
            <TextField label="Full name" value={d.fullName} onChange={set('fullName')} />
            <TextField label="Date of birth" type="date" value={d.dateOfBirth} onChange={set('dateOfBirth')} slotProps={{ inputLabel: { shrink: true } }} />
            <TextField label="Alternate mobile (optional)" value={d.alternateMobile} onChange={(e) => setD({ ...d, alternateMobile: e.target.value })} />
            <Box>
              <TextField label="Email" type="email" value={d.email} onChange={(e) => { setD({ ...d, email: e.target.value }); setEmailVerified(false) }} fullWidth />
              <Box sx={{ mt: 0.5 }}>
                <OtpVerify sendPath="/onboarding/distributors/otp/email/request" sendBody={{ email: d.email }}
                  verifyPath="/onboarding/distributors/otp/email/verify" verifyBodyFor={(code) => ({ email: d.email, code })}
                  verified={emailVerified} onVerified={() => setEmailVerified(true)} disabled={!/^\S+@\S+\.\S+$/.test(d.email)} />
              </Box>
            </Box>
            <Box>
              <TextField label="Mobile" value={d.mobile} onChange={(e) => { setD({ ...d, mobile: e.target.value }); setMobileVerified(false) }} fullWidth />
              <Box sx={{ mt: 0.5 }}>
                <OtpVerify sendPath="/onboarding/distributors/otp/request" sendBody={{ mobile: d.mobile, email: d.email }}
                  verifyPath="/onboarding/distributors/otp/verify" verifyBodyFor={(code) => ({ mobile: d.mobile, code })}
                  verified={mobileVerified} onVerified={() => setMobileVerified(true)} disabled={!/^\+?[0-9]{7,15}$/.test(d.mobile)} />
              </Box>
            </Box>
            <TextField label="Business address" value={d.address} onChange={set('address')} multiline minRows={2} sx={{ gridColumn: '1 / -1' }} />
            <Box sx={{ gridColumn: '1 / -1' }}>
              <Button variant="outlined" color="inherit" component="label">{photo ? `Photo: ${photo.name}` : 'Upload photo'}<input hidden type="file" accept="image/jpeg,image/png,image/webp" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} /></Button>
            </Box>
          </Box>
        )}
        {step === 1 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <Typography variant="body2" sx={{ gridColumn: '1 / -1', fontWeight: 600 }}>Aadhaar</Typography>
            <TextField label="Name on Aadhaar" value={d.nameOnAadhaar} onChange={set('nameOnAadhaar')} />
            <TextField label="Aadhaar number" type="password" value={d.aadhaarNumber} onChange={(e) => { setD({ ...d, aadhaarNumber: e.target.value.replace(/\D/g, '').slice(0, 12) }); setAadhaarVerified(false) }} helperText="Only the last 4 digits are sent and stored." />
            <Box sx={{ gridColumn: '1 / -1' }}>
              <OtpVerify sendPath="/onboarding/distributors/otp/aadhaar/request" sendBody={{ aadhaarLastFour: aadhaarLast4, mobile: d.mobile, email: d.email }}
                verifyPath="/onboarding/distributors/otp/aadhaar/verify" verifyBodyFor={(code) => ({ aadhaarLastFour: aadhaarLast4, code })}
                verified={aadhaarVerified} onVerified={() => setAadhaarVerified(true)} disabled={aadhaarLast4.length !== 4} />
            </Box>
            <Typography variant="body2" sx={{ gridColumn: '1 / -1', fontWeight: 600, mt: 1 }}>PAN</Typography>
            <TextField label="Name on PAN" value={d.nameOnPan} onChange={set('nameOnPan')} />
            <TextField label="PAN number" value={d.panNumber} onChange={(e) => { setD({ ...d, panNumber: e.target.value.toUpperCase().slice(0, 10) }); setPanVerified(false) }} helperText="Only the last 4 characters are stored." />
            <Box sx={{ gridColumn: '1 / -1', display: 'flex', gap: 1, alignItems: 'center', flexWrap: 'wrap' }}>
              {panVerified ? <Typography variant="body2" sx={{ color: colors.success, fontWeight: 600 }}>{panMsg}</Typography>
                : <><Button variant="outlined" color="inherit" size="small" onClick={verifyPan} disabled={!/^[A-Za-z]{5}[0-9]{4}[A-Za-z]$/.test(d.panNumber.trim())}>Verify PAN</Button>
                  {panMsg && <Typography variant="caption" color="error">{panMsg}</Typography>}</>}
            </Box>
            <Alert severity="info" sx={{ gridColumn: '1 / -1' }}>Development uses mock KYC checks (no real UIDAI/NSDL call). Real providers connect later, behind the same steps.</Alert>
          </Box>
        )}
        {step === 2 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField label="Account holder name" value={d.bankAccountHolder} onChange={set('bankAccountHolder')} />
            <TextField label="Bank name" value={d.bankName} onChange={set('bankName')} />
            <Box>
              <TextField label="IFSC" value={d.bankIfsc} onChange={(e) => { setD({ ...d, bankIfsc: e.target.value.toUpperCase() }); setIfscVerified(false) }} fullWidth />
              <Box sx={{ mt: 0.5, display: 'flex', gap: 1, alignItems: 'center', flexWrap: 'wrap' }}>
                {ifscVerified ? <Typography variant="body2" sx={{ color: colors.success, fontWeight: 600 }}>{ifscMsg}</Typography>
                  : <><Button variant="outlined" color="inherit" size="small" onClick={verifyIfsc} disabled={!/^[A-Za-z]{4}0[A-Za-z0-9]{6}$/.test(d.bankIfsc)}>Verify IFSC</Button>
                    {ifscMsg && <Typography variant="caption" color="error">{ifscMsg}</Typography>}</>}
              </Box>
            </Box>
            <Box />
            <TextField label="Account number" type="password" value={d.accountNumber} onChange={(e) => setD({ ...d, accountNumber: e.target.value.replace(/\D/g, '') })} helperText="Only the last 4 digits are stored." />
            <TextField label="Confirm account number" value={d.confirmAccount} onChange={(e) => setD({ ...d, confirmAccount: e.target.value.replace(/\D/g, '') })} />
          </Box>
        )}
        {step === 3 && (
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <Typography variant="body2" sx={{ gridColumn: '1 / -1', fontWeight: 600 }}>Pay-in limits (add funds / wallet load)</Typography>
            <TextField label="Pay-in · max per transaction (₹)" type="number" value={d.velocityPayinPerTxn} onChange={set('velocityPayinPerTxn')} />
            <TextField label="Pay-in · daily limit (₹)" type="number" value={d.velocityPayinDaily} onChange={set('velocityPayinDaily')} />
            <Typography variant="body2" sx={{ gridColumn: '1 / -1', fontWeight: 600, mt: 1 }}>Pay-out limits (withdrawals / transfers)</Typography>
            <TextField label="Pay-out · max per transaction (₹)" type="number" value={d.velocityPayoutPerTxn} onChange={set('velocityPayoutPerTxn')} />
            <TextField label="Pay-out · daily limit (₹)" type="number" value={d.velocityPayoutDaily} onChange={set('velocityPayoutDaily')} />
            <Typography variant="body2" sx={{ gridColumn: '1 / -1', fontWeight: 600, mt: 1 }}>Commission</Typography>
            <TextField label="Pay-in commission (%)" type="number" value={d.commissionPayin} onChange={set('commissionPayin')} />
            <TextField label="Pay-out commission (%)" type="number" value={d.commissionPayout} onChange={set('commissionPayout')} />
            <TextField label="Bill-payment commission (%)" type="number" value={d.commissionBillPayment} onChange={set('commissionBillPayment')} helperText="Recorded with the application; live rates come from the commission rules." />
          </Box>
        )}
        {step === 4 && (
          <>
            <Box tabIndex={0} aria-label={`${ROLE_LABELS[role]} agreement text`} sx={{ maxHeight: 200, overflowY: 'auto', p: 2, border: `1px solid ${colors.border}`, borderRadius: 3, bgcolor: '#F9FAFC', fontSize: 14, color: colors.textSecondary }}>
              <b style={{ color: colors.text }}>PrimePay {ROLE_LABELS[role]} Agreement · {agreementVersion}</b><br />
              [Agreement text to be supplied by your legal team. The version number and acceptance time are stored with the application.]
            </Box>
            <FormControlLabel control={<Checkbox checked={accepted} onChange={(e) => setAccepted(e.target.checked)} />} label={`I have read and accept the ${ROLE_LABELS[role]} Agreement and confirm the details are correct.`} />
            {stepProblems.slice(0, 4).some((p) => p.length) && <Alert severity="warning">Some earlier steps are incomplete: {stepProblems.slice(0, 4).flat()[0]}.</Alert>}
          </>
        )}
        {stepProblems[step].length > 0 && step < 4 && <Typography variant="body2" color="text.secondary">To continue: {stepProblems[step][0]}.</Typography>}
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
