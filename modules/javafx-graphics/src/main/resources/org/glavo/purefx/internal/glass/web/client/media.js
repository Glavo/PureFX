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

// Runs only in an opaque-origin srcdoc frame.
function inlineBridge() {
    function reply(message) {
        parent.postMessage({purefx: true, ...message}, "*");
    }
    window.purefx = {
        postMessage(channel, payload) {
            reply({action: "message", channel: String(channel), payload: String(payload)});
        }
    };
    window.alert = value => window.purefx.postMessage("alert", String(value));
    window.resizeTo = (width, height) => window.purefx.postMessage("resize", width + "," + height);
    Object.defineProperty(window, "status", {
        configurable: true,
        get() { return this.__purefxStatus ?? ""; },
        set(value) {
            this.__purefxStatus = String(value);
            window.purefx.postMessage("status", value);
        }
    });
    addEventListener("message", event => {
        if (event.source !== parent || !event.data) return;
        if (event.data.action === "message")
            dispatchEvent(new CustomEvent("purefx:message", {detail: event.data}));
        if (event.data.action !== "evaluate") return;
        const {request, script} = event.data;
        try {
            const result = (0, eval)(script);
            reply({action: "result", request, result: JSON.stringify(result) ?? "null"});
        } catch (error) {
            reply({action: "result", request, result: JSON.stringify("e" + error)});
        }
    });
    addEventListener("load", () => reply({action: "loaded", title: document.title}));
}

function withBridge(html) {
    const doctype = html.match(/^\s*<!doctype[^>]*>/i)?.[0] ?? "";
    const script = "<script>(" + inlineBridge.toString() + ")()</script>";
    return doctype + script + html.slice(doctype.length);
}

export function createMedia(send, findWindow) {
    const frames = new Map();

    function notify(view, message) {
        send({type: "iframeMessage", id: view.id, revision: view.revision, ...message});
    }

    function loaded(view, title) {
        if (view.loaded || frames.get(view.id) !== view) return;
        view.loaded = true;
        notify(view, {action: "loaded", title});
    }

    window.addEventListener("message", event => {
        const data = event.data;
        if (!event.source || !data?.purefx || event.origin !== "null") return;
        for (const view of frames.values()) {
            if (event.source !== view.frame.contentWindow) continue;
            if (data.action === "message" && typeof data.channel === "string" && typeof data.payload === "string")
                notify(view, {action: "message", channel: data.channel, payload: data.payload});
            if (view.inline && data.action === "loaded" && typeof data.title === "string")
                loaded(view, data.title);
            if (view.inline && data.action === "result" && Number.isInteger(data.request)
                    && typeof data.result === "string")
                notify(view, {action: "result", request: data.request, result: data.result});
            break;
        }
    });

    function place(frame, message) {
        const {x, y, width, height, zoom, visible, opacity, clip} = message;
        Object.assign(frame.style, {
            position: "absolute", border: "0", transformOrigin: "top left",
            display: visible ? "block" : "none", left: x + "px", top: y + "px",
            width: width / zoom + "px", height: height / zoom + "px",
            transform: "scale(" + zoom + ")", opacity,
            clipPath: clip ? "inset(" + clip.map(px => px / zoom + "px").join(" ") + ")" : "none"
        });
    }

    function message(data) {
        const {id, action, revision} = data;
        const view = frames.get(id);
        if (action === "remove") {
            view?.frame.remove();
            frames.delete(id);
        } else if (action === "load") {
            if (view?.revision === revision && view.frame.isConnected) {
                place(view.frame, data);
                return;
            }
            view?.frame.remove();
            const frame = document.createElement("iframe");
            const next = {frame, id, revision, inline: typeof data.html === "string"};
            frame.setAttribute("sandbox", data.scripts ? "allow-scripts" : "");
            frame.referrerPolicy = "no-referrer";
            frame.addEventListener("load", () => {
                if (next.inline && data.scripts)
                    setTimeout(() => loaded(next), 200);
                else
                    loaded(next);
            });
            if (next.inline)
                frame.srcdoc = data.scripts ? withBridge(data.html) : data.html;
            else
                frame.src = data.url;
            place(frame, data);
            frames.set(id, next);
            findWindow(data.window)?.append(frame);
        } else if (view?.revision === revision) {
            const frame = view.frame;
            switch (action) {
                case "layout": place(frame, data); break;
                case "focus": frame.focus({preventScroll: true}); break;
                case "blur": frame.blur(); break;
                case "message":
                    frame.contentWindow?.postMessage({action, channel: data.channel, payload: data.payload}, "*");
                    break;
                case "evaluate":
                    if (view.inline)
                        frame.contentWindow?.postMessage({action, request: data.request, script: data.script}, "*");
                    break;
            }
        }
    }

    const streams = new Map();
    let context;

    function unlock() {
        if (context?.state === "suspended") context.resume().catch(console.warn);
    }

    window.addEventListener("pointerdown", unlock, true);
    window.addEventListener("keydown", unlock, true);

    function flush(id) {
        const stream = streams.get(id);
        if (!stream) return;
        for (const source of stream.sources) source.stop();
        streams.delete(id);
    }

    function audio(packet) {
        if (!window.AudioContext || packet.byteLength < 12) return;
        const header = new DataView(packet);
        const channels = header.getUint8(1);
        const rate = header.getUint32(4, true);
        const id = header.getUint32(8, true);
        if (packet.byteLength === 12) return flush(id);

        context ??= new AudioContext();
        const now = context.currentTime;
        let stream = streams.get(id);
        if (!stream) {
            stream = {next: 0, sources: new Set()};
            streams.set(id, stream);
        }
        // Bound queued latency when playback is suspended or the network delivers a burst.
        if (stream.next > now + 0.25) return;
        const samples = new Float32Array(packet, 12);
        const buffer = context.createBuffer(channels, samples.length / channels, rate);
        for (let channel = 0; channel < channels; channel++) {
            const data = buffer.getChannelData(channel);
            for (let i = 0; i < data.length; i++) data[i] = samples[i * channels + channel];
        }

        const source = context.createBufferSource();
        source.buffer = buffer;
        source.connect(context.destination);
        stream.sources.add(source);
        source.onended = () => {
            source.disconnect();
            stream.sources.delete(source);
            if (!stream.sources.size && streams.get(id) === stream) streams.delete(id);
        };
        const start = stream.next <= now ? now + 0.05 : stream.next;
        source.start(start);
        stream.next = start + buffer.duration;
    }

    function reset() {
        for (const view of frames.values()) view.frame.remove();
        frames.clear();
        for (const id of streams.keys()) flush(id);
        context?.close();
        context = undefined;
    }

    return {message, audio, reset};
}
