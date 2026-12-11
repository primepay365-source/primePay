import type { SvgIconComponent } from '@mui/icons-material'
import AccountBalanceWalletOutlined from '@mui/icons-material/AccountBalanceWalletOutlined'
import AddCardOutlined from '@mui/icons-material/AddCardOutlined'
import CreditCardOutlined from '@mui/icons-material/CreditCardOutlined'
import AccountTreeOutlined from '@mui/icons-material/AccountTreeOutlined'
import AdminPanelSettingsOutlined from '@mui/icons-material/AdminPanelSettingsOutlined'
import AssessmentOutlined from '@mui/icons-material/AssessmentOutlined'
import BalanceOutlined from '@mui/icons-material/BalanceOutlined'
import DashboardOutlined from '@mui/icons-material/DashboardOutlined'
import FactCheckOutlined from '@mui/icons-material/FactCheckOutlined'
import GroupsOutlined from '@mui/icons-material/GroupsOutlined'
import HistoryOutlined from '@mui/icons-material/HistoryOutlined'
import HowToRegOutlined from '@mui/icons-material/HowToRegOutlined'
import NotificationsOutlined from '@mui/icons-material/NotificationsOutlined'
import PaymentsOutlined from '@mui/icons-material/PaymentsOutlined'
import SwapHorizOutlined from '@mui/icons-material/SwapHorizOutlined'
import PercentOutlined from '@mui/icons-material/PercentOutlined'
import PersonAddAltOutlined from '@mui/icons-material/PersonAddAltOutlined'
import QrCode2Outlined from '@mui/icons-material/QrCode2Outlined'
import PhonelinkRingOutlined from '@mui/icons-material/PhonelinkRingOutlined'
import InsightsOutlined from '@mui/icons-material/InsightsOutlined'
import SupportAgentOutlined from '@mui/icons-material/SupportAgentOutlined'
import PictureAsPdfOutlined from '@mui/icons-material/PictureAsPdfOutlined'
import ReceiptLongOutlined from '@mui/icons-material/ReceiptLongOutlined'
import SpeedOutlined from '@mui/icons-material/SpeedOutlined'
import TuneOutlined from '@mui/icons-material/TuneOutlined'
import type { Role } from '../../types/auth'
import { ROLES } from '../../types/auth'

/** Sidebar category a nav item belongs to. The sidebar renders one header per non-empty group, in this order. */
export type NavGroup = 'overview' | 'network' | 'services' | 'wallet' | 'insights' | 'admin' | 'account'

/** Ordered category headers shown in the sidebar. */
export const NAV_GROUPS: readonly { group: NavGroup; label: string }[] = [
  { group: 'overview', label: 'Overview' },
  { group: 'network', label: 'My network' },
  { group: 'services', label: 'Services' },
  { group: 'wallet', label: 'Wallet' },
  { group: 'insights', label: 'Insights' },
  { group: 'admin', label: 'Administration' },
  { group: 'account', label: 'Account' },
]

export interface NavItem {
  key: string
  label: string | ((role: Role) => string)
  path: string
  icon: SvgIconComponent
  roles: readonly Role[]
  /** Sidebar category this item is grouped under. */
  group: NavGroup
  /** Roles that can open the page (so the route stays allowed) but don't get a sidebar link — they reach it elsewhere. */
  hiddenFor?: readonly Role[]
}

const BUSINESS: readonly Role[] = ['SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER']
const NETWORK: readonly Role[] = ['ADMIN', 'SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR']

