import { Alert, Box, Button, TextField, Typography } from '@mui/material'
import QrCode2Outlined from '@mui/icons-material/QrCode2Outlined'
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

/**
 * Collect by QR (a pay-in channel). The customer scans the agent's QR and pays; here, that collection is recorded
 * and the net is credited to the main wallet. Simulated — no real payment is captured.
 */
export function QrPage() {
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const info = useApiData(() => api.get<ChannelInfo>('/qr'), [])
  const history = useApiData(() => api.get<Transaction[]>('/qr/history'), [])

  const [amountText, setAmountText] = useState('')
  const [customerName, setCustomerName] = useState('')
  const [mobile, setMobile] = useState('')
  const [utr, setUtr] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<CollectResult | null>(null)

  const i = info.data
  const amount = Number(amountText)
  const estCharge = i ? (amount * i.chargePercent) / 100 : 0

  const problems: string[] = []
  if (!(amount > 0)) problems.push('Enter the amount the customer paid.')
  else if (i && (amount < i.minAmount || amount > i.maxAmount)) problems.push(`QR collection allows ${money(i.minAmount)} to ${money(i.maxAmount)}.`)
  if (customerName.trim().length < 2) problems.push('Enter the customer name.')
  if (mobile && !/^[0-9]{10}$/.test(mobile)) problems.push('Mobile must be 10 digits.')

  async function collect() {
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<CollectResult>('/qr/collect', { amount, customerName: customerName.trim(), mobile: mobile || null, utr: utr.trim() || null })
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
    setUtr('')
    setError(null)
  }

  return (
    <>
      <PageHeader eyebrow="Services" title="Collect by QR" subtitle="Your customer scans your QR and pays; the net is credited to your main wallet. Development only — collections are simulated and no real money moves." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '1 1 300px', minWidth: 0 }} title="Your collection QR">
          <Box sx={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 1, py: 2 }}>
            <Box sx={{ width: 180, height: 180, borderRadius: 3, border: `2px dashed ${colors.border}`, display: 'flex', alignItems: 'center', justifyContent: 'center', bgcolor: colors.canvas }}>
              <QrCode2Outlined sx={{ fontSize: 120, color: colors.indigo600 }} aria-label="QR code placeholder" />
            </Box>
            <Typography sx={{ fontWeight: 700, fontFamily: 'ui-monospace, monospace' }}>{i?.terminalId ?? '—'}</Typography>
            <Typography variant="caption" color="text.secondary" sx={{ textAlign: 'center' }}>
              Simulated QR — scanning isn't required. Record the collection on the right.
            </Typography>
            {i && <Typography variant="body2" color="text.secondary">Charge {i.chargePercent}% · {money(i.minAmount)}–{money(i.maxAmount)}</Typography>}
          </Box>
        </Section>

        <Section sx={{ flex: '2 1 420px', minWidth: 0 }} title="Record a collection">
          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField label="Amount customer paid (₹)" type="number" value={amountText} onChange={(e) => setAmountText(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01' } }} />
            <TextField label="Customer name" value={customerName} onChange={(e) => setCustomerName(e.target.value)} />
            <TextField label="Customer mobile (optional)" value={mobile} onChange={(e) => setMobile(e.target.value.replace(/\D/g, '').slice(0, 10))} slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 10 } }} />
            <TextField label="UTR / reference (optional)" value={utr} onChange={(e) => setUtr(e.target.value.replace(/[^A-Za-z0-9]/g, '').slice(0, 40))} />
          </Box>
          {amount > 0 && (
            <Box>
              <ReviewRow label="Customer pays" value={money(amount)} />
              <ReviewRow label={`QR charge (~${i?.chargePercent ?? 0}%)`} value={`− ${money(estCharge)}`} />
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
          note="Collections are simulated: the net amount is credited straight to the main wallet, with commission up the chain. No real payment is captured." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="QR collection history" allHref="/transactions?type=ADD_FUNDS" rows={history.data ?? null} empty="No QR collections yet."
          describe={(t) => `${t.customerName ?? 'Customer'}${t.externalRef ? ' · UTR ' + t.externalRef : ''}`} />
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
