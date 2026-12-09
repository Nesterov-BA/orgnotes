import { createHash } from "node:crypto";
import { readFileSync, readdirSync } from "node:fs";
import { describe, expect, it } from "vitest";

const root = new URL("../../../fixtures/", import.meta.url);

function read(path: string): Buffer {
    return readFileSync(new URL(path, root));
}

describe("T-004 shared Org fixtures", () => {
    it("matches the checked-in SHA-256 manifest for the entire vault", () => {
        const paths = readdirSync(new URL("vault/", root), { recursive: true, withFileTypes: true })
            .filter(entry => entry.isFile());
        const manifest = read("SHA256SUMS").toString("utf8").trimEnd().split(/\r?\n/);
        expect(manifest).toHaveLength(paths.length);
        const checked = new Set<string>();

        for (const line of manifest) {
            const [hash, path] = line.split("  ");
            checked.add(path);
            expect(createHash("sha256").update(read(path)).digest("hex"), path).toBe(hash);
        }
        expect(checked.size).toBe(paths.length);
    });

    it("preserves UTF-8 bytes, mixed endings and invalid input", () => {
        const bom = read("vault/cases/utf8-bom-crlf.org");
        expect([...bom.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
        const decoder = new TextDecoder("utf-8", { fatal: true });
        expect(decoder.decode(bom)).toBe("#+TITLE: Переносы\r\n* UTF-8 😀\r\nТекст\r\n");
        expect(decoder.decode(read("vault/cases/mixed-eol.org"))).toBe("* LF\n* CRLF\r\n* Without final newline");
        expect(() => decoder.decode(read("vault/cases/invalid-utf8.org"))).toThrow(TypeError);
    });
});
