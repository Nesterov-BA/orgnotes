import { expect, test } from "@playwright/test";

test.use({ viewport: { width: 320, height: 640 } });

test("T-024 composes text, selects, pastes and undoes in one editor", async ({ page, context }) => {
    await page.goto("/");
    const mode = page.getByLabel("Mode");
    await page.getByLabel("Fixture").selectOption("Empty.org");
    await mode.selectOption("Source");
    const editor = page.getByRole("textbox", { name: "Org source" });
    await editor.click();
    await expect(page.getByRole("button", { name: "Undo" })).toBeDisabled();
    await page.keyboard.type("* ");
    const cdp = await context.newCDPSession(page);
    for (const [composition, result] of [["Прив", "Привет"], ["にほん", "日本語"]]) {
        await cdp.send("Input.imeSetComposition", {
            text: composition, selectionStart: composition.length, selectionEnd: composition.length,
        });
        await expect(editor).toContainText(composition);
        await cdp.send("Input.insertText", { text: result });
        await page.keyboard.press("Space");
    }
    await page.keyboard.insertText("😀");
    await page.keyboard.press("Enter");
    await page.keyboard.type("abc");
    await page.keyboard.press("Shift+Home");
    expect(await page.evaluate(() => getSelection()?.toString())).toBe("abc");
    await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    await page.evaluate(() => navigator.clipboard.writeText("Замена\n𠮷 <script>"));
    await page.keyboard.press("Control+v");
    const lines = editor.locator(".cm-line");
    await expect(lines).toHaveText(["* Привет 日本語 😀", "Замена", "𠮷 <script>"]);
    await expect(editor.locator("script")).toHaveCount(0);
    await page.getByRole("button", { name: "Undo" }).click();
    await expect(lines).toHaveText(["* Привет 日本語 😀", "abc"]);
    await page.getByRole("button", { name: "Redo" }).click();
    await expect(lines).toHaveCount(3);
    await page.keyboard.press("Control+z");
    await expect(lines).toHaveCount(2);
    await page.keyboard.press("Control+y");
    await expect(lines).toHaveText(["* Привет 日本語 😀", "Замена", "𠮷 <script>"]);
    await mode.selectOption("Reading");
    await expect(page.locator("article h1")).toHaveText("Привет 日本語 😀");
    await expect(page.locator("article")).toContainText("𠮷 <script>");
    await mode.selectOption("Source");
    await page.getByRole("button", { name: "Snapshot" }).click();
    expect(await page.getByRole("status").textContent()).toBe("Snapshot 1: * Привет 日本語 😀\nЗамена\n𠮷 <script>");
    page.once("dialog", dialog => dialog.accept());
    await page.getByLabel("Fixture").selectOption("Inbox.org");
    await mode.selectOption("Source");
    await expect(page.getByRole("button", { name: "Undo" })).toBeDisabled();
    await expect(editor).not.toContainText("Замена");
});

test("T-024 highlights Org without hiding markers or parsing code as headings", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Mode").selectOption("Source");
    const editor = page.getByLabel("Org source");
    await editor.fill([
        "#+TITLE: Пример", "* Раздел", "# Заметка", "- *жирный* /курсив/ ~код~",
        "[[file:Inbox.org][Входящие]]", "#+begin_src text", "* literal", "#+end_src", "** 日本語",
    ].join("\n"));
    await expect(editor.locator(".org-heading")).toHaveText(["* Раздел", "** 日本語"]);
    await expect(editor.locator(".org-marker")).toHaveText(["#+TITLE:", "-", "#+begin_src text", "#+end_src"]);
    await expect(editor.locator(".org-code")).toHaveText(["~код~", "* literal"]);
    await expect(editor.locator(".org-strong")).toHaveText("*жирный*");
    await expect(editor.locator(".org-emphasis")).toHaveText("/курсив/");
    await expect(editor.locator(".org-link")).toHaveText("[[file:Inbox.org][Входящие]]");
    await expect(editor.locator(".org-comment")).toHaveText("# Заметка");
    for (const colorScheme of ["dark", "light"] as const) {
        await page.emulateMedia({ colorScheme });
        expect(await editor.evaluate(el =>
            getComputedStyle(el.querySelector(".org-heading")!).color !== getComputedStyle(el).color &&
            document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    }
});

test("T-024 preserves untouched line endings through edits and undo", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("cases/mixed-eol.org");
    await page.getByLabel("Mode").selectOption("Source");
    const editor = page.getByLabel("Org source");
    await editor.focus();
    await page.keyboard.press("Control+Home");
    await page.keyboard.insertText("A");
    await page.keyboard.press("Control+End");
    await page.keyboard.press("Home");
    await page.keyboard.press("Backspace");
    await expect(editor.locator(".cm-line")).toHaveCount(2);
    await page.getByRole("button", { name: "Undo" }).click();
    await page.getByRole("button", { name: "Snapshot" }).click();
    expect(await page.getByRole("status").textContent()).toBe(
        "Snapshot 1: A* LF\n* CRLF\r\n* Without final newline");
    await page.getByRole("button", { name: "Undo" }).click();
    await expect(page.locator(".mode")).not.toHaveClass(/dirty/);
    await page.getByRole("button", { name: "Snapshot" }).click();
    expect(await page.getByRole("status").textContent()).toBe(
        "Snapshot 2: * LF\n* CRLF\r\n* Without final newline");
});

