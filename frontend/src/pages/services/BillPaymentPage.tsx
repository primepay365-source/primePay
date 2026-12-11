import { Alert, Box, Button, MenuItem, TextField, ToggleButton, ToggleButtonGroup, Typography } from '@mui/material'
import BoltOutlined from '@mui/icons-material/BoltOutlined'
import CreditCardOutlined from '@mui/icons-material/CreditCardOutlined'
import LiveTvOutlined from '@mui/icons-material/LiveTvOutlined'
import LocalFireDepartmentOutlined from '@mui/icons-material/LocalFireDepartmentOutlined'
import ReceiptLongOutlined from '@mui/icons-material/ReceiptLongOutlined'
import SmartphoneOutlined from '@mui/icons-material/SmartphoneOutlined'
import WaterDropOutlined from '@mui/icons-material/WaterDropOutlined'
import WifiOutlined from '@mui/icons-material/WifiOutlined'
import type { SvgIconComponent } from '@mui/icons-material'
import { useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { ReviewRow, StatusDialog, type Outcome } from '../../components/common/StatusDialog'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api, newIdempotencyKey } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { LimitStatus, Transaction, WalletSummary } from '../../types/domain'
import type { BillCategory, Biller, FetchedBill } from '../../types/services'
import { date, money } from '../../utils/format'
import { MainWalletPanel, RecentList, Steps } from './ServiceParts'

type AmountChoice = 'TOTAL' | 'MINIMUM' | 'OTHER'

const CATEGORY_ICON: Record<string, SvgIconComponent> = {
  CREDIT_CARD: CreditCardOutlined, ELECTRICITY: BoltOutlined, WATER: WaterDropOutlined,
  PIPED_GAS: LocalFireDepartmentOutlined, BROADBAND: WifiOutlined, DTH: LiveTvOutlined, MOBILE_POSTPAID: SmartphoneOutlined,
}

/**
 * Multi-category bill payment: category → operator → customer details (card + mobile for credit card, or the
 * operator's consumer field) → fetch bill → pay from the main wallet → status popup → history with recheck.
 * Development only: bills come from accepted local test records, and no real money moves.
 */
