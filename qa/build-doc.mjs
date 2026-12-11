// Builds the PrimePay training handbook PDF from out-doc/manifest.json (screenshots + explanations).
import PDFDocument from 'pdfkit'
import { createWriteStream, readFileSync, existsSync } from 'node:fs'
import { join } from 'node:path'

const OUT = join(import.meta.dirname, 'out-doc')
const manifest = JSON.parse(readFileSync(join(OUT, 'manifest.json'), 'utf8'))
const DELIVER = join(import.meta.dirname, 'deliverables')
const outFile = join(DELIVER, 'PrimePay-Training-Guide.pdf')

const NAVY = '#15284A', INK = '#1B2733', MUTE = '#566675', GOLD = '#B9792A', LINE = '#E3E9F0', PANEL = '#F4F7FA'
const doc = new PDFDocument({ size: 'A4', margins: { top: 50, bottom: 56, left: 50, right: 50 }, bufferPages: true })
doc.pipe(createWriteStream(outFile))
const W = doc.page.width, H = doc.page.height, M = 50, CW = W - 2 * M

function heading(text, size, color = NAVY, font = 'Helvetica-Bold') {
  doc.font(font).fontSize(size).fillColor(color).text(text, { width: CW })
}

// ---------------------------------------------------------------- cover
doc.rect(0, 0, W, H).fill(NAVY)
doc.fillColor('#E8A33D').font('Helvetica-Bold').fontSize(13).text('PRIMEPAY', M, 150, { characterSpacing: 2 })
doc.fillColor('#FFFFFF').font('Helvetica-Bold').fontSize(34).text('Application Training Guide', M, 185, { width: CW })
doc.fillColor('#9FC0D8').font('Helvetica').fontSize(15).text('A screen-by-screen walkthrough for new team members', M, 240, { width: CW })
doc.rect(M, 290, 90, 3).fill('#E8A33D')
doc.fillColor('#C7D3E2').font('Helvetica').fontSize(11).text(
  'PrimePay is a multi-level distribution wallet platform. Money and commission flow up a hierarchy, from the ' +
  'retailer who serves the customer to the company at the top. This guide shows every screen each role uses.',
  M, 315, { width: CW - 60, lineGap: 4 })
doc.fillColor('#8699B4').font('Helvetica-Oblique').fontSize(10).text('Payments are simulated for training — no real money moves.', M, H - 110, { width: CW })
doc.fillColor('#8699B4').font('Helvetica').fontSize(10).text('Generated ' + new Date().toISOString().slice(0, 10), M, H - 90)

// ---------------------------------------------------------------- how it works
doc.addPage()
heading('Before you start: how PrimePay fits together', 20)
doc.moveDown(0.6)
const bullet = (title, body) => {
  const y = doc.y
  doc.font('Helvetica-Bold').fontSize(12).fillColor(INK).text(title, M, y, { width: CW })
  doc.font('Helvetica').fontSize(11).fillColor(MUTE).text(body, { width: CW, lineGap: 3 })
  doc.moveDown(0.7)
}
bullet('The hierarchy', 'Company / Platform Admin → Super Distributor → Master Distributor → Distributor → Retailer → Customer. Each level sits under the one above it. A level can create and manage only the levels beneath it.')
bullet('Who does what', 'The Platform Admin runs the platform and sets the rules but does no business. Distributors (Super, Master, Distributor) build and manage a network. The Retailer is the shop that actually serves the end customer.')
bullet('How money moves', 'A retailer loads money into its wallet through the payment gateway, then uses it to pay bills or withdraw to a bank. Every balance change is written to a ledger, and reconciliation proves the wallet totals match the ledger.')
bullet('How commission works', 'On each transaction the configured commission is split and credited automatically up the chain — never down. When middle levels are vacant (a retailer sits directly under a higher level), those shares roll up to the nearest upline. Rates are set by the Platform Admin.')
bullet('Signing in', 'Sign-in is two steps: email or mobile plus password, then a one-time code sent by email or SMS. The dashboard opens only after the code is verified.')
bullet('How to read this guide', 'Each screen below has a picture and a short note: what it is, who uses it, and what to do there. Screens are grouped by role. If anything looks different in the live app, trust the live app — data and layout evolve.')

// ---------------------------------------------------------------- one page per screen
let lastSection = ''
let sectionNo = 0
for (const s of manifest) {
  if (!existsSync(s.file)) continue
  doc.addPage()
  if (s.section !== lastSection) {
    sectionNo++
    lastSection = s.section
  }
  // eyebrow: section
  doc.font('Helvetica-Bold').fontSize(10).fillColor(GOLD).text(s.section.toUpperCase(), M, M, { characterSpacing: 1.5 })
  doc.font('Helvetica-Bold').fontSize(19).fillColor(NAVY).text(s.title, M, doc.y + 2, { width: CW })
  const imgTop = doc.y + 10
  const maxImgH = H - imgTop - 150 // leave room for the explanation + footer
  // framed screenshot
  try {
    doc.image(s.file, M, imgTop, { fit: [CW, maxImgH], align: 'center' })
  } catch { /* skip a bad image */ }
  // explanation block near the bottom
  const expY = H - 128
  doc.rect(M, expY, CW, 0.8).fill(LINE)
  doc.font('Helvetica').fontSize(11.5).fillColor(INK).text(s.explanation, M, expY + 12, { width: CW, lineGap: 3.5 })
}

// ---------------------------------------------------------------- footers (page numbers)
const range = doc.bufferedPageRange()
for (let i = 1; i < range.count; i++) {
  doc.switchToPage(i)
  doc.font('Helvetica').fontSize(8.5).fillColor('#9AA6B2')
  doc.text('PrimePay — Application Training Guide', M, H - 34, { width: CW / 2, lineBreak: false })
  doc.text(String(i + 1), M + CW / 2, H - 34, { width: CW / 2, align: 'right', lineBreak: false })
}

doc.end()
console.log('WROTE', outFile, 'from', manifest.length, 'screens')
