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

export function createFiles(send, socket) {
    const downloads = new Map();
    let dropped;

    function packet(request, operation, payload = new Uint8Array()) {
        const buffer = new Uint8Array(payload.length + 6);
        buffer[0] = 70;
        new DataView(buffer.buffer).setUint32(1, request);
        buffer[5] = operation;
        buffer.set(payload, 6);
        socket()?.send(buffer);
    }

    async function upload(request, files) {
        const connection = socket();
        try {
            for (const file of files) {
                packet(request, 1, new TextEncoder().encode(file.name));
                for (let start = 0; start < file.size; start += 65536) {
                    const data = await file.slice(start, start + 65536).arrayBuffer();
                    while (connection === socket() && connection.bufferedAmount > 1048576)
                        await new Promise(resolve => setTimeout(resolve, 20));
                    if (connection !== socket()) return;
                    packet(request, 2, new Uint8Array(data));
                }
            }
            packet(request, 3);
        } catch (error) {
            packet(request, 0);
            console.warn(error);
        }
    }

    function choose({request, mode, name, title, extensions}) {
        if (mode === "DROP") {
            upload(request, dropped);
            dropped = null;
            return;
        }
        if (mode === "SAVE_FILE") {
            const filename = prompt(title || "Save as", name || "download");
            if (!filename) return packet(request, 0);
            downloads.set(request, {filename, chunks: []});
            packet(request, 4, new TextEncoder().encode(filename));
            return;
        }
        const picker = document.createElement("input");
        picker.type = "file";
        picker.multiple = mode === "OPEN_MULTIPLE";
        picker.webkitdirectory = mode === "SELECT_DIRECTORY";
        picker.accept = extensions.map(extension => "." + extension).join(",");
        const dialog = document.createElement("dialog");
        dialog.textContent = title || "Choose files";
        const cancel = document.createElement("button");
        cancel.textContent = "Cancel";
        dialog.append(document.createElement("br"), picker, cancel);
        document.body.append(dialog);
        dialog.showModal();
        dialog.oncancel = picker.oncancel = cancel.onclick = () => {
            dialog.remove();
            packet(request, 0);
        };
        picker.onchange = () => {
            dialog.remove();
            upload(request, Array.from(picker.files));
        };
        if (navigator.userActivation?.isActive) picker.click();
    }

    function attach(canvas, id) {
        canvas.ondragover = event => event.preventDefault();
        canvas.ondrop = event => {
            event.preventDefault();
            dropped = Array.from(event.dataTransfer.files);
            const bounds = canvas.getBoundingClientRect();
            if (dropped.length)
                send({type: "drop", id, x: event.clientX - bounds.x, y: event.clientY - bounds.y, mods: 0});
        };
    }

    function download(bytes) {
        const id = new DataView(bytes).getUint32(1);
        const item = downloads.get(id);
        if (!item) return;
        if (bytes.byteLength > 5) {
            item.chunks.push(bytes.slice(5));
            return;
        }
        const link = document.createElement("a");
        link.download = item.filename;
        link.href = URL.createObjectURL(new Blob(item.chunks));
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 30000);
        downloads.delete(id);
    }
    return {attach, choose, download};
}
