import { expect, test } from "vitest";
import { connectDocument, type AndroidPort } from "../../src/bridge";

function exchange() {
    const sent: Record<string, unknown>[] = [];
    const rendered: { text: string; sessionId: string; depth: number }[] = [];
    const port: AndroidPort = {
        onmessage: null,
        postMessage(data) { sent.push(JSON.parse(data)); },
    };
    connectDocument(port, (text, sessionId, depth) => rendered.push({ text, sessionId, depth }));
    const requestId = sent[0].requestId;
    const message = {
        version: 1, type: "openDocument", requestId,
        sessionId: "12345678-1111-2222-3333-123456789abc",
        payload: { depth: 1, text: '日本語 😀\r\n"Привет" <script>\\', revision: "a".repeat(64) },
    };
    return { sent, rendered, message, receive(data: unknown) {
        port.onmessage!({ data } as MessageEvent);
    } };
}

test("T-012 sends a correlated acknowledgement once and preserves the exact source", () => {
    const { message, sent, rendered, receive } = exchange();
    expect(sent[0]).toEqual({ version: 1, type: "ready", requestId: expect.stringMatching(/^[a-f0-9]{32}$/) });
    receive(JSON.stringify(message));
    receive(JSON.stringify({ ...message, payload: { ...message.payload, text: "late" } }));
    expect(rendered).toEqual([{ text: message.payload.text, sessionId: message.sessionId, depth: 1 }]);
    expect(sent.slice(1)).toEqual([{
        version: 1, type: "opened", requestId: message.requestId,
        sessionId: message.sessionId, revision: message.payload.revision,
    }]);
});

test("T-012 rejects malformed, foreign, oversized and unsupported messages before rendering", () => {
    const { message, receive, sent, rendered } = exchange();
    receive("{");
    receive(message);
    receive(JSON.stringify(exchange().message));
    for (const patch of [
        { type: "setMode" }, { version: "1" }, { extra: null }, { sessionId: 1 },
        { payload: { ...message.payload, depth: -1 } }, { payload: { ...message.payload, depth: "1" } },
        { requestId: null }, { payload: null }, { payload: { ...message.payload, extra: true } },
        { payload: { ...message.payload, revision: "old" } },
        { payload: { ...message.payload, text: 10 } },
        { payload: { ...message.payload, text: "あ".repeat(3_000_000) } },
    ]) receive(JSON.stringify({ ...message, ...patch }));
    expect(sent).toHaveLength(1);
    expect(rendered).toEqual([]);
    receive(JSON.stringify(message));
    expect(rendered).toHaveLength(1);
});
