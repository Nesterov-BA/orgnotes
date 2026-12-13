import { expect, test } from "@playwright/test";

test("T-002 opens a fixture, shares source between modes and requests a snapshot", async ({ page }) => {
    await page.goto("/");
    await expect(page).toHaveURL(/\/harness\/$/);
    await expect(page.getByRole("heading", { name: "文法.org" })).toBeVisible();
    await expect(page.locator("pre")).toContainText("Пример заметки");
    await expect(page.locator("pre")).toContainText("λ, 😀, 𠮷");

    const mode = page.getByLabel("Mode");
    await mode.selectOption("Source");
    const editor = page.getByRole("textbox", { name: "Org source" });
    await expect(editor).toHaveValue(/日本語/);
    await editor.fill("* Edited org");
    await mode.selectOption("Live Preview");
    await expect(editor).toHaveValue("* Edited org");
    await mode.selectOption("Reading");
    await expect(page.locator("pre")).toHaveText("* Edited org");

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
    await expect(page.locator("pre")).toContainText("* Раздел 400");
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
        await expect(page.locator("pre")).toContainText(title);
        await expect(page.getByRole("combobox", { name: "Fixture" })).toHaveValue(`Mathematics/${folder}/Groups.org`);
    }
    await files.getByText("Mathematics", { exact: true }).click();
    await expect(files.getByText("Algebra")).toBeHidden();
    await page.getByRole("combobox", { name: "Fixture" }).selectOption("long");
    await expect(files.locator("[aria-current]")).toHaveText("big.org");
    await expect(files.getByRole("button", { name: "big.org" })).toBeVisible();
    await expect(files.getByRole("button", { name: /invalid-utf8/ })).toBeDisabled();
    await files.getByRole("button", { name: "hostile.org" }).click();
    await expect(page.locator("pre")).toContainText("fixture-marker");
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
    await expect(page.locator("pre")).toBeEmpty();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});
