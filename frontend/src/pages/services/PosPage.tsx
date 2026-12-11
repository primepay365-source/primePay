import { Alert, Box, Button, MenuItem, TextField, Typography } from '@mui/material'
import PointOfSaleOutlined from '@mui/icons-material/PointOfSaleOutlined'
import { useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { ReviewRow, StatusDialog } from '../../components/common/StatusDialog'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { Transaction, WalletSummary } from '../../types/domain'
import type { AddFundsBreakdown, ChannelInfo } from '../../types/services'
import { money } from '../../utils/format'
import { MainWalletPanel, RecentList } from './ServiceParts'

type CollectResult = { transactionId: number; referenceNo: string; amount: number; breakdown: AddFundsBreakdown }
const NETWORKS = ['VISA', 'MASTERCARD', 'RUPAY']

/**
 * POS collection (card machine). The customer taps/swipes a card on the agent's terminal and the net is credited
 * to the main wallet. Simulated — no real card is charged.
 */
export function PosPage() {
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const info = useApiData(() => api.get<ChannelInfo>('/pos'), [])
  const history = useApiData(() => api.get<Transaction[]>('/pos/history'), [])

  const [amountText, setAmountText] = useState('')
  const [customerName, setCustomerName] = useState('')
  const [mobile, setMobile] = useState('')
  const [cardNetwork, setCardNetwork] = useState('VISA')
  const [cardLast4, setCardLast4] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<CollectResult | null>(null)

  const i = info.data
  const amount = Number(amountText)
  const estCharge = i ? (amount * i.chargePercent) / 100 : 0

  const problems: string[] = []
  if (!(amount > 0)) problems.push('Enter the amount charged on the card.')
  else if (i && (amount < i.minAmount || amount > i.maxAmount)) problems.push(`POS allows ${money(i.minAmount)} to ${money(i.maxAmount)}.`)
  if (customerName.trim().length < 2) problems.push('Enter the customer name.')
  if (!/^[0-9]{4}$/.test(cardLast4)) problems.push('Enter the last 4 digits of the card.')
  if (mobile && !/^[0-9]{10}$/.test(mobile)) problems.push('Mobile must be 10 digits.')

  async function collect() {
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<CollectResult>('/pos/collect', { amount, customerName: customerName.trim(), mobile: mobile || null, cardNetwork, cardLast4 })
      setDone(data)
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
    setAmountText('')
    setCustomerName('')
    setMobile('')
    setCardLast4('')
    setError(null)
  }

  return (
    <>
      <PageHeader eyebrow="Services" title="POS collection" subtitle="Swipe a customer's card on your POS terminal; the net is credited to your main wallet. Development only — collections are simulated and no real card is charged." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '1 1 280px', minWidth: 0 }} title="Your POS terminal">
          <Box sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 1, py: 2 }}>
            <Box sx={{ width: 160, height: 160, borderRadius: 3, border: `2px dashed ${colors.border}`, display: 'flex', alignItems: 'center', justifyContent: 'center', bgcolor: colors.canvas }}>
              <PointOfSaleOutlined sx={{ fontSize: 100, color: colors.indigo600 }} aria-label="POS terminal" />
            </Box>
            <Typography sx={{ fontWeight: 700, fontFamily: 'ui-monospace, monospace' }}>{i?.terminalId ?? '—'}</Typography>
            <Typography variant="caption" color="text.secondary" sx={{ textAlign: 'center' }}>Simulated terminal — enter the swipe on the right.</Typography>
            {i && <Typography variant="body2" color="text.secondary">Charge {i.chargePercent}% · {money(i.minAmount)}–{money(i.maxAmount)}</Typography>}
          </Box>
        </Section>

        <Section sx={{ flex: '2 1 420px', minWidth: 0 }} title="Record a card swipe">
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField label="Amount charged (₹)" type="number" value={amountText} onChange={(e) => setAmountText(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01' } }} />
            <TextField label="Customer name" value={customerName} onChange={(e) => setCustomerName(e.target.value)} />
            <TextField select label="Card type" value={cardNetwork} onChange={(e) => setCardNetwork(e.target.value)}>
              {NETWORKS.map((n) => <MenuItem key={n} value={n}>{n.charAt(0) + n.slice(1).toLowerCase()}</MenuItem>)}
            </TextField>
            <TextField label="Card last 4 digits" value={cardLast4} onChange={(e) => setCardLast4(e.target.value.replace(/\D/g, '').slice(0, 4))} slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 4 } }} helperText="Only the last 4 digits." />
            <TextField label="Customer mobile (optional)" value={mobile} onChange={(e) => setMobile(e.target.value.replace(/\D/g, '').slice(0, 10))} slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 10 } }} sx={{ gridColumn: { sm: '1 / -1' } }} />
          </Box>
          {amount > 0 && (
            <Box>
              <ReviewRow label="Customer pays" value={money(amount)} />
              <ReviewRow label={`POS charge (~${i?.chargePercent ?? 0}%)`} value={`− ${money(estCharge)}`} />
              <ReviewRow label="Credited to wallet (approx)" value={money(Math.max(0, amount - estCharge))} strong />
              <Typography variant="caption" color="text.secondary">Upline commission margins may reduce the net slightly; the exact credit is confirmed after collecting.</Typography>
            </Box>
          )}
          {amountText && problems.length > 0 && <Alert severity="warning">{problems[0]}</Alert>}
          {error && <Alert severity="error">{error}</Alert>}
          <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
            <Button variant="contained" disabled={busy || problems.length > 0} onClick={collect}>{busy ? 'Recording…' : `Collect ${amount > 0 ? money(amount) : ''}`}</Button>
          </Box>
        </Section>
        <MainWalletPanel wallet={wallet.data} countLabel="collections"
          note="Collections are simulated: the net amount is credited straight to the main wallet, with commission up the chain. No real card is charged." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="POS collection history" allHref="/transactions?type=ADD_FUNDS" rows={history.data ?? null} empty="No POS collections yet."
          describe={(t) => `${t.customerName ?? 'Customer'}${t.cardLast4 ? ' · ' + (t.cardNetwork ?? 'Card') + ' ••' + t.cardLast4 : ''}`} />
      </Box>

      {done && (
        <StatusDialog open outcome="SUCCESS" onClose={reset} title="Collection recorded"
          message={`${money(done.breakdown.credited)} was credited to your main wallet from ${customerName.trim() || 'the customer'}.`}
          facts={[['Reference', done.referenceNo], ['Customer pays', money(done.amount)], ['Charges', money(done.breakdown.totalCharges)], ['Credited', money(done.breakdown.credited)]]}
          actions={<Button variant="contained" component={RouterLink} to={`/transactions/${done.transactionId}`}>View receipt</Button>} />
      )}
    </>
  )
}
