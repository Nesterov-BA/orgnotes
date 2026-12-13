import { createHash } from "node:crypto";
import { readFileSync, realpathSync } from "node:fs";
import { resolve, sep } from "node:path";
import { defineConfig } from "vite";

// Only expose checked-in fixture bytes. The browser never supplies a filesystem path.
function loadFixtures() {
    const vault = realpathSync("../fixtures/vault");
    const manifest = readFileSync("../fixtures/SHA256SUMS", "utf8");
    const decoder = new TextDecoder("utf-8", { fatal: true });
    return manifest.trimEnd().split(/\r?\n/).map(line => {
        const match = /^([a-f0-9]{64})  vault\/(.+)$/.exec(line);
        if (!match) throw new Error("Invalid fixture manifest");
        const [, hash, path] = match;
        if (!path.endsWith(".org")) return { path };
        const file = realpathSync(resolve(vault, path));
        if (!file.startsWith(vault + sep)) throw new Error("Invalid fixture path");
        const bytes = readFileSync(file);
        if (createHash("sha256").update(bytes).digest("hex") !== hash) {
            throw new Error(`Fixture checksum mismatch: ${path}`);
        }
        try {
            return { path, text: decoder.decode(bytes) };
        } catch (error) {
            if (!(error instanceof TypeError)) throw error;
            return { path, text: null };
        }
    });
}

export default defineConfig({
    base: "./",
    publicDir: false,
    server: {
        host: "127.0.0.1",
        fs: { allow: ["."] },
    },
    build: { target: "chrome87", assetsInlineLimit: 0 },
    plugins: [{
        name: "browser-harness-home",
        apply: "serve",
        configureServer(server) {
            server.middlewares.use((request, response, next) => {
                const url = request.url?.split("?")[0];
                if (url === "/harness/fixtures.json") {
                    const data = JSON.stringify(loadFixtures());
                    response.writeHead(200, { "Content-Type": "application/json", "Cache-Control": "no-store" });
                    response.end(data);
                    return;
                }
                if (url !== "/") {
                    next();
                    return;
                }
                response.writeHead(302, { Location: "/harness/" });
                response.end();
            });
        },
    }, {
        name: "katex-license",
        apply: "build",
        generateBundle() {
            this.emitFile({
                type: "asset",
                fileName: "licenses/KaTeX.txt",
                source: readFileSync("node_modules/katex/LICENSE", "utf8"),
            });
        },
    }],
});
