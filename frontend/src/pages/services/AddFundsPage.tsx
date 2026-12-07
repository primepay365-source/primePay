import { Alert, Box, Button, ButtonBase, TextField, Typography } from '@mui/material'
import { useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { ReviewRow, StatusDialog } from '../../components/common/StatusDialog'
import { useAuth } from '../../hooks/useAuth'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { LimitStatus, Transaction, WalletSummary } from '../../types/domain'
import type { AddFundsBreakdown, GatewayCategory } from '../../types/services'
import { money } from '../../utils/format'
import { MainWalletPanel, RecentList, Steps } from './ServiceParts'

type Stage = 'category' | 'amount'
type InstantResult = { transactionId: number; referenceNo: string; amount: number; breakdown: AddFundsBreakdown }

/**
 * Add funds (instant test flow): choose a category, enter an amount, confirm — the funds are added straight to the
 * wallet with no card, UPI, bank or OTP and no payment gateway. The same charges apply and commission is split up
 * the chain exactly as a real top-up; the rest is credited. For testing only — no real money moves.
 */
export function AddFundsPage() {
  const { user } = useAuth()
  // Retailers earn no commission, so they don't see the upline commission split — only their charges and credit.
  const isRetailer = user?.role === 'RETAILER'
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const limits = useApiData(() => api.get<LimitStatus[]>('/wallets/me/limits'), [])
  const categories = useApiData(() => api.get<GatewayCategory[]>('/add-funds/categories'), [])
  const history = useApiData(() => api.page<Transaction>('/transactions', { type: 'ADD_FUNDS', size: 10 }), [])

  const [stage, setStage] = useState<Stage>('category')
  const [category, setCategory] = useState<GatewayCategory | null>(null)
  const [amountText, setAmountText] = useState('')
  const [done, setDone] = useState<InstantResult | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const amount = Number(amountText)
  const inRange = !!category && amount >= category.minAmount && amount <= category.maxAmount
  const preview = useApiData(() => (category && inRange
    ? api.get<AddFundsBreakdown>('/add-funds/preview', { categoryCode: category.code, amount })
    : Promise.resolve(null)), [category?.code, amount, inRange])
  const limit = limits.data?.find((l) => l.serviceCode === 'ADD_FUNDS')

  const problems: string[] = []
  if (category) {
    if (!(amount > 0)) problems.push('Enter the amount.')
    else if (amount < category.minAmount || amount > category.maxAmount) problems.push(`${category.name} allows ${money(category.minAmount)} to ${money(category.maxAmount)} per add.`)
  }

  const confirm = async () => {
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<InstantResult>('/add-funds/instant', { categoryCode: category!.code, amount })
      setDone(data)
      wallet.reload()
      limits.reload()
      history.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  function reset() {
    setDone(null)
    setStage('category')
    setCategory(null)
    setAmountText('')
    setError(null)
  }

  return (
    <>
      <PageHeader eyebrow="Services" title="Add funds" subtitle="Instant test top-up: pick a category, enter an amount and confirm. Funds are added straight to your wallet — no card, UPI, bank or OTP. The same charges and commission split apply; the rest is credited." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '2 1 520px', minWidth: 0 }}>
          <Steps steps={['Category', 'Amount & confirm']} active={{ category: 0, amount: 1 }[stage]} />

          {stage === 'category' && (
            <>
              <Typography variant="h2">Choose a category</Typography>
              <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: 'repeat(3, 1fr)' }, gap: 1.5 }}>
                {(categories.data ?? []).map((c) => (
                  <ButtonBase key={c.code} onClick={() => { setCategory(c); setStage('amount') }} focusRipple
                    sx={{ display: 'block', textAlign: 'left', p: 2, borderRadius: 2, border: `1px solid ${colors.border}`, '&:hover': { borderColor: colors.indigo600, bgcolor: colors.indigo50 } }}>
                    <Typography sx={{ fontWeight: 800, fontSize: 17 }}>{c.name}</Typography>
                    <Typography variant="body2" color="text.secondary">{money(c.minAmount)} – {money(c.maxAmount)}</Typography>
                    <Typography variant="body2" sx={{ mt: 0.5, fontWeight: 600, color: colors.indigo700 }}>Charge {c.chargePercent}%</Typography>
                  </ButtonBase>
                ))}
              </Box>
              {categories.data?.length === 0 && <Alert severity="info">No category is available right now.</Alert>}
            </>
          )}

          {stage === 'amount' && category && (
            <>
              <Typography variant="h2">{category.name} · amount</Typography>
              <TextField label="Amount (₹)" type="number" value={amountText} onChange={(e) => setAmountText(e.target.value)} autoFocus
                helperText={`${money(category.minAmount)} to ${money(category.maxAmount)}`} slotProps={{ htmlInput: { min: category.minAmount, max: category.maxAmount, step: '0.01' } }} />
              {amount > 0 && (
                <Box>
                  <ReviewRow label="You add" value={money(amount)} />
                  {/* Retailers see only the total charge; the per-level commission split is for upline accounts. */}
                  {!isRetailer && preview.data?.lines.map((l) => (
                    <ReviewRow key={l.levelRole} label={`${l.label}${l.accountCode ? ' · ' + l.accountCode : ''} (${l.percent}%)`} value={`− ${money(l.amount)}`} />
                  ))}
                  {isRetailer && preview.data && preview.data.totalCharges > 0 && <ReviewRow label="Charges" value={`− ${money(preview.data.totalCharges)}`} />}
                  {preview.data && <ReviewRow label="Credited to your main wallet" value={money(preview.data.credited)} strong />}
                  {!isRetailer && preview.data && preview.data.lines.length > 1 && (
                    <Typography variant="caption" color="text.secondary">
                      Commission goes up the chain only: each level above you keeps its margin. Nothing goes to accounts below you.
                    </Typography>
                  )}
                </Box>
              )}
              {amountText && problems.length > 0 && <Alert severity="warning">{problems[0]}</Alert>}
              {limit && amount > limit.maxTxn && <Alert severity="warning">Your add-funds limit is {money(limit.maxTxn)} per add.</Alert>}
              {error && <Alert severity="error">{error}</Alert>}
              <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1 }}>
                <Button variant="outlined" color="inherit" disabled={busy} onClick={() => setStage('category')}>Back</Button>
                <Button variant="contained" disabled={busy || problems.length > 0} onClick={confirm}>{busy ? 'Adding…' : `Add ${amount > 0 ? money(amount) : 'funds'}`}</Button>
              </Box>
            </>
          )}
        </Section>
        <MainWalletPanel wallet={wallet.data} limit={limit} countLabel="top-ups"
          note="Instant test top-up: funds are added directly to your wallet. No real payment, card, bank or gateway is used." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="Add funds history" allHref="/transactions?type=ADD_FUNDS" rows={history.data?.items ?? null} empty="No top-ups yet."
          describe={(t) => `${t.gatewayCategory ?? ''} · ${t.fromCode ?? ''}`} />
      </Box>

      {done && (
        <StatusDialog open outcome="SUCCESS" onClose={reset} title="Funds added"
          message={`${money(done.breakdown.credited)} was added to your main wallet.`}
          facts={[['Reference', done.referenceNo], ['Category', category?.name ?? '–'], ['Amount added', money(done.amount)],
            ['Charges', money(done.breakdown.totalCharges)], ['Credited', money(done.breakdown.credited)]]}
          actions={<Button variant="contained" component={RouterLink} to={`/transactions/${done.transactionId}`}>View receipt</Button>} />
      )}
    </>
  )
}
