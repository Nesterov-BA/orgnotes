import { expect, test } from "@playwright/test";

test.use({ viewport: { width: 320, height: 640 }, colorScheme: "light" });

test("T-022 ignores HTML attributes, scripts, Babel and untrusted TeX", async ({ page, baseURL }) => {
    const external: string[] = [];
    await page.route("**/*", route => {
        const url = new URL(route.request().url());
        if (url.origin === baseURL) return route.continue();
        external.push(url.href);
        return route.abort();
    });
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/reading.org");
    const article = page.getByRole("article");
    await expect(article.locator("pre code")).toContainText("window.orgProbe = 4;");
    await expect(article).toContainText("<script>window.orgProbe=2</script>");
    await expect(article).toContainText('onerror="window.orgProbe=3"');
    await expect(article.locator("script, iframe, a, object, embed, [onclick], [onerror], [style]:not(.katex *)")).toHaveCount(0);
    await expect(article.locator("img")).toHaveCount(1);
    await expect(article.locator("img")).toHaveAttribute("alt", "diagram.png");
    await article.getByText("Обычный текст.", { exact: true }).click();
    await expect(article.locator(".math-inline code")).toHaveText(String.raw`\(\def\a{\a}\a\)`);
    await expect(article.locator("math msup")).toHaveText("x2");
    expect(await page.evaluate(() => "orgProbe" in window)).toBe(false);
    expect(external).toEqual([]);
});

test("T-023 reads Unicode, math and a local image offline in both themes", async ({ page, context, baseURL }) => {
    await page.goto("/");
    await expect(page.getByLabel("Fixture")).toBeVisible();
    // Model the APK and SAF locally. No requests may leave the offline browser.
    const unexpected: string[] = [];
    await context.route("**/*", route => {
        const url = new URL(route.request().url());
        if (url.origin === baseURL) {
            const font = url.pathname.match(/^\/node_modules\/katex\/dist\/fonts\/(KaTeX_[\w-]+\.woff2)$/);
            if (font) return route.fulfill({ path: "node_modules/katex/dist/fonts/" + font[1] });
            if (/^\/harness\/images\/[0-9a-f]{64}$/.test(url.pathname)) {
                return route.fulfill({ path: "../fixtures/vault/assets/diagram.png" });
            }
        }
        unexpected.push(url.href);
        return route.abort();
    });
    await context.setOffline(true);
    await page.getByLabel("Fixture").selectOption("cases/reading.org");
    const article = page.getByRole("article");
    await expect(article.locator("header")).toHaveText("Чтение · 日本語 😀");
    await article.locator("img").scrollIntoViewIfNeeded();
    await expect(article.locator("img")).toHaveJSProperty("naturalWidth", 48);
    await expect(article.locator("math mfrac")).toHaveText("α2");
    await page.evaluate(() => document.fonts.ready);
    expect(unexpected).toEqual([]);
    expect(await page.evaluate(() => !navigator.onLine && [...document.fonts].some(font =>
        font.family.startsWith("KaTeX") && font.status === "loaded"))).toBe(true);

    for (const colorScheme of ["light", "dark"] as const) {
        await page.emulateMedia({ colorScheme });
        await expect(page.locator("html")).toHaveCSS("background-color",
            colorScheme === "dark" ? "rgb(22, 20, 27)" : "rgb(251, 248, 255)");
        const contrast = await article.evaluate(node => {
            function luminance(rgb: string) {
                const [r, g, b] = rgb.match(/\d+/g)!.map(n => Number(n) / 255)
                    .map(c => c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4);
                return .2126 * r + .7152 * g + .0722 * b;
            }
            return ["header", "p", ".note-link", "pre", ".math-inline code", ".katex-html",
                '.katex-html [style*="--math-error"]'].map(selector => {
                const style = getComputedStyle(node.querySelector(selector)!);
                const fg = luminance(style.color);
                const bg = luminance(style.backgroundColor === "rgba(0, 0, 0, 0)"
                    ? getComputedStyle(document.documentElement).backgroundColor : style.backgroundColor);
                return (Math.max(fg, bg) + .05) / (Math.min(fg, bg) + .05);
            });
        });
        expect(Math.min(...contrast)).toBeGreaterThanOrEqual(4.5);
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    }
    expect(unexpected).toEqual([]);
});
