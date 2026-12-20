import { expect, test, type Page } from "@playwright/test";

test.use({ viewport: { width: 360, height: 740 }, colorScheme: "light" });

async function readSource(page: Page, source: string) {
    await page.getByLabel("Mode").selectOption("Source");
    await page.getByLabel("Org source").fill(source);
    await page.getByLabel("Mode").selectOption("Reading");
}

test("T-015 renders only Org math with local fonts and preserves the source", async ({ page }) => {
    const external: string[] = [];
    await page.route("**/*", route => {
        const url = new URL(route.request().url());
        if (url.hostname === "127.0.0.1") return route.continue();
        external.push(url.href);
        return route.abort();
    });
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/math.org");
    const article = page.getByRole("article");
    await expect(article.locator(".math-inline math")).toHaveCount(2);
    await expect(article.locator(".math-display math[display=block]")).toHaveCount(3);
    await expect(article.locator("math mi").first()).toHaveText("α");
    await expect(article.locator("math mfrac")).toHaveCount(2);
    await expect(article.locator("math msqrt")).toHaveCount(1);
    await expect(article.locator("math mo")).toContainText(["∑"]);
    await expect(article.locator("math mtable mtr")).toHaveCount(2);
    await expect(article).toContainText(String.raw`\$20 и \$30`);
    await page.evaluate(() => document.fonts.ready);
    expect(await page.evaluate(() => [...document.fonts].some(font =>
        font.family.startsWith("KaTeX") && font.status === "loaded"))).toBe(true);
    expect(await article.locator(".math-inline, .math-display").evaluateAll(boxes =>
        boxes.map(box => box.scrollWidth - box.clientWidth))).toEqual([0, 0, 0, 0, 0]);
    expect(external).toEqual([]);

    await page.getByLabel("Mode").selectOption("Source");
    await expect(page.getByLabel("Org source")).toBeVisible();
    const files = await (await page.request.get("/harness/fixtures.json")).json();
    const source = files.find((file: { path: string }) => file.path === "cases/math.org").text;
    await page.getByLabel("Mode").selectOption("Reading");
    await page.getByRole("button", { name: "Snapshot" }).click();
    expect(await page.getByRole("status").textContent()).toBe("Snapshot 1: " + source);
    await readSource(page, String.raw`Price $5 and $10. \$x$ and ~$y$~ and $z$.`);
    await expect(article.locator("math annotation")).toHaveText(["z"]);
    await expect(article).toContainText(String.raw`Price $5 and $10. \$x$ and $y$`);
});

test("T-016 displays fractions, integrals and matrices and scrolls wide math locally", async ({ page }) => {
    await page.goto("/");
    const article = page.getByRole("article");
    await readSource(page, String.raw`\[\int_0^1 x\,dx = \frac{1}{2}\]

$$\begin{pmatrix}\alpha & \beta \\ 0 & 1\end{pmatrix}$$`);
    await expect(article.locator("math mo")).toContainText(["∫"]);
    await expect(article.locator("math mfrac")).toHaveCount(1);
    await expect(article.locator("math mtable mtd")).toHaveCount(4);
    await expect(article.locator("math mi")).toContainText(["α", "β"]);
    await expect(article).toHaveScreenshot("integral-matrix.png", { maxDiffPixelRatio: 0.01 });

    const long = Array.from({ length: 40 }, (_, i) => "x_{" + i + "}").join("+");
    await readSource(page, "Inline $" + long + "$.\n\n$$" + long + "$$");
    await page.evaluate(() => document.fonts.ready);
    for (const selector of [".math-inline", ".math-display"]) {
        const box = article.locator(selector);
        await expect(box.locator(".katex-html")).toBeVisible();
        const result = await box.evaluate(el => {
            const terms = el.querySelectorAll(".katex-html .katex-base");
            const left = terms[0].getBoundingClientRect().left - el.getBoundingClientRect().left;
            el.scrollLeft = el.scrollWidth;
            const right = el.getBoundingClientRect().right - terms[terms.length - 1].getBoundingClientRect().right;
            return { left, right, scroll: el.scrollLeft, height: el.scrollHeight - el.clientHeight };
        });
        expect(result.scroll).toBeGreaterThan(0);
        expect(result.left).toBeGreaterThanOrEqual(-1);
        expect(result.right).toBeGreaterThanOrEqual(-1);
        expect(result.height).toBe(0);
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test("T-017 isolates malformed and untrusted TeX from text and adjacent math", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/broken-math.org");
    const article = page.getByRole("article");
    await expect(article.locator("code")).toHaveText([
        String.raw`\(\fixtureUnknownCommand{x}\)`, "\\[\n\\frac{1}{\n\\]",
    ]);
    await expect(article).toContainText("после формулы.");
    await expect(article).toContainText("Этот текст должен быть читаемым.");
    await readSource(page, String.raw`$a$ \(\unknown{<img src=x>}\) $b$

\(\href{https://example.invalid}{link}\) \(\includegraphics{https://example.invalid/x}\)

\(\def\a{\a}\a\)`);
    await expect(article.locator("code")).toHaveText([
        String.raw`\(\unknown{<img src=x>}\)`, String.raw`\(\def\a{\a}\a\)`,
    ]);
    await expect(article.locator("math annotation").nth(0)).toHaveText("a");
    await expect(article.locator("math annotation").nth(1)).toHaveText("b");
    await expect(article.locator("a, img, iframe, script")).toHaveCount(0);
});
