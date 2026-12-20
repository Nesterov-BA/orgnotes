import { expect, test } from "@playwright/test";

test("T-020 follows exact notes, duplicate names, Unicode and broken links on mobile", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await page.goto("/");
    const fixture = page.getByLabel("Fixture");
    const article = page.getByRole("article");
    const follow = (name: string) => article.getByRole("link", { name, exact: true }).click();
    await fixture.selectOption("cases/links.org");
    await follow("Несуществующая заметка");
    await expect(page.getByRole("status")).toHaveText("Cannot open the linked note.");
    await expect(fixture).toHaveValue("cases/links.org");
    await follow("Определение");
    await expect(fixture).toHaveValue("Mathematics/Algebra/Groups.org");
    await expect(article.locator("header")).toHaveText("Основы теории групп");
    await expect(page.getByRole("status")).toBeEmpty();
    await follow("Кольца");
    await expect(fixture).toHaveValue("Mathematics/Algebra/Rings.org");
    await follow("Определение группы");
    await follow("Топологические группы");
    await expect(fixture).toHaveValue("Mathematics/Topology/Groups.org");
    await expect(article.locator("header")).toHaveText("Топологические группы");
    await expect(page.locator("#files [aria-current]")).toHaveText("Groups.org");
    await fixture.selectOption("cases/links.org");
    await follow("Имя с пробелами");
    await expect(fixture).toHaveValue("Русский язык/заметка с пробелами.org");
    await follow("Соседняя папка");
    await expect(article.locator("header")).toHaveText("Пример заметки");
    await expect(page.locator("#files [aria-current]")).toHaveText("文法.org");
});

test("T-021 only a trusted activation opens an HTTP(S) URL outside the article", async ({ page, context }) => {
    const requests: string[] = [];
    await context.route("**/*", route => {
        const url = new URL(route.request().url());
        if (url.hostname === "127.0.0.1") return route.continue();
        requests.push(url.href);
        return route.fulfill({ contentType: "text/plain", body: "External test page" });
    });
    await page.goto("/");
    const fixture = page.getByLabel("Fixture");
    const article = page.getByRole("article");
    await fixture.selectOption("cases/hostile.org");
    await expect(article.getByRole("link")).toHaveCount(1);
    await expect(article.locator("[href], [src], iframe, script")).toHaveCount(0);
    await fixture.selectOption("cases/links.org");
    const link = article.getByRole("link", { name: "Внешняя ссылка" });
    await link.evaluate(button => (button as HTMLElement).click());
    expect(requests).toEqual([]);
    expect(context.pages()).toHaveLength(1);
    const opened = context.waitForEvent("page");
    await link.click();
    const tab = await opened;
    await expect(tab).toHaveURL("https://example.invalid/reference");
    expect(await tab.evaluate(() => window.opener)).toBeNull();
    await expect(fixture).toHaveValue("cases/links.org");
    expect(requests.filter(url => !url.endsWith("/favicon.ico"))).toEqual(["https://example.invalid/reference"]);
});
