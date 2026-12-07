import type { Role } from '../types/auth'
import { ROLE_LABELS } from './roles'

/** Which roles each role may create, and the parent role each child needs (matches the API rules). */
export const CREATABLE: Record<Role, Role[]> = {
  ADMIN: ['ADMIN', 'SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  SUPER_DISTRIBUTOR: ['MASTER_DISTRIBUTOR', 'DISTRIBUTOR', 'RETAILER'],
  MASTER_DISTRIBUTOR: ['DISTRIBUTOR', 'RETAILER'],
  DISTRIBUTOR: ['RETAILER'],
  RETAILER: [],
}

/**
 * Levels each role may sit under (matches the API): any role may be placed directly under any level above it,
 * so every supported hierarchy flow is selectable (e.g. a Distributor under Admin, Super or Master Distributor).
 */
export const PARENT_ROLES: Record<Role, Role[]> = {
  ADMIN: [],
  SUPER_DISTRIBUTOR: ['ADMIN'],
  MASTER_DISTRIBUTOR: ['ADMIN', 'SUPER_DISTRIBUTOR'],
  DISTRIBUTOR: ['ADMIN', 'SUPER_DISTRIBUTOR', 'MASTER_DISTRIBUTOR'],
  RETAILER: ['DISTRIBUTOR', 'MASTER_DISTRIBUTOR', 'SUPER_DISTRIBUTOR', 'ADMIN'],
}

export const parentText = (role: Role) => PARENT_ROLES[role].map((r) => ROLE_LABELS[r]).join(', ').replace(/, ([^,]*)$/, ' or $1')

const CODE_PREFIX: Record<Role, string> = { ADMIN: 'PP-AD-', SUPER_DISTRIBUTOR: 'PP-SD-', MASTER_DISTRIBUTOR: 'PP-MD-', DISTRIBUTOR: 'PP-DT-', RETAILER: 'PP-RT-' }

export function suggestCode(role: Role) {
  return CODE_PREFIX[role] + String(10000 + (crypto.getRandomValues(new Uint32Array(1))[0] % 90000))
}

/** The current agreement version for a role, e.g. DISTRIBUTOR-V1 — matches the backend's expectedAgreement. */
export function agreementVersionFor(role: Role) {
  return role.replace(/_/g, '-') + '-V1'
}
