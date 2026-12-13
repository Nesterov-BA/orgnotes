import { readFileSync } from "node:fs";
import katex from "katex";
import orgParse from "uniorg-parse";
import { unified } from "unified";
import { expect, test } from "vitest";

type OrgNode = {
    type: string;
    children?: OrgNode[];
    key?: string;
    value?: string;
    contents?: string;
};

const parser = unified().use(orgParse);
const fixtures = new URL("../../../fixtures/vault/cases/", import.meta.url);

function* walk(node: OrgNode): Generator<OrgNode> {
    yield node;
    for (const child of node.children ?? []) {
        yield* walk(child);
    }
}

function inspect(name: string): OrgNode[] {
    const source = readFileSync(new URL(name, fixtures), "utf8");
    return [...walk(parser.parse(source))];
}

function formulas(nodes: OrgNode[]) {
    return nodes.flatMap(node => {
        if (node.type !== "latex-fragment" && node.type !== "latex-environment") return [];
        const original = node.value!;
        return [{
            tex: node.contents ?? original,
            display: node.type === "latex-environment" || original.startsWith("\\[") || original.startsWith("$$"),
            original,
        }];
    });
}

function render(formula: ReturnType<typeof formulas>[number]): string {
    return katex.renderToString(formula.tex, {
        displayMode: formula.display,
        throwOnError: true,
        trust: false,
        maxExpand: 100,
        maxSize: 20,
    });
}

test("P0-05 recognizes four formula delimiters and the align environment", () => {
    const math = formulas(inspect("math.org"));
    expect(math.map(formula => formula.display)).toEqual([false, false, true, true, true]);
    expect(math.map(formula => formula.tex.trim())).toEqual([
        "\\alpha",
        "a+b",
        "\\frac{a}{b} + \\sqrt{x}",
        "\\sum_{k=1}^{n} k = \\frac{n(n+1)}{2}",
        expect.stringContaining("\\begin{align}"),
    ]);
    for (const formula of math) {
        expect(render(formula)).toContain(formula.display ? 'class="katex-display"' : 'class="katex"');
    }
});

test("P0-05 isolates KaTeX errors and keeps the original formula for fallback", () => {
    const nodes = inspect("broken-math.org");
    const math = formulas(nodes);
    expect(math).toHaveLength(2);
    for (const formula of math) {
        expect(() => render(formula)).toThrow(katex.ParseError);
        expect(formula.original).toContain(formula.tex);
    }
    expect(nodes.some(node => node.value?.includes("Этот текст должен быть читаемым."))).toBe(true);
});

test("P0-05 leaves unfamiliar Org constructs observable in the AST", () => {
    const nodes = inspect("unknown-syntax.org");
    expect(nodes).toEqual(expect.arrayContaining([
        expect.objectContaining({ type: "keyword", key: "X_FIXTURE_DIRECTIVE", value: "значение 😀" }),
        expect.objectContaining({ type: "node-property", key: "X_FIXTURE" }),
        expect.objectContaining({ type: "comment" }),
        expect.objectContaining({ type: "drawer" }),
        expect.objectContaining({ type: "special-block" }),
        expect.objectContaining({ type: "src-block" }),
    ]));
});
