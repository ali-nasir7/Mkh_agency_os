import * as RT from '@radix-ui/react-tabs';
import type { ReactNode } from 'react';

export function Tabs({ tabs, value, onValueChange }: { tabs: { value: string; label: string; content: ReactNode }[]; value?: string; onValueChange?: (v: string) => void }) {
  return (
    <RT.Root value={value} onValueChange={onValueChange} defaultValue={value ? undefined : tabs[0]?.value}>
      <RT.List className="mb-5 flex gap-1 border-b border-line">
        {tabs.map((t) => (
          <RT.Trigger key={t.value} value={t.value}
            className="-mb-px border-b-2 border-transparent px-3 py-2 text-[14px] font-semibold text-steel hover:text-ink data-[state=active]:border-mkh-red data-[state=active]:text-ink">
            {t.label}
          </RT.Trigger>
        ))}
      </RT.List>
      {tabs.map((t) => <RT.Content key={t.value} value={t.value}>{t.content}</RT.Content>)}
    </RT.Root>
  );
}
