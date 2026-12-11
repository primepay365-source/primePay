/** Reference lists served by GET /meta (sourced from backend enums/config), so the UI doesn't hardcode them. */
export interface MetaOption { value: string; label: string }
export interface MetaReport { key: string; label: string; group: string }
export interface Meta {
  transactionTypes: MetaOption[]
  transactionStatuses: MetaOption[]
  roles: MetaOption[]
  cardNetworks: string[]
  adjustmentReasons: string[]
  reversalReasons: string[]
  reports: MetaReport[]
}
