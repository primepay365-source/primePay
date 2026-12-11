import {
  Alert, Box, Button, Chip, CircularProgress, Dialog, DialogContent, DialogTitle, Divider, IconButton, MenuItem,
  Table, TableBody, TableCell, TableHead, TableRow, TableSortLabel, TextField, Typography,
} from '@mui/material'
import CloseOutlined from '@mui/icons-material/CloseOutlined'
import { useMemo, useState } from 'react'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { StatusChip } from '../../components/common/StatusChip'
import { useApiData } from '../../hooks/useApiData'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { Role } from '../../types/auth'
import type {
  CommissionDashboard, CommissionTxnPage, CommissionUserDetail, CommissionUserPage, CommissionUserRow,
} from '../../types/services'
import { ROLE_LABELS } from '../../utils/roles'
import { date, dateTime, money } from '../../utils/format'

type Filters = {
  role: string; name: string; userId: string; distributorName: string; masterDistributorName: string
  dateFrom: string; dateTo: string; status: string
}
const EMPTY: Filters = { role: '', name: '', userId: '', distributorName: '', masterDistributorName: '', dateFrom: '', dateTo: '', status: '' }
const EXPORTS = [
  { report: 'users', label: 'User-wise' }, { report: 'transactions', label: 'Transaction-wise' },
  { report: 'role', label: 'Role-wise' }, { report: 'date', label: 'Date-wise' },
]
const STATUS_TONE: Record<string, 'success' | 'warning' | 'info' | 'neutral'> = { Paid: 'success', Pending: 'warning', Partial: 'info', None: 'neutral' }
const roleLabel = (r: string) => ROLE_LABELS[r as Role] ?? r

function Card({ label, value, accent }: { label: string; value: string; accent?: boolean }) {
  return (
    <Box sx={{ flex: '1 1 150px', minWidth: 140, p: 2, borderRadius: 2, border: `1px solid ${colors.border}`, bgcolor: accent ? colors.indigo50 : 'background.paper' }}>
      <Typography variant="body2" color="text.secondary">{label}</Typography>
      <Typography sx={{ fontWeight: 800, fontSize: 20, mt: 0.5 }}>{value}</Typography>
    </Box>
  )
}

/**
 * Commission Management console. Pick any user, role, distributor or date range in your scope and see the commission
 * earned and every transaction that generated it. Admin sees the whole platform; a distributor only its own subtree.
 */
