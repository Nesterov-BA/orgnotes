import { expect, test } from "@playwright/test";

test("T-002 opens a fixture, shares source between modes and requests a snapshot", async ({ page }) => {
    await page.goto("/");
    await expect(page).toHaveURL(/\/harness\/$/);
    await expect(page.getByRole("heading", { name: "文法.org" })).toBeVisible();
    await expect(page.locator("article")).toContainText("Пример заметки");
    await expect(page.locator("article")).toContainText("λ, 😀, 𠮷");

    const mode = page.getByLabel("Mode");
    await mode.selectOption("Source");
    const editor = page.getByRole("textbox", { name: "Org source" });
    await expect(editor).toContainText(/日本語/);
    await editor.fill("* Edited org");
    await mode.selectOption("Live Preview");
    await expect(editor).toContainText("* Edited org");
    await mode.selectOption("Reading");
    await expect(page.locator("article")).toHaveText("Edited org");

    await page.getByRole("button", { name: "Snapshot" }).click();
    await expect(page.getByRole("status")).toContainText("Snapshot 1: * Edited org");
});

test("T-002 reports fake host responses and drops responses from closed sessions", async ({ page }) => {
    await page.clock.install();
    await page.goto("/harness/");
    const status = page.getByRole("status");

    await page.getByRole("button", { name: "Resource" }).click();
    await expect(status).toContainText("Resource 文法.org");
    await page.getByRole("button", { name: "Read error" }).click();
    await expect(status).toHaveText("Read failed");
    await page.getByRole("button", { name: "Conflict" }).click();
    await expect(status).toHaveText("External change detected");

    await page.getByLabel("Delay response").check();
    await page.getByRole("button", { name: "Snapshot" }).click();
    await page.getByLabel("Fixture").selectOption("long");
    await page.clock.runFor(250);
    await expect(page.getByRole("heading", { name: "big.org" })).toBeVisible();
    await expect(page.locator("article")).toContainText("Раздел 400");
    await expect(status).toBeEmpty();
});

test("T-008 navigates nested fixtures with duplicate names and updates the selector", async ({ page }) => {
    await page.goto("/");
    const files = page.getByRole("complementary", { name: "Test files" });
    await expect(files.locator("#files > details > summary")).toHaveText([
        "assets", "cases", "Mathematics", "Русский язык", "日本語",
    ]);
    await expect(files.locator("[aria-current]")).toHaveText("文法.org");
    await files.getByText("Mathematics", { exact: true }).click();
    for (const [folder, title] of [["Algebra", "Основы теории групп"], ["Topology", "Топологические группы"]]) {
        await files.getByText(folder, { exact: true }).click();
        const branch = files.locator("details").filter({ has: page.locator("summary", { hasText: folder }) }).last();
        await branch.getByRole("button", { name: "Groups.org" }).click();
        await expect(page.getByRole("heading", { name: "Groups.org" })).toBeVisible();
        await expect(page.locator("article")).toContainText(title);
        await expect(page.getByRole("combobox", { name: "Fixture" })).toHaveValue(`Mathematics/${folder}/Groups.org`);
    }
    await files.getByText("Mathematics", { exact: true }).click();
    await expect(files.getByText("Algebra")).toBeHidden();
    await page.getByRole("combobox", { name: "Fixture" }).selectOption("long");
    await expect(files.locator("[aria-current]")).toHaveText("big.org");
    await expect(files.getByRole("button", { name: "big.org" })).toBeVisible();
    await expect(files.getByRole("button", { name: /invalid-utf8/ })).toBeDisabled();
    await files.getByRole("button", { name: "hostile.org" }).click();
    await expect(page.locator("article")).toContainText("fixture-marker");
    await expect(page.locator("main iframe, main script")).toHaveCount(0);
});

test("T-008 keeps Unicode filenames and empty notes accessible on a phone", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await page.goto("/");
    await page.getByText("Русский язык", { exact: true }).click();
    const name = "заметка с пробелами.org";
    await page.getByRole("button", { name }).click();
    await expect(page.getByRole("heading", { name })).toBeVisible();
    await page.getByRole("button", { name: "Empty.org" }).click();
    await expect(page.getByRole("heading", { name: "Empty.org" })).toBeVisible();
    await expect(page.locator("article")).toBeEmpty();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test("T-013 renders the Org fixture as a structured article on mobile", async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/markup.org");
    const article = page.getByRole("article");
    await expect(article.locator("header")).toHaveText("Разметка и блоки");
    await expect(article.getByRole("heading", { level: 1 })).toHaveText("Первый раздел");
    await expect(article.getByRole("heading", { level: 2 })).toHaveText("Подраздел");
    await expect(article.locator("p strong, p em, p u, p del, p code")).toHaveText([
        "Жирный", "курсив", "подчёркнутый", "зачёркнутый", "код", "литерал",
    ]);
    await expect(article.locator("ul > li > ul > li")).toHaveText("Вложенный пункт");
    await expect(article.locator("ol > li")).toHaveText(["Один", "Два"]);
    await expect(article.locator("thead th")).toHaveText(["Имя", "Значение"]);
    await expect(article.locator("tbody td")).toHaveText(["alpha", "1", "beta", "2"]);
    await expect(article.locator("blockquote p")).toHaveText("Цитата для проверки разметки.");
    await expect(article.locator("pre code")).toHaveText("Текст с <угловыми скобками>.");
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test("T-014 preserves the buffer through mode changes and keeps HTML inert", async ({ page }) => {
    await page.goto("/");
    const fixture = page.getByLabel("Fixture");
    const article = page.getByRole("article");
    await fixture.selectOption("cases/unknown-syntax.org");
    for (const token of ["#+X_FIXTURE_DIRECTIVE", ":PROPERTIES:", ":FIXTURE_DRAWER:", "#+begin_fixture"]) {
        await expect(article).toContainText(token);
    }
    const files = await (await page.request.get("/harness/fixtures.json")).json();
    for (const name of ["unknown-syntax", "mixed-eol", "utf8-bom-crlf", "hostile"]) {
        const path = "cases/" + name + ".org";
        await fixture.selectOption(path);
        await page.getByLabel("Mode").selectOption("Source");
        await expect(page.getByLabel("Org source")).toBeVisible();
        await page.getByLabel("Mode").selectOption("Reading");
        await page.getByRole("button", { name: "Snapshot" }).click();
        const snapshot = await page.getByRole("status").textContent();
        expect(snapshot?.replace(/^Snapshot \d+: /, "")).toBe(files.find((f: { path: string }) => f.path === path).text);
    }
    await expect(article.locator("pre")).toContainText("<iframe");
    await expect(article.locator("iframe, img, a, script, [style], [onclick]")).toHaveCount(0);
});
