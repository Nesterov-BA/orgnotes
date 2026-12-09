import { defineConfig } from "@playwright/test";

const baseURL = "http://127.0.0.1:4173";

export default defineConfig({
    testDir: "./tests/e2e",
    use: {
        baseURL,
        launchOptions: { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE },
    },
    webServer: {
        command: "npm run dev -- --port 4173 --strictPort --bypass-lock",
        url: `${baseURL}/harness/`,
    },
});
