import { expect, test } from "vitest";
import { activeSession, type HostMessage } from "../../src/transport";
import { connectDocument, type AndroidPort } from "../../src/bridge";

function exchange() {
    const sent: Record<string, unknown>[] = [];
    const rendered: { text: string; sessionId: string; depth: number }[] = [];
    const port: AndroidPort = {
        onmessage: null,
        postMessage(data) { sent.push(JSON.parse(data)); },
    };
    let change: (dirty: boolean, revision: number) => void;
    connectDocument(port, (text, sessionId, depth, _activate, changed) => {
        rendered.push({ text, sessionId, depth });
        change = changed;
    });
    const requestId = sent[0].requestId;
    const message = {
        version: 1, type: "openDocument", requestId,
        sessionId: "12345678-1111-2222-3333-123456789abc",
        payload: { depth: 1, text: '日本語 😀\r\n"Привет" <script>\\', revision: "a".repeat(64) },
    };
    return {
        sent, rendered, message,
        edit: (dirty: boolean, revision: number) => change(dirty, revision),
        receive(data: unknown) {
            port.onmessage!({ data } as MessageEvent);
        },
    };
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

test("T-026 ignores closed sessions even if a delayed open arrives for the same note", () => {
    const accepted: HostMessage[] = [];
    const receive = activeSession(message => accepted.push(message));
    const first = { type: "openDocument", sessionId: 1, name: "Note.org", text: "first", depth: 0 } as const;
    const second = { ...first, sessionId: 2, text: "second" };
    const mode = { type: "setMode", sessionId: 2, mode: "Source" } as const;
    receive(first);
    receive(second);
    receive({ ...mode, sessionId: 1 });
    receive({ type: "status", sessionId: 1, text: "late" });
    receive(first);
    receive(mode);
    receive(second);
    receive({ type: "requestSnapshot", sessionId: 1, requestId: "old" });
    expect(accepted).toEqual([first, second, mode]);
});

test("T-025 reports each revision in the acknowledged Android session without copying the source", () => {
    const { message, sent, receive, edit } = exchange();
    receive(JSON.stringify(message));
    edit(true, 1);
    edit(true, 2);
    edit(false, 3);
    const base = { version: 1, sessionId: message.sessionId, requestId: message.requestId };
    expect(sent.slice(2)).toEqual([
        { ...base, type: "modified", editorRevision: 1 },
        { ...base, type: "modified", editorRevision: 2 },
        { ...base, type: "restored", editorRevision: 3 },
    ]);
});
