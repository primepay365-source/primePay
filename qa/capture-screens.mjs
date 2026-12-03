// Captures clean full-page screenshots of every PrimePay screen, per role, for the training handbook.
// Drives the deployed app on :8080 with real two-step sign-in (OTP read from the dev log). Writes JPEGs +
// out-doc/manifest.json (name, title, section, explanation) for build-doc.mjs.
import { chromium } from 'playwright-core'
import { mkdirSync, readFileSync, writeFileSync, rmSync, statSync } from 'node:fs'
import { join } from 'node:path'

const OUT = join(import.meta.dirname, 'out-doc')
const SHOTS = join(OUT, 'screens')
rmSync(OUT, { recursive: true, force: true })
mkdirSync(SHOTS, { recursive: true })

const env = Object.fromEntries(readFileSync(join(import.meta.dirname, '..', '.env'), 'utf8').split(/\r?\n/).filter((l) => l && !l.startsWith('#')).map((l) => l.split(/=(.*)/s).slice(0, 2)))
const ADMIN_PW = env.APP_DEV_BOOTSTRAP_PASSWORD
const SEED_PW = env.APP_DEV_SEED_PASSWORD
const WEB = 'http://localhost:8080'
const CHROME = process.env.CHROME_PATH || 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const LOG = join(process.env.TEMP || process.env.TMP || '.', 'primepay-api.log')

const logSize = () => { try { return statSync(LOG).size } catch { return 0 } }
async function otpSince(pos, tries = 80) {
  for (let i = 0; i < tries; i++) {
    try {
      const chunk = readFileSync(LOG, 'utf8').slice(pos)
      const m = [...chunk.matchAll(/code for [^:]*:\s*(\d{4,8})\b/g)]
      if (m.length) return m[m.length - 1][1]
    } catch { /* not ready */ }
    await new Promise((s) => setTimeout(s, 150))
  }
  throw new Error('OTP not found in log')
}

const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ['--force-device-scale-factor=1'] })
const context = await browser.newContext({ viewport: { width: 1366, height: 900 }, deviceScaleFactor: 1.5, locale: 'en-IN' })
const page = await context.newPage()
page.setDefaultTimeout(15000)

const manifest = []
let n = 0
async function shot(section, title, explanation) {
  await page.waitForLoadState('networkidle').catch(() => {})
  await page.waitForTimeout(700)
  const name = String(++n).padStart(2, '0') + '-' + title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')
  const file = join(SHOTS, name + '.jpg')
  await page.screenshot({ path: file, fullPage: true, type: 'jpeg', quality: 80 })
  manifest.push({ section, title, file, explanation })
  console.log('shot', name)
}
async function go(path) {
  await page.goto(WEB + path)
  await page.waitForLoadState('networkidle').catch(() => {})
  await page.waitForTimeout(500)
}
async function login(identifier, password) {
  await page.goto(WEB + '/login')
  await page.getByRole('textbox', { name: 'Email or mobile number' }).fill(identifier)
  await page.getByRole('textbox', { name: 'Password', exact: true }).fill(password)
  const pos = logSize()
  await page.getByRole('button', { name: 'Continue' }).click()
  await page.getByRole('textbox', { name: 'One-time code' }).waitFor()
  const otp = await otpSince(pos)
  await page.getByRole('textbox', { name: 'One-time code' }).fill(otp)
  await page.getByRole('button', { name: 'Verify and sign in' }).click()
  await page.waitForURL('**/dashboard')
  await page.waitForLoadState('networkidle').catch(() => {})
}
async function signOut() {
  await go('/dashboard')
  await page.getByText('Sign out', { exact: true }).click().catch(() => {})
  await page.waitForURL('**/login').catch(() => {})
}

