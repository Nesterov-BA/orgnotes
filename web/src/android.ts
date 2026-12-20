import { mountApp } from "./app";
import { androidImageUrl } from "./images";
import { mountDocument } from "./document";
import { connectDocument, type AndroidPort } from "./bridge";

const root = document.querySelector<HTMLElement>("#app")!;
const port = (window as Window & { orgNotes?: AndroidPort }).orgNotes;
if (port && window === window.top) {
    root.className = "document";
    connectDocument(port, (text, sessionId, depth, activate, changed) => {
        const controls = document.createElement("div");
        controls.className = "modes";
        const panel = document.createElement("div");
        const indicator = document.createElement("small");
        root.replaceChildren(controls, panel);
        const note = mountDocument(panel, text, {
            depth,
            imageUrl: path => androidImageUrl(path, sessionId, depth),
            onLink: target => activate(target.kind === "external" ? target.url : "file:" + target.path),
        }, dirty => {
            indicator.textContent = dirty ? "Unsaved" : "";
            changed(dirty);
        });
        for (const mode of ["Reading", "Source"] as const) {
            const button = document.createElement("button");
            button.type = "button";
            button.textContent = mode;
            button.setAttribute("aria-pressed", String(mode === "Reading"));
            button.onclick = () => {
                if (button.getAttribute("aria-pressed") === "true") return;
                note.setMode(mode);
                for (const item of controls.querySelectorAll("button")) {
                    item.setAttribute("aria-pressed", String(item === button));
                }
                root.classList.toggle("editing", mode === "Source");
                window.scrollTo(0, 0);
            };
            controls.append(button);
        }
        controls.append(indicator);
    });
} else {
    mountApp(root);
}
