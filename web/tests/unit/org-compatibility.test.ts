import { readFileSync } from "node:fs";
import katex from "katex";
import orgParse from "uniorg-parse";
import { unified } from "unified";
import { expect, test } from "vitest";
import { Formula, readingTree } from "../../src/reader";

type OrgNode = {
    type: string;
    children?: OrgNode[];
    key?: string;
    value?: string;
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
    const source = fixture(name);
    return [...walk(parser.parse(source))];
}

function formulas(source: string) {
    return [...walk(readingTree(source))].filter((node): node is Formula => node instanceof Formula);
}

function fixture(name: string) {
    return readFileSync(new URL(name, fixtures), "utf8");
}

test("T-015 recognizes four formula delimiters and the align environment", () => {
    const math = formulas(fixture("math.org"));
    expect(math.map(formula => formula.display)).toEqual([false, false, true, true, true]);
    expect(math.map(formula => formula.tex.trim())).toEqual([
        "\\alpha",
        "a+b",
        "\\frac{a}{b} + \\sqrt{x}",
        "\\sum_{k=1}^{n} k = \\frac{n(n+1)}{2}",
        expect.stringContaining("\\begin{align}"),
    ]);
    for (const formula of math) {
        expect(katex.renderToString(formula.tex, formula.options)).toContain(formula.display ? 'class="katex-display"' : 'class="katex"');
    }
});

test("T-015 excludes literal dollars, undelimited commands and code from math", () => {
    const source = String.raw`Price $5 and $10. Escaped \$x$ and \$y\$. ~$z$~
\command{arg} and $a+b$.

#+begin_src text
$x$ and \(y\)
#+end_src`;
    expect(formulas(source).map(node => node.source)).toEqual(["$a+b$"]);
});

test("T-017 keeps the original markup for each failed formula", () => {
    const math = formulas(fixture("broken-math.org"));
    expect(math.map(node => node.source)).toEqual([
        String.raw`\(\fixtureUnknownCommand{x}\)`,
        "\\[\n\\frac{1}{\n\\]",
    ]);
    for (const formula of math) {
        expect(() => katex.renderToString(formula.tex, formula.options)).toThrow(katex.ParseError);
    }
});

test("T-017 limits recursive expansion and disables trusted commands", () => {
    const [loop, link] = formulas(String.raw`\(\def\a{\a}\a\) and \(\href{https://example.invalid}{x}\)`);
    expect(() => katex.renderToString(loop.tex, loop.options)).toThrow(/expansions/);
    expect(katex.renderToString(link.tex, link.options)).not.toContain("<a ");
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

test("T-022 keeps HTML and Babel inert and bounds each untrusted formula", () => {
    const source = fixture("reading.org");
    const tree = readingTree(source, 1);
    const nodes = [...walk(tree)];
    const text = nodes.map(node => node.value).join("");
    expect(text).toContain("<script>window.orgProbe=2</script>");
    expect(text).toContain('onerror="window.orgProbe=3"');
    expect(text).toContain("window.orgProbe = 4;");
    for (const node of nodes) {
        if ("properties" in node) expect(node.properties).toEqual({});
    }

    const math = formulas(source);
    expect(math).toHaveLength(5);
    for (const formula of math) {
        expect(formula.options).toMatchObject({ trust: false, maxExpand: 100, maxSize: 20 });
    }
    const render = (node: Formula) => katex.renderToString(node.tex, node.options);
    expect(render(math[1])).not.toContain("<a ");
    expect(render(math[2])).not.toContain("<img");
    expect(() => render(math[3])).toThrow(/expansions/);
    expect(render(math[4])).toContain("<msup>");
});
