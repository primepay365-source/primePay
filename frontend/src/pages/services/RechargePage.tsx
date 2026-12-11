import { Alert, Box, Button, MenuItem, TextField, Typography } from '@mui/material'
import LiveTvOutlined from '@mui/icons-material/LiveTvOutlined'
import RouterOutlined from '@mui/icons-material/RouterOutlined'
import SmartphoneOutlined from '@mui/icons-material/SmartphoneOutlined'
import PhonelinkRingOutlined from '@mui/icons-material/PhonelinkRingOutlined'
import type { SvgIconComponent } from '@mui/icons-material'
import { useState } from 'react'
import { Link as RouterLink } from 'react-router-dom'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { ReviewRow, StatusDialog, type Outcome } from '../../components/common/StatusDialog'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api, newIdempotencyKey } from '../../services/api'
import type { LimitStatus, Transaction, WalletSummary } from '../../types/domain'
import type { BillCategory, Biller } from '../../types/services'
import { money } from '../../utils/format'
import { MainWalletPanel, RecentList, Steps } from './ServiceParts'

const CATEGORY_ICON: Record<string, SvgIconComponent> = {
  MOBILE_PREPAID: SmartphoneOutlined, DTH: LiveTvOutlined, DATACARD: RouterOutlined,
}

/**
 * Recharge: category (prepaid mobile / DTH / data card) → operator → number → amount → pay from the main wallet →
 * status popup → history with recheck. Development only: numbers come from accepted local test records, the
 * amount is customer-chosen, and no real money moves.
 */
