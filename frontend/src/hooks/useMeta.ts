import { api } from '../services/api'
import type { Meta } from '../types/meta'
import { useApiData } from './useApiData'

/** Reference lists (transaction types/statuses, roles, reasons, card networks, report catalog) from GET /meta. */
export function useMeta() {
  return useApiData(() => api.get<Meta>('/meta'), [])
}
