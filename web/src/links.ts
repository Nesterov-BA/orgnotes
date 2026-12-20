import { resolveRelativePath } from "./paths";

export type LinkTarget =
    | { kind: "note"; path: string; relative: { depth: number; names: string[] } }
    | { kind: "external"; url: string };

export function linkTarget(raw: string, depth: number): LinkTarget | undefined {
    if (/^https?:\/\//i.test(raw)) {
        if (raw.length > 2048 || /[\s\\\x00-\x1f\x7f-\x9f]/.test(raw) || /^https?:\/\/\//i.test(raw)) return;
        try {
            const url = new URL(raw);
            if (!url.hostname || url.username || url.password || url.href.length > 2048) return;
            return { kind: "external", url: url.href };
        } catch {
            return;
        }
    }

    // P2-05 opens the file. A CUSTOM_ID suffix is not part of its SAF name.
    const path = raw.replace(/^file:/i, "").replace(/::#[^\s/]+$/, "");
    if (!/\.org$/i.test(path)) return;
    const relative = resolveRelativePath(path, depth);
    if (relative) return { kind: "note", path, relative };
}

export function renderLink(target: LinkTarget, label: string, activate: (target: LinkTarget) => void) {
    // No href: neither WebView navigation nor speculative fetching can follow a note URL.
    const button = document.createElement("button");
    button.type = "button";
    button.setAttribute("role", "link");
    button.className = "note-link";
    button.textContent = label;
    button.title = target.kind === "note" ? target.path : target.url;
    if (target.kind === "external") {
        const marker = document.createElement("span");
        marker.setAttribute("aria-hidden", "true");
        marker.textContent = " ↗";
        button.append(marker);
    }
    button.onclick = event => {
        if (event.isTrusted && button.isConnected) activate(target);
    };
    return button;
}
