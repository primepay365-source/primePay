import { Box, Button, MenuItem, TextField, Typography } from '@mui/material'
import PictureAsPdfOutlined from '@mui/icons-material/PictureAsPdfOutlined'
import TableChartOutlined from '@mui/icons-material/TableChartOutlined'
import { useState } from 'react'
import { PageHeader } from '../../components/common/PageHeader'
import { Section } from '../../components/common/Section'
import { api } from '../../services/api'
import { todayIso } from '../../utils/format'

/** Generate downloadable statements. The funds statement is produced as a real PDF (OpenPDF) server-side. */
export function PdfGenerationPage() {
  const [from, setFrom] = useState(todayIso(-29))
  const [to, setTo] = useState(todayIso())
  const [direction, setDirection] = useState('')

  return (
    <>
      <PageHeader eyebrow="Account" title="PDF generation" subtitle="Download your funds statement for a period as a PDF (or CSV). Development build — figures are simulated." />
      <Section title="Funds statement">
        <Box sx={{ display: 'flex', flexWrap: 'wrap', gap: 2, alignItems: 'center' }}>
          <TextField size="small" type="date" label="From" value={from} onChange={(e) => setFrom(e.target.value)} />
          <TextField size="small" type="date" label="To" value={to} onChange={(e) => setTo(e.target.value)} />
          <TextField size="small" select label="Entries" value={direction} onChange={(e) => setDirection(e.target.value)} sx={{ minWidth: 150 }}>
            <MenuItem value="">All</MenuItem>
            <MenuItem value="CR">Credits</MenuItem>
            <MenuItem value="DR">Debits</MenuItem>
          </TextField>
        </Box>
        <Box sx={{ display: 'flex', gap: 1.5, flexWrap: 'wrap', mt: 1 }}>
          <Button variant="contained" startIcon={<PictureAsPdfOutlined />}
            onClick={() => api.download('/wallets/statement.pdf', 'primepay-statement.pdf', { from, to, direction })}>Download PDF</Button>
          <Button variant="outlined" color="inherit" startIcon={<TableChartOutlined />}
            onClick={() => api.download('/wallets/statement.csv', 'primepay-statement.csv', { from, to, direction })}>Download CSV</Button>
        </Box>
        <Typography variant="caption" color="text.secondary">The statement lists every ledger entry (credits and debits) with the running balance for the selected period.</Typography>
      </Section>
    </>
  )
}
