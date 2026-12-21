import type { createSourceEditor } from "./editor";
import { renderReading, type ReadingOptions } from "./reader";
import type { Mode } from "./transport";

export function mountDocument(
    root: HTMLElement,
    original: string,
    options: ReadingOptions,
    onChange: (dirty: boolean, editorRevision: number) => void,
) {
    const article = document.createElement("article");
    const source = document.createElement("div");
    source.className = "source";
    root.replaceChildren(article, source);
    let editor: ReturnType<typeof createSourceEditor> | undefined;
    let editorRevision = 0;
    let renderedRevision = -1;
    let readingTop = 0;
    let disposed = false;
    const text = () => editor?.text() ?? original;
    async function setMode(mode: Mode) {
        if (disposed) return;
        const reading = mode === "Reading";
        if (!reading && !article.hidden) readingTop = article.scrollTop;
        article.hidden = !reading;
        source.hidden = reading;
        if (reading) {
            if (renderedRevision !== editorRevision) {
                renderReading(article, text(), options);
                renderedRevision = editorRevision;
            }
            article.scrollTop = readingTop;
        } else {
            if (!editor) {
                source.textContent = "Loading editor…";
                try {
                    const module = await import("./editor");
                    if (disposed || source.hidden || editor) return;
                    source.replaceChildren();
                    editor = module.createSourceEditor(source, original, dirty => {
                        onChange(dirty, ++editorRevision);
                    });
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
        setMode,
        snapshot: () => ({ text: text(), editorRevision }),
        destroy() {
            disposed = true;
            editor?.destroy();
        },
    };
}
