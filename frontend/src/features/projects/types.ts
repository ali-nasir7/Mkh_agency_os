import type { Amount } from '@/lib/money';

export const PROJECT_STATUSES = ['PLANNING', 'ACTIVE', 'ON_HOLD', 'IN_REVIEW', 'COMPLETED', 'CANCELLED'] as const;
export const TASK_STATUSES = ['TODO', 'IN_PROGRESS', 'IN_REVIEW', 'BLOCKED', 'DONE'] as const;
export const PRIORITIES = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'] as const;

export interface StoredFile { id: string; originalFilename: string; contentType: string; sizeBytes: number; createdAt: string; clientVisible?: boolean }
export interface ProjectRow {
  id: string; projectCode: string; name: string; clientId: string; clientName: string; serviceId: string | null; serviceName: string | null;
  projectManagerId: string | null; projectManager: string | null; startDate: string | null; expectedDeliveryDate: string | null; actualCompletionDate: string | null;
  budget: Amount; budgetCurrency: string | null; status: string; priority: string; progressPercent: number; openTasks: number; overdueTasks: number;
  delayed: boolean; createdAt: string; version: number;
}
export interface ProjectDetail {
  project: ProjectRow; description: string | null; internalNotes: string | null; canManage: boolean;
  members: { userId: string; name: string; designation: string | null; projectRole: string }[];
  milestones: { id: string; title: string; description: string | null; dueDate: string | null; status: string; completedAt: string | null; sortOrder: number }[];
  comments: { id: string; author: string | null; body: string; createdAt: string; visibility: 'INTERNAL' | 'CLIENT'; fromClient: boolean }[];
  deliverables: { id: string; title: string; milestoneId: string | null; fileId: string; fileName: string; sizeBytes: number; versionNo: number; status: string;
    submittedBy: string | null; submittedAt: string; reviewedBy: string | null; reviewedAt: string | null; reviewNote: string | null }[];
  files: StoredFile[];
  history: { fromStatus: string | null; toStatus: string; changedBy: string | null; changedAt: string; note: string | null }[];
  taskCounts: Record<string, number>;
}
export interface TaskRow {
  id: string; projectId: string; projectName: string; milestoneId: string | null; milestoneTitle: string | null; title: string; assigneeId: string | null;
  assignee: string | null; priority: string; status: string; dueDate: string | null; overdue: boolean; blockedReason: string | null; completedAt: string | null;
  createdBy: string | null; createdAt: string; comments: number; openDependencies: number; version: number; clientVisible: boolean;
}
export interface TaskDetail {
  task: TaskRow; description: string | null; canManage: boolean; canUpdate: boolean;
  comments: { id: string; author: string | null; body: string; createdAt: string }[];
  history: { fromStatus: string | null; toStatus: string; changedBy: string | null; changedAt: string }[];
  dependsOn: { taskId: string; title: string; status: string }[]; blocks: { taskId: string; title: string; status: string }[];
  attachments: StoredFile[];
}

export function fileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}
