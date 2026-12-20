import { expect, test } from "vitest";
import { linkTarget } from "../../src/links";
import { ReadingLink, readingTree } from "../../src/reader";

test("T-020 resolves exact relative note paths and separates a CUSTOM_ID suffix", () => {
    expect(linkTarget("file:../Topology/Groups.org", 2)).toEqual({
        kind: "note", path: "../Topology/Groups.org", relative: { depth: 1, names: ["Topology", "Groups.org"] },
    });
    expect(linkTarget("file:Groups.org::#group-definition", 2)).toEqual({
        kind: "note", path: "Groups.org", relative: { depth: 2, names: ["Groups.org"] },
    });
    expect(linkTarget("./Русский язык/заметка с пробелами.ORG", 0)).toMatchObject({
        relative: { depth: 0, names: ["Русский язык", "заметка с пробелами.ORG"] },
    });
    const tree = readingTree("𠮷 [[file:Groups.org][Текст <img>]] ~[[file:no.org]]~ [[file:next.org]]");
    const paragraph = tree.children[0];
    if (paragraph.type !== "element") throw new Error("Missing paragraph");
    expect(paragraph.children.filter(n => n instanceof ReadingLink).map(n => n.label))
        .toEqual(["Текст <img>", "file:next.org"]);
});

test("T-020 T-021 rejects escaping paths and unsupported schemes", () => {
    for (const raw of ["file:../../other.org", "file:/outside.org", "file:%2e%2e/x.org",
        "file:..\\x.org", "file:../a.txt", "file://server/path.org", "content://tree/a.org",
        "javascript:alert(1)", "data:text/html,x.org", "intent://x", "https:///x.org",
        "https://user@example.invalid/x", "http://bad host/", "http://a\\b/", "https://"]) {
        expect(linkTarget(raw, 1), raw).toBeUndefined();
    }
    expect(linkTarget("https://example.invalid/文法?q=1#test", 0)).toEqual({
        kind: "external", url: "https://example.invalid/%E6%96%87%E6%B3%95?q=1#test",
    });
});