export function BillPaymentPage() {
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const limits = useApiData(() => api.get<LimitStatus[]>('/wallets/me/limits'), [])
  const categories = useApiData(() => api.get<BillCategory[]>('/bills/categories'), [])
  const [category, setCategory] = useState('CREDIT_CARD')
  const billers = useApiData(() => api.get<Biller[]>('/bills/billers', { category }), [category])
  const history = useApiData(() => api.page<Transaction>('/transactions', { type: 'BILL_PAYMENT', size: 10 }), [])

  const [billerId, setBillerId] = useState<number | ''>('')
  const [last4, setLast4] = useState('')
  const [mobile, setMobile] = useState('')
  const [consumer, setConsumer] = useState('')
  const [bill, setBill] = useState<FetchedBill | null>(null)
  const [choice, setChoice] = useState<AmountChoice>('TOTAL')
  const [other, setOther] = useState('')
  const [key, setKey] = useState(newIdempotencyKey)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<Transaction | null>(null)
  const [rechecking, setRechecking] = useState<number | null>(null)

  const isCard = category === 'CREDIT_CARD'
  const selectedBiller = (billers.data ?? []).find((b) => b.id === billerId)
  const fieldLabel = selectedBiller?.customerFieldLabel ?? 'Consumer number'
  const limit = limits.data?.find((l) => l.serviceCode === 'BILL_PAYMENT')
  const amount = bill ? (choice === 'TOTAL' ? bill.totalDue : choice === 'MINIMUM' ? bill.minimumDue : Number(other)) : 0
  const step = result ? 3 : bill ? 2 : 0 + (billerId ? 1 : 0)

  const fetchProblems: string[] = []
  if (!billerId) fetchProblems.push(isCard ? 'Select the card issuing bank.' : 'Select the operator.')
  if (isCard) {
    if (!/^[0-9]{4}$/.test(last4)) fetchProblems.push('Enter the last 4 digits of the card.')
    if (!/^[6-9][0-9]{9}$/.test(mobile)) fetchProblems.push('Enter the 10-digit mobile number registered with the card.')
  } else if (!/^[A-Za-z0-9-]{3,40}$/.test(consumer.trim())) {
    fetchProblems.push(`Enter the ${fieldLabel.toLowerCase()}.`)
  }

  const payProblems: string[] = []
  if (bill) {
    if (!(amount > 0)) payProblems.push('Enter the amount to pay.')
    if (amount > bill.totalDue) payProblems.push(`You can pay at most the total due of ${money(bill.totalDue)}.`)
    if (limit && amount > 0 && amount < limit.minTxn) payProblems.push(`Minimum bill payment is ${money(limit.minTxn)}.`)
    if (wallet.data && amount + bill.charge > wallet.data.availableBalance) payProblems.push(`You need ${money(amount + bill.charge)} including the charge; your main wallet has ${money(wallet.data.availableBalance)}. Add funds first.`)
  }

  function pickCategory(code: string) {
    setCategory(code)
    setBillerId('')
    setBill(null)
    setLast4('')
    setMobile('')
    setConsumer('')
    setError(null)
  }

  async function fetchBill() {
    setBusy(true)
    setError(null)
    try {
      const { data } = isCard
        ? await api.post<FetchedBill>('/bills/fetch', { billerId, cardLast4: last4, mobile })
        : await api.post<FetchedBill>('/bills/fetch-bill', { billerId, consumerNumber: consumer.trim() })
      setBill(data)
      setChoice('TOTAL')
      setOther('')
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function pay() {
    if (!bill) return
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<Transaction>('/bills/pay', { fetchRef: bill.fetchRef, amount }, { 'Idempotency-Key': key })
      setResult(data)
      wallet.reload()
      limits.reload()
      history.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  async function recheck(t: Transaction) {
    setRechecking(t.id)
    try {
      const { data } = await api.post<Transaction>(`/bills/${t.id}/recheck`)
      setResult(data)
      wallet.reload()
      history.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRechecking(null)
    }
  }

  function startOver() {
    setResult(null)
    setBill(null)
    setLast4('')
    setMobile('')
    setConsumer('')
    setKey(newIdempotencyKey())
    setError(null)
  }

  const outcome = (result?.status === 'SUCCESS' || result?.status === 'PENDING' ? result.status : 'FAILED') as Outcome

  return (
    <>
      <PageHeader eyebrow="Services" title="Bill payments" subtitle="Pay a customer's bill from your main wallet across categories. The bill amount plus a service charge is debited; commission goes up the chain. Development only — bills come from accepted test records and no real money moves." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '2 1 520px', minWidth: 0 }}>
          <Steps steps={['Category', 'Customer details', 'Fetch & pay', 'Status']} active={Math.min(step, 3)} />
          <Box>
            <Typography variant="body2" sx={{ fontWeight: 600, mb: 1 }}>Bill category</Typography>
            <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(150px, 1fr))', gap: 1 }} role="group" aria-label="Bill category">
              {(categories.data ?? []).map((c) => {
                const Icon = CATEGORY_ICON[c.code] ?? ReceiptLongOutlined
                const active = category === c.code
                return (
                  <Button key={c.code} onClick={() => pickCategory(c.code)} variant={active ? 'contained' : 'outlined'} color={active ? 'primary' : 'inherit'}
                    startIcon={<Icon fontSize="small" />} sx={{ justifyContent: 'flex-start', textTransform: 'none', minHeight: 44 }}>{c.name}</Button>
                )
              })}
            </Box>
          </Box>

          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField select label={isCard ? 'Card issuing bank' : 'Operator'} value={billerId} disabled={!!bill}
              onChange={(e) => { setBillerId(Number(e.target.value)); setBill(null) }} sx={{ gridColumn: { sm: '1 / -1' } }}>
              {(billers.data ?? []).filter((b) => b.enabled).map((b) => <MenuItem key={b.id} value={b.id}>{b.name}</MenuItem>)}
            </TextField>
            {isCard ? (
              <>
                <TextField label="Last 4 digits of card" value={last4} disabled={!!bill} onChange={(e) => setLast4(e.target.value.replace(/\D/g, '').slice(0, 4))}
                  slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 4 } }} helperText="Only the last 4 digits. Never ask for the full card number." />
                <TextField label="Card-registered mobile" required value={mobile} disabled={!!bill} onChange={(e) => setMobile(e.target.value.replace(/\D/g, '').slice(0, 10))}
                  slotProps={{ htmlInput: { inputMode: 'numeric', maxLength: 10 } }} helperText="Mandatory: the mobile number linked to the card." />
              </>
            ) : (
              <TextField label={fieldLabel} required value={consumer} disabled={!!bill || !billerId} onChange={(e) => setConsumer(e.target.value.replace(/[^A-Za-z0-9-]/g, '').slice(0, 40))}
                helperText={selectedBiller?.customerFieldHint ?? 'Enter the number exactly as printed on the bill.'} sx={{ gridColumn: { sm: '1 / -1' } }} />
            )}
          </Box>
          {!bill && (
            <>
              {(isCard ? (last4 || mobile) : consumer) && fetchProblems.length > 0 && <Alert severity="warning">{fetchProblems[0]}</Alert>}
              {error && <Alert severity="error">{error}</Alert>}
              <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
                <Button variant="contained" disabled={busy || fetchProblems.length > 0} onClick={fetchBill}>{busy ? 'Fetching…' : 'Fetch bill'}</Button>
              </Box>
            </>
          )}

          {bill && (
            <>
              <Box sx={{ border: `1px solid ${colors.border}`, borderRadius: 2, p: 2, bgcolor: colors.canvas }}>
                <Typography variant="h2" sx={{ mb: 1 }}>Bill details</Typography>
                {isCard ? (
                  <>
                    <ReviewRow label="Card holder" value={bill.customerName} />
                    <ReviewRow label="Card" value={`${bill.billerName} ••${bill.cardLast4 ?? ''}`} />
                    <ReviewRow label="Registered mobile" value={bill.mobileMasked ?? ''} />
                  </>
                ) : (
                  <>
                    <ReviewRow label="Customer name" value={bill.customerName} />
                    <ReviewRow label={fieldLabel} value={bill.consumerNumber ?? ''} />
                    <ReviewRow label="Operator" value={bill.billerName} />
                  </>
                )}
                <ReviewRow label="Total due" value={money(bill.totalDue)} strong />
                {bill.minimumDue < bill.totalDue && <ReviewRow label="Minimum due" value={money(bill.minimumDue)} />}
                <ReviewRow label="Due date" value={date(bill.dueDate)} />
              </Box>
              <Box>
                <Typography variant="body2" sx={{ fontWeight: 600, mb: 1 }}>Amount to pay</Typography>
                <ToggleButtonGroup exclusive value={choice} onChange={(_, v) => v && setChoice(v)} aria-label="Amount to pay" sx={{ flexWrap: 'wrap' }}>
                  <ToggleButton value="TOTAL" sx={{ textTransform: 'none', px: 2 }}>Total due · {money(bill.totalDue)}</ToggleButton>
                  {bill.minimumDue < bill.totalDue && <ToggleButton value="MINIMUM" sx={{ textTransform: 'none', px: 2 }}>Minimum · {money(bill.minimumDue)}</ToggleButton>}
                  <ToggleButton value="OTHER" sx={{ textTransform: 'none', px: 2 }}>Other amount</ToggleButton>
                </ToggleButtonGroup>
                {choice === 'OTHER' && <TextField sx={{ mt: 1.5, maxWidth: 260 }} fullWidth label="Amount (₹)" type="number" value={other} onChange={(e) => setOther(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01' } }} />}
              </Box>
              <ReviewRow label="Bill amount" value={money(amount || 0)} />
              <ReviewRow label="Service charge" value={money(bill.charge)} />
              <ReviewRow label="Debited from main wallet" value={money((amount || 0) + bill.charge)} strong />
              {payProblems.length > 0 && amount > 0 && <Alert severity="warning">{payProblems[0]}</Alert>}
              {error && <Alert severity="error">{error}</Alert>}
              <Box sx={{ display: 'flex', justifyContent: 'space-between', gap: 1 }}>
                <Button variant="outlined" color="inherit" disabled={busy} onClick={() => { setBill(null); setError(null) }}>Change details</Button>
                <Button variant="contained" disabled={busy || payProblems.length > 0} onClick={pay}>{busy ? 'Paying…' : `Pay ${money((amount || 0) + bill.charge)}`}</Button>
              </Box>
            </>
          )}
        </Section>
        <MainWalletPanel wallet={wallet.data} limit={limit} countLabel="bill payments"
          note="Development uses accepted local test records (see the bill-payment testing doc). An unknown consumer number returns no bill. No real money moves." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="Bill payment history" allHref="/transactions?type=BILL_PAYMENT" rows={history.data?.items ?? null} empty="No bill payments yet."
          describe={(t) => `${t.billerName ?? 'Bill'}${t.cardLast4 ? ' ••' + t.cardLast4 : ''}${t.customerName ? ' · ' + t.customerName : ''}`}
          action={(t) => t.status === 'PENDING'
            ? <Button size="small" variant="outlined" disabled={rechecking === t.id} onClick={() => recheck(t)}>{rechecking === t.id ? 'Checking…' : 'Recheck'}</Button>
            : null} />
      </Box>

      {result && (
        <StatusDialog open outcome={outcome} onClose={startOver}
          title={outcome === 'SUCCESS' ? 'Bill paid' : outcome === 'PENDING' ? 'Payment pending' : 'Payment failed'}
          message={outcome === 'SUCCESS'
            ? `${money(result.amount)} paid to ${result.billerName}${result.cardLast4 ? ' ••' + result.cardLast4 : ''}. ${money(result.amount + result.fee)} was debited from your main wallet.`
            : outcome === 'PENDING'
              ? 'The biller has not confirmed yet. The amount stays debited until it does. Use Recheck in the history to get the final status.'
              : `${result.failureReason ?? 'The biller declined the payment'}. The full ${money(result.amount + result.fee)} was refunded to your main wallet.`}
          facts={[['Reference', result.referenceNo], ['Customer', result.customerName ?? '–'], ['Bill amount', money(result.amount)], ['Charge', money(result.fee)], ...(result.externalRef ? [['Biller reference', result.externalRef] as [string, string]] : [])]}
          actions={<>
            {outcome === 'PENDING' && <Button variant="outlined" disabled={rechecking !== null} onClick={() => recheck(result)}>Recheck status</Button>}
            <Button variant="contained" component={RouterLink} to={`/transactions/${result.id}`}>View receipt</Button>
          </>} />
      )}
    </>
  )
}
