import { DocsBody, DocsPage, DocsTitle, MarkdownCopyButton } from 'fumadocs-ui/layouts/docs/page';
import type { Metadata } from 'next';
import { notFound } from 'next/navigation';
import { Hero } from '@/components/hero';
import { getMDXComponents } from '@/components/mdx';
import { appDescription, appName } from '@/lib/shared';
import { source } from '@/lib/source';

export default async function Page(props: PageProps<'/[[...slug]]'>) {
  const { slug } = await props.params;
  const page = source.getPage(slug);
  if (!page) notFound();

  const { body: Content, toc } = await page.data.load();

  return (
    <DocsPage toc={toc} tableOfContent={{ style: 'clerk' }} breadcrumb={{ enabled: false }}>
      {slug ? (
        <>
          <DocsTitle className="border-b py-3 text-3xl font-bold">{page.data.title}</DocsTitle>
          <div className="-mt-2 mb-4">
            <MarkdownCopyButton markdownUrl={`/llms.mdx${page.url}.md`} />
          </div>
        </>
      ) : (
        <Hero />
      )}
      <DocsBody>
        <Content components={getMDXComponents()} />
      </DocsBody>
    </DocsPage>
  );
}

export function generateStaticParams() {
  return source.generateParams();
}

export async function generateMetadata(props: PageProps<'/[[...slug]]'>): Promise<Metadata> {
  const { slug } = await props.params;
  const page = source.getPage(slug);
  if (!page) notFound();

  return slug
    ? { title: page.data.title, description: page.data.description }
    : { title: { absolute: `${appName}: ${appDescription}` }, description: page.data.description };
}
