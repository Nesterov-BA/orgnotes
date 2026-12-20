import { expect, test } from "@playwright/test";

test("T-018 loads local raster images, preserves the note and isolates missing files", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/links.org");
    const article = page.getByRole("article");
    const images = article.getByRole("img");
    await expect(images).toHaveCount(5);
    await article.scrollIntoViewIfNeeded();
    await expect.poll(() => images.evaluateAll(nodes => nodes.map(node => {
        const image = node as HTMLImageElement;
        return [image.alt, image.naturalWidth, image.naturalHeight];
    }))).toEqual([
        ["diagram.png", 48, 32], ["photo.jpg", 48, 32], ["sample.webp", 48, 32],
        ["animation.gif", 24, 24], ["Схема 画像.png", 48, 32],
    ]);
    await expect(article.locator(".image-unavailable")).toHaveText("Image unavailable: ../assets/missing.png");
    await expect(article.getByRole("link", { name: "Несуществующая заметка" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await page.getByLabel("Mode").selectOption("Source");
    const editor = page.getByLabel("Org source");
    await expect(editor).toContainText(/\[\[file:\.\.\/assets\/Схема 画像\.png\]\]/);
    await page.route("**/harness/images/*", route => route.fulfill({ contentType: "image/png", body: "broken" }));
    await editor.fill("[[../assets/diagram.png]]\nStill here");
    await page.getByLabel("Mode").selectOption("Reading");
    await expect(article.locator(".image-unavailable")).toContainText("diagram.png");
    await expect(article).toContainText("Still here");
});

test("T-019 never requests external or escaping images and scopes relative paths to the note", async ({ page }) => {
    const requests: string[] = [];
    await page.route("**/*", route => {
        const url = new URL(route.request().url());
        if (url.hostname !== "127.0.0.1" || route.request().resourceType() === "image") {
            requests.push(url.href);
            return route.abort();
        }
        return route.continue();
    });
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("Empty.org");
    await page.getByLabel("Mode").selectOption("Source");
    await page.getByLabel("Org source").fill([
        "[[file:../assets/diagram.png]]", "[[file:/assets/diagram.png]]", "[[file:%2e%2e/assets/diagram.png]]",
        "[[https://example.invalid/a.png]]", "[[file:content://x/a.png]]", "[[file:./a.svg]]",
        "[[file:assets/diagram.png][a label]]", "~[[file:assets/diagram.png]]~",
    ].join("\n"));
    await page.getByLabel("Mode").selectOption("Reading");
    const article = page.getByRole("article");
    await expect(article.locator(".image-unavailable")).toHaveCount(4);
    await expect(article.locator("img, a, svg, iframe")).toHaveCount(0);
    await expect(article.getByRole("link", { name: "https://example.invalid/a.png" })).toBeVisible();
    await expect(article).toContainText("[[file:./a.svg]]");
    expect(requests).toEqual([]);
    expect((await page.request.get("/harness/images/unknown")).status()).toBe(404);
});
