import { Alert, Box, Button, Divider, MenuItem, Table, TableBody, TableCell, TableHead, TableRow, TextField, Typography } from '@mui/material'
import { useState } from 'react'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { StatusChip } from '../../components/common/StatusChip'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { api, newIdempotencyKey } from '../../services/api'
import type { WalletSummary } from '../../types/domain'
import type { FundRequest, TransferRecipient } from '../../types/services'
import { dateTime, money } from '../../utils/format'

/**
 * Peer fund movement. Everyone can request funds from the account above them and see their own requests. Accounts
 * with subordinates also see incoming requests to approve/reject and can transfer directly to a subordinate.
 * Development only — wallet balances are simulated.
 */
export function FundRequestsPage() {
  const wallet = useApiData(() => api.get<WalletSummary>('/wallets/me'), [])
  const mine = useApiData(() => api.get<FundRequest[]>('/fund-requests/mine'), [])
  const incoming = useApiData(() => api.get<FundRequest[]>('/fund-requests/incoming'), [])
  const recipients = useApiData(() => api.get<TransferRecipient[]>('/transfers/recipients'), [])

  const [reqAmount, setReqAmount] = useState('')
  const [reqNote, setReqNote] = useState('')
  const [reqBusy, setReqBusy] = useState(false)
  const [reqError, setReqError] = useState<string | null>(null)

  const [childId, setChildId] = useState<number | ''>('')
  const [xferAmount, setXferAmount] = useState('')
  const [xferKey, setXferKey] = useState(newIdempotencyKey)
  const [xferBusy, setXferBusy] = useState(false)
  const [xferError, setXferError] = useState<string | null>(null)

  const [acting, setActing] = useState<number | null>(null)
  const [actError, setActError] = useState<string | null>(null)

  const isParent = (recipients.data ?? []).length > 0

  async function raise() {
    setReqBusy(true)
    setReqError(null)
    try {
      await api.post<FundRequest>('/fund-requests', { amount: Number(reqAmount), note: reqNote || undefined })
      setReqAmount('')
      setReqNote('')
      mine.reload()
    } catch (e) {
      setReqError(errorMessage(e))
    } finally {
      setReqBusy(false)
    }
  }

  async function transfer() {
    setXferBusy(true)
    setXferError(null)
    try {
      await api.post('/transfers', { childId, amount: Number(xferAmount) }, { 'Idempotency-Key': xferKey })
      setChildId('')
      setXferAmount('')
      setXferKey(newIdempotencyKey())
      wallet.reload()
      incoming.reload()
    } catch (e) {
      setXferError(errorMessage(e))
    } finally {
      setXferBusy(false)
    }
  }

  async function decide(r: FundRequest, approve: boolean) {
    setActing(r.id)
    setActError(null)
    try {
      await api.post(`/fund-requests/${r.id}/${approve ? 'approve' : 'reject'}`)
      incoming.reload()
      wallet.reload()
    } catch (e) {
      setActError(errorMessage(e))
    } finally {
      setActing(null)
    }
  }

  return (
    <>
      <PageHeader eyebrow="Wallet" title="Fund requests" subtitle="Request funds from the account above you, or transfer funds to an account directly below you. Development only — balances are simulated." />
      <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'flex-start' }}>
        <Section title="Request funds" sx={{ flex: '1 1 320px', minWidth: 0 }}>
          <Typography variant="body2" color="text.secondary">Ask the account directly above you to add funds to your wallet. They approve or reject it.</Typography>
          <TextField label="Amount (₹)" type="number" value={reqAmount} onChange={(e) => setReqAmount(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01', inputMode: 'decimal' } }} />
          <TextField label="Note (optional)" value={reqNote} onChange={(e) => setReqNote(e.target.value.slice(0, 300))} multiline minRows={2} />
          {reqError && <Alert severity="error">{reqError}</Alert>}
          <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
            <Button variant="contained" disabled={reqBusy || !(Number(reqAmount) > 0)} onClick={raise}>{reqBusy ? 'Sending…' : 'Send request'}</Button>
          </Box>
        </Section>

        {isParent && (
          <Section title="Transfer to a subordinate" sx={{ flex: '1 1 320px', minWidth: 0 }}>
            <Typography variant="body2" color="text.secondary">Move funds from your wallet straight into an account directly below you. Your wallet has {money(wallet.data?.availableBalance)}.</Typography>
            <TextField select label="Recipient" value={childId} onChange={(e) => setChildId(Number(e.target.value))}>
              {(recipients.data ?? []).map((r) => <MenuItem key={r.id} value={r.id}>{r.displayName} · {r.accountCode}</MenuItem>)}
            </TextField>
            <TextField label="Amount (₹)" type="number" value={xferAmount} onChange={(e) => setXferAmount(e.target.value)} slotProps={{ htmlInput: { min: 1, step: '0.01', inputMode: 'decimal' } }} />
            {xferError && <Alert severity="error">{xferError}</Alert>}
            <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
              <Button variant="contained" disabled={xferBusy || !childId || !(Number(xferAmount) > 0)} onClick={transfer}>{xferBusy ? 'Transferring…' : 'Transfer'}</Button>
            </Box>
          </Section>
        )}
      </Box>

      {isParent && (
        <Box sx={{ mt: 2 }}>
          <Section title="Incoming requests" padded={false}>
            {actError && <Alert severity="error" sx={{ m: 2 }}>{actError}</Alert>}
            {incoming.data && incoming.data.length === 0 && <Typography color="text.secondary" sx={{ px: 2, pb: 2 }}>No fund requests from your network.</Typography>}
            {incoming.data && incoming.data.length > 0 && (
              <Box sx={{ overflowX: 'auto' }}>
                <Table size="small">
                  <TableHead>
                    <TableRow><TableCell>Reference</TableCell><TableCell>From</TableCell><TableCell align="right">Amount</TableCell><TableCell>Note</TableCell><TableCell>Status</TableCell><TableCell align="right">Action</TableCell></TableRow>
                  </TableHead>
                  <TableBody>
                    {incoming.data.map((r) => (
                      <TableRow key={r.id}>
                        <TableCell>{r.requestRef}</TableCell>
                        <TableCell>{r.requesterName} · {r.requesterCode}</TableCell>
                        <TableCell align="right">{money(r.amount)}</TableCell>
                        <TableCell>{r.note ?? '–'}</TableCell>
                        <TableCell><StatusChip status={r.status} /></TableCell>
                        <TableCell align="right">
                          {r.status === 'OPEN' ? (
                            <Box sx={{ display: 'inline-flex', gap: 1 }}>
                              <Button size="small" variant="contained" disabled={acting === r.id} onClick={() => decide(r, true)}>Approve</Button>
                              <Button size="small" variant="outlined" color="inherit" disabled={acting === r.id} onClick={() => decide(r, false)}>Reject</Button>
                            </Box>
                          ) : <Typography variant="body2" color="text.secondary">{r.decisionNote ?? '–'}</Typography>}
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </Box>
            )}
          </Section>
        </Box>
      )}

      <Box sx={{ mt: 2 }}>
        <Section title="My requests" padded={false}>
          {mine.data && mine.data.length === 0 && <Typography color="text.secondary" sx={{ px: 2, pb: 2 }}>You haven't raised any fund requests yet.</Typography>}
          {mine.data && mine.data.length > 0 && (
            <Box sx={{ overflowX: 'auto' }}>
              <Table size="small">
                <TableHead>
                  <TableRow><TableCell>Reference</TableCell><TableCell>To</TableCell><TableCell align="right">Amount</TableCell><TableCell>Status</TableCell><TableCell>Outcome</TableCell><TableCell>Raised</TableCell></TableRow>
                </TableHead>
                <TableBody>
                  {mine.data.map((r) => (
                    <TableRow key={r.id}>
                      <TableCell>{r.requestRef}</TableCell>
                      <TableCell>{r.approverName} · {r.approverCode}</TableCell>
                      <TableCell align="right">{money(r.amount)}</TableCell>
                      <TableCell><StatusChip status={r.status} /></TableCell>
                      <TableCell>{r.status === 'APPROVED' ? (r.transactionRef ?? 'Credited') : r.status === 'REJECTED' ? (r.decisionNote ?? 'Rejected') : 'Awaiting approval'}</TableCell>
                      <TableCell>{dateTime(r.createdAt)}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </Box>
          )}
        </Section>
      </Box>
      <Divider sx={{ mt: 3, opacity: 0 }} />
    </>
  )
}
