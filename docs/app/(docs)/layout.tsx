import { DocsLayout } from 'fumadocs-ui/layouts/docs';
import type { ReactNode } from 'react';
import { baseOptions } from '@/lib/layout.shared';
import { appVersion } from '@/lib/shared';
import { source } from '@/lib/source';

export default function Layout({ children }: { children: ReactNode }) {
  return (
    <DocsLayout
      tree={source.getPageTree()}
      sidebar={{
        collapsible: false,
        footer: <p className="px-1 pt-2 text-xs text-fd-muted-foreground">{appVersion}</p>,
      }}
      {...baseOptions()}
    >
      {children}
    </DocsLayout>
  );
}
