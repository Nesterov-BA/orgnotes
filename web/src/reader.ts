import type { Element, Root, RootContent, Text } from "hast";
import { unified } from "unified";
import type { OrgNode } from "uniorg";
import orgParse from "uniorg-parse";
import orgRehype from "uniorg-rehype";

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

// Build a fresh tree without forwarding any Org attributes, URLs or raw HTML.
function safeNode(node: RootContent): Element | Text {
    if (node.type === "text") return text(node.value);
    if (node.type !== "element") throw new Error("Unsupported reading node");
    const tagName = /^h\d+$/.test(node.tagName) && !allowed.has(node.tagName) ? "h6" : node.tagName;
    if (!allowed.has(tagName)) throw new Error("Unsupported reading element");
    return { type: "element", tagName, properties: {}, children: node.children.map(safeNode) };
}

export function readingTree(source: string): Root {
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
            "latex-environment": block,
            "latex-fragment": inline,
            citation: inline,
            link: inline,
        },
    });
    const tree = converter.runSync(parser.parse(input));
    return { type: "root", children: tree.children.map(safeNode) };
}

export function renderReading(article: HTMLElement, source: string): void {
    function append(parent: HTMLElement | DocumentFragment, node: RootContent): void {
        if (node.type === "text") parent.append(node.value);
        if (node.type !== "element") return;
        const element = document.createElement(node.tagName);
        for (const child of node.children) append(element, child);
        parent.append(element);
    }

    try {
        const fragment = document.createDocumentFragment();
        for (const child of readingTree(source).children) append(fragment, child);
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
