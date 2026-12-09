import { readFileSync } from "node:fs";
import { defineConfig } from "vite";

export default defineConfig({
    base: "./",
    publicDir: false,
    server: {
        host: "127.0.0.1",
        fs: { allow: [".", "../fixtures/vault/日本語/文法.org", "../fixtures/vault/cases/big.org"] },
    },
    build: { target: "chrome87", assetsInlineLimit: 0 },
    plugins: [{
        name: "browser-harness-home",
        apply: "serve",
        configureServer(server) {
            server.middlewares.use((request, response, next) => {
                if (request.url?.split("?")[0] !== "/") {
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
