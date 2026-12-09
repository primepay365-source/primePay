import { Alert, Box, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, MenuItem, TextField, Typography } from '@mui/material'
import { useState } from 'react'
import { PageHeader } from '../../components/common/PageHeader'
import { ErrorCard, LoadingCard } from '../../components/common/PageState'
import { Section } from '../../components/common/Section'
import { errorMessage, useApiData } from '../../hooks/useApiData'
import { useAuth } from '../../hooks/useAuth'
import { api } from '../../services/api'
import { colors } from '../../theme/tokens'
import type { SupportTicket, TicketStatus } from '../../types/services'
import { dateTime } from '../../utils/format'

const STATUS_META: Record<TicketStatus, { label: string; color: 'warning' | 'info' | 'success' }> = {
  OPEN: { label: 'Open', color: 'warning' },
  IN_PROGRESS: { label: 'In progress', color: 'info' },
  RESOLVED: { label: 'Resolved', color: 'success' },
}
const FILTERS: Array<TicketStatus | 'ALL'> = ['ALL', 'OPEN', 'IN_PROGRESS', 'RESOLVED']

/** Help & Support: agents raise issues and track them; a Platform Admin triages and resolves. */
export function SupportPage() {
  const { user } = useAuth()
  const list = useApiData(() => api.get<SupportTicket[]>('/support/tickets'), [])
  const [subject, setSubject] = useState('')
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [filter, setFilter] = useState<TicketStatus | 'ALL'>('ALL')
  const [managing, setManaging] = useState<SupportTicket | null>(null)

  const isAdmin = user?.role === 'ADMIN'
  const tickets = list.data ?? []
  const counts = {
    ALL: tickets.length,
    OPEN: tickets.filter((t) => t.status === 'OPEN').length,
    IN_PROGRESS: tickets.filter((t) => t.status === 'IN_PROGRESS').length,
    RESOLVED: tickets.filter((t) => t.status === 'RESOLVED').length,
  }
  const shown = filter === 'ALL' ? tickets : tickets.filter((t) => t.status === filter)

  async function raise() {
    setBusy(true)
    setError(null)
    try {
      await api.post('/support/tickets', { subject: subject.trim(), message: message.trim() })
      setSubject('')
      setMessage('')
      list.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader eyebrow="Account" title="Help & Support" subtitle={isAdmin ? 'Triage and resolve the tickets your network raises.' : 'Raise and track issues with your transactions.'} />
      {!isAdmin && (
        <Section title="Raise an issue">
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
            <TextField label="Subject" value={subject} onChange={(e) => setSubject(e.target.value.slice(0, 160))} placeholder="e.g. Payout stuck as pending" />
            <TextField label="Describe the issue" value={message} onChange={(e) => setMessage(e.target.value.slice(0, 2000))} multiline minRows={3} />
            {error && <Alert severity="error">{error}</Alert>}
            <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
              <Button variant="contained" disabled={busy || subject.trim().length < 3 || message.trim().length < 5} onClick={raise}>{busy ? 'Raising…' : 'Raise ticket'}</Button>
            </Box>
          </Box>
        </Section>
      )}

      <Box role="group" aria-label="Filter tickets" sx={{ display: 'flex', gap: 1, flexWrap: 'wrap' }}>
        {FILTERS.map((f) => (
          <Chip key={f} label={`${f === 'ALL' ? 'All' : STATUS_META[f].label} · ${counts[f]}`} onClick={() => setFilter(f)}
            color={filter === f ? 'secondary' : 'default'} variant={filter === f ? 'filled' : 'outlined'} aria-pressed={filter === f} sx={{ height: 36, fontWeight: 500 }} />
        ))}
      </Box>

      {list.error && <ErrorCard message={list.error} onRetry={list.reload} />}
      {list.loading && !list.data && <LoadingCard rows={4} />}
      {list.data && (
        <Section title={isAdmin ? 'All tickets' : 'Your tickets'}>
          {shown.length === 0 && <Typography color="text.secondary" variant="body2">No tickets{filter !== 'ALL' ? ` that are ${STATUS_META[filter as TicketStatus].label.toLowerCase()}` : ' yet'}.</Typography>}
          <Box sx={{ display: 'flex', flexDirection: 'column', gap: 1.5 }}>
            {shown.map((t) => (
              <Box key={t.id} sx={{ p: 2, borderRadius: 2, border: `1px solid ${colors.border}`, display: 'flex', flexDirection: 'column', gap: 0.75 }}>
                <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, flexWrap: 'wrap' }}>
                  <Typography sx={{ fontWeight: 700 }}>{t.subject}</Typography>
                  <Chip size="small" label={STATUS_META[t.status].label} color={STATUS_META[t.status].color} />
                  <Box component="span" sx={{ fontFamily: 'ui-monospace, monospace', fontSize: 12, color: 'text.secondary', ml: 'auto' }}>{t.ticketRef}</Box>
                </Box>
                <Typography variant="body2" color="text.secondary" sx={{ whiteSpace: 'pre-wrap' }}>{t.message}</Typography>
                <Typography variant="caption" color="text.secondary">
                  {isAdmin && t.raiserCode ? `${t.raiserName} · ${t.raiserCode} · ` : ''}Raised {dateTime(t.createdAt)}
                </Typography>
                {t.adminNote && <Alert severity={t.status === 'RESOLVED' ? 'success' : 'info'} sx={{ py: 0 }}>{t.adminNote}</Alert>}
                {isAdmin && t.status !== 'RESOLVED' && (
                  <Box sx={{ display: 'flex', gap: 1, mt: 0.5 }}>
                    <Button size="small" variant="outlined" onClick={() => setManaging(t)}>Update status</Button>
                  </Box>
                )}
              </Box>
            ))}
          </Box>
        </Section>
      )}

      {managing && <ManageDialog ticket={managing} onClose={() => setManaging(null)} onDone={() => { setManaging(null); list.reload() }} />}
    </>
  )
}

function ManageDialog({ ticket, onClose, onDone }: { ticket: SupportTicket; onClose: () => void; onDone: () => void }) {
  const [status, setStatus] = useState<TicketStatus>(ticket.status === 'OPEN' ? 'IN_PROGRESS' : 'RESOLVED')
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function submit() {
    setBusy(true)
    setError(null)
    try {
      await api.patch(`/support/tickets/${ticket.id}`, { status, note: note.trim() || null })
      onDone()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="sm">
      <DialogTitle sx={{ fontWeight: 700 }}>Update {ticket.ticketRef}</DialogTitle>
      <DialogContent sx={{ display: 'flex', flexDirection: 'column', gap: 2, pt: '8px !important' }}>
        <TextField select label="Status" value={status} onChange={(e) => setStatus(e.target.value as TicketStatus)}>
          <MenuItem value="IN_PROGRESS">In progress</MenuItem>
          <MenuItem value="RESOLVED">Resolved</MenuItem>
        </TextField>
        <TextField label="Note to the agent (optional)" value={note} onChange={(e) => setNote(e.target.value.slice(0, 2000))} multiline minRows={2} />
        {error && <Alert severity="error">{error}</Alert>}
      </DialogContent>
      <DialogActions sx={{ px: 3, pb: 2.5 }}>
        <Button onClick={onClose} color="inherit" variant="outlined">Cancel</Button>
        <Button onClick={submit} variant="contained" disabled={busy}>{busy ? 'Saving…' : 'Update ticket'}</Button>
      </DialogActions>
    </Dialog>
  )
}
