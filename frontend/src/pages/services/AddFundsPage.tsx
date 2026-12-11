import { Alert, Autocomplete, Box, Button, Checkbox, FormControlLabel, MenuItem, TextField, Typography, createFilterOptions } from '@mui/material'
import { useMemo, useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { ReviewRow, StatusDialog } from '../../components/common/StatusDialog'
import { useAuth } from '../../hooks/useAuth'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api, newIdempotencyKey } from '../../services/api'
import type { LimitStatus, Transaction, WalletSummary } from '../../types/domain'
import type { NetworkAgent } from '../../types/services'
import { money } from '../../utils/format'
import { MainWalletPanel, RecentList } from './ServiceParts'

/** Deposit types and destination banks offered on the form (presentational option lists only). */
const DEPOSIT_MODES = ['Cash', 'Cheque', 'DD', 'NEFT', 'RTGS', 'IMPS', 'UPI', 'Others']
const BANKS = ['HDFC', 'ICICI', 'SBI', 'Axis', 'Kotak', 'PNB', 'Bank of Baroda', 'Yes Bank', 'IDBI', 'Canara']
const ROLE_LABEL: Record<string, string> = {
  SUPER_DISTRIBUTOR: 'Super Distributor', MASTER_DISTRIBUTOR: 'Master Distributor', DISTRIBUTOR: 'Distributor', RETAILER: 'Retailer',
}

type FundResult = { id: number; referenceNo: string; amount: number }

function nowLocal(): string {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}

const agentFilter = createFilterOptions<NetworkAgent>({
  stringify: (a) => `${a.accountCode} ${a.displayName} ${a.businessName ?? ''} ${a.email ?? ''} ${a.mobile ?? ''}`,
})

/**
 * Add fund (to an agent): search any agent anywhere in your network by agency name, code or email, enter an amount and
 * the bank-deposit details, and the funds move from your main wallet into theirs. Simulated — no bank is contacted and
 * no real money moves; balances are for testing only.
 */
