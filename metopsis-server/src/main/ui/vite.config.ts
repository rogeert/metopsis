/// <reference types="vitest/config" />
import path from "node:path";
import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { "@": path.resolve(import.meta.dirname, "src") },
  },
  build: {
    // Maven packages target/classes into the jar; Spring Boot serves classpath:/static/
    outDir: "../../../target/classes/static",
    emptyOutDir: true,
    // the submit page (CodeMirror, plus shiki for schema hover docs) is ~900 kB but lazy-loaded
    chunkSizeWarningLimit: 1000,
  },
  server: {
    // `npm run dev` against a server started with `java -jar` on 8080
    proxy: { "/api": "http://localhost:8080", "/actuator": "http://localhost:8080" },
  },
  test: {
    environment: "jsdom",
    include: ["src/**/*.test.{ts,tsx}"],
  },
});