test("T-025 restores both scroll positions, selection and undo history across modes", async ({ page }) => {
    await page.goto("/");
    await page.getByLabel("Fixture").selectOption("long");
    const mode = page.getByLabel("Mode");
    const article = page.getByRole("article");
    await expect(article).toContainText("Раздел 400");
    await page.evaluate(() => document.fonts.ready);
    await article.evaluate(el => el.scrollTop = 850);
    await expect(article).toHaveJSProperty("scrollTop", 850);
    await mode.selectOption("Source");
    const editor = page.getByLabel("Org source");
    await editor.focus();
    await page.keyboard.press("Control+End");
    await page.keyboard.insertText("Last edit");
    await page.keyboard.press("Shift+Home");
    const scroller = page.locator(".cm-scroller");
    await expect(editor).toContainText("Last edit");
    await expect.poll(() => scroller.evaluate(el => el.scrollTop)).toBeGreaterThan(1000);
    const top = await scroller.evaluate(el => el.scrollTop);
    await mode.selectOption("Reading");
    await expect(article).toContainText("Last edit");
    await expect(article).toHaveJSProperty("scrollTop", 850);
    await expect(page.locator(".mode")).toHaveClass(/dirty/);
    await mode.selectOption("Source");
    await editor.focus();
    await expect.poll(() => page.evaluate(() => getSelection()?.toString())).toBe("Last edit");
    await expect(scroller).toHaveJSProperty("scrollTop", top);
    await page.keyboard.press("Control+z");
    await expect(page.locator(".mode")).not.toHaveClass(/dirty/);
    await mode.selectOption("Reading");
    await expect(article).not.toContainText("Last edit");
    await expect(article).toHaveJSProperty("scrollTop", 850);
});

test("T-026 changing a dirty fixture or following a link requires a decision", async ({ page }) => {
    await page.goto("/");
    const fixture = page.getByLabel("Fixture");
    const mode = page.getByLabel("Mode");
    await fixture.selectOption("Inbox.org");
    await mode.selectOption("Source");
    await page.getByLabel("Org source").fill("* Changed\n[[file:Empty.org][Next]]");
    page.once("dialog", dialog => dialog.dismiss());
    await fixture.selectOption("sample");
    await expect(fixture).toHaveValue("Inbox.org");
    await expect(page.getByLabel("Org source")).toContainText("Changed");
    await mode.selectOption("Reading");
    const next = page.getByRole("link", { name: "Next" });
    page.once("dialog", dialog => dialog.dismiss());
    await next.click();
    await expect(page.locator("#files [aria-current]")).toHaveText("Inbox.org");
    await expect(page.locator(".mode")).toHaveClass(/dirty/);
    page.once("dialog", dialog => dialog.accept());
    await next.click();
    await expect(fixture).toHaveValue("Empty.org");
    await expect(page.locator(".mode")).not.toHaveClass(/dirty/);
    await expect(page.getByRole("article")).toBeEmpty();
});
