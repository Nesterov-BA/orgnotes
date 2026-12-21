import "katex/dist/katex.min.css";
import "./app.css";
import { activeSession, type HostTransport } from "./transport";
import { mountDocument } from "./document";
import { resolveImagePath } from "./images";

export function mountApp(root: HTMLElement, host?: HostTransport): () => void {
    root.innerHTML = `
        <h1>Org Notes</h1>
        <section aria-label="Document" hidden>
            <h2></h2>
            <p class="mode"></p>
            <div class="note"></div>
            <p role="status"></p>
        </section>`;

    const documentPanel = root.querySelector("section")!;
    const name = documentPanel.querySelector("h2")!;
    const mode = documentPanel.querySelector<HTMLParagraphElement>(".mode")!;
    const panel = documentPanel.querySelector<HTMLElement>(".note")!;
    const status = documentPanel.querySelector('[role="status"]')!;
    let note: ReturnType<typeof mountDocument> | undefined;
    let depth = 0;
    function imageUrl(path: string) {
        const target = resolveImagePath(path, depth);
        return target && host?.imageUrl(target);
    }

    function open(text: string, sessionId: number) {
        note?.destroy();
        note = mountDocument(panel, text, {
            depth, imageUrl,
            onLink(target) {
                if (target.kind === "external") {
                    window.open(target.url, "_blank", "noopener,noreferrer");
                } else if (!host?.openNote(target.relative)) {
                    status.textContent = "Cannot open the linked note.";
                    status.scrollIntoView({ block: "nearest" });
                }
            },
        }, dirty => {
            mode.classList.toggle("dirty", dirty);
            host?.send({ type: "changed", sessionId, dirty });
        });
    }

    host?.connect(activeSession(message => {
        const { sessionId } = message;
        if (message.type === "openDocument") {
            name.textContent = message.name;
            depth = message.depth;
            open(message.text, sessionId);
            mode.classList.remove("dirty");
            mode.textContent = "Reading";
            status.textContent = "";
            documentPanel.hidden = false;
            return;
        }
        if (!note) return;

        switch (message.type) {
            case "setMode":
                mode.textContent = message.mode;
                note.setMode(message.mode);
                break;
            case "requestSnapshot":
                host.send({ type: "snapshot", sessionId, requestId: message.requestId, ...note.snapshot() });
                break;
            case "loadResource":
                host.send({ type: "resourceRequest", sessionId, path: message.path });
                break;
            case "status":
                status.textContent = message.text;
                break;
        }
    }));
    host?.send({ type: "ready" });
    return () => note?.destroy();
}
