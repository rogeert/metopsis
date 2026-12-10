// @ts-check

/** @type {import('@docusaurus/plugin-content-docs').SidebarsConfig} */
const sidebars = {
  docs: [
    "intro",
    {
      type: "category",
      label: "Getting started",
      collapsed: false,
      items: ["getting-started/installation", "getting-started/first-program"],
    },
    {
      type: "category",
      label: "Core",
      collapsed: false,
      items: ["core/overview", "core/commands", "core/probing", "core/hls-packaging", "core/extraction", "core/playlists"],
    },
    {
      type: "category",
      label: "Engine",
      collapsed: false,
      items: ["engine/overview", "engine/running-jobs", "engine/persistence", "engine/custom-tasks", "engine/hls-jobs", "engine/job-files"],
    },
    {
      type: "category",
      label: "Integration",
      collapsed: false,
      items: ["integration/spring-boot", "integration/production"],
    },
    {
      type: "category",
      label: "Reference",
      items: ["reference/ffmpeg-pitfalls", "reference/exceptions"],
    },
  ],
};

export default sidebars;
