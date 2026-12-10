// @ts-check
import { themes as prismThemes } from "prism-react-renderer";

/** @type {import('@docusaurus/types').Config} */
const config = {
  title: "Metopsis",
  tagline: "FFmpeg media processing and a job engine for Java 25",
  favicon: "img/favicon.svg",
  url: "https://metopsis-docs.rogert-rekaj.workers.dev",
  baseUrl: "/",
  onBrokenLinks: "throw",
  markdown: { hooks: { onBrokenMarkdownLinks: "throw" } },
  i18n: { defaultLocale: "en", locales: ["en"] },

  presets: [
    [
      "classic",
      /** @type {import('@docusaurus/preset-classic').Options} */
      ({
        // docs only: the documentation is the site
        docs: { routeBasePath: "/", sidebarPath: "./sidebars.js" },
        blog: false,
        theme: { customCss: "./src/css/custom.css" },
      }),
    ],
  ],

  themeConfig:
    /** @type {import('@docusaurus/preset-classic').ThemeConfig} */
    ({
      colorMode: { respectPrefersColorScheme: true },
      navbar: {
        title: "Metopsis",
        logo: { alt: "Metopsis", src: "img/favicon.svg" },
        items: [
          { type: "docSidebar", sidebarId: "docs", position: "left", label: "Docs" },
          { to: "/core/overview", label: "Core", position: "left" },
          { to: "/engine/overview", label: "Engine", position: "left" },
          { to: "/integration/spring-boot", label: "Integration", position: "left" },
        ],
      },
      footer: {
        style: "dark",
        copyright: "Metopsis: core and engine documentation.",
      },
      prism: {
        theme: prismThemes.github,
        darkTheme: prismThemes.dracula,
        additionalLanguages: ["java", "bash", "yaml", "groovy", "kotlin"],
      },
    }),
};

export default config;
