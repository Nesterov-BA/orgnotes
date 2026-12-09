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
