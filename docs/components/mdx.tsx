import { Callout } from 'fumadocs-ui/components/callout';
import { Tab, Tabs, type TabsProps } from 'fumadocs-ui/components/tabs';
import defaultMdxComponents from 'fumadocs-ui/mdx';
import type { MDXComponents } from 'mdx/types';

/** Java and the command line. The choice is kept for all pages. */
const LanguageTabs = (props: TabsProps) => (
  <Tabs groupId="language" persist items={['Java', 'Command line']} {...props} />
);

/** Maven and Gradle. The choice is kept for all pages. */
const BuildTabs = (props: TabsProps) => <Tabs groupId="build" persist items={['Maven', 'Gradle']} {...props} />;

export function getMDXComponents(components?: MDXComponents) {
  return {
    ...defaultMdxComponents,
    Callout,
    Tab,
    LanguageTabs,
    BuildTabs,
    ...components,
  } satisfies MDXComponents;
}

export const useMDXComponents = getMDXComponents;

declare global {
  type MDXProvidedComponents = ReturnType<typeof getMDXComponents>;
}
