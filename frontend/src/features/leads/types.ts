import type { Amount } from '@/lib/money';

export const LEAD_STATUSES = ['NEW', 'CONTACTED', 'QUALIFIED', 'PROPOSAL_SENT', 'NEGOTIATION', 'WON', 'LOST'] as const;
export const PRIORITIES = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'] as const;

export interface LeadRow {
  id: string; name: string; company: string | null; email: string | null; phone: string | null; country: string | null; industry: string | null;
  requiredServiceId: string | null; requiredService: string | null; estimatedBudget: Amount; budgetCurrency: string | null;
  leadSourceId: string | null; leadSource: string | null; assignedEmployeeId: string | null; assignedEmployee: string | null;
  status: string; priority: string; followUpAt: string | null; lostReason: string | null;
  convertedClientId: string | null; duplicateOfLeadId: string | null; createdAt: string; version: number;
}
export interface LeadDetail {
  lead: LeadRow;
  notes: { id: string; author: string | null; body: string; createdAt: string }[];
  history: { fromStatus: string | null; toStatus: string; changedBy: string | null; changedAt: string; note: string | null }[];
  activity: { type: string; actor: string | null; occurredAt: string; payload: Record<string, unknown> }[];
  possibleDuplicates: { id: string; name: string; company: string | null; email: string | null; status: string; reason: string }[];
}
export interface LeadWrite {
  name: string; company?: string | null; email?: string | null; phone?: string | null; country?: string | null; industry?: string | null;
  requiredServiceId?: string | null; estimatedBudget?: string | null; budgetCurrency?: string | null; leadSourceId?: string | null;
  assignedEmployeeId?: string | null; priority?: string | null; followUpAt?: string | null; note?: string | null;
  allowDuplicate: boolean; version?: number;
}
