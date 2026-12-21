export interface AndroidPort {
    postMessage(data: string): void;
    onmessage: ((event: MessageEvent) => void) | null;
}

function record(value: unknown, keys: string[]): value is Record<string, unknown> {
    return typeof value === "object" && value !== null && !Array.isArray(value)
        && Object.keys(value).length === keys.length
        && keys.every(key => Object.prototype.hasOwnProperty.call(value, key));
}

const maxBytes = 8 * 1024 * 1024;

export function connectDocument(
    port: AndroidPort,
    render: (text: string, sessionId: string, depth: number, activate: (target: string) => void,
        changed: (dirty: boolean, editorRevision: number) => void) => void,
): void {
    const random = crypto.getRandomValues(new Uint8Array(16));
    const requestId = Array.from(random, byte => byte.toString(16).padStart(2, "0")).join("");
    let opened = false;
    port.onmessage = ({ data }) => {
        if (opened || typeof data !== "string" || data.length > maxBytes * 6 + 512) return;
        let message: unknown;
        try {
            message = JSON.parse(data);
        } catch {
            return;
        }
        if (!record(message, ["version", "type", "requestId", "sessionId", "payload"])
            || message.version !== 1 || message.type !== "openDocument"
            || message.requestId !== requestId || typeof message.sessionId !== "string"
            || !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(message.sessionId)
            || !record(message.payload, ["text", "revision", "depth"])) return;
        const { text, revision, depth } = message.payload;
        if (typeof depth !== "number" || !Number.isSafeInteger(depth) || depth < 0
            || typeof text !== "string" || text.length > maxBytes
            || new TextEncoder().encode(text).length > maxBytes
            || typeof revision !== "string" || !/^[0-9a-f]{64}$/.test(revision)) return;

        opened = true;
        render(text, message.sessionId, depth, target => {
            port.postMessage(JSON.stringify({
                version: 1, type: "linkActivated", requestId, sessionId: message.sessionId, target,
            }));
        }, (dirty, editorRevision) => {
            port.postMessage(JSON.stringify({
                version: 1, type: dirty ? "modified" : "restored", editorRevision, requestId, sessionId: message.sessionId,
            }));
        });
        port.postMessage(JSON.stringify({
            version: 1, type: "opened", requestId, sessionId: message.sessionId, revision,
        }));
    };
    port.postMessage(JSON.stringify({ version: 1, type: "ready", requestId }));
}
