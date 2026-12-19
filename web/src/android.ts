import { mountApp } from "./app";
import { renderReading } from "./reader";
import { connectDocument, type AndroidPort } from "./bridge";

const root = document.querySelector<HTMLElement>("#app")!;
const port = (window as Window & { orgNotes?: AndroidPort }).orgNotes;
if (port && window === window.top) {
    const reading = document.createElement("article");
    root.replaceChildren(reading);
    connectDocument(port, text => renderReading(reading, text));
} else {
    mountApp(root);
}
