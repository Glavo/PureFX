/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

function modifiers(event) {
    return +event.shiftKey | event.ctrlKey << 1 | event.altKey << 2 | event.metaKey << 3;
}

const keys = new Map(Object.entries({
    Enter: 10, NumpadEnter: 10, Delete: 127, Insert: 155, Backquote: 192,
    Semicolon: 59, Equal: 61, Comma: 44, Minus: 45, Period: 46, Slash: 47,
    BracketLeft: 91, Backslash: 92, BracketRight: 93, Quote: 222,
    MetaLeft: 157, MetaRight: 157
}));

export function createInput(send) {
    const input = document.querySelector("#input");
    let id;
    const focus = () => input.focus({preventScroll: true});
    function attach(canvas, windowId) {
        function pointer(event) {
            const action = event.type === "wheel" ? "SCROLL" : event.type.slice(7).toUpperCase();
            const kind = event.pointerType?.toUpperCase() || "MOUSE";
            if (kind === "TOUCH" && (action === "ENTER" || action === "LEAVE")) return;
            if (action === "DOWN") {
                canvas.setPointerCapture(event.pointerId);
                focus();
                event.preventDefault();
            }
            if (action === "SCROLL") event.preventDefault();
            const unit = event.deltaMode === 2 ? canvas.clientHeight : event.deltaMode === 1 ? 16 : 1;
            const bounds = canvas.getBoundingClientRect();
            send({type: "pointer", id: windowId, action, kind, pointer: event.pointerId || 1,
                x: event.clientX - bounds.x, y: event.clientY - bounds.y,
                button: [1, 4, 2, 8, 16][event.button] || 0, buttons: event.buttons, mods: modifiers(event),
                dx: (event.deltaX || 0) * unit, dy: (event.deltaY || 0) * unit});
        }
        for (const action of ["down", "up", "move", "enter", "leave", "cancel"])
            canvas.addEventListener("pointer" + action, pointer);
        canvas.addEventListener("wheel", pointer, {passive: false});
        canvas.oncontextmenu = event => event.preventDefault();
    }

    let composing = false, clipboard, copying = false;
    input.addEventListener("compositionstart", () => {
        composing = true;
        send({type: "ime", action: "START_COMPOSITION", id, text: ""});
    });
    input.addEventListener("compositionupdate", event =>
        send({type: "ime", action: "UPDATE_PREEDIT", id, text: event.data}));
    input.addEventListener("compositionend", event => {
        composing = false;
        send({type: "ime", action: event.data ? "COMMIT" : "CANCEL", id, text: event.data});
        input.value = "";
    });
    input.onbeforeinput = event => {
        if (composing || event.isComposing) return;
        if (event.inputType === "insertText" && event.data) {
            event.preventDefault();
            send({type: "key", id, key: 0, text: event.data, action: "DOWN"});
        }
    };

    function shortcut(key) {
        const mods = /Mac|iPhone|iPad/.test(navigator.platform) ? 8 : 2;
        for (const action of ["DOWN", "UP"])
            send({type: "key", id, key, mods, action});
    }

    input.onpaste = async event => {
        event.preventDefault();
        const data = event.clipboardData;
        const paste = {type: "paste", id, text: data.getData("text/plain"), html: data.getData("text/html")};
        const image = Array.from(data.files).find(item => item.type === "image/png");
        if (image && image.size <= 5 * 1024 * 1024) {
            const reader = new FileReader();
            paste.image = await new Promise(resolve => {
                reader.onload = () => resolve(reader.result.split(",")[1]);
                reader.onerror = () => resolve(null);
                reader.readAsDataURL(image);
            });
        }
        if (id !== paste.id) return;
        send(paste);
        shortcut(86);
    };
    input.oncopy = input.oncut = event => {
        event.preventDefault();
        if (!copying) {
            shortcut(event.type === "cut" ? 88 : 67);
            return;
        }
        if (clipboard.text != null) event.clipboardData.setData("text/plain", clipboard.text);
        if (clipboard.html != null) event.clipboardData.setData("text/html", clipboard.html);
        if (clipboard.image) {
            const bytes = Uint8Array.from(atob(clipboard.image), c => c.charCodeAt(0));
            event.clipboardData.items.add(new File([bytes], "image.png", {type: "image/png"}));
        }
    };

    function message(event) {
        if (event.type === "clipboard") {
            clipboard = event;
            input.value = clipboard.text || " ";
            input.select();
            copying = true;
            try {
                document.execCommand("copy");
            } finally {
                copying = false;
                input.value = "";
            }
        } else if (event.type === "anchor" && id === event.id) {
            input.style.left = event.x + "px";
            input.style.top = event.y + "px";
        } else if (event.type === "cancel" && id === event.id) {
            input.blur();
            focus();
        }
    }

    input.onkeydown = input.onkeyup = event => {
        if ((event.ctrlKey || event.metaKey) && ["KeyC", "KeyX", "KeyV"].includes(event.code)) return;
        if (!id || event.isComposing || event.keyCode === 229 || event.key === "F5") return;
        const up = event.type === "keyup";
        const key = keys.get(event.code) ?? event.keyCode;
        const printable = Array.from(event.key).length === 1 && (!event.ctrlKey && !event.metaKey
            || event.getModifierState("AltGraph"));
        const text = printable ? event.key : key === 10 ? "\r" : key === 9 ? "\t" : key === 8 ? "\b" : "";
        send({type: "key", id, key, text, action: up ? "UP" : event.repeat ? "REPEAT" : "DOWN", mods: modifiers(event)});
        if (!up) event.preventDefault();
    };
    return {attach, focus, message, target(value) { id = value; }};
}
