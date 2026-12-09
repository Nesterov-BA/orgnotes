import { mountApp } from "../src/app";
import type { HostMessage, HostTransport, Mode } from "../src/transport";
import sample from "../../fixtures/vault/日本語/文法.org?raw";
import big from "../../fixtures/vault/cases/big.org?raw";

const fixture = document.querySelector<HTMLSelectElement>("#fixture")!;
const mode = document.querySelector<HTMLSelectElement>("#mode")!;
const delayed = document.querySelector<HTMLInputElement>("#delay")!;
let receive: (message: HostMessage) => void;
let sequence = 0;
let sessionId = "";
let requestNumber = 0;

function openFixture(): void {
    sessionId = String(++sequence);
    mode.selectedIndex = 0;
    const long = fixture.value === "long";
    receive({
        type: "openDocument",
        sessionId,
        name: long ? "big.org" : "文法.org",
        text: long ? big : sample,
    });
}

const transport: HostTransport = {
    connect(receiver) {
        receive = receiver;
    },
    send(message) {
        if (message.type === "ready") {
            openFixture();
            return;
        }
        const reply: HostMessage = {
            type: "status",
            sessionId: message.sessionId,
            text: message.type === "snapshot"
                ? `Snapshot ${message.requestId}: ${message.text}`
                : message.path === "文法.org"
                    ? `Resource 文法.org: ${sample.length} characters`
                    : "Resource unavailable",
        };
        if (delayed.checked) window.setTimeout(() => receive(reply), 250);
        else receive(reply);
    },
};

const root = document.querySelector<HTMLElement>("#app")!;
mountApp(root, transport);
if (import.meta.hot) {
    import.meta.hot.accept("../src/app", (module) => module?.mountApp(root, transport));
}
fixture.addEventListener("change", openFixture);
mode.addEventListener("change", () => receive({ type: "setMode", sessionId, mode: mode.value as Mode }));
document.querySelector("#snapshot")!.addEventListener("click", () => {
    receive({ type: "requestSnapshot", sessionId, requestId: String(++requestNumber) });
});
document.querySelector("#resource")!.addEventListener("click", () => {
    receive({ type: "loadResource", sessionId, path: "文法.org" });
});
document.querySelector("#error")!.addEventListener("click", () => {
    receive({ type: "status", sessionId, text: "Read failed" });
});
document.querySelector("#conflict")!.addEventListener("click", () => {
    receive({ type: "status", sessionId, text: "External change detected" });
});
