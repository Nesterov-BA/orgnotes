type Fixture = { path: string; image?: string; text?: string | null };

export async function loadFiles() {
    const response = await fetch("/harness/fixtures.json");
    if (!response.ok) throw new Error("Could not load fixtures");
    return await response.json() as Fixture[];
}

export function mountFiles(files: Fixture[], select: HTMLSelectElement, root: HTMLElement) {
    const links = new Map<string, HTMLButtonElement>();
    const notes = new Map<string, { path: string; name: string; text: string }>();

    function render(parent: HTMLElement, prefix: string) {
        const folders = new Set<string>();
        const children = [];
        for (const file of files) {
            if (!file.path.startsWith(prefix)) continue;
            const relative = file.path.slice(prefix.length);
            const slash = relative.indexOf("/");
            if (slash >= 0) folders.add(relative.slice(0, slash));
            else if (file.text !== undefined) children.push({ path: file.path, text: file.text, name: relative });
        }

        for (const folder of [...folders].sort(compareNames)) {
            const branch = document.createElement("details");
            const summary = document.createElement("summary");
            summary.textContent = folder;
            branch.append(summary);
            render(branch, prefix + folder + "/");
            parent.append(branch);
        }
        if (!parent.childElementCount && !children.length) {
            const empty = document.createElement("small");
            empty.textContent = "No Org notes";
            parent.append(empty);
        }
        for (const { path, name, text } of children.sort((a, b) => compareNames(a.name, b.name))) {
            const button = document.createElement("button");
            button.textContent = name;
            parent.append(button);
            if (text === null) {
                button.disabled = true;
                button.append(" (invalid UTF-8)");
                continue;
            }
            const id = path === "日本語/文法.org" ? "sample" : path === "cases/big.org" ? "long" : path;
            notes.set(id, { path, name, text });
            links.set(id, button);
            select.add(new Option(path, id));
            button.onclick = () => {
                if (select.value === id) return;
                select.value = id;
                select.dispatchEvent(new Event("change"));
            };
        }
    }

    render(root, "");
    select.value = "sample";
    return {
        notes,
        current() {
            root.querySelector("[aria-current]")?.removeAttribute("aria-current");
            const link = links.get(select.value)!;
            link.setAttribute("aria-current", "page");
            for (let folder = link.closest("details"); folder; folder = folder.parentElement?.closest("details") ?? null) {
                folder.open = true;
            }
            return notes.get(select.value)!;
        },
    };
}

function compareNames(left: string, right: string) {
    const a = left.toLowerCase(), b = right.toLowerCase();
    return a < b ? -1 : a > b ? 1 : 0;
}
