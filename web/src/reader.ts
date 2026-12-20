import type { Element, Root, RootContent, Text } from "hast";
import katex, { type KatexOptions } from "katex";
import { unified } from "unified";
import type { OrgNode } from "uniorg";
import orgParse from "uniorg-parse";
import orgRehype from "uniorg-rehype";
import { linkTarget, renderLink, type LinkTarget } from "./links";
import { imageExtension, renderImage, type ImageUrl } from "./images";

const parser = unified().use(orgParse, { trackPosition: true });
const allowed = new Set([
    "header", "h1", "h2", "h3", "h4", "h5", "h6", "p", "br", "hr", "div", "span",
    "strong", "em", "u", "del", "sub", "sup", "code", "pre", "blockquote",
    "ul", "ol", "li", "dl", "dt", "dd", "table", "thead", "tbody", "tr", "th", "td",
]);

function text(value: string): Text {
    return { type: "text", value };
}

function literal(tagName: string, value: string): Element {
    return { type: "element", tagName, properties: {}, children: [text(value)] };
}

// Only the two Org math handlers create these nodes. Never infer math from HTML attributes.
export class Formula implements Element {
    readonly type = "element";
    readonly tagName = "span";
    readonly properties = {};
    readonly children: Text[];

    constructor(readonly source: string, readonly tex: string, readonly display: boolean) {
        this.children = [text(source)];
    }

    get options(): KatexOptions {
        return {
            displayMode: this.display,
            throwOnError: true,
            trust: false,
            // KaTeX can show a disabled command as text even with throwOnError.
            errorColor: "var(--math-error)",
            maxExpand: 100,
            maxSize: 20,
        };
    }
}

export class LocalImage implements Element {
    readonly type = "element";
    readonly tagName = "span";
    readonly properties = {};
    readonly children: Text[];

    constructor(readonly path: string, source: string) {
        this.children = [text(source)];
    }
}

export class ReadingLink implements Element {
    readonly type = "element";
    readonly tagName = "span";
    readonly properties = {};
    readonly children: Text[];

    constructor(readonly target: LinkTarget, readonly label: string) {
        this.children = [text(label)];
    }
}

// Build a fresh tree without forwarding any Org attributes, URLs or raw HTML.
function safeNode(node: RootContent): Element | Text {
    if (node instanceof Formula || node instanceof LocalImage || node instanceof ReadingLink) return node;
    if (node.type === "text") return text(node.value);
    if (node.type !== "element") throw new Error("Unsupported reading node");
    const tagName = /^h\d+$/.test(node.tagName) && !allowed.has(node.tagName) ? "h6" : node.tagName;
    if (!allowed.has(tagName)) throw new Error("Unsupported reading element");
    return { type: "element", tagName, properties: {}, children: node.children.map(safeNode) };
}

export function readingTree(source: string, depth = 0): Root {
    // Normalize only the parser input. Positions refer to this same string.
    const input = source.replace(/\r\n?/g, "\n");
    function original(node: OrgNode): string {
        const start = node.position?.start.offset;
        const end = node.position?.end.offset;
        if (start === undefined || end === undefined) throw new Error("Missing Org source range");
        return input.slice(start, end);
    }
    const block = (node: OrgNode) => literal("pre", original(node));
    const inline = (node: OrgNode) => text(original(node));
    const converter = unified().use(orgRehype, {
        handlers: {
            keyword(node) {
                return node.key === "TITLE" ? literal("header", node.value) : block(node);
            },
            section(node) {
                // A reader also shows sections marked COMMENT or :noexport:.
                return this.toHast(node.children, node);
            },
            underline(node) {
                return this.h(node, "u", {}, this.toHast(node.children, node));
            },
            "plain-list"(node) {
                // Uniorg may group consecutive ordered and unordered lists.
                const lists: Element[] = [];
                for (const item of node.children) {
                    const kind = item.children[0]?.type === "list-item-tag" ? "dl"
                        : /^[a-z0-9]+[.)]/i.test(item.bullet) ? "ol" : "ul";
                    let list = lists[lists.length - 1];
                    if (list?.tagName !== kind) {
                        list = this.h(node, kind);
                        lists.push(list);
                    }
                    list.children.push(...this.toHast([item], node) as Element[]);
                }
                return lists;
            },
            comment(node) { return literal("pre", "# " + node.value); },
            "comment-block": block,
            "property-drawer": block,
            drawer: block,
            "special-block": block,
            "export-block": block,
            "export-snippet": inline,
            "example-block"(node) { return literal("pre", node.value); },
            "diary-sexp": block,
            planning: block,
            clock: block,
            "footnote-definition": block,
            "footnote-reference": inline,
            "latex-environment"(node) {
                return new Formula(original(node), node.value, true);
            },
            "latex-fragment"(node) {
                const raw = original(node);
                const display = raw.startsWith("\\[") || raw.startsWith("$$");
                if (!display && !raw.startsWith("\\(") && !raw.startsWith("$")) return text(raw);
                // Uniorg can start a fragment at the dollar in \$x$.
                const start = node.position!.start.offset!;
                let i = start;
                while (input[i - 1] === "\\") i--;
                if ((start - i) % 2 !== 0) return text(raw);
                return new Formula(raw, node.contents, display);
            },
            citation: inline,
            link(node) {
                if (node.format === "bracket" && !node.children.length &&
                    (node.linkType === "file" || node.linkType === "fuzzy") && imageExtension.test(node.path)) {
                    return new LocalImage(node.path, original(node));
                }
                const target = linkTarget(node.rawLink, depth);
                if (!target) return inline(node);
                const label = node.contentsBegin === undefined ? "" : input.slice(node.contentsBegin, node.contentsEnd);
                return new ReadingLink(target, label.trim() || node.rawLink);
            },
        },
    });
    const tree = converter.runSync(parser.parse(input));
    return { type: "root", children: tree.children.map(safeNode) };
}

export interface ReadingOptions {
    depth: number;
    imageUrl: ImageUrl;
    onLink: (target: LinkTarget) => void;
}

export function renderReading(article: HTMLElement, source: string, options: ReadingOptions): void {
    function append(parent: HTMLElement | DocumentFragment, node: RootContent): void {
        if (node.type === "text") parent.append(node.value);
        if (node.type !== "element") return;
        if (node instanceof ReadingLink) {
            parent.append(renderLink(node.target, node.label, options.onLink));
            return;
        }
        if (node instanceof LocalImage) {
            parent.append(renderImage(node.path, options.imageUrl));
            return;
        }
        const element = document.createElement(node.tagName);
        if (node instanceof Formula) {
            element.className = node.display ? "math-display" : "math-inline";
            try {
                katex.render(node.tex, element, node.options);
            } catch {
                const fallback = document.createElement("code");
                fallback.textContent = node.source;
                element.replaceChildren(fallback);
            }
        } else {
            for (const child of node.children) append(element, child);
        }
        parent.append(element);
    }

    try {
        const fragment = document.createDocumentFragment();
        for (const child of readingTree(source, options.depth).children) append(fragment, child);
        article.replaceChildren(fragment);
    } catch {
        const notice = document.createElement("p");
        notice.setAttribute("role", "status");
        notice.textContent = "Could not format this note. Showing the original text.";
        const raw = document.createElement("pre");
        raw.textContent = source;
        article.replaceChildren(notice, raw);
    }
}
