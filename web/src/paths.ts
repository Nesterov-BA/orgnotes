// Paths are literal Org names, never URLs. The Android repository checks them independently.
export function resolveRelativePath(path: string, depth: number) {
    if (!path || path.length > 2048 || path.startsWith("~") || path !== path.trim() ||
        /[\\:%?#\x00-\x1f\x7f-\x9f]/.test(path)) return;
    const parts = path.split("/");
    if (parts.length > 64 || parts[parts.length - 1] === "." || parts[parts.length - 1] === "..") return;
    const names: string[] = [];
    for (const part of parts) {
        if (!part || part === ".stfolder" || part === ".stversions") return;
        if (part === ".") continue;
        if (part === "..") {
            if (names.length) names.pop();
            else if (--depth < 0) return;
        } else names.push(part);
    }
    return { depth, names };
}
