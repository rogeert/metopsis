import { Fragment, type ReactNode } from "react";
import { Link } from "react-router";
import {
  Breadcrumb,
  BreadcrumbItem,
  BreadcrumbLink,
  BreadcrumbList,
  BreadcrumbPage,
  BreadcrumbSeparator,
} from "@/components/ui/breadcrumb";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Separator } from "@/components/ui/separator";
import { SidebarTrigger } from "@/components/ui/sidebar";
import { cn } from "@/lib/utils";

/**
 * The frame of every page in the app shell (compound components): a header with the sidebar
 * toggle, a breadcrumb and the page's actions, then the body.
 *
 * <pre>
 * &lt;Page>
 *   &lt;Page.Header crumbs={[{ label: "Jobs", to: "/jobs" }, { label: job.name }]}>
 *     &lt;Page.Actions>…&lt;/Page.Actions>
 *   &lt;/Page.Header>
 *   &lt;Page.Body>…&lt;/Page.Body>
 * &lt;/Page>
 * </pre>
 */

export interface Crumb {
  label: ReactNode;
  /** A link back; the last crumb is the current page and has none. */
  to?: string;
}

function PageRoot({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn("flex h-full min-h-0 min-w-0 flex-col", className)}>{children}</div>;
}

function PageHeader({ crumbs, children }: { crumbs: readonly Crumb[]; children?: ReactNode }) {
  return (
    <header className="flex h-14 shrink-0 items-center gap-2 border-b px-4">
      <SidebarTrigger className="-ml-1" />
      <Separator orientation="vertical" className="mr-1 data-[orientation=vertical]:h-4" />
      <Breadcrumb className="min-w-0">
        <BreadcrumbList className="flex-nowrap">
          {crumbs.map((c, i) => (
            <Fragment key={i}>
              {i > 0 && <BreadcrumbSeparator className="max-md:hidden" />}
              <BreadcrumbItem className={cn("min-w-0", i < crumbs.length - 1 && "max-md:hidden")}>
                {c.to && i < crumbs.length - 1 ? (
                  <BreadcrumbLink asChild>
                    <Link to={c.to}>{c.label}</Link>
                  </BreadcrumbLink>
                ) : (
                  <BreadcrumbPage className="truncate">{c.label}</BreadcrumbPage>
                )}
              </BreadcrumbItem>
            </Fragment>
          ))}
        </BreadcrumbList>
      </Breadcrumb>
      {children}
    </header>
  );
}

function PageActions({ children }: { children: ReactNode }) {
  return <div className="ml-auto flex shrink-0 items-center gap-1.5">{children}</div>;
}

/** The content. `scroll`: a scrolling column of at most `width`; otherwise it fills the page. */
function PageBody({ children, scroll = true, width = "max-w-6xl", className }: { children: ReactNode; scroll?: boolean; width?: string; className?: string }) {
  if (!scroll) return <div className={cn("min-h-0 flex-1", className)}>{children}</div>;
  return (
    <ScrollArea className="min-h-0 flex-1">
      <div className={cn("mx-auto flex w-full flex-col gap-4 p-4 md:p-6", width, className)}>{children}</div>
    </ScrollArea>
  );
}

/** The title block at the top of a page body. */
function PageIntro({ title, description, children }: { title: ReactNode; description?: ReactNode; children?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-3">
      <div className="grid gap-1">
        <h1 className="text-xl font-semibold tracking-tight">{title}</h1>
        {description && <p className="text-sm text-muted-foreground">{description}</p>}
      </div>
      {children}
    </div>
  );
}

export const Page = Object.assign(PageRoot, {
  Header: PageHeader,
  Actions: PageActions,
  Body: PageBody,
  Intro: PageIntro,
});
