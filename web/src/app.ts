import "katex/dist/katex.min.css";
import "./app.css";
import type { HostTransport } from "./transport";

export function mountApp(root: HTMLElement, host?: HostTransport): void {
    root.innerHTML = `
        <h1>Org Notes</h1>
        <section aria-label="Document" hidden>
            <h2></h2>
            <p class="mode"></p>
            <pre></pre>
            <textarea aria-label="Org source" spellcheck="false" hidden></textarea>
            <p role="status"></p>
        </section>`;

    const documentPanel = root.querySelector("section")!;
    const name = documentPanel.querySelector("h2")!;
    const mode = documentPanel.querySelector<HTMLParagraphElement>(".mode")!;
    const reading = documentPanel.querySelector("pre")!;
    const editor = documentPanel.querySelector("textarea")!;
    const status = documentPanel.querySelector('[role="status"]')!;
    let sessionId: string | undefined;

    host?.connect((message) => {
        if (message.type === "openDocument") {
            sessionId = message.sessionId;
            name.textContent = message.name;
            editor.value = message.text;
            reading.textContent = message.text;
            mode.textContent = "Reading";
            reading.hidden = false;
            editor.hidden = true;
            status.textContent = "";
            documentPanel.hidden = false;
            return;
        }
        if (sessionId !== message.sessionId) return;

        switch (message.type) {
            case "setMode":
                mode.textContent = message.mode;
                reading.hidden = message.mode !== "Reading";
                editor.hidden = message.mode === "Reading";
                reading.textContent = editor.value;
                break;
            case "requestSnapshot":
                host.send({ type: "snapshot", sessionId, requestId: message.requestId, text: editor.value });
                break;
            case "loadResource":
                host.send({ type: "resourceRequest", sessionId, path: message.path });
                break;
            case "status":
                status.textContent = message.text;
                break;
        }
    });
    host?.send({ type: "ready" });
}
