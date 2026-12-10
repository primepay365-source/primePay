import { Alert, Box, Button, Chip, Link, MenuItem, TextField } from '@mui/material'
import type { ColumnDef } from '@tanstack/react-table'
import { useEffect, useState } from 'react'
import { Link as RouterLink, useNavigate } from 'react-router-dom'
import { ConfirmDialog } from '../../components/common/ConfirmDialog'
import { PageHeader } from '../../components/common/PageHeader'
import { ErrorCard, LoadingCard } from '../../components/common/PageState'
import { RoleChip } from '../../components/common/RoleChip'
import { Section } from '../../components/common/Section'
import { StatusChip } from '../../components/common/StatusChip'
import { DataTable } from '../../components/tables/DataTable'
import { useApiData } from '../../hooks/useApiData'
import { useAuth } from '../../hooks/useAuth'
import { api } from '../../services/api'
import type { Role } from '../../types/auth'
import type { AccountStatus, UserRow } from '../../types/domain'
import { CREATABLE } from '../../utils/hierarchy'
import { amount, date } from '../../utils/format'
import { ROLE_LABELS } from '../../utils/roles'

/** Roles each role may suspend/reactivate (matches the API rules). */
const MANAGEABLE: Record<Role, Role[]> = {
  ADMIN: ['SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  SUPER_DISTRIBUTOR: ['MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  MASTER_DISTRIBUTOR: ['DISTRIBUTOR', 'RETAILER'],
  DISTRIBUTOR: ['RETAILER'],
  RETAILER: [],
}

export function UsersPage() {
  const { user, switchTo } = useAuth()
  const navigate = useNavigate()
  const [role, setRole] = useState<Role | ''>('')
  const [status, setStatus] = useState<AccountStatus | ''>('')
  const [q, setQ] = useState('')
  const [query, setQuery] = useState('')
  const [statusTarget, setStatusTarget] = useState<UserRow | null>(null)

  useEffect(() => {
    const t = setTimeout(() => setQuery(q), 300)
    return () => clearTimeout(t)
  }, [q])

  const counts = useApiData(() => api.get<Record<Role, number>>('/users/counts'), [])
  const list = useApiData(() => api.get<UserRow[]>('/users', { role, status, q: query }), [role, status, query])
  if (!user) return null
  const total = Object.values(counts.data ?? {}).reduce((a, b) => a + b, 0)
  const tabs: Array<[Role | '', string, number]> = [['', 'All roles', total],
    ...(['SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'] as Role[])
      .filter((r) => (counts.data?.[r] ?? 0) > 0 || CREATABLE[user.role].includes(r))
      .map((r) => [r, ROLE_LABELS[r], counts.data?.[r] ?? 0] as [Role, string, number])]

  async function viewAs(row: UserRow) {
    try {
      await switchTo(row.id, user!.displayName)
      navigate('/dashboard')
    } catch { /* error is shown in the app-wide popup */ }
  }

  const columns: ColumnDef<UserRow, unknown>[] = [
    {
      id: 'name', header: 'User', accessorKey: 'displayName',
      cell: ({ row }) => (
        <Box sx={{ display: 'flex', flexDirection: 'column' }}>
          <Link component={RouterLink} to={`/users/${row.original.id}`} sx={{ fontWeight: 600, color: 'text.primary' }}>{row.original.displayName}</Link>
          <Box component="span" sx={{ fontSize: 12, color: 'text.secondary' }}>{row.original.businessName ?? row.original.username}</Box>
        </Box>
      ),
    },
    { id: 'code', header: 'User ID', accessorKey: 'accountCode' },
    { id: 'role', header: 'Role', accessorKey: 'role', cell: ({ getValue }) => <RoleChip role={getValue() as Role} /> },
    { id: 'parent', header: 'Parent', accessorKey: 'parentCode' },
    { id: 'wallet', header: 'Wallet (₹)', accessorKey: 'walletBalance', cell: ({ getValue }) => amount(getValue() as number) },
    { id: 'status', header: 'Status', accessorKey: 'status', cell: ({ getValue }) => <StatusChip status={getValue() as string} /> },
    { id: 'joined', header: 'Joined', accessorKey: 'createdAt', cell: ({ getValue }) => date(getValue() as string) },
    {
      id: 'actions', header: '', enableSorting: false,
      cell: ({ row }) => (
        <Box sx={{ display: 'flex', gap: 1, justifyContent: 'flex-end' }}>
          <Button size="small" variant="outlined" color="inherit" component={RouterLink} to={`/users/${row.original.id}`} sx={{ minHeight: 36 }}>View</Button>
          {user.role === 'ADMIN' && row.original.role !== 'ADMIN' && row.original.status === 'ACTIVE' && (
            <Button size="small" variant="contained" sx={{ minHeight: 36 }} onClick={() => viewAs(row.original)}>View as</Button>
          )}
          {MANAGEABLE[user.role].includes(row.original.role) && ['ACTIVE', 'SUSPENDED', 'INACTIVE'].includes(row.original.status) && (
            <Button size="small" variant="outlined" color={row.original.status === 'ACTIVE' ? 'error' : 'success'} sx={{ minHeight: 36 }} onClick={() => setStatusTarget(row.original)}>
              {row.original.status === 'ACTIVE' ? 'Suspend' : 'Reactivate'}
            </Button>
          )}
        </Box>
      ),
    },
  ]

  return (
    <>
      <PageHeader
        eyebrow="Network"
        title={user.role === 'ADMIN' ? 'User management' : 'My network'}
        subtitle={`${total} accounts you can see · you can only manage accounts below you`}
        actions={
          <>
            <Button variant="outlined" color="inherit" onClick={() => api.download('/users/export.csv', 'primepay-users.csv', { role, status, q: query })}>Export CSV</Button>
            {/* Every user is created through the full onboarding wizard (KYC, bank, agreement), then approved. */}
            {CREATABLE[user.role].length > 0 && <Button variant="contained" component={RouterLink} to="/distributors/register">Add user</Button>}
          </>
        }
      />
      <Section>
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
          <TextField label="Search" placeholder="Name, user ID, mobile or email" value={q} onChange={(e) => setQ(e.target.value)} sx={{ flex: '1 1 260px' }} size="small" />
          <TextField select label="Status" value={status} onChange={(e) => setStatus(e.target.value as AccountStatus | '')} size="small" sx={{ minWidth: 180 }}>
            <MenuItem value="">All statuses</MenuItem>
            {['ACTIVE', 'PENDING_APPROVAL', 'SUSPENDED', 'INACTIVE', 'REJECTED'].map((s) => <MenuItem key={s} value={s}>{s.replace('_', ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase())}</MenuItem>)}
          </TextField>
        </Box>
        <Box role="group" aria-label="Filter by role" sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}>
          {tabs.map(([r, label, n]) => (
            <Chip key={label} label={`${label} · ${n}`} onClick={() => setRole(r)} color={role === r ? 'secondary' : 'default'} variant={role === r ? 'filled' : 'outlined'} aria-pressed={role === r} sx={{ height: 36, fontWeight: 500 }} />
          ))}
        </Box>
      </Section>
      {list.error && <ErrorCard message={list.error} onRetry={list.reload} />}
      {list.loading && !list.data && <LoadingCard />}
      {list.data && (
        <Section padded={false}>
          <DataTable data={list.data} columns={columns} numeric={['wallet']} caption="Users" emptyTitle="No accounts match" emptyHint="Change the filters, or add the first account below you." />
        </Section>
      )}
      {statusTarget && (
        <StatusDialog target={statusTarget} onClose={() => setStatusTarget(null)} onDone={() => list.reload()} />
      )}
    </>
  )
}

function StatusDialog({ target, onClose, onDone }: { target: UserRow; onClose: () => void; onDone: () => void }) {
  const suspending = target.status === 'ACTIVE'
  const [reason, setReason] = useState('')
  return (
    <ConfirmDialog
      open
      title={suspending ? `Suspend ${target.displayName}?` : `Reactivate ${target.displayName}?`}
      confirmLabel={suspending ? 'Suspend account' : 'Reactivate'}
      danger={suspending}
      disabled={!reason.trim()}
      onClose={onClose}
      onConfirm={async () => {
        await api.patch(`/users/${target.id}/status`, { status: suspending ? 'SUSPENDED' : 'ACTIVE', reason })
        onDone()
      }}
    >
      <Alert severity={suspending ? 'warning' : 'info'}>
        {suspending
          ? "They won't be able to sign in or move money. Their wallet balance is held, and accounts below them keep working."
          : 'They can sign in and transact again straight away.'}
      </Alert>
      <TextField label="Reason (saved to the audit log)" value={reason} onChange={(e) => setReason(e.target.value)} multiline minRows={2} required />
    </ConfirmDialog>
  )
}