try {
  // ---------------------------------------------------------------- Signing in
  await page.goto(WEB + '/login')
  await shot('Signing in', 'The sign-in screen', 'Everyone starts here. A user types the email address or mobile number on their account and their password, then taps Continue. This is step 1 of a two-step sign-in: the password alone never signs anyone in.')

  // Reach the OTP step (as the Platform Admin, who has both email and mobile, so both options show).
  await page.getByRole('textbox', { name: 'Email or mobile number' }).fill('admin@primepay.local')
  await page.getByRole('textbox', { name: 'Password', exact: true }).fill(ADMIN_PW)
  const pos = logSize()
  await page.getByRole('button', { name: 'Continue' }).click()
  await page.getByRole('textbox', { name: 'One-time code' }).waitFor()
  await page.waitForTimeout(400)
  await shot('Signing in', 'The one-time code step', 'Step 2. A 6-digit code is sent to the account. The user can choose to receive it by Email OTP or Mobile OTP, enter it, and verify. Resend is available after a short countdown. Only after the code is verified does the dashboard open.')

  const otp = await otpSince(pos)
  await page.getByRole('textbox', { name: 'One-time code' }).fill(otp)
  await page.getByRole('button', { name: 'Verify and sign in' }).click()
  await page.waitForURL('**/dashboard')

  // ---------------------------------------------------------------- Platform Admin
  await go('/dashboard')
  await shot('Platform Admin', 'Platform Admin dashboard', 'The Platform Admin runs the whole platform. The dashboard shows how many accounts exist at each level and the total commission the company has earned. Admins configure the system but do no business of their own.')
  await go('/users')
  await shot('Platform Admin', 'User management', 'Every account on the platform. The Admin can search, filter by level and status, create new users, and activate or suspend accounts. Each level can only create the levels below it.')
  await page.getByRole('button', { name: 'Add user' }).click().catch(() => {})
  await page.getByRole('dialog').waitFor().catch(() => {})
  await page.waitForTimeout(700)
  await shot('Platform Admin', 'Create a user', 'The Add user form. You pick the level (role), the parent account it sits under, its ID, name, contact details, sign-in username and a password. The new user is emailed their sign-in details. A Platform Admin can also create another Platform Admin (no parent).')
  await page.keyboard.press('Escape').catch(() => {})
  await go('/commissions')
  await shot('Platform Admin', 'Commission rules', 'Only the Platform Admin sees this. It sets how commission is shared for each service (add funds, bill payment, withdrawal): a percentage per level. These rules drive every automatic commission split.')
  await go('/commissions/statement')
  await shot('Platform Admin', 'Commission report (platform)', 'The whole platform\u2019s commission: what each level earned, the company\u2019s own share, and anything pending. The Admin uses this to see the money flowing through the network.')
  await go('/hierarchy')
  await shot('Platform Admin', 'The hierarchy tree', 'The full tree from the company down to every retailer: Super Distributor \u2192 Master Distributor \u2192 Distributor \u2192 Retailer. It shows who sits under whom \u2014 the chain that commission flows up.')
  await go('/limits')
  await shot('Platform Admin', 'Transaction limits', 'Per-role and per-user limits: the most that can be transacted per payment, per day and per month, and how many times. These protect the platform and are enforced on every transaction.')
  await go('/reports')
  await shot('Platform Admin', 'Reports', 'Business, wallet, commission and network reports, each exportable to CSV. Juniors use these to answer \u201chow much, by whom, when\u201d questions.')
  await go('/audit')
  await shot('Platform Admin', 'Audit log', 'A record of every sign-in, user change and money movement \u2014 who did what and when. Nothing important happens without a line here; it is the first place to look when investigating.')
  await go('/admin/reconciliation')
  await shot('Platform Admin', 'Reconciliation', 'A health check that every wallet balance agrees with the ledger. The two totals must match; a mismatch means something needs investigating.')
  await go('/settings')
  await shot('Platform Admin', 'Settings', 'Platform configuration: roles, the services and their fees, and the payment gateway categories and charges. Changing a fee here changes what users are charged.')
  await signOut()

  // ---------------------------------------------------------------- Distributor network
  await login('super@primepay.local', SEED_PW)
  await go('/dashboard')
  await shot('Distributor network', 'Super Distributor dashboard', 'A Super Distributor runs a regional network. Its dashboard shows only its own network \u2014 the distributors and retailers beneath it \u2014 and the commission it has earned. Master Distributor and Distributor dashboards look the same, scoped to their own network.')
  await go('/users')
  await shot('Distributor network', 'My network', 'Each distributor level sees and manages only the accounts beneath it, not the whole platform. Here a Super Distributor can add the levels below it and manage its own retailers.')
  await go('/commissions/statement')
  await shot('Distributor network', 'My commission', 'Every distributor level has this: total earned, a breakdown per child account, and the commission on each transaction in its network. This is how a distributor sees what it has made.')
  await signOut()

  // ---------------------------------------------------------------- Retailer
  await login('retailer@primepay.local', SEED_PW)
  await go('/dashboard')
  await shot('Retailer', 'Retailer dashboard', 'The Retailer is the shop that serves the end customer. Its dashboard shows its own wallet balance and today\u2019s activity \u2014 top-ups, bill payments and withdrawals. Retailers cannot create users or see other accounts.')
  await go('/wallet')
  await shot('Retailer', 'Wallet and statement', 'The main wallet: the available balance and every ledger entry (money in, money out, commission). This is the single source of truth for a retailer\u2019s money.')
  await go('/add-funds')
  await shot('Retailer', 'Add funds', 'The retailer loads money into its wallet through the payment gateway. You pick a category, enter the card or UPI and the amount; the screen shows the gateway charge and each upline level\u2019s small margin before the rest is credited. (Payments are simulated \u2014 no real money.)')
  await go('/bills')
  await shot('Retailer', 'Bill payment', 'Pay a customer\u2019s bill (for example a credit-card bill): fetch the bill by card and mobile, then pay it from the wallet. Successful payments earn commission up the chain; failed ones are refunded in full.')
  await go('/withdraw')
  await shot('Retailer', 'Withdraw to bank', 'Move money from the wallet to a bank account. The account must be added and verified by the bank first; then the amount plus a service charge is debited and sent. A declined transfer refunds everything.')
  await go('/transactions')
  await shot('Retailer', 'Transactions', 'Every top-up, bill payment and withdrawal with its status. Clicking one opens a receipt with its full history and the ledger lines behind it.')
  await go('/commissions/statement')
  await shot('Retailer', 'My commission', 'What the retailer itself earned on its transactions. Even the retailer keeps a small share on bill payments and withdrawals, shown here per transaction.')
  await go('/notifications')
  await shot('Retailer', 'Notifications', 'In-app alerts for every money movement and account change \u2014 a credit, a commission, a status change \u2014 so the user always knows what happened.')
  await go('/change-password')
  await shot('Retailer', 'Change password', 'Any user can change their own password here after signing in. New users are asked to do this on first sign-in.')
} catch (e) {
  console.error('CAPTURE STOPPED:', e)
} finally {
  writeFileSync(join(OUT, 'manifest.json'), JSON.stringify(manifest, null, 2))
  await browser.close()
  console.log('SCREENS', manifest.length)
}
