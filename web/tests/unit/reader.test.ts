import { readFileSync } from "node:fs";
import type { RootContent } from "hast";
import { expect, test } from "vitest";
import { readingTree } from "../../src/reader";

function fixture(name: string) {
    return readFileSync(new URL("../../../fixtures/vault/cases/" + name, import.meta.url), "utf8");
}

function* walk(nodes: RootContent[]): Generator<RootContent> {
    for (const node of nodes) {
        yield node;
        if (node.type === "element") yield* walk(node.children);
    }
}

test("T-013 converts headings, inline styles, mixed lists, tables, quotes and code", () => {
    const { children } = readingTree(fixture("markup.org"));
    const tags = [...walk(children)].flatMap(node => node.type === "element" ? [node.tagName] : []);
    expect(tags).toEqual(expect.arrayContaining([
        "header", "h1", "h2", "p", "strong", "em", "u", "del", "code", "blockquote", "pre",
        "table", "thead", "tbody", "th", "td",
    ]));
    expect(tags.filter(tag => tag === "ol" || tag === "ul")).toEqual(["ul", "ul", "ol"]);
});

test("T-014 keeps unknown syntax, properties, comments and literal HTML as text", () => {
    const source = fixture("unknown-syntax.org") + "\n" + fixture("hostile.org");
    const nodes = [...walk(readingTree(source).children)];
    const body = nodes.flatMap(node => node.type === "text" ? [node.value] : []).join("");
    for (const part of ["#+X_FIXTURE_DIRECTIVE: значение 😀", ":X_FIXTURE: сохранить пробелы",
        "# Комментарий", ":FIXTURE_DRAWER:", "#+begin_fixture", "#+end_fixture", '(message "fixture")',
        "<iframe", "fixture-marker", "[[javascript:void(0)]"]) {
        expect(body).toContain(part);
    }
    for (const node of nodes) {
        if (node.type === "element") expect(node.properties).toEqual({});
        else expect(node.type).toBe("text");
    }
});

test("T-014 drops HTML attributes and displays unsupported inline exports literally", () => {
    const source = '#+ATTR_HTML: :style color:red :onclick run()\r\nHello @@html:<img src="x">@@';
    const nodes = [...walk(readingTree(source).children)];
    expect(nodes[0]).toMatchObject({ tagName: "p", properties: {} });
    expect(nodes).toContainEqual({ type: "text", value: '@@html:<img src="x">@@' });
});
