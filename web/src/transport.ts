export type Mode = "Reading" | "Source" | "Live Preview";

export type HostMessage =
    | { type: "openDocument"; sessionId: string; name: string; text: string; depth: number }
    | { type: "setMode"; sessionId: string; mode: Mode }
    | { type: "requestSnapshot"; sessionId: string; requestId: string }
    | { type: "loadResource"; sessionId: string; path: string }
    | { type: "status"; sessionId: string; text: string };

export type WebMessage =
    | { type: "ready" }
    | { type: "snapshot"; sessionId: string; requestId: string; text: string }
    | { type: "resourceRequest"; sessionId: string; path: string };

export interface HostTransport {
    openNote(target: { depth: number; names: string[] }): boolean;
    imageUrl(target: { depth: number; names: string[] }): string | undefined;
    connect(receive: (message: HostMessage) => void): void;
    send(message: WebMessage): void;
}