export function CommissionManagementPage() {
  const [draft, setDraft] = useState<Filters>(EMPTY)
  const [applied, setApplied] = useState<Filters>(EMPTY)
  const [selected, setSelected] = useState<CommissionUserRow | null>(null)
  const [exportReport, setExportReport] = useState('users')
  const [sortKey, setSortKey] = useState<keyof CommissionUserRow>('totalCommission')
  const [sortDir, setSortDir] = useState<'asc' | 'desc'>('desc')
  const [page, setPage] = useState(0)
  const [pageSize, setPageSize] = useState(10)

  const dashParams = useMemo(() => ({
    role: applied.role, userId: applied.userId, name: applied.name, distributorName: applied.distributorName,
    masterDistributorName: applied.masterDistributorName, dateFrom: applied.dateFrom, dateTo: applied.dateTo,
  }), [applied])
  const listParams = useMemo(() => ({ ...dashParams, commissionStatus: applied.status, sort: sortKey, dir: sortDir, page, size: pageSize }),
    [dashParams, applied.status, sortKey, sortDir, page, pageSize])

  const dashboard = useApiData(() => api.get<CommissionDashboard>('/commissions/management/dashboard', dashParams), [JSON.stringify(dashParams)])
  const users = useApiData(() => api.get<CommissionUserPage>('/commissions/management/users', listParams), [JSON.stringify(listParams)])

  // Sorting, status filter and pagination all happen server-side (Java); the API returns one page of rows plus the total.
  const rows = users.data?.rows ?? []
  const total = users.data?.total ?? 0
  const pageCount = Math.max(1, Math.ceil(total / pageSize))
  const roleOptions = (Object.keys(ROLE_LABELS) as Role[]).filter((r) => r !== 'ADMIN')
  const toggleSort = (k: keyof CommissionUserRow) => {
    if (sortKey === k) setSortDir((dir) => (dir === 'asc' ? 'desc' : 'asc'))
    else { setSortKey(k); setSortDir('desc') }
    setPage(0)
  }
  const sortTh = (k: keyof CommissionUserRow, label: string, align: 'left' | 'right' = 'left') => (
    <TableCell align={align} sortDirection={sortKey === k ? sortDir : false}>
      <TableSortLabel active={sortKey === k} direction={sortKey === k ? sortDir : 'asc'} onClick={() => toggleSort(k)}>{label}</TableSortLabel>
    </TableCell>
  )

  const d = dashboard.data
  const set = (k: keyof Filters) => (e: { target: { value: string } }) => setDraft((f) => ({ ...f, [k]: e.target.value }))
  const download = (report: string, fmt: 'xlsx' | 'csv' | 'pdf') =>
    api.download(`/commissions/management/export.${fmt}`, `primepay-commission-${report}.${fmt}`, { ...dashParams, status: applied.status, commissionStatus: applied.status, report })

  return (
    <>
      <PageHeader eyebrow="Wallet" title="Commission management"
        subtitle="Select any user, role or distributor to see their commission earnings and the transactions behind them. Figures are live from the commission ledger." />

      {/* Filters */}
      <Section title="Filters" sx={{ mb: 2 }}>
        <Box sx={{ display: 'grid', gridTemplateColumns: { xs: '1fr', sm: 'repeat(2, 1fr)', md: 'repeat(4, 1fr)' }, gap: 2 }}>
          <TextField label="User name / business" value={draft.name} onChange={set('name')} />
          <TextField label="User ID" value={draft.userId} onChange={set('userId')} placeholder="PP-..." />
          <TextField select label="Role" value={draft.role} onChange={set('role')}>
            <MenuItem value="">All roles</MenuItem>
            {(roleOptions.length ? roleOptions : (Object.keys(ROLE_LABELS) as Role[]).filter((r) => r !== 'ADMIN'))
              .map((r) => <MenuItem key={r} value={r}>{roleLabel(r)}</MenuItem>)}
          </TextField>
          <TextField select label="Commission status" value={draft.status} onChange={set('status')}>
            <MenuItem value="">Any status</MenuItem>
            {['Paid', 'Pending', 'Partial', 'None'].map((s) => <MenuItem key={s} value={s}>{s}</MenuItem>)}
          </TextField>
          <TextField label="Distributor name" value={draft.distributorName} onChange={set('distributorName')} />
          <TextField label="Master distributor name" value={draft.masterDistributorName} onChange={set('masterDistributorName')} />
          <TextField label="Date from" type="date" value={draft.dateFrom} onChange={set('dateFrom')} slotProps={{ inputLabel: { shrink: true } }} />
          <TextField label="Date to" type="date" value={draft.dateTo} onChange={set('dateTo')} slotProps={{ inputLabel: { shrink: true } }} />
        </Box>
        <Box sx={{ display: 'flex', gap: 1, justifyContent: 'flex-end' }}>
          <Button color="inherit" variant="outlined" onClick={() => { setDraft(EMPTY); setApplied(EMPTY) }}>Reset</Button>
          <Button variant="contained" onClick={() => { setApplied(draft); setPage(0) }}>Apply filters</Button>
        </Box>
      </Section>

      {/* Summary cards */}
      <Section title="Commission summary" sx={{ mb: 2 }}>
        {dashboard.loading && !d ? <Box sx={{ display: 'flex', justifyContent: 'center', p: 2 }}><CircularProgress size={28} /></Box> : null}
        {dashboard.error && <Alert severity="error">{dashboard.error}</Alert>}
        {d && (
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
            <Card label="Total commission earned" value={money(d.totalEarned)} accent />
            <Card label="Today's commission" value={money(d.today)} />
            <Card label="This month" value={money(d.thisMonth)} />
            <Card label="Successful transactions" value={String(d.successfulTransactions)} />
            <Card label="Paid commission" value={money(d.paid)} />
            <Card label="Pending commission" value={money(d.pending)} />
            <Card label="Unpaid commission" value={money(d.unpaid)} />
          </Box>
        )}
      </Section>

      {/* User-wise table */}
      <Section title={`User-wise commission${total ? ` · ${total}` : ''}`} padded={false}
        actions={
          <Box sx={{ display: 'flex', gap: 1, alignItems: 'center', flexWrap: 'wrap' }}>
            <TextField select size="small" label="Export report" value={exportReport} onChange={(e) => setExportReport(e.target.value)} sx={{ minWidth: 170 }}>
              {EXPORTS.map((e) => <MenuItem key={e.report} value={e.report}>{e.label}</MenuItem>)}
            </TextField>
            <Button size="small" variant="outlined" onClick={() => download(exportReport, 'xlsx')}>Excel</Button>
            <Button size="small" variant="outlined" onClick={() => download(exportReport, 'csv')}>CSV</Button>
            <Button size="small" variant="outlined" onClick={() => download(exportReport, 'pdf')}>PDF</Button>
          </Box>
        }>
        {users.loading && !users.data ? <Box sx={{ display: 'flex', justifyContent: 'center', p: 3 }}><CircularProgress size={28} /></Box> : null}
        {users.error && <Alert severity="error" sx={{ m: 2 }}>{users.error}</Alert>}
        {users.data && total === 0 && <Typography color="text.secondary" sx={{ px: 2, pb: 2 }}>No commission found for these filters.</Typography>}
        {rows.length > 0 && (
          <Box sx={{ overflowX: 'auto' }}>
            <Table size="small">
              <TableHead>
                <TableRow>
                  {sortTh('accountCode', 'User ID')}
                  {sortTh('name', 'User')}
                  {sortTh('role', 'Role')}
                  <TableCell>Parent</TableCell>
                  {sortTh('totalTransactions', 'Txns', 'right')}
                  {sortTh('successfulTransactions', 'Success', 'right')}
                  {sortTh('totalTransactionAmount', 'Txn amount', 'right')}
                  <TableCell>Rate</TableCell>
                  {sortTh('totalCommission', 'Total', 'right')}
                  {sortTh('paidCommission', 'Paid', 'right')}
                  {sortTh('pendingCommission', 'Pending', 'right')}
                  {sortTh('commissionStatus', 'Status')}
                </TableRow>
              </TableHead>
              <TableBody>
                {rows.map((u) => (
                  <TableRow key={u.accountId} hover sx={{ cursor: 'pointer' }} onClick={() => setSelected(u)}>
                    <TableCell>{u.accountCode}</TableCell>
                    <TableCell><Typography sx={{ fontWeight: 700, fontSize: 13 }}>{u.businessName || u.name}</Typography><Typography variant="caption" color="text.secondary">{u.name}</Typography></TableCell>
                    <TableCell>{roleLabel(u.role)}</TableCell>
                    <TableCell>{u.parentName ? `${u.parentName}` : '—'}</TableCell>
                    <TableCell align="right">{u.totalTransactions}</TableCell>
                    <TableCell align="right">{u.successfulTransactions}</TableCell>
                    <TableCell align="right">{money(u.totalTransactionAmount)}</TableCell>
                    <TableCell>{u.commissionRate}</TableCell>
                    <TableCell align="right">{money(u.totalCommission)}</TableCell>
                    <TableCell align="right">{money(u.paidCommission)}</TableCell>
                    <TableCell align="right">{money(u.pendingCommission)}</TableCell>
                    <TableCell><StatusChip status={u.commissionStatus} tone={STATUS_TONE[u.commissionStatus] ?? 'neutral'} /></TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Box>
        )}
        {total > 0 && (
          <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 2, px: 1.5, py: 1, flexWrap: 'wrap' }}>
            <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
              <Typography variant="caption" color="text.secondary">Rows per page</Typography>
              <TextField select size="small" value={pageSize} onChange={(e) => { setPageSize(Number(e.target.value)); setPage(0) }} sx={{ width: 90 }}>
                {[10, 50, 100, 1000].map((n) => <MenuItem key={n} value={n}>{n}</MenuItem>)}
              </TextField>
              <Typography variant="caption" color="text.secondary">
                {page * pageSize + 1}–{Math.min(total, page * pageSize + pageSize)} of {total}
              </Typography>
            </Box>
            <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
              <Button size="small" disabled={page <= 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>Prev</Button>
              <Typography variant="body2">{page + 1} / {pageCount}</Typography>
              <Button size="small" disabled={page + 1 >= pageCount} onClick={() => setPage((p) => p + 1)}>Next</Button>
            </Box>
          </Box>
        )}
      </Section>

      {selected && <UserDrawer userId={selected.accountId} onClose={() => setSelected(null)} />}
    </>
  )
}

/** Drill-down: profile, hierarchy, totals, rates, date-wise summary, settlements, and the transaction-wise breakdown. */
function UserDrawer({ userId, onClose }: { userId: number; onClose: () => void }) {
  const [page, setPage] = useState(0)
  const [sort, setSort] = useState('date')
  const [txnId, setTxnId] = useState('')
  const [appliedTxnId, setAppliedTxnId] = useState('')
  const detail = useApiData(() => api.get<CommissionUserDetail>(`/commissions/management/users/${userId}`), [userId])
  const txns = useApiData(() => api.get<CommissionTxnPage>(`/commissions/management/users/${userId}/transactions`, { page, size: 10, sort, transactionId: appliedTxnId }), [userId, page, sort, appliedTxnId])

  const u = detail.data
  const t = txns.data
  const pages = t ? Math.max(1, Math.ceil(t.total / t.size)) : 1

  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="lg">
      <DialogTitle sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span>{u ? `${u.businessName || u.name} · ${u.accountCode}` : 'Loading…'}</span>
        <IconButton onClick={onClose} size="small"><CloseOutlined /></IconButton>
      </DialogTitle>
      <DialogContent dividers>
        {detail.loading && !u ? <Box sx={{ display: 'flex', justifyContent: 'center', p: 3 }}><CircularProgress size={28} /></Box> : null}
        {detail.error && <Alert severity="error">{detail.error}</Alert>}
        {u && (
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
            {/* Profile + hierarchy */}
            <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 3 }}>
              <Box sx={{ flex: '1 1 260px' }}>
                <Typography variant="overline" color="text.secondary">Profile</Typography>
                <Typography variant="body2">{roleLabel(u.role)} · <StatusChip status={u.status} /></Typography>
                <Typography variant="body2" color="text.secondary">{u.email ?? '—'}{u.mobile ? ` · ${u.mobile}` : ''}</Typography>
                <Typography variant="body2" sx={{ mt: 1 }}>Parent: {u.parent ? `${u.parent.name} · ${u.parent.code}` : '— (top of chain)'}</Typography>
                <Typography variant="body2" color="text.secondary">Children: {u.children.length ? u.children.map((c) => c.code).join(', ') : 'none'}</Typography>
              </Box>
              <Box sx={{ flex: '2 1 360px', display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
                <Card label="Total commission" value={money(u.totalCommission)} accent />
                <Card label="Paid" value={money(u.paidCommission)} />
                <Card label="Pending" value={money(u.pendingCommission)} />
                <Card label="Txn amount" value={money(u.totalTransactionAmount)} />
                <Card label="Success txns" value={`${u.successfulTransactions}/${u.totalTransactions}`} />
              </Box>
            </Box>

            {/* Applicable rates */}
            <Box>
              <Typography variant="overline" color="text.secondary">Commission rates (how it's calculated)</Typography>
              {u.rates.length === 0 ? <Typography variant="body2" color="text.secondary">No active rate configured for this level.</Typography> : (
                <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1, mt: 0.5 }}>
                  {u.rates.map((r, i) => (
                    <Chip key={i} size="small" variant="outlined"
                      label={`${r.serviceCode}: ${r.calcType === 'FIXED' ? money(r.fixedAmount) + ' flat' : (r.rate ?? 0) + '%'}`} />
                  ))}
                </Box>
              )}
            </Box>

            {/* Transaction-wise breakdown */}
            <Box>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                <Typography variant="overline" color="text.secondary">Transaction-wise commission</Typography>
                <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
                  <TextField size="small" label="Transaction ID" value={txnId} onChange={(e) => setTxnId(e.target.value)}
                    onKeyDown={(e) => { if (e.key === 'Enter') { setPage(0); setAppliedTxnId(txnId) } }} />
                  <TextField size="small" select label="Sort" value={sort} onChange={(e) => setSort(e.target.value)} sx={{ minWidth: 130 }}>
                    <MenuItem value="date">Newest</MenuItem><MenuItem value="date_asc">Oldest</MenuItem>
                    <MenuItem value="amount">Commission ↓</MenuItem><MenuItem value="amount_asc">Commission ↑</MenuItem>
                  </TextField>
                  <Button size="small" variant="outlined" onClick={() => api.download(`/commissions/management/export.xlsx`, `primepay-commission-${u.accountCode}.xlsx`, { report: 'transactions', accountId: userId })}>Export</Button>
                </Box>
              </Box>
              {txns.error && <Alert severity="error" sx={{ mt: 1 }}>{txns.error}</Alert>}
              <Box sx={{ overflowX: 'auto', mt: 1 }}>
                <Table size="small">
                  <TableHead>
                    <TableRow>
                      <TableCell>Transaction</TableCell><TableCell>Date</TableCell><TableCell>Customer</TableCell><TableCell>Type</TableCell>
                      <TableCell align="right">Amount</TableCell><TableCell>Txn status</TableCell><TableCell align="right">Comm %</TableCell>
                      <TableCell align="right">Commission</TableCell><TableCell align="right">Net</TableCell><TableCell>Status</TableCell>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {t && t.rows.length === 0 && <TableRow><TableCell colSpan={10}><Typography color="text.secondary">No commission transactions.</Typography></TableCell></TableRow>}
                    {t?.rows.map((r, i) => (
                      <TableRow key={`${r.transactionId}-${i}`}>
                        <TableCell>{r.transactionRef}</TableCell>
                        <TableCell sx={{ whiteSpace: 'nowrap' }}>{dateTime(r.createdAt)}</TableCell>
                        <TableCell>{r.customer ?? '—'}</TableCell>
                        <TableCell>{r.transactionType}</TableCell>
                        <TableCell align="right">{money(r.transactionAmount)}</TableCell>
                        <TableCell><StatusChip status={r.transactionStatus} /></TableCell>
                        <TableCell align="right">{r.commissionPercent != null ? `${r.commissionPercent}%` : '—'}</TableCell>
                        <TableCell align="right">{money(r.commissionAmount)}</TableCell>
                        <TableCell align="right">{money(r.netCommission)}</TableCell>
                        <TableCell><StatusChip status={r.commissionStatus} /></TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </Box>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mt: 1 }}>
                <Typography variant="caption" color="text.secondary">{t ? `${t.total} commission entries` : ''}</Typography>
                <Box sx={{ display: 'flex', gap: 1, alignItems: 'center' }}>
                  <Button size="small" disabled={page <= 0} onClick={() => setPage((p) => Math.max(0, p - 1))}>Prev</Button>
                  <Typography variant="body2">{page + 1} / {pages}</Typography>
                  <Button size="small" disabled={page + 1 >= pages} onClick={() => setPage((p) => p + 1)}>Next</Button>
                </Box>
              </Box>
            </Box>

            <Divider />
            {/* Date-wise + settlements */}
            <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 3 }}>
              <Box sx={{ flex: '1 1 300px' }}>
                <Typography variant="overline" color="text.secondary">Date-wise commission</Typography>
                {u.dateSummary.length === 0 ? <Typography variant="body2" color="text.secondary">None yet.</Typography> : (
                  <Table size="small"><TableBody>
                    {u.dateSummary.slice(0, 10).map((row) => (
                      <TableRow key={row.date}><TableCell>{date(row.date)}</TableCell><TableCell align="right">{row.transactions} txns</TableCell><TableCell align="right">{money(row.commission)}</TableCell></TableRow>
                    ))}
                  </TableBody></Table>
                )}
              </Box>
              <Box sx={{ flex: '1 1 300px' }}>
                <Typography variant="overline" color="text.secondary">Settlement history (commission → main)</Typography>
                {u.settlements.length === 0 ? <Typography variant="body2" color="text.secondary">No settlements yet.</Typography> : (
                  <Table size="small"><TableBody>
                    {u.settlements.slice(0, 10).map((s) => (
                      <TableRow key={s.reference}><TableCell>{s.reference}</TableCell><TableCell sx={{ whiteSpace: 'nowrap' }}>{dateTime(s.at)}</TableCell><TableCell align="right">{money(s.amount)}</TableCell></TableRow>
                    ))}
                  </TableBody></Table>
                )}
              </Box>
            </Box>
          </Box>
        )}
      </DialogContent>
    </Dialog>
  )
}
