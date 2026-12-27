import { defineConfig } from "cf/config";

export default defineConfig({
  worker: {
    name: "tagalong-site",
    compatibilityDate: "2026-12-01",
    assets: { htmlHandling: "auto-trailing-slash", notFoundHandling: "404-page" },
    domains: ["tagalong.xkaper.dev"],
    workersDev: false,
  },
});
