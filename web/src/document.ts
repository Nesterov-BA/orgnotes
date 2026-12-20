import type { createSourceEditor } from "./editor";
import { renderReading, type ReadingOptions } from "./reader";
import type { Mode } from "./transport";

export function mountDocument(
    root: HTMLElement,
    original: string,
    options: ReadingOptions,
    onDirty: (dirty: boolean) => void,
) {
    const article = document.createElement("article");
    const source = document.createElement("div");
    source.className = "source";
    root.replaceChildren(article, source);
    let editor: ReturnType<typeof createSourceEditor> | undefined;
    let disposed = false;
    const text = () => editor?.text() ?? original;
    async function setMode(mode: Mode) {
        const reading = mode === "Reading";
        article.hidden = !reading;
        source.hidden = reading;
        if (reading) {
            renderReading(article, text(), options);
        } else {
            if (!editor) {
                source.textContent = "Loading editor…";
                try {
                    const module = await import("./editor");
                    if (disposed || source.hidden || editor) return;
                    source.replaceChildren();
                    editor = module.createSourceEditor(source, original, onDirty);
                } catch {
                    source.textContent = "Could not open the editor. Return to Reading and try again.";
                    return;
                }
            }
            editor.show();
        }
    }
    setMode("Reading");
    return {
        setMode, text,
        destroy() {
            disposed = true;
            editor?.destroy();
        },
    };
}