export function RechargePage() {
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const limits = useApiData(() => api.get<LimitStatus[]>('/wallets/me/limits'), [])
  const categories = useApiData(() => api.get<BillCategory[]>('/recharge/categories'), [])
  const [category, setCategory] = useState('MOBILE_PREPAID')
  const operators = useApiData(() => api.get<Biller[]>('/recharge/operators', { category }), [category])
  const history = useApiData(() => api.page<Transaction>('/transactions', { type: 'RECHARGE', size: 10 }), [])

  const [billerId, setBillerId] = useState<number | ''>('')
  const [number, setNumber] = useState('')
  const [amountText, setAmountText] = useState('')
  const [key, setKey] = useState(newIdempotencyKey)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<Transaction | null>(null)
  const [rechecking, setRechecking] = useState<number | null>(null)

  const selectedOperator = (operators.data ?? []).find((b) => b.id === billerId)
  const fieldLabel = selectedOperator?.customerFieldLabel ?? 'Number'
  const isMobile = category === 'MOBILE_PREPAID'
  const limit = limits.data?.find((l) => l.serviceCode === 'BILL_PAYMENT')
  const amount = Number(amountText)
  const step = result ? 3 : billerId && number ? 2 : billerId ? 1 : 0

  const problems: string[] = []
  if (!billerId) problems.push('Select the operator.')
  else if (isMobile ? !/^[6-9][0-9]{9}$/.test(number.trim()) : !/^[A-Za-z0-9]{6,20}$/.test(number.trim()))
    problems.push(`Enter a valid ${fieldLabel.toLowerCase()}.`)
  else if (!(amount > 0)) problems.push('Enter the recharge amount.')
  else if (limit && amount < limit.minTxn) problems.push(`Minimum recharge is ${money(limit.minTxn)}.`)
  else if (limit && amount > limit.maxTxn) problems.push(`Maximum recharge is ${money(limit.maxTxn)}.`)
  else if (wallet.data && amount > wallet.data.availableBalance) problems.push(`You need ${money(amount)}; your main wallet has ${money(wallet.data.availableBalance)}. Add funds first.`)

  function pickCategory(code: string) {
    setCategory(code)
    setBillerId('')
    setNumber('')
    setAmountText('')
    setError(null)
  }

  async function pay() {
    setBusy(true)
    setError(null)
    try {
      const { data } = await api.post<Transaction>('/recharge/pay', { billerId, number: number.trim(), amount }, { 'Idempotency-Key': key })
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
      const { data } = await api.post<Transaction>(`/recharge/${t.id}/recheck`)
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
    setNumber('')
    setAmountText('')
    setKey(newIdempotencyKey())
    setError(null)
  }

  const outcome = (result?.status === 'SUCCESS' || result?.status === 'PENDING' ? result.status : 'FAILED') as Outcome

  return (
    <>
      <PageHeader eyebrow="Services" title="Recharge" subtitle="Recharge a prepaid mobile, DTH or data card from your main wallet. The amount plus any charge is debited; commission goes up the chain. Development only — numbers come from accepted test records and no real money moves." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section sx={{ flex: '2 1 520px', minWidth: 0 }}>
          <Steps steps={['Category', 'Operator & number', 'Amount & pay', 'Status']} active={Math.min(step, 3)} />
          <Box>
            <Typography variant="body2" sx={{ fontWeight: 600, mb: 1 }}>Recharge type</Typography>
            <Box sx={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(150px, 1fr))', gap: 1 }} role="group" aria-label="Recharge type">
              {(categories.data ?? []).map((c) => {
                const Icon = CATEGORY_ICON[c.code] ?? PhonelinkRingOutlined
                const active = category === c.code
                return (
                  <Button key={c.code} onClick={() => pickCategory(c.code)} variant={active ? 'contained' : 'outlined'} color={active ? 'primary' : 'inherit'}
                    startIcon={<Icon fontSize="small" />} sx={{ justifyContent: 'flex-start', textTransform: 'none', minHeight: 44 }}>{c.name}</Button>
                )
              })}
            </Box>
          </Box>

          <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: '1fr 1fr' }, gap: 2 }}>
            <TextField select label="Operator" value={billerId} disabled={!!result}
              onChange={(e) => { setBillerId(Number(e.target.value)); setNumber('') }} sx={{ gridColumn: { sm: '1 / -1' } }}>
              {(operators.data ?? []).filter((b) => b.enabled).map((b) => <MenuItem key={b.id} value={b.id}>{b.name}</MenuItem>)}
            </TextField>
            <TextField label={fieldLabel} required value={number} disabled={!billerId || !!result}
              onChange={(e) => setNumber(e.target.value.replace(/[^A-Za-z0-9]/g, '').slice(0, 20))}
              helperText={selectedOperator?.customerFieldHint ?? 'Enter the number to recharge.'} />
            <TextField label="Amount (₹)" type="number" required value={amountText} disabled={!billerId || !!result}
              onChange={(e) => setAmountText(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01', inputMode: 'decimal' } }} />
          </Box>

          {!!billerId && amount > 0 && (
            <Box>
              <ReviewRow label="Operator" value={selectedOperator?.name ?? ''} />
              <ReviewRow label={fieldLabel} value={number} />
              <ReviewRow label="Debited from main wallet" value={money(amount)} strong />
            </Box>
          )}
          {!result && (number || amountText) && problems.length > 0 && <Alert severity="warning">{problems[0]}</Alert>}
          {error && <Alert severity="error">{error}</Alert>}
          <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
            <Button variant="contained" disabled={busy || problems.length > 0} onClick={pay}>{busy ? 'Recharging…' : amount > 0 ? `Recharge ${money(amount)}` : 'Recharge'}</Button>
          </Box>
        </Section>
        <MainWalletPanel wallet={wallet.data} limit={limit} countLabel="recharges"
          note="Development uses accepted local test records. An unknown number returns an error. No real money moves." />
      </Box>

      <Box sx={{ mt: 2 }}>
        <RecentList title="Recharge history" allHref="/transactions?type=RECHARGE" rows={history.data?.items ?? null} empty="No recharges yet."
          describe={(t) => `${t.billerName ?? 'Recharge'}${t.customerName ? ' · ' + t.customerName : ''}`}
          action={(t) => t.status === 'PENDING'
            ? <Button size="small" variant="outlined" disabled={rechecking === t.id} onClick={() => recheck(t)}>{rechecking === t.id ? 'Checking…' : 'Recheck'}</Button>
            : null} />
      </Box>

      {result && (
        <StatusDialog open outcome={outcome} onClose={startOver}
          title={outcome === 'SUCCESS' ? 'Recharge successful' : outcome === 'PENDING' ? 'Recharge pending' : 'Recharge failed'}
          message={outcome === 'SUCCESS'
            ? `${money(result.amount)} recharge to ${result.billerName}. ${money(result.amount + result.fee)} was debited from your main wallet.`
            : outcome === 'PENDING'
              ? 'The operator has not confirmed yet. The amount stays debited until it does. Use Recheck in the history to get the final status.'
              : `${result.failureReason ?? 'The operator declined the recharge'}. The full ${money(result.amount + result.fee)} was refunded to your main wallet.`}
          facts={[['Reference', result.referenceNo], ['Operator', result.billerName ?? '–'], ['Amount', money(result.amount)], ...(result.fee ? [['Charge', money(result.fee)] as [string, string]] : []), ...(result.externalRef ? [['Operator reference', result.externalRef] as [string, string]] : [])]}
          actions={<>
            {outcome === 'PENDING' && <Button variant="outlined" disabled={rechecking !== null} onClick={() => recheck(result)}>Recheck status</Button>}
            <Button variant="contained" component={RouterLink} to={`/transactions/${result.id}`}>View receipt</Button>
          </>} />
      )}
    </>
  )
}
