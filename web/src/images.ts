import { resolveRelativePath } from "./paths";

export type ImageUrl = (path: string) => string | undefined;

export const imageExtension = /\.(?:png|jpe?g|webp|gif)$/i;

export function resolveImagePath(path: string, depth: number) {
    return imageExtension.test(path) ? resolveRelativePath(path, depth) : undefined;
}

export function androidImageUrl(path: string, sessionId: string, depth: number) {
    if (!resolveImagePath(path, depth)) return;
    // Keep dot segments, Unicode and punctuation out of URL parsing.
    const bytes = new TextEncoder().encode(path);
    const token = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    return "/images/" + sessionId + "/" + token;
}

export function renderImage(path: string, resolve?: ImageUrl): HTMLElement {
    const placeholder = document.createElement("span");
    placeholder.className = "image-unavailable";
    placeholder.textContent = "Image unavailable: " + path;
    const url = resolve?.(path);
    if (!url) return placeholder;

    const image = document.createElement("img");
    image.alt = path.split("/").pop()!;
    image.loading = "lazy";
    image.decoding = "async";
    image.onerror = () => image.replaceWith(placeholder);
    image.src = url;
    return image;
}