export function AddFundsPage() {
  const { user } = useAuth()
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const limits = useApiData(() => api.get<LimitStatus[]>('/wallets/me/limits'), [])
  const agents = useApiData(() => api.get<NetworkAgent[]>('/transfers/agents'), [])
  const history = useApiData(() => api.page<Transaction>('/transactions', { type: 'WALLET_TRANSFER', size: 10 }), [])

  const [agent, setAgent] = useState<NetworkAgent | null>(null)
  const [amountText, setAmountText] = useState('')
  const [applyIncentive, setApplyIncentive] = useState(true)
  const [depositDateTime, setDepositDateTime] = useState(nowLocal)
  const [mode, setMode] = useState('Others')
  const [depositToBank, setDepositToBank] = useState('HDFC')
  const [chequeNumber, setChequeNumber] = useState('')
  const [chequeDate, setChequeDate] = useState('')
  const [depositFromBank, setDepositFromBank] = useState('')
  const [bankBranch, setBankBranch] = useState('')
  const [accountNumber, setAccountNumber] = useState('')
  const [transReference, setTransReference] = useState('')
  const [remarks, setRemarks] = useState('')

  const [key, setKey] = useState(newIdempotencyKey)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<FundResult | null>(null)

  const amount = Number(amountText)
  const limit = limits.data?.find((l) => l.serviceCode === 'WALLET_LOAD')
  const balance = wallet.data?.availableBalance ?? 0
  const cannotFund = user?.role === 'ADMIN' || user?.role === 'RETAILER'
  const noAgents = (agents.data ?? []).length === 0

  const problems = useMemo(() => {
    const p: string[] = []
    if (!agent) p.push('Search and pick the agent to add fund to.')
    else if (!(amount > 0)) p.push('Enter the amount.')
    else if (amount > balance) p.push(`Your main wallet has ${money(balance)}.`)
    return p
  }, [agent, amount, balance])

  async function submit() {
    if (!agent) return
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<FundResult>('/transfers/fund', {
        targetId: agent.id, amount, mode, depositToBank,
        depositFromBank: depositFromBank || undefined, bankBranch: bankBranch || undefined,
        accountNumber: accountNumber || undefined, chequeNumber: chequeNumber || undefined,
        chequeDate: chequeDate || undefined, depositDateTime: depositDateTime || undefined,
        transReference: transReference || undefined, remarks: remarks || undefined, applyIncentive,
      }, { 'Idempotency-Key': key })
      setDone(data)
      setKey(newIdempotencyKey())
      wallet.reload()
      history.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  function reset() {
    setDone(null)
    setAgent(null)
    setAmountText('')
    setChequeNumber(''); setChequeDate(''); setDepositFromBank(''); setBankBranch(''); setAccountNumber(''); setTransReference(''); setRemarks('')
  }

  return (
    <>
      <PageHeader eyebrow="Services" title="Add fund" subtitle="Search any agent in your network and add funds straight into their wallet, recording the bank-deposit details. Simulated — no bank is contacted and no real money moves." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '2 1 560px', minWidth: 0 }}>
          {cannotFund ? (
            <Alert severity="info">
              {user?.role === 'ADMIN'
                ? 'Platform Admin accounts hold no wallet to fund from — credit an account through Adjustments instead.'
                : 'Your role has no agents below you to add fund to.'}
            </Alert>
          ) : noAgents && agents.data ? (
            <Alert severity="info">You have no agents in your network yet. Onboard an agent first, then you can add fund to them.</Alert>
          ) : (
            <Box sx={{ display: 'grid', gap: 2 }}>
              <Autocomplete
                options={agents.data ?? []}
                loading={!agents.data}
                value={agent}
                onChange={(_, v) => setAgent(v)}
                filterOptions={agentFilter}
                getOptionLabel={(a) => `${a.displayName} · ${a.accountCode}`}
                isOptionEqualToValue={(a, b) => a.id === b.id}
                renderOption={(props, a) => (
                  <li {...props} key={a.id}>
                    <Box>
                      <Typography sx={{ fontWeight: 700 }}>{a.businessName || a.displayName}</Typography>
                      <Typography variant="body2" color="text.secondary">
                        {a.accountCode} · {ROLE_LABEL[a.role] ?? a.role}{a.email ? ` · ${a.email}` : ''}
                      </Typography>
                    </Box>
                  </li>
                )}
                renderInput={(params) => <TextField {...params} label="Search by agency name / code / email" placeholder="Start typing an agent…" autoFocus />}
              />

              <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'center' }}>
                <TextField label="Amount (₹)" type="number" value={amountText} onChange={(e) => setAmountText(e.target.value)}
                  sx={{ flex: '1 1 200px' }} slotProps={{ htmlInput: { min: 1, step: '0.01', inputMode: 'decimal' } }} />
                <FormControlLabel control={<Checkbox checked={applyIncentive} onChange={(e) => setApplyIncentive(e.target.checked)} />} label="Apply deposit incentive" />
              </Box>

              <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' }, gap: 2 }}>
                <TextField label="Date and time of deposit" type="datetime-local" value={depositDateTime}
                  onChange={(e) => setDepositDateTime(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
                <TextField select label="Type of deposit" value={mode} onChange={(e) => setMode(e.target.value)}>
                  {DEPOSIT_MODES.map((m) => <MenuItem key={m} value={m}>{m}</MenuItem>)}
                </TextField>
                <TextField select label="Deposit to account" value={depositToBank} onChange={(e) => setDepositToBank(e.target.value)}>
                  {BANKS.map((b) => <MenuItem key={b} value={b}>{b}</MenuItem>)}
                </TextField>

                <TextField label="Cheque / DD number" value={chequeNumber} onChange={(e) => setChequeNumber(e.target.value.slice(0, 40))} />
                <TextField label="Cheque date" type="date" value={chequeDate} onChange={(e) => setChequeDate(e.target.value)} slotProps={{ inputLabel: { shrink: true } }} />
                <TextField label="Deposit from bank" value={depositFromBank} onChange={(e) => setDepositFromBank(e.target.value.slice(0, 120))} />

                <TextField label="Bank branch" value={bankBranch} onChange={(e) => setBankBranch(e.target.value.slice(0, 120))} />
                <TextField label="Account number" value={accountNumber} onChange={(e) => setAccountNumber(e.target.value.slice(0, 40))} helperText="Only the last 4 digits are stored" />
                <TextField label="Transaction reference" value={transReference} onChange={(e) => setTransReference(e.target.value.slice(0, 80))} />
              </Box>

              <TextField label="Remarks" value={remarks} onChange={(e) => setRemarks(e.target.value.slice(0, 240))} multiline minRows={2} />

              {agent && amount > 0 && (
                <Box>
                  <ReviewRow label="Add fund to" value={`${agent.displayName} · ${agent.accountCode}`} />
                  <ReviewRow label="Amount" value={money(amount)} />
                  <ReviewRow label="From your main wallet" value={money(balance)} />
                  {applyIncentive && <ReviewRow label="Deposit incentive" value="Applied" />}
                </Box>
              )}
              {limit && amount > limit.maxTxn && <Alert severity="warning">Your per-transaction limit is {money(limit.maxTxn)}.</Alert>}
              {amountText && problems.length > 0 && <Alert severity="warning">{problems[0]}</Alert>}
              {error && <Alert severity="error">{error}</Alert>}
              <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
                <Button variant="contained" size="large" disabled={busy || problems.length > 0} onClick={submit}>
                  {busy ? 'Adding…' : `Add fund${amount > 0 ? ' · ' + money(amount) : ''}`}
                </Button>
              </Box>
            </Box>
          )}
        </Section>
        <MainWalletPanel wallet={wallet.data} limit={limit} countLabel="add funds"
          note="Add fund moves money from your main wallet into the chosen agent's wallet. Simulated — no real payment, bank or gateway is used." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="Recent add funds" allHref="/transactions?type=WALLET_TRANSFER" rows={history.data?.items ?? null} empty="No add funds yet."
          describe={(t) => `${t.toName ?? t.toCode ?? ''}${t.payoutMode ? ' · ' + t.payoutMode : ''}`} />
      </Box>

      {done && (
        <StatusDialog open outcome="SUCCESS" onClose={reset} title="Fund added"
          message={`${money(done.amount)} was added to ${agent?.displayName ?? 'the agent'}'s wallet.`}
          facts={[['Reference', done.referenceNo], ['Agent', agent ? `${agent.displayName} · ${agent.accountCode}` : '–'],
            ['Amount', money(done.amount)], ['Type of deposit', mode], ['Deposit to', depositToBank],
            ['Deposit incentive', applyIncentive ? 'Applied' : 'Not applied']]}
          actions={<Button variant="contained" component={RouterLink} to={`/transactions/${done.id}`}>View receipt</Button>} />
      )}
    </>
  )
}
