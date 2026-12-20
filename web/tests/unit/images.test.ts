import { expect, test } from "vitest";
import { androidImageUrl, resolveImagePath } from "../../src/images";
import { LocalImage, readingTree } from "../../src/reader";

test("T-018 resolves literal Unicode names from the note folder and retains the session", () => {
    const path = "../assets/Схема 画像.png";
    expect(resolveImagePath(path, 1)).toEqual({ depth: 0, names: ["assets", "Схема 画像.png"] });
    expect(resolveImagePath("./images/sub/../A.JPEG", 2)).toEqual({ depth: 2, names: ["images", "A.JPEG"] });
    expect(androidImageUrl(path, "session", 1)).toBe("/images/session/" + Buffer.from(path).toString("base64url"));
    const tree = readingTree("[[file:image.png]] [[./a.gif]] [[b.webp]] [[file:photo.jpg][label]] ~[[file:no.png]]~");
    const paragraph = tree.children[0];
    if (paragraph.type !== "element") throw new Error("Missing paragraph");
    expect(paragraph.children.filter(n => n instanceof LocalImage).map(n => n.path))
        .toEqual(["image.png", "./a.gif", "b.webp"]);
});

test("T-019 rejects paths escaping the root, URLs, encoded separators and non-raster files", () => {
    for (const path of [
        "../../assets/x.png", "a/../../../x.png", "/x.jpg", "~/x.gif", "C:\\a.png", "//example.invalid/a.png",
        "content://vault/x.png", "file:x.png", "data:image/png,x.png", "https://example.invalid/x.png",
        "%2e%2e/x.png", "%252e%252e/x.png", "a%2fb.png", "a//b.png", ".stversions/x.png",
        "a\0.png", "a.png?x=.png", "a#b.png", "a.svg", "a.png.org", "a/".repeat(64) + "b.png",
    ]) {
        expect(androidImageUrl(path, "session", 1), path).toBeUndefined();
    }
    expect(resolveImagePath("../x.png", 0)).toBeUndefined();
});
