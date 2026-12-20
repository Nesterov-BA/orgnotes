import { mountApp } from "./app";
import { androidImageUrl } from "./images";
import { renderReading } from "./reader";
import { connectDocument, type AndroidPort } from "./bridge";

const root = document.querySelector<HTMLElement>("#app")!;
const port = (window as Window & { orgNotes?: AndroidPort }).orgNotes;
if (port && window === window.top) {
    const reading = document.createElement("article");
    root.replaceChildren(reading);
    connectDocument(port, (text, sessionId, depth, activate) => {
        renderReading(reading, text, {
            depth,
            imageUrl: path => androidImageUrl(path, sessionId, depth),
            onLink: target => activate(target.kind === "external" ? target.url : "file:" + target.path),
        });
    });
} else {
    mountApp(root);
}
