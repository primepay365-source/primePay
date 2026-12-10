import { Box, TextField, Typography } from '@mui/material'
import type { ColumnDef } from '@tanstack/react-table'
import { useState } from 'react'
import { PageHeader } from '../../components/common/PageHeader'
import { ErrorCard, LoadingCard } from '../../components/common/PageState'
import { RoleChip } from '../../components/common/RoleChip'
import { Section } from '../../components/common/Section'
import { DataTable } from '../../components/tables/DataTable'
import { useApiData } from '../../hooks/useApiData'
import { useAuth } from '../../hooks/useAuth'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { Role } from '../../types/auth'
import type { TeamBusiness, TeamRow } from '../../types/services'
import { amount, count, money } from '../../utils/format'

function Stat({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <Box sx={{ flex: '1 1 150px', p: 1.75, borderRadius: 2, border: `1px solid ${colors.border}` }}>
      <Typography variant="caption" color="text.secondary" sx={{ fontWeight: 600 }}>{label}</Typography>
      <Typography sx={{ fontSize: 24, fontWeight: 800, fontVariantNumeric: 'tabular-nums' }}>{value}</Typography>
      {hint && <Typography variant="caption" color="text.secondary">{hint}</Typography>}
    </Box>
  )
}

/** Business volume by channel across the whole network, with the commission you earned from each account. */
export function TeamBusinessPage() {
  const { data, error, loading, reload } = useApiData(() => api.get<TeamBusiness>('/reports/team-business'), [])
  const [q, setQ] = useState('')
  const role = useAuth().user?.role

  const rows = (data?.rows ?? []).filter((r) => {
    const s = q.trim().toLowerCase()
    return !s || [r.name, r.code, r.parentName, r.parentCode].some((v) => (v ?? '').toLowerCase().includes(s))
  })

  const columns: ColumnDef<TeamRow, unknown>[] = [
    {
      id: 'name', header: 'Agent', accessorKey: 'name',
      cell: ({ row }) => (
        <Box sx={{ display: 'flex', flexDirection: 'column' }}>
          <Typography sx={{ fontWeight: 600 }}>{row.original.name}</Typography>
          <Box component="span" sx={{ fontSize: 12, color: 'text.secondary', fontFamily: 'ui-monospace, monospace' }}>{row.original.code}</Box>
        </Box>
      ),
    },
    { id: 'role', header: 'Role', accessorKey: 'role', cell: ({ getValue }) => <RoleChip role={getValue() as Role} /> },
    { id: 'parent', header: 'Parent', accessorKey: 'parentCode', cell: ({ row }) => row.original.parentCode ? `${row.original.parentCode}` : '—' },
    { id: 'payin', header: 'Pay-in (₹)', accessorKey: 'payin', cell: ({ getValue }) => amount(getValue() as number) },
    { id: 'pos', header: 'POS (₹)', accessorKey: 'pos', cell: ({ getValue }) => amount(getValue() as number) },
    { id: 'bbps', header: 'BBPS (₹)', accessorKey: 'bbps', cell: ({ getValue }) => amount(getValue() as number) },
    { id: 'payout', header: 'Payout (₹)', accessorKey: 'payout', cell: ({ getValue }) => amount(getValue() as number) },
    {
      id: 'myCommission', header: 'Your commission (₹)', accessorKey: 'myCommission',
      cell: ({ getValue }) => <Box component="span" sx={{ color: colors.successText, fontWeight: 600 }}>{amount(getValue() as number)}</Box>,
    },
  ]

  return (
    <>
      <PageHeader eyebrow="Network" title="Team business" subtitle="Your network's transactions and volume by channel, with the commission you've earned from each account." />
      {error && <ErrorCard message={error} onRetry={reload} />}
      {loading && !data && <LoadingCard rows={5} />}
      {data && (
        <>
          <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 1.5 }}>
            <Stat label="Total accounts" value={count(data.summary.totalAccounts)} hint={`${count(data.summary.activeAccounts)} active`} />
            {/* Only levels that can sit below the signed-in role: an SD has no SDs below it, and so on. */}
            {role === 'ADMIN' && <Stat label="Super Distributors" value={count(data.summary.superDistributors)} />}
            {(role === 'ADMIN' || role === 'SUPER_DISTRIBUTOR') && <Stat label="Master Distributors" value={count(data.summary.masterDistributors)} />}
            {role !== 'DISTRIBUTOR' && <Stat label="Distributors" value={count(data.summary.distributors)} />}
            <Stat label="Retailers" value={count(data.summary.retailers)} />
            <Stat label="Commission from network" value={money(data.rows.reduce((s, r) => s + r.myCommission, 0))} />
          </Box>
          <Section
            title="Accounts"
            padded={false}
            actions={<TextField size="small" placeholder="Search name, ID or parent" value={q} onChange={(e) => setQ(e.target.value)} sx={{ minWidth: 240 }} />}
          >
            <DataTable data={rows} columns={columns} numeric={['payin', 'pos', 'bbps', 'payout', 'myCommission']} caption="Team business"
              emptyTitle="No accounts in your network" emptyHint="Onboard accounts below you to see their business here." />
          </Section>
        </>
      )}
    </>
  )
}
