import { mountApp } from "../src/app";
import type { HostMessage, HostTransport, Mode } from "../src/transport";
import { loadFiles, mountFiles } from "./files";
import "./browser.css";

const fixture = document.querySelector<HTMLSelectElement>("#fixture")!;
const mode = document.querySelector<HTMLSelectElement>("#mode")!;
const delayed = document.querySelector<HTMLInputElement>("#delay")!;
const tree = document.querySelector<HTMLElement>("#files")!;
const fixtures = await loadFiles().catch(error => {
    tree.textContent = "Could not load fixtures. Check the Vite log.";
    throw error;
});
const files = mountFiles(fixtures, fixture, tree);
let receive: (message: HostMessage) => void;
const images = new Map(fixtures.filter(file => file.image).map(file => [file.path, file.image]));
let parents: string[] = [];
let sessionId = 0;
let activeFixture = "";
let dirty = false;
let requestNumber = 0;

function openFixture(): boolean {
    if (dirty && !window.confirm("Discard unsaved edits?")) {
        fixture.value = activeFixture;
        return false;
    }
    dirty = false;
    activeFixture = fixture.value;
    sessionId++;
    mode.selectedIndex = 0;
    const { path, name, text } = files.current();
    parents = path.split("/").slice(0, -1);
    receive({ type: "openDocument", sessionId, name, text, depth: parents.length });
    return true;
}

function resolvedPath(target: { depth: number; names: string[] }) {
    return [...parents.slice(0, target.depth), ...target.names].join("/");
}

const transport: HostTransport = {
    openNote(target) {
        const path = resolvedPath(target);
        for (const [id, note] of files.notes) {
            if (note.path !== path) continue;
            fixture.value = id;
            if (openFixture()) root.scrollIntoView({ block: "start" });
            return true;
        }
        return false;
    },
    imageUrl(target) {
        return images.get(resolvedPath(target));
    },
    connect(receiver) {
        receive = receiver;
    },
    send(message) {
        if (message.type === "ready") {
            dirty = false; // Initial mount or a deliberate Vite HMR reset.
            openFixture();
            return;
        }
        if (message.sessionId !== sessionId) return;
        if (message.type === "changed") {
            dirty = message.dirty;
            return;
        }
        const reply: HostMessage = {
            type: "status",
            sessionId: message.sessionId,
            text: message.type === "snapshot"
                ? `Snapshot ${message.requestId}: ${message.text}`
                : message.path === "文法.org"
                    ? `Resource 文法.org: ${files.notes.get("sample")!.text.length} characters`
                    : "Resource unavailable",
        };
        if (delayed.checked) window.setTimeout(() => receive(reply), 250);
        else receive(reply);
    },
};

const root = document.querySelector<HTMLElement>("#app")!;
let dispose = mountApp(root, transport);
if (import.meta.hot) {
    import.meta.hot.accept("../src/app", (module) => {
        if (!module) return;
        dispose();
        dispose = module.mountApp(root, transport);
        mode.value = "Reading";
    });
}
fixture.addEventListener("change", openFixture);
mode.addEventListener("change", () => receive({ type: "setMode", sessionId, mode: mode.value as Mode }));
document.querySelector("#snapshot")!.addEventListener("click", () => {
    receive({ type: "requestSnapshot", sessionId, requestId: String(++requestNumber) });
});
document.querySelector("#resource")!.addEventListener("click", () => {
    receive({ type: "loadResource", sessionId, path: "文法.org" });
});
document.querySelector("#error")!.addEventListener("click", () => {
    receive({ type: "status", sessionId, text: "Read failed" });
});
document.querySelector("#conflict")!.addEventListener("click", () => {
    receive({ type: "status", sessionId, text: "External change detected" });
});
