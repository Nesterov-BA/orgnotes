import { defaultKeymap, history, historyKeymap, invertedEffects, redo, redoDepth, undo, undoDepth } from "@codemirror/commands";
import { HighlightStyle, StreamLanguage, syntaxHighlighting } from "@codemirror/language";
import { EditorState, StateEffect, StateField } from "@codemirror/state";
import { EditorView, keymap } from "@codemirror/view";
import { tags } from "@lezer/highlight";

// Tokenize visible source incrementally. Never interpret code inside literal blocks.
const org = StreamLanguage.define({
    startState: () => ({ block: "" }),
    token(stream, state) {
        if (stream.sol()) {
            if (state.block) {
                const end = stream.match(/^\s*#\+end_(src|example|export)\s*$/i);
                if (Array.isArray(end) && end[1].toLowerCase() === state.block) {
                    state.block = "";
                    return "meta";
                }
                stream.skipToEnd();
                return "monospace";
            }
            const begin = stream.match(/^\s*#\+begin_(src|example|export)\b.*/i);
            if (Array.isArray(begin)) {
                state.block = begin[1].toLowerCase();
                return "meta";
            }
            if (stream.match(/^\*+[ \t]+.*/)) return "heading";
            if (stream.match(/^\s*#\+[\w-]+:?/)) return "meta";
            if (stream.match(/^\s*#(?:\s.*|$)/)) return "comment";
            if (stream.match(/^\s*(?:[-+]|\d+[.)])(?=\s)/)) return "list";
        }
        if (stream.match(/^\[\[[^\[\]]+\](?:\[[^\[\]]*\])?\]/)) return "link";
        if (stream.match(/^([~=])[^~=]+?\1/)) return "monospace";
        if (stream.match(/^\*[^*\s][^*]*\*/)) return "strong";
        if (stream.match(/^\/[^/\s][^/]*\//)) return "emphasis";
        stream.next();
        stream.eatWhile(/[^[/~=*]/);
        return null;
    },
});

const colors = HighlightStyle.define([
    { tag: tags.heading, class: "org-heading" },
    { tag: [tags.meta, tags.list], class: "org-marker" },
    { tag: tags.comment, class: "org-comment" },
    { tag: tags.link, class: "org-link" },
    { tag: tags.monospace, class: "org-code" },
    { tag: tags.strong, class: "org-strong" },
    { tag: tags.emphasis, class: "org-emphasis" },
]);

export function createSourceEditor(parent: HTMLElement, original: string, onDirty: (dirty: boolean) => void) {
    const tools = document.createElement("div");
    tools.className = "editor-tools";
    function command(label: string, run: (view: EditorView) => boolean) {
        const button = document.createElement("button");
        button.type = "button";
        button.textContent = label;
        button.disabled = true;
        button.onmousedown = event => event.preventDefault();
        button.onclick = () => {
            run(view);
            view.focus();
        };
        tools.append(button);
        return button;
    }
    const previous = command("Undo", undo);
    const next = command("Redo", redo);
    const notice = document.createElement("small");
    notice.textContent = "Temporary edits only";
    tools.append(notice);
    parent.append(tools);

    const nonce = document.querySelector<HTMLMetaElement>('meta[name="style-nonce"]')?.content;
    const separator = original.match(/\r\n?|\n/)?.[0] ?? "\n";
    // CodeMirror uses one position per line break. Only mixed files need a
    // separate record of which separator belongs to each untouched boundary.
    const mixed = /\r/.test(original) && /\n/.test(original) &&
        /\r(?!\n)|(?:^|[^\r])\n/.test(original);
    const endings = mixed ? original.match(/\r\n?|\n/g) : null;
    const restore = StateEffect.define<readonly string[]>();
    const breaks = StateField.define<readonly string[]>({
        create: () => endings ?? [],
        update(value, transaction) {
            for (let i = transaction.effects.length - 1; i >= 0; i--) {
                const effect = transaction.effects[i];
                if (effect.is(restore)) return effect.value;
            }
            const before = transaction.startState.doc;
            transaction.changes.iterChanges((from, to, start, _end, inserted) => {
                const removed = before.lineAt(to).number - before.lineAt(from).number;
                const added = inserted.lines - 1;
                if (added === removed) return;
                const at = transaction.newDoc.lineAt(start).number - 1;
                value = value.slice(0, at).concat(Array(added).fill(separator), value.slice(at + removed));
            });
            return value;
        },
    });
    let dirty = false;
    const state = EditorState.create({
        doc: original,
        extensions: [
            history(), keymap.of([...historyKeymap, ...defaultKeymap]),
            org, syntaxHighlighting(colors), EditorView.lineWrapping,
            EditorView.contentAttributes.of({
                "aria-label": "Org source", "aria-multiline": "true",
                spellcheck: "false", autocorrect: "off", autocapitalize: "off",
            }),
            nonce ? EditorView.cspNonce.of(nonce) : [],
            endings ? [breaks, invertedEffects.of(transaction => transaction.docChanged
                ? [restore.of(transaction.startState.field(breaks))] : [])] : [],
            EditorView.updateListener.of(update => {
                if (!update.docChanged) return;
                previous.disabled = undoDepth(update.state) === 0;
                next.disabled = redoDepth(update.state) === 0;
                const changed = !update.state.doc.eq(state.doc);
                if (changed !== dirty) {
                    dirty = changed;
                    notice.textContent = dirty ? "Unsaved · in memory only" : "Temporary edits only";
                    onDirty(dirty);
                }
            }),
        ],
    });
    const view = new EditorView({ state, parent });
    return {
        text() {
            if (!dirty) return original;
            const separators = view.state.field(breaks, false);
            if (!separators) return view.state.doc.sliceString(0, undefined, separator);
            let i = 0;
            return view.state.doc.toString().replace(/\n/g, () => separators[i++]);
        },
        show: () => view.requestMeasure(),
        destroy() {
            view.destroy();
            tools.remove();
        },
    };
}