/** Single source of truth for the sidebar. The API enforces every permission again; this only hides screens. */
export const NAV_ITEMS: readonly NavItem[] = [
  { key: 'dashboard', label: 'Dashboard', path: '/dashboard', icon: DashboardOutlined, roles: ROLES, group: 'overview' },
  { key: 'transactions', label: 'Transactions', path: '/transactions', icon: ReceiptLongOutlined, roles: ROLES, group: 'overview' },
  { key: 'users', label: (r) => (r === 'ADMIN' ? 'Users' : 'My network'), path: '/users', icon: GroupsOutlined, roles: NETWORK, group: 'network' },
  { key: 'approvals', label: (r) => (r === 'ADMIN' ? 'Approvals' : 'My applications'), path: '/approvals', icon: FactCheckOutlined, roles: ['ADMIN', 'MASTER_DISTRIBUTOR'], group: 'network' },
  { key: 'hierarchy', label: 'Hierarchy', path: '/hierarchy', icon: AccountTreeOutlined, roles: NETWORK, group: 'network' },
  { key: 'teamBusiness', label: 'Team business', path: '/team-business', icon: InsightsOutlined, roles: NETWORK, group: 'network' },
  // Add a user through the step-by-step registration (KYC, bank, limits, agreement) — from sowmya_dev.
  { key: 'registerDistributor', label: 'Add user', path: '/distributors/register', icon: PersonAddAltOutlined, roles: NETWORK, group: 'network' },
  // The older one-page wizard is kept only for adding another Platform Admin.
  { key: 'onboarding', label: 'Add Platform Admin', path: '/distributors/onboard', icon: HowToRegOutlined, roles: ['ADMIN'], group: 'network' },
  { key: 'bills', label: 'Bill payments', path: '/bills', icon: CreditCardOutlined, roles: BUSINESS, group: 'services' },
  { key: 'recharge', label: 'Recharge', path: '/recharge', icon: PhonelinkRingOutlined, roles: BUSINESS, group: 'services' },
  { key: 'qr', label: 'Collect by QR', path: '/qr', icon: QrCode2Outlined, roles: BUSINESS, group: 'services' },
  { key: 'addFunds', label: 'Add funds', path: '/add-funds', icon: AddCardOutlined, roles: BUSINESS, group: 'services' },
  { key: 'withdraw', label: 'Withdraw funds', path: '/withdraw', icon: PaymentsOutlined, roles: BUSINESS, group: 'services' },
  { key: 'fundRequests', label: 'Fund requests', path: '/fund-requests', icon: SwapHorizOutlined, roles: BUSINESS, group: 'services' },
  { key: 'wallet', label: 'Main wallet', path: '/wallet', icon: AccountBalanceWalletOutlined, roles: BUSINESS, group: 'wallet' },
  // Retailers earn no commission (not in roles). Distributors reach "My commission" from the wallet page, not the
  // sidebar, so it's hidden for the business roles; the Platform Admin keeps the "Commission report" link.
  { key: 'statement', label: (r) => (r === 'ADMIN' ? 'Commission report' : 'My commission'), path: '/commissions/statement', icon: PercentOutlined, roles: NETWORK, hiddenFor: BUSINESS, group: 'wallet' },
  // Commission management console: pick any user/role and see their earnings + the transactions behind them.
  { key: 'commissionMgmt', label: 'Commission management', path: '/commissions/management', icon: BalanceOutlined, roles: NETWORK, group: 'wallet' },
  { key: 'reports', label: 'Reports', path: '/reports', icon: AssessmentOutlined, roles: ROLES, group: 'insights' },
  { key: 'pdf', label: 'PDF generation', path: '/pdf-generation', icon: PictureAsPdfOutlined, roles: NETWORK, group: 'insights' },
  { key: 'adjustments', label: 'Adjustments', path: '/admin/adjustments', icon: TuneOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'commission', label: 'Commission rules', path: '/commissions', icon: PercentOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'limits', label: 'Limits', path: '/limits', icon: SpeedOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'reconciliation', label: 'Reconciliation', path: '/admin/reconciliation', icon: BalanceOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'settings', label: 'Admin configuration', path: '/settings', icon: AdminPanelSettingsOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'audit', label: 'Audit log', path: '/audit', icon: HistoryOutlined, roles: ['ADMIN'], group: 'admin' },
  { key: 'support', label: 'Help & Support', path: '/support', icon: SupportAgentOutlined, roles: ROLES, group: 'account' },
  { key: 'notifications', label: 'Notifications', path: '/notifications', icon: NotificationsOutlined, roles: ROLES, group: 'account' },
]

export function navItemsFor(role: Role): NavItem[] {
  return NAV_ITEMS.filter((item) => item.roles.includes(role) && !item.hiddenFor?.includes(role))
}

export interface NavSection { group: NavGroup; label: string; items: NavItem[] }

/** The sidebar as ordered, non-empty category sections for a role. */
export function navSectionsFor(role: Role): NavSection[] {
  const items = navItemsFor(role)
  return NAV_GROUPS
    .map(({ group, label }) => ({ group, label, items: items.filter((i) => i.group === group) }))
    .filter((s) => s.items.length > 0)
}

export function navLabel(item: NavItem, role: Role): string {
  return typeof item.label === 'function' ? item.label(role) : item.label
}

export function rolesFor(key: string): readonly Role[] {
  return NAV_ITEMS.find((i) => i.key === key)?.roles ?? ROLES
}
