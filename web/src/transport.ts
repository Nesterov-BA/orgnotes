export type Mode = "Reading" | "Source" | "Live Preview";

export type HostMessage =
    | { type: "openDocument"; sessionId: number; name: string; text: string; depth: number }
    | { type: "setMode"; sessionId: number; mode: Mode }
    | { type: "requestSnapshot"; sessionId: number; requestId: string }
    | { type: "loadResource"; sessionId: number; path: string }
    | { type: "status"; sessionId: number; text: string };

export type WebMessage =
    | { type: "ready" }
    | { type: "changed"; sessionId: number; dirty: boolean }
    | { type: "snapshot"; editorRevision: number; sessionId: number; requestId: string; text: string }
    | { type: "resourceRequest"; sessionId: number; path: string };

export interface HostTransport {
    openNote(target: { depth: number; names: string[] }): boolean;
    imageUrl(target: { depth: number; names: string[] }): string | undefined;
    connect(receive: (message: HostMessage) => void): void;
    send(message: WebMessage): void;
}

// The browser host numbers each opening, including reopening the same fixture.
export function activeSession(receive: (message: HostMessage) => void) {
    let current = 0;
    return (message: HostMessage) => {
        if (message.type === "openDocument") {
            if (message.sessionId <= current) return;
            current = message.sessionId;
        } else if (!current || message.sessionId !== current) return;
        receive(message);
    };
}
