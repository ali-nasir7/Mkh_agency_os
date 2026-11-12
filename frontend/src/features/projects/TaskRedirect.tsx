import { useQuery } from '@tanstack/react-query';
import { Navigate, useParams } from 'react-router';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { api } from '@/lib/api/client';
import type { TaskDetail } from './types';

/** /tasks/:id (used in emails) → the task inside its project. */
export function TaskRedirect() {
  const { taskId = '' } = useParams();
  const q = useQuery({ queryKey: ['tasks', taskId], queryFn: () => api<TaskDetail>(`/tasks/${taskId}`) });
  if (q.error) return <ErrorState error={q.error} />;
  if (!q.data) return <Skeleton className="h-40" />;
  return <Navigate replace to={`/projects/${q.data.task.projectId}/tasks/${taskId}`} />;
}
