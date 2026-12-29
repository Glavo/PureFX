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

import {raster} from "./raster.js";
import {createWebGL2} from "./webgl2.js";
import {createInput} from "./input.js";
import {createMedia} from "./media.js";
import {createFiles} from "./files.js";
import {project} from "./accessibility.js";

const parameters = new URLSearchParams(location.search);
const token = parameters.get("token") || sessionStorage.getItem("purefx.token");
if (parameters.has("token")) {
    sessionStorage.setItem("purefx.token", token);
    history.replaceState(null, "", location.pathname);
}
const desktop = document.querySelector("#desktop");
const status = document.querySelector("#status");
const windows = new Map();
const canvas = id => windows.get(id)?.querySelector("canvas");
const input = createInput(send);
const media = createMedia(send, id => windows.get(id));
let socket;
let gpu;
let sequence = 0;
let active = false;
const files = createFiles(send, () => socket);
const queries = ["prefers-color-scheme: dark", "prefers-contrast: more", "prefers-reduced-motion: reduce"]
    .map(value => matchMedia("(" + value + ")"));
for (const query of queries)
    query.addEventListener("change", () => send(viewport("appearance")));

function send(message) {
    if (socket?.readyState === WebSocket.OPEN)
        socket.send(JSON.stringify(message));
}

function viewport(type = "viewport") {
    return {type, width: desktop.clientWidth, height: desktop.clientHeight, scale: devicePixelRatio,
        dark: queries[0].matches, contrast: queries[1].matches, reduced: queries[2].matches};
}

function drag(node, win, resize) {
    node.onpointerdown = event => {
        if (event.button !== 0 || event.target !== node || !active) return;
        event.preventDefault();
        const initial = win.getBoundingClientRect();
        node.setPointerCapture(event.pointerId);
        send({type: "focus", id: win.idNumber});
        node.onpointermove = move => {
            const dx = move.clientX - event.clientX, dy = move.clientY - event.clientY;
            send({type: "bounds", id: win.idNumber, x: initial.x + (resize ? 0 : dx),
                y: initial.y + (resize ? 0 : dy), width: initial.width + (resize ? dx : 0),
                height: initial.height + (resize ? dy : 0)});
        };
        node.onlostpointercapture = () => node.onpointermove = null;
    };
}

function updateWindow(state) {
    let win = windows.get(state.id);
    if (!win) {
        win = document.createElement("div");
        win.className = "window";
        win.idNumber = state.id;
        const content = document.createElement("canvas");
        input.attach(content, state.id);
        files.attach(content, state.id);
        const caption = document.createElement("div");
        caption.className = "caption";
        const close = document.createElement("button");
        close.textContent = "×";
        close.setAttribute("aria-label", "Close");
        close.onclick = () => send({type: "close", id: state.id});
        const title = document.createElement("span");
        title.style.pointerEvents = "none";
        caption.append(close, title);
        const corner = document.createElement("div");
        corner.className = "resize";
        drag(caption, win, false);
        drag(corner, win, true);
        win.append(content, caption, corner);
        windows.set(state.id, win);
        desktop.append(win);
    }
    win.hidden = !state.visible;
    canvas(state.id).style.cursor = state.cursor;
    win.setAttribute("aria-disabled", !state.enabled);
    if (state.main) document.title = state.title || "PureFX";
    win.querySelector(".caption").hidden = !state.decorated;
    win.querySelector(".caption span").textContent = state.title;
    win.querySelector(".resize").hidden = !state.resizable;
    Object.assign(win.style, {left: state.x + "px", top: state.y + "px",
        width: state.width + "px", height: state.height + "px",
        opacity: state.opacity, zIndex: state.z});
}

async function receive(data) {
    if (typeof data !== "string") {
        if (new Uint8Array(data)[0] === 65)
            media.audio(data);
        if (new Uint8Array(data)[0] === 71) {
            const current = gpu;
            if (await current(data) && current === gpu)
                send({type: "gpuAck", sequence: ++sequence});
        }
        if (new Uint8Array(data)[0] === 68)
            files.download(data);
        if (new Uint8Array(data)[0] === 82)
            await raster(data, canvas, send);
        return;
    }
    const event = JSON.parse(data);
    switch (event.type) {
        case "init": {
            sequence = 0;
            const connection = socket;
            gpu = event.webgl2 ? createWebGL2(canvas, bytes => connection.send(bytes), () => {
                if (connection === socket) {
                    sequence = 0;
                    send({type: "restore"});
                }
            }) : null;
            send({...viewport("hello"), webgl2: !!gpu});
            break;
        }
        case "error":
            status.hidden = false;
            status.textContent = event.message;
            break;
        case "role":
            active = event.active;
            status.hidden = active;
            status.textContent = "View only";
            desktop.inert = !active;
            if (active) input.focus();
            break;
        case "window": updateWindow(event); break;
        case "destroy":
            windows.get(event.id)?.remove();
            windows.delete(event.id);
            break;
        case "focus": input.target(event.id); break;
        case "iframe": media.message(event); break;
        case "files": files.choose(event); break;
        case "anchor": case "cancel": case "clipboard": input.message(event); break;
        case "aria": project(event, windows.get(event.id), send); break;
        case "cursor":
            if (canvas(event.id)) canvas(event.id).style.cursor = event.cursor;
            break;
    }
}

function connect() {
    const url = new URL("/ws", location.href);
    url.protocol = location.protocol === "https:" ? "wss:" : "ws:";
    if (token) url.searchParams.set("token", token);
    const connection = socket = new WebSocket(url);
    connection.binaryType = "arraybuffer";
    let pending = Promise.resolve();
    connection.onmessage = event => {
        pending = pending.then(() => connection === socket && receive(event.data)).catch(error => {
            console.error(error);
            connection.close();
        });
    };
    connection.onclose = () => {
        socket = null;
        gpu = null;
        active = false;
        status.textContent = "Reconnecting…";
        status.hidden = false;
        media.reset();
        windows.clear();
        desktop.replaceChildren();
        setTimeout(connect, 750);
    };
}

function resize() {
    if (active) send(viewport());
}
new ResizeObserver(resize).observe(desktop);
function observeScale() {
    matchMedia(`(resolution: ${devicePixelRatio}dppx)`).addEventListener("change", () => {
        resize();
        observeScale();
    }, {once: true});
}
observeScale();
connect();
