/** Retailer services: bill payment, add funds (payment gateway) and withdraw funds (saved bank accounts). */

export interface Biller { id: number; category: string; code: string; name: string; enabled: boolean; customerFieldLabel?: string | null; customerFieldHint?: string | null; feeAmount?: number | null }

export interface BillCategory { code: string; name: string }

export interface ChannelInfo { terminalId: string; chargePercent: number; minAmount: number; maxAmount: number; enabled: boolean }

export interface TeamRow {
  code: string; name: string; role: string; parentCode: string | null; parentName: string | null
  payin: number; pos: number; bbps: number; payout: number; myCommission: number
}
export interface TeamSummary { totalAccounts: number; activeAccounts: number; superDistributors: number; masterDistributors: number; distributors: number; retailers: number }
export interface TeamBusiness { summary: TeamSummary; rows: TeamRow[] }

export type TicketStatus = 'OPEN' | 'IN_PROGRESS' | 'RESOLVED'
export interface SupportTicket {
  id: number; ticketRef: string; subject: string; message: string; status: TicketStatus
  adminNote: string | null; raiserCode: string | null; raiserName: string | null; transactionId: number | null
  createdAt: string; updatedAt: string
}

export interface FetchedBill {
  fetchRef: string
  billerId: number
  billerName: string
  cardLast4: string | null
  mobileMasked: string | null
  consumerNumber: string | null
  customerName: string
  totalDue: number
  minimumDue: number
  dueDate: string
  charge: number
  expiresAt: string
}

export interface GatewayCategory { id: number; code: string; name: string; minAmount: number; maxAmount: number; chargePercent: number; enabled: boolean }

export type FundRequestStatus = 'OPEN' | 'APPROVED' | 'REJECTED'
export interface FundRequest {
  id: number; requestRef: string; amount: number; status: FundRequestStatus; note: string | null; decisionNote: string | null
  transactionId: number | null; transactionRef: string | null
  requesterCode: string | null; requesterName: string | null; approverCode: string | null; approverName: string | null
  createdAt: string; updatedAt: string
}
export interface TransferRecipient { id: number; accountCode: string; displayName: string; role: string }

export type CardNetwork = 'VISA' | 'MASTERCARD' | 'RUPAY'

export interface PaymentSession {
  sessionRef: string
  categoryCode: string
  categoryName: string
  cardNetwork: CardNetwork
  cardHolder: string
  cardLast4: string | null
  paymentMode: 'CARD' | 'UPI' | null
  upiMasked: string | null
  amount: number
  charge: number
  netAmount: number
  status: 'CREATED' | 'OTP_SENT' | 'AWAITING_UPI' | 'SUCCESS' | 'FAILED' | 'EXPIRED'
  failureReason: string | null
  transactionId: number | null
  referenceNo: string | null
  expiresAt: string
  devOtp: string | null
}

export interface Beneficiary {
  id: number
  holderName: string
  verifiedName: string | null
  accountMasked: string
  accountLast4: string
  ifsc: string
  bankName: string
  status: 'VERIFIED' | 'REJECTED'
  createdAt: string
}

export interface AddBeneficiaryResult { beneficiary: Beneficiary; verified: boolean; reason: string | null }

export const NETWORK_LABEL: Record<CardNetwork, string> = { VISA: 'Visa', MASTERCARD: 'Mastercard', RUPAY: 'RuPay' }

/** Where a top-up goes: gateway charge, each upline level's margin (PLATFORM = Platform Admin), and what is credited. */
export interface AddFundsBreakdown {
  amount: number
  lines: { label: string; levelRole: string; accountCode: string | null; percent: number; amount: number }[]
  totalCharges: number
  credited: number
}
