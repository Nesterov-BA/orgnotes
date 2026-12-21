package io.github.nesterovba.orgnotes

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nesterovba.orgnotes.data.FolderAccess
import io.github.nesterovba.orgnotes.ui.MainActivity
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FolderSelectionTest {
    @Test
    fun t006_selectCancelRestoreRevokeAndReselect() {
        val folder = InstrumentationRegistry.getArguments().getString("safSelectionFolder").orEmpty()
        assumeTrue("Set safSelectionFolder on a dedicated AVD", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P101-[A-Za-z0-9-]+")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val provider = "com.android.externalstorage.documents"
        val id = "primary:Documents/$folder"
        val tree = DocumentsContract.buildTreeDocumentUri(provider, id)
        check(resolver.persistedUriPermissions.isEmpty()) { "Use a fresh test installation" }

        // Only steer DocumentsUI to the staged directory. The app launches and handles the picker.
        val monitor = TestPicker(provider, id)
        fun selectFolder() {
            clickLabel(context.getString(R.string.choose_folder))
            awaitLabel(folder)
            clickLabel("Use this folder")
            clickLabel("Allow")
            awaitLabel(context.getString(R.string.folder_access))
            awaitLabel(folder)
            assertTrue(resolver.persistedUriPermissions.any {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            })
        }

        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                selectFolder()
                scenario.onActivity { monitor.cancelNext = true }
                clickLabel(context.getString(R.string.change_folder))
                assertTrue(monitor.cancelled.await(5, TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
                awaitLabel(folder)
                awaitLabel(context.getString(R.string.folder_access))
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                awaitLabel(folder)
                awaitLabel(context.getString(R.string.folder_access))
                scenario.moveToState(Lifecycle.State.CREATED)
                resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(context.getString(R.string.folder_read_only))
                scenario.moveToState(Lifecycle.State.CREATED)
                resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(context.getString(R.string.folder_permission_error))
                selectFolder()
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun t008_displaysSortedTreeAndRestoresExpandedBranches() {
        withFixtureTree(afterClose = {
            ActivityScenario.launch(MainActivity::class.java).use {
                awaitLabel("Groups.org")
                clickLabel("Mathematics")
                awaitLabel("文法.org")
            }
        }) {
            awaitLabel("Mathematics")
            val folders = listOf("assets", "cases", "EmptyFolder", "Mathematics")
            assertEquals(folders, visibleLabels().filter { it in folders })
            clickLabel("Mathematics")
            clickLabel("Algebra")
            awaitLabel("Groups.org")
            clickLabel("Mathematics")
            awaitCollapsedBranch("Mathematics", "Groups.org")
            clickLabel("日本語")
            awaitLabel("文法.org")
            clickLabel("Mathematics")
            awaitLabel("Groups.org")
        }
    }

    @Test
    fun t010_opensInboxAndEmptyNotesWithoutWriting() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            fun bytes(name: String): ByteArray {
                val id = DocumentsContract.getTreeDocumentId(tree) + "/" + name
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                return checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
            }

            val original = bytes("Inbox.org")
            assertTrue(original.decodeToString().startsWith("#+TITLE: Входящие"))
            assertEquals(0, bytes("Empty.org").size)
            openCase("invalid-utf8.org")
            awaitLabel(string(R.string.note_invalid_utf8))
            clickLabel(string(R.string.retry))
            awaitLabel(string(R.string.note_invalid_utf8))
            clickLabel(string(R.string.back_to_files))

            scrollToLabel("Inbox.org")
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            clickLabel("Empty.org")
            awaitLabel(string(R.string.empty_note))
            clickLabel(string(R.string.back_to_files))
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
            assertArrayEquals(original, bytes("Inbox.org"))
            assertEquals(0, bytes("Empty.org").size)
        }
    }

    @Test
    fun t011_refreshAndResumeReflectExternalChangesAndRevokedAccess() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            val parentId = DocumentsContract.getTreeDocumentId(tree) + "/EmptyFolder"
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
            clickLabel("EmptyFolder")
            awaitLabel(string(R.string.empty_folder))

            // Change only a throwaway document through the provider, outside the app's repository.
            val token = UUID.randomUUID().toString().take(8)
            val original = "A-$token.org"
            val renamed = "B-$token.org"
            var file = checkNotNull(DocumentsContract.createDocument(
                resolver, parent, "application/octet-stream", original,
            ))
            var deleted = false
            try {
                clickLabel(string(R.string.refresh))
                awaitLabel(original)
                scenario.moveToState(Lifecycle.State.CREATED)
                file = checkNotNull(DocumentsContract.renameDocument(resolver, file, renamed))
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(renamed)
                assertTrue(original !in visibleLabels())

                clickLabel(renamed)
                awaitLabel(string(R.string.empty_note))
                val changed = "* Внешняя правка"
                checkNotNull(resolver.openOutputStream(file, "rwt")).use { it.write(changed.encodeToByteArray()) }
                clickLabel(string(R.string.refresh))
                awaitReading(scenario, "h1", "Внешняя правка")
                scenario.moveToState(Lifecycle.State.CREATED)
                deleted = DocumentsContract.deleteDocument(resolver, file)
                assertTrue(deleted)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(string(R.string.note_missing))
                clickLabel(string(R.string.back_to_files))
                awaitLabel(string(R.string.empty_folder))
                assertTrue(renamed !in visibleLabels())
            } finally {
                if (!deleted) check(DocumentsContract.deleteDocument(resolver, file))
            }

            resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clickLabel(string(R.string.refresh))
            awaitLabel(string(R.string.folder_permission_error))
            awaitLabel(string(R.string.choose_folder))
        }
    }

    @Test
    fun t012_deliversHostileSourceAsTextInTheLocalWebView() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            val id = DocumentsContract.getTreeDocumentId(tree) + "/cases/hostile.org"
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val source = checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            openCase("hostile.org")
            awaitReading(scenario, "pre", source.substringAfter("\n\n").substringBefore("\n\n"))
            awaitArticle(scenario, """Array.from(document.querySelectorAll("article [role=link]"),
                link => link.title).join(",")""", "https://example.invalid/image.png")
            clickLabel(string(R.string.back_to_files))
            scrollToLabel("markup.org")
            clickLabel("markup.org")
            awaitReading(scenario, "table tbody tr td", "alpha")
            awaitReading(scenario, "pre code", "Текст с <угловыми скобками>.\n")
        }
    }

    @Test
    fun t015_t017_rendersMathAndIsolatesInvalidFormulasOffline() {
        withFixtureTree { scenario ->
            openCase("broken-math.org")
            awaitReading(scenario, ".math-inline code", """\(\fixtureUnknownCommand{x}\)""")
            awaitReading(scenario, ".math-display code", "\\[\n\\frac{1}{\n\\]")
            awaitReading(scenario, "h1:last-of-type", "Следующий раздел")
            clickLabel(string(R.string.back_to_files))
            scrollToLabel("math.org")
            clickLabel("math.org")
            awaitReading(scenario, ".math-inline .katex-html", "α")
            awaitReading(scenario, ".math-display math msqrt", "x")
        }
    }

    @Test
    fun t018_t019_loadsOnlyLocalImagesFromTheSelectedTree() {
        withFixtureTree { scenario ->
            openCase("links.org")
            awaitArticle(scenario, """
                (() => {
                    const images = Array.from(document.querySelectorAll("article img"));
                    if (images.length !== 5 || images.some(image => !image.complete ||
                        !image.src.startsWith(location.origin + "/images/"))) return null;
                    const missing = document.querySelector("article .image-unavailable");
                    if (!missing?.textContent.includes("../assets/missing.png")) return null;
                    return images.map(image => image.alt + "=" + image.naturalWidth).join(",");
                })()
            """.trimIndent(), "diagram.png=48,photo.jpg=48,sample.webp=48,animation.gif=24,Схема 画像.png=48")

            // Bypass the TS path guard to check the native request boundary too.
            awaitArticle(scenario, """
                (() => {
                    if (!window.probe) {
                        window.probe = "pending";
                        const prefix = document.querySelector("article img").src.replace(/[^/]+$/, "");
                        const paths = ["../../vault/assets/diagram.png", "/assets/diagram.png",
                            "%2e%2e/assets/diagram.png", "content://other/diagram.png"];
                        const urls = paths.map(path => prefix + btoa(path).replace(/=+$/, ""));
                        urls.push(prefix.replace(/images\/[^/]+/, "images/stale") + btoa("../assets/diagram.png"));
                        Promise.all(urls.map(url => new Promise(resolve => {
                            const image = new Image();
                            image.onload = () => resolve("loaded");
                            image.onerror = () => resolve("blocked");
                            image.src = url;
                        }))).then(results => window.probe = results.join(","));
                    }
                    return window.probe;
                })()
            """.trimIndent(), "blocked,blocked,blocked,blocked,blocked")
        }
    }

    @Test
    fun t020_followsExactRelativeLinksAndKeepsTheSourceOnFailure() {
        withFixtureTree { scenario ->
            openCase("links.org")
            tapLink(scenario, "Несуществующая заметка")
            awaitLabel(string(R.string.link_unavailable))
            awaitLabel("links.org")
            tapLink(scenario, "Определение")
            awaitReading(scenario, "header", "Основы теории групп")
            tapLink(scenario, "Кольца")
            awaitReading(scenario, "h1", "Кольца")
            tapLink(scenario, "Определение группы")
            awaitReading(scenario, "header", "Основы теории групп")
            tapLink(scenario, "Топологические группы")
            awaitReading(scenario, "header", "Топологические группы")
            clickLabel(string(R.string.back_to_files))
            scrollToLabel("links.org")
            clickLabel("links.org")
            tapLink(scenario, "Имя с пробелами")
            awaitReading(scenario, "header", "Юникод")
            tapLink(scenario, "Соседняя папка")
            awaitReading(scenario, "header", "Пример заметки")
        }
    }

    @Test
    fun t021_onlyATapDispatchesTheBrowserIntent() {
        withFixtureTree { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val requests = LinkedBlockingQueue<Intent>()
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                    if (intent.action != Intent.ACTION_VIEW) return null
                    requests.offer(intent)
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
                }
            }
            instrumentation.addMonitor(monitor)
            try {
                openCase("links.org")
                awaitArticle(scenario, """
                    (() => {
                        const link = document.querySelector("article [role=link][title^='https:']");
                        if (!link || link.hasAttribute("href")) return null;
                        link.click();
                        return link.title;
                    })()
                """.trimIndent(), "https://example.invalid/reference")
                instrumentation.waitForIdleSync()
                assertTrue(requests.isEmpty())
                tapLink(scenario, "Внешняя ссылка")
                val intent = checkNotNull(requests.poll(5, TimeUnit.SECONDS))
                assertEquals("https://example.invalid/reference", intent.dataString)
                assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE))
                awaitLabel("links.org")
                assertTrue(requests.isEmpty())
            } finally {
                instrumentation.removeMonitor(monitor)
            }
        }
    }

    @Test
    fun t022_t023_readsUntrustedNoteWithLocalResourcesInSystemTheme() {
        withFixtureTree { scenario ->
            openCase("reading.org")
            awaitArticle(scenario, """
                (() => {
                    const article = document.querySelector("article");
                    if (!article?.querySelector("math msup")) return "waiting for final formula";
                    if (window.orgProbe !== undefined ||
                        article.querySelector("script, iframe, a, object, embed, [onclick], [onerror]")) return "active content";
                    if (!article.textContent.includes("<script>window.orgProbe=2</script>") ||
                        !article.textContent.includes("window.orgProbe = 4;") ||
                        !article.querySelector(".math-inline code")?.textContent.includes("\\def")) return "missing literal";
                    return article.querySelector("header")?.textContent;
                })()
            """.trimIndent(), "Чтение · 日本語 😀")

            var dark = false
            scenario.onActivity { activity ->
                val mode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                dark = mode == Configuration.UI_MODE_NIGHT_YES
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                assertTrue(web.settings.blockNetworkLoads)
                assertTrue(!web.settings.allowFileAccess && !web.settings.allowContentAccess)
            }
            val background = if (dark) "rgb(22, 20, 27)" else "rgb(251, 248, 255)"
            awaitArticle(scenario, """
                (() => {
                    const root = document.documentElement;
                    if (root.scrollWidth > root.clientWidth) return "horizontal overflow";
                    if (matchMedia("(prefers-color-scheme: dark)").matches !== $dark) return "wrong theme";
                    if (document.images.length !== 1 || document.images[0].naturalWidth !== 48 ||
                        !document.images[0].src.startsWith(location.origin + "/images/")) return "missing local image";
                    const urls = performance.getEntriesByType("resource").map(entry => entry.name);
                    if (urls.some(url => !url.startsWith(location.origin + "/"))) return "external resource";
                    if (!urls.some(url => url.endsWith(".woff2")) ||
                        !Array.from(document.fonts).some(f => f.family.startsWith("KaTeX") && f.status === "loaded"))
                        return "missing local font";
                    return getComputedStyle(root).backgroundColor;
                })()
            """.trimIndent(), background)
        }
    }

    @Test
    fun t024_editsOrgThroughImeAndDiscardsOnlyAfterConfirmation() {
        withFixtureTree { scenario ->
            scrollToLabel("Inbox.org")
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
            command(scenario, "Source")
            awaitArticle(scenario, """
                (() => {
                    const editor = document.querySelector(".cm-content");
                    if (!editor || !editor.querySelector(".org-heading") || !editor.querySelector(".org-link"))
                        return "missing tokens";
                    const nonce = document.querySelector('meta[name=style-nonce]').content;
                    if (!/^[a-f0-9]{32}$/.test(nonce) ||
                        !Array.from(document.querySelectorAll("style")).some(el => el.nonce === nonce && el.sheet))
                        return "missing editor styles";
                    const rect = editor.querySelector(".cm-line").getBoundingClientRect();
                    const x = rect.left + rect.width / 2, y = rect.top + rect.height / 2;
                    if (!editor.contains(document.elementFromPoint(x, y))) return "first line is clipped";
                    window.tapPoint = [x / innerWidth, y / innerHeight];
                    return editor.querySelector(".org-marker")?.textContent;
                })()
            """.trimIndent(), "#+TITLE:")
            val connection = tapEditor(scenario)
            val lines = """Array.from(document.querySelectorAll(".cm-line"), l => l.textContent).join("\n")"""
            val first = """document.querySelector(".cm-line")?.textContent"""
            // Observe composition in the page. Waiting between IME calls lets the
            // real keyboard treat the test input as an external edit and commit it.
            awaitArticle(scenario, """
                (() => {
                    window.compositions = [];
                    const editor = document.querySelector(".cm-content");
                    window.probe = new MutationObserver(() => {
                        const text = editor.querySelector(".cm-line")?.textContent;
                        if (text !== window.compositions.at(-1)) window.compositions.push(text);
                    });
                    window.probe.observe(editor, { subtree: true, childList: true, characterData: true });
                    return "listening";
                })()
            """.trimIndent(), "listening")
            connection.ime {
                setSelection(0, 0) && setComposingText("Прив", 1) && commitText("Привет ", 1) &&
                    setComposingText("にほん", 1) && commitText("日本語 😀", 1) && finishComposingText()
            }
            awaitArticle(scenario, first, "Привет 日本語 😀#+TITLE: Входящие")
            awaitArticle(scenario, """
                (() => {
                    window.probe.disconnect();
                    const first = window.compositions.indexOf("Прив#+TITLE: Входящие");
                    const second = window.compositions.indexOf("Привет にほん#+TITLE: Входящие");
                    return first >= 0 && second > first ? "composed" : window.compositions.join("|");
                })()
            """.trimIndent(), "composed")
            connection.ime { setSelection(0, 6) }
            val selection = """
                (() => {
                    const s = getSelection();
                    if (s.rangeCount && !s.isCollapsed) return s.getRangeAt(0).toString();
                    const line = document.querySelector(".cm-line");
                    return JSON.stringify([document.activeElement.className, line.innerHTML, s.anchorOffset,
                        s.focusOffset, s.anchorNode?.nodeName, line.getBoundingClientRect()]);
                })()
            """.trimIndent()
            awaitArticle(scenario, selection, "Привет")
            connection.ime { commitText("Вставка\n𠮷", 1) }
            awaitArticle(scenario, "($lines).split('\\n').slice(0, 2).join('\\n')", "Вставка\n𠮷 日本語 😀#+TITLE: Входящие")
            command(scenario, "Undo")
            awaitArticle(scenario, first, "Привет 日本語 😀#+TITLE: Входящие")
            command(scenario, "Redo")
            awaitArticle(scenario, first, "Вставка")
            command(scenario, "Reading")
            awaitArticle(scenario, "document.querySelector('article').textContent.includes('𠮷 日本語 😀').toString()", "true")
            awaitArticle(scenario, "document.querySelector('.modes small').textContent", "Unsaved")
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            tapLink(scenario, "Группы")
            clickLabel(string(R.string.keep_editing))
            clickLabel(string(R.string.refresh))
            clickLabel(string(R.string.keep_editing))
            clickLabel(string(R.string.back_to_files))
            clickLabel(string(R.string.keep_editing))
            command(scenario, "Source")
            awaitArticle(scenario, first, "Вставка")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            clickLabel(string(R.string.discard))
            scrollToLabel("Inbox.org")
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
        }
    }

    @Test
    fun t025_preservesReadingAndSourcePositionsAndRestoresCleanState() {
        withFixtureTree { scenario ->
            openCase("big.org")
            awaitReading(scenario, "header", "Длинная заметка")
            fun scroll(selector: String, top: Int) {
                awaitArticle(scenario, """
                    (() => {
                        const el = document.querySelector("$selector");
                        if (!el || el.scrollHeight < el.clientHeight + $top) return null;
                        el.scrollTop = $top;
                        return Math.round(el.scrollTop).toString();
                    })()
                """.trimIndent(), top.toString())
            }
            fun position(selector: String, top: Int) {
                awaitArticle(scenario, """
                    Math.round(document.querySelector("$selector")?.scrollTop).toString()
                """.trimIndent(), top.toString())
            }
            awaitArticle(scenario, """
                (window.originalArticle = document.querySelector("article").textContent, "captured")
            """.trimIndent(), "captured")
            scroll("article", 700)
            command(scenario, "Source")
            scroll(".cm-scroller", 350)
            command(scenario, "Reading")
            position("article", 700)
            command(scenario, "Source")
            position(".cm-scroller", 350)
            val indicator = "document.querySelector('.modes small').textContent"
            awaitArticle(scenario, indicator, "")
            awaitArticle(scenario, """
                (() => {
                    const rect = document.querySelector(".cm-scroller").getBoundingClientRect();
                    const x = rect.left + 12, y = rect.top + 40;
                    if (!document.elementFromPoint(x, y)?.closest(".cm-line")) return null;
                    window.tapPoint = [x / innerWidth, y / innerHeight];
                    return "ready";
                })()
            """.trimIndent(), "ready")
            tapEditor(scenario).ime { commitText("Edited ", 1) }
            awaitArticle(scenario, indicator, "Unsaved")
            command(scenario, "Reading")
            position("article", 700)
            awaitArticle(scenario, "document.querySelector('article').textContent.includes('Edited').toString()", "true")
            command(scenario, "Source")
            command(scenario, "Undo")
            awaitArticle(scenario, indicator, "")
            command(scenario, "Reading")
            awaitArticle(scenario, """
                (document.querySelector("article:not([hidden])")?.textContent === window.originalArticle).toString()
            """.trimIndent(), "true")
            clickLabel(string(R.string.back_to_files))
            awaitLabel("big.org")
        }
    }

    private fun openCase(name: String) {
        clickLabel("cases")
        // Wait for the first child before scrolling the lazy list.
        awaitLabel("big.org")
        scrollToLabel(name)
        clickLabel(name)
    }

    private fun tapEditor(scenario: ActivityScenario<MainActivity>): InputConnection {
        tapWebPoint(scenario)
        awaitArticle(scenario, "document.activeElement.matches('.cm-content').toString()", "true")
        val input = LinkedBlockingQueue<InputConnection>()
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (input.isEmpty() && SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                // On cold start Gboard can finish composition while opening its input view.
                val insets = ViewCompat.getRootWindowInsets(web)
                if (insets?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                    web.onCreateInputConnection(EditorInfo())?.let { input.offer(it) }
                }
            }
            if (input.isEmpty()) SystemClock.sleep(100)
        }
        return checkNotNull(input.poll()) { "Expected the software keyboard and a WebView IME connection" }
    }

    // WebView may run the IME connection on its own handler thread.
    private fun InputConnection.ime(action: InputConnection.() -> Boolean) {
        val task = FutureTask { action() }
        (handler ?: Handler(Looper.getMainLooper())).post(task)
        assertTrue(task.get(5, TimeUnit.SECONDS))
    }

    private fun command(scenario: ActivityScenario<MainActivity>, label: String) {
        val quoted = JSONObject.quote(label)
        awaitArticle(scenario, """
            (() => {
                const button = Array.from(document.querySelectorAll(".modes button, .editor-tools button"))
                    .find(b => b.textContent === $quoted && !b.disabled);
                if (!button) return null;
                button.click();
                return "clicked";
            })()
        """.trimIndent(), "clicked")
    }

    // WebView must produce a trusted click. Use the actual DOM bounds at the current density.
    private fun tapLink(scenario: ActivityScenario<MainActivity>, label: String) {
        val quoted = JSONObject.quote(label)
        awaitArticle(scenario, """
            (() => {
                const link = Array.from(document.querySelectorAll("article [role=link]"))
                    .find(node => node.firstChild.textContent === $quoted);
                if (!link || !link.offsetWidth) return null;
                link.scrollIntoView({block: "nearest"});
                const rect = link.getBoundingClientRect();
                window.tapPoint = [(rect.left + rect.width / 2) / innerWidth, (rect.top + rect.height / 2) / innerHeight];
                return link.firstChild.textContent;
            })()
        """.trimIndent(), label)
        tapWebPoint(scenario)
    }

    private fun tapWebPoint(scenario: ActivityScenario<MainActivity>) {
        val sent = CountDownLatch(1)
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.frontend_webview)
            web.evaluateJavascript("window.tapPoint") { value ->
                val point = JSONArray(value)
                val x = point.getDouble(0).toFloat() * web.width
                val y = point.getDouble(1).toFloat() * web.height
                val now = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0)
                    web.dispatchTouchEvent(event)
                    event.recycle()
                }
                sent.countDown()
            }
        }
        assertTrue(sent.await(5, TimeUnit.SECONDS))
    }

    private fun awaitReading(scenario: ActivityScenario<MainActivity>, selector: String, expected: String) {
        val script = """
            (() => {
                if (!window.orgNotes || window !== window.top ||
                    location.origin !== "https://appassets.androidplatform.net" ||
                    document.querySelector("main script, main iframe, main img, main a, main [style]:not(.katex *)")) return null;
                return document.querySelector("main article $selector")?.textContent;
            })()
        """.trimIndent()
        awaitArticle(scenario, script, expected)
    }

    private fun awaitArticle(scenario: ActivityScenario<MainActivity>, script: String, expected: String) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        val responses = LinkedBlockingQueue<String>()
        var response: String? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                if (web != null && web.alpha == 1f && web.isShown) {
                    web.evaluateJavascript(script) { responses.offer(it ?: "null") }
                }
            }
            response = responses.poll(150, TimeUnit.MILLISECONDS)
            if (response != null && JSONTokener(response).nextValue() == expected &&
                string(R.string.loading_note) !in visibleLabels()
            ) return
            SystemClock.sleep(100)
        }
        error("The active document WebView expected $expected, received $response")
    }

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun withFixtureTree(
        afterClose: () -> Unit = {},
        test: (ActivityScenario<MainActivity>) -> Unit,
    ) {
        val args = InstrumentationRegistry.getArguments()
        val folder = args.getString("safRepositoryFolder").orEmpty()
        assumeTrue("Set safRepositoryFolder on a dedicated AVD", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P102-[A-Za-z0-9-]+")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val provider = "com.android.externalstorage.documents"
        val id = "primary:Documents/$folder/vault"
        val tree = DocumentsContract.buildTreeDocumentUri(provider, id)
        val previous = resolver.persistedUriPermissions
        val selection = args.getString("safSelectionFolder").orEmpty()
        check(previous.isEmpty() || (selection.matches(Regex("OrgNotes-P101-[A-Za-z0-9-]+")) &&
            previous.single().uri == DocumentsContract.buildTreeDocumentUri(provider, "primary:Documents/$selection")))
        // A previous run may have left this test tree expanded even after releasing its grant.
        runBlocking { FolderAccess(context).saveExpansion(tree, emptySet()) }
        val picker = TestPicker(provider, id)
        instrumentation.addMonitor(picker)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                clickLabel(context.getString(if (previous.isEmpty()) R.string.choose_folder else R.string.change_folder))
                awaitLabel("vault")
                clickLabel("Use this folder")
                clickLabel("Allow")
                awaitLabel(context.getString(R.string.folder_access))
                check(resolver.persistedUriPermissions.single().uri == tree)
                test(scenario)
            }
            afterClose()
        } finally {
            instrumentation.removeMonitor(picker)
            if (resolver.persistedUriPermissions.any { it.uri == tree }) {
                resolver.releasePersistableUriPermission(
                    tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    private class TestPicker(val provider: String, val id: String) : Instrumentation.ActivityMonitor() {
        val cancelled = CountDownLatch(1)
        var cancelNext = false
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_OPEN_DOCUMENT_TREE) return null
            if (cancelNext) {
                cancelNext = false
                cancelled.countDown()
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(provider, id))
            return null
        }
    }
}
