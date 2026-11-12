import { Link } from 'react-router';
import { EmptyState } from '@/components/ui/States';

export function NotFoundPage() {
  return <EmptyState title="Page not found." message="The address may be wrong, or the record no longer exists." action={<Link to="/app" className="text-[14px] font-semibold underline">Go to your dashboard</Link>} />;
}
