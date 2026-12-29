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

import {spawn} from "node:child_process";
import {existsSync} from "node:fs";
import {mkdir, mkdtemp, readFile, rm, writeFile} from "node:fs/promises";
import {join, resolve} from "node:path";
import {setTimeout as delay} from "node:timers/promises";
import assert from "node:assert/strict";
import {once} from "node:events";

const [java, classpath, output, serviceClasspath] = process.argv.slice(2);
const chrome = process.env.CHROME_BIN || [
    "C:/Program Files/Google/Chrome/Application/chrome.exe",
    "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
    "/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser"
].find(existsSync);
assert(chrome, "Point CHROME_BIN to a Chromium executable");
await mkdir(output, {recursive: true});

async function until(check, description) {
    const deadline = Date.now() + 20000;
    while (Date.now() < deadline) {
        const result = await check();
        if (result) return result;
        await delay(100);
    }
    throw new Error("Timed out waiting for " + description);
}

// Use a private DevTools pipe, with no TCP debugging listener or external dependencies.
function devtools(browser) {
    const pending = new Map();
    let id = 0, buffer = "";
    const failures = [];
    browser.stdio[4].setEncoding("utf8").on("data", chunk => {
        const messages = (buffer + chunk).split("\0");
        buffer = messages.pop();
        for (const message of messages) {
            const {id, method, result, params, error} = JSON.parse(message);
            if (id && pending.has(id)) {
                const {resolve, reject} = pending.get(id);
                pending.delete(id);
                if (error) reject(new Error(error.message));
                else resolve(result);
            }
            if (method === "Network.webSocketHandshakeResponseReceived" && params.response.status !== 101)
                failures.push("WebSocket handshake failed (HTTP " + params.response.status + ")");
            if (method === "Network.webSocketFrameError")
                failures.push(params.errorMessage);
            if (method === "Runtime.exceptionThrown")
                failures.push(params.exceptionDetails.exception?.description || params.exceptionDetails.text);
            if (method === "Runtime.consoleAPICalled" && params.type === "error")
                failures.push(params.args.map(arg => arg.description || arg.value).join(" "));
        }
    });
    browser.once("exit", () => {
        for (const operation of pending.values()) operation.reject(new Error("Chromium exited"));
    });
    function call(method, params = {}, sessionId) {
        return new Promise((resolve, reject) => {
            const request = ++id;
            const timer = setTimeout(() => {
                if (pending.delete(request)) reject(new Error("Timed out calling " + method));
            }, 20000);
            timer.unref();
            pending.set(request, {resolve, reject});
            browser.stdio[3].write(JSON.stringify({id, method, params, sessionId}) + "\0");
        });
    }
    return {call, failures};
}

async function exercise(mode, insecure) {
    const directory = await mkdtemp(resolve(output, "run-"));
    const endpoint = join(directory, "endpoint.properties");
    const options = ["-Dglass.platform=web", "-Dpurefx.web.quiet=true",
        "-Djava.io.tmpdir=" + directory, "-Dpurefx.web.endpointFile=" + endpoint];
    if (mode !== "fallback") options.push("-Dprism.order=" + (mode === "services" ? "webgl2" : mode));
    if (mode === "services")
        options.push("-cp", serviceClasspath, "org.glavo.purefx.smoke.WebServicesProbe");
    else if (classpath !== "--native")
        options.push("-cp", classpath, "org.glavo.purefx.smoke.WebPlatformProbe");
    const app = spawn(java, options,
        {stdio: "inherit", windowsHide: true});
    let browser;
    try {
        await until(() => {
            assert.equal(app.exitCode, null, "JavaFX exited before opening the endpoint");
            return existsSync(endpoint);
        }, "endpoint");
        const properties = await readFile(endpoint, "utf8");
        const url = new URL(properties.match(/^url=(.+)$/m)[1].replace(/\\([:=])/g, "$1"));
        if (insecure) url.hostname = "purefx.test";
        browser = spawn(chrome, ["--headless=new", "--no-first-run", "--no-default-browser-check",
            "--disable-background-networking", "--disable-default-apps", "--no-proxy-server", "--remote-debugging-pipe",
            "--user-data-dir=" + join(directory, "profile"), "--host-resolver-rules=MAP purefx.test 127.0.0.1",
            "--use-angle=swiftshader", "--enable-unsafe-swiftshader", ...(mode === "fallback" ? ["--disable-webgl"] : []), "about:blank"],
            {stdio: ["ignore", "ignore", "inherit", "pipe", "pipe"], windowsHide: true});
        const {call, failures} = devtools(browser);
        const {targetId} = await call("Target.createTarget", {url: "about:blank"});
        const {sessionId} = await call("Target.attachToTarget", {targetId, flatten: true});
        const page = (name, params) => call(name, params, sessionId);
        await page("Runtime.enable");
        await page("Network.enable");
        await page("Page.enable");
        await page("Emulation.setDeviceMetricsOverride", {width: 800, height: 500, deviceScaleFactor: 1, mobile: false});
        await call("Browser.setDownloadBehavior", {behavior: "allow", downloadPath: directory});
        await page("Page.setInterceptFileChooserDialog", {enabled: true});
        if (mode === "webgl2") {
            await page("Page.addScriptToEvaluateOnNewDocument", {source: `
                window.resets = 0;
                window.WebSocket = class extends WebSocket {
                    constructor(...args) {
                        super(...args);
                        this.addEventListener("message", ({data}) => {
                            if (data instanceof ArrayBuffer) {
                                const packet = new Uint8Array(data);
                                if (packet[0] === 71 && packet[1] === 0) window.resets++;
                            }
                        });
                    }
                    send(data) {
                        if (window.held && typeof data === "string" && JSON.parse(data).type === "gpuAck")
                            window.held.push(() => super.send(data));
                        else super.send(data);
                    }
                };
                const getContext = HTMLCanvasElement.prototype.getContext;
                HTMLCanvasElement.prototype.getContext = function (...args) {
                    const context = getContext.apply(this, args);
                    if (args[0] === "webgl2") window.webgl = context;
                    return context;
                };`});
        }
        await page("Page.navigate", {url: url.href});
        async function evaluate(expression) {
            assert.deepEqual(failures, []);
            const response = await page("Runtime.evaluate", {expression, returnByValue: true});
            if (response.exceptionDetails) throw new Error(response.exceptionDetails.exception.description);
            return response.result.value;
        }
        const wait = async (expression, name) => {
            try {
                await until(() => evaluate(expression), name);
            } catch (error) {
                const state = await page("Runtime.evaluate", {expression: `JSON.stringify({
                    title: document.title, status: document.querySelector("output:not([hidden])")?.textContent,
                    windows: Array.from(document.querySelectorAll("canvas"), canvas => [
                        canvas.width, canvas.height, ...[[305,175],[45,160],[210,160],[490,185],[125,247],[54,308],[78,308],[89,308],[150,308],[246,308],[460,260]].map(([x,y]) =>
                            Array.from(canvas.getContext("2d").getImageData(x,y,1,1).data))
                    ])})`});
                console.error(state.result.value);
                throw error;
            }
        };
        async function click(x, y) {
            for (const type of ["mouseMoved", "mousePressed", "mouseReleased"])
                await page("Input.dispatchMouseEvent", {type, x, y, button: "left", clickCount: 1});
        }
        if (mode === "services") {
            const {verifyServices} = await import("./services.mjs");
            await verifyServices({page, evaluate, wait, click});
            assert.deepEqual(failures, []);
            console.log("PASS services HTTP");
            await call("Browser.close");
            return;
        }
        const ready = `(() => {
            const canvas = document.querySelector(".window:not([hidden]) canvas");
            if (canvas?.width !== 800 || canvas.height !== 500) return false;
            const context = canvas.getContext("2d");
            const rgb = (x, y) => context.getImageData(x, y, 1, 1).data;
            const green = rgb(305, 175), red = rgb(45, 160), blue = rgb(210, 160), orange = rgb(490, 185);
            const edge = rgb(78, 308)[0], blend = rgb(150, 308), light = rgb(246, 308);
            const mark = context.getImageData(303, 303, 12, 12).data;
            let ink = 0;
            for (let i = 0; i < mark.length; i += 4)
                if (mark[i] < 140 && mark[i + 3] === 255) ink++;
            return ink > 6 && ink < 110 && rgb(54, 308)[0] < 15 && edge > 140 && edge < 240 && rgb(89, 308)[0] > 235
                && blend[0] < 15 && blend[1] > 240 && blend[2] < 15
                && light.slice(0, 3).every(value => value >= 115 && value <= 140)
                && green[1] > 240 && green[0] < 20 && red[0] > 180 && blue[2] > 180
                && orange[0] > 150 && orange[2] < 100 && rgb(125, 247)[0] < 220;
        })()`;
        await wait(ready, mode + " canvas, gradient, effects and 3D pixels");
        assert.equal(await evaluate("isSecureContext"), !insecure);
        if (mode === "webgl2") {
            // Hold two frame acknowledgements while the viewport keeps changing.
            await evaluate("window.initialResets = resets; window.held = []");
            for (const width of [790, 780, 770, 800]) {
                await page("Emulation.setDeviceMetricsOverride", {width, height: 500, deviceScaleFactor: 1, mobile: false});
                await wait(`document.querySelector(".window").clientWidth === ${width}`, "viewport resize");
                if (width === 790 || width === 780)
                    await wait(`held.length >= ${width === 790 ? 1 : 2}`, "outstanding WebGL frames");
            }
            assert.equal(await evaluate("held.length"), 2);
            await evaluate("held.splice(0).forEach(ack => ack()); window.held = null");
            await wait(ready, "latest frame after delayed acknowledgements");
            assert.equal(await evaluate("resets"), await evaluate("initialResets"));
        }
        await click(70, 40);
        for (const type of ["keyDown", "keyUp"])
            await page("Input.dispatchKeyEvent", {type, key: "a", code: "KeyA", windowsVirtualKeyCode: 65, text: "a"});
        await wait('document.title === "Input a"', "keyboard input");
        await evaluate(`(() => {
            const input = document.querySelector("#input");
            for (const [type, data] of [["start", ""], ["update", "zh"], ["end", "\\u4e2d"]])
                input.dispatchEvent(new CompositionEvent("composition" + type, {data}));
        })()`);
        await wait('document.title === "Input a\\u4e2d"', "IME commit");
        await evaluate(`(() => {
            const clipboardData = new DataTransfer();
            clipboardData.setData("text/plain", " pasted");
            document.querySelector("#input").dispatchEvent(new ClipboardEvent("paste", {clipboardData}));
        })()`);
        await wait('document.title.endsWith(" pasted")', "HTTP clipboard paste");
        await wait('document.querySelector(".accessibility [role=button]") != null', "ARIA projection");
        await click(320, 40);
        await wait('document.querySelectorAll(".window:not([hidden])").length === 2', "modal stage");
        const point = await evaluate(`(() => {
            const r = document.querySelectorAll(".window:not([hidden]) canvas")[1].getBoundingClientRect();
            return [r.x + r.width / 2, r.y + r.height / 2];
        })()`);
        await click(...point);
        await wait('document.title === "Returned"', "showAndWait return");
        await click(685, 118);
        await wait('document.querySelectorAll(".window:not([hidden])").length === 2', "anchored popup");
        const anchor = await evaluate(`(() => {
            const rect = document.querySelectorAll(".window:not([hidden]) canvas")[1].getBoundingClientRect();
            return [rect.x, rect.y];
        })()`);
        assert.deepEqual(anchor, [640, 136], "Popup must follow the button after a rejected window move");
        await click(685, 154);
        await wait('document.title === "Selected"', "popup selection");
        await click(455, 40);
        await wait('document.title === "Snapshot OK"', "pixel readback");
        await writeFile(join(directory, "upload.txt"), "PureFX upload");
        await click(575, 40);
        await wait('!!document.querySelector("dialog input[type=file]")', "browser file chooser");
        const {root} = await page("DOM.getDocument");
        const {nodeId} = await page("DOM.querySelector", {nodeId: root.nodeId, selector: "dialog input[type=file]"});
        await page("DOM.setFileInputFiles", {nodeId, files: [join(directory, "upload.txt")]});
        await wait('document.title === "Upload OK"', "uploaded bytes");
        await evaluate("window.prompt = (title, name) => name");
        await click(685, 40);
        const saved = join(directory, "saved.txt");
        await until(() => existsSync(saved), "download");
        assert.equal(await readFile(saved, "utf8"), "PureFX download");
        await evaluate("window.beforeReload = true");
        await page("Page.reload", {ignoreCache: true});
        await delay(300);
        await wait('!window.beforeReload && document.title === "Upload OK"', "reconnected application");
        await wait(ready, "full frame after reload");
        if (mode === "webgl2") {
            await evaluate(`(() => {
                const extension = webgl.getExtension("WEBGL_lose_context");
                webgl.canvas.addEventListener("webglcontextlost", () => {
                    const canvas = document.querySelector(".window canvas");
                    canvas.getContext("2d").clearRect(0, 0, canvas.width, canvas.height);
                    setTimeout(() => extension.restoreContext(), 100);
                }, {once: true});
                webgl.canvas.addEventListener("webglcontextrestored", () => window.restored = true, {once: true});
                extension.loseContext();
            })()`);
            await wait("window.restored && " + ready, "replay after WebGL context loss");
        }
        await page("Emulation.setDeviceMetricsOverride", {width: 720, height: 480, deviceScaleFactor: 1.5, mobile: false});
        await wait(`(() => {
            const canvas = document.querySelector(".window canvas");
            if (canvas?.width !== 1080 || canvas.height !== 720) return false;
            const pixel = canvas.getContext("2d").getImageData(460, 260, 1, 1).data;
            return pixel[0] < 20 && pixel[1] > 240;
        })()`, "resized high-DPI canvas");
        assert.deepEqual(failures, []);
        console.log("PASS", mode, insecure ? "HTTP" : "loopback");
        await call("Browser.close");
    } finally {
        if (browser && browser.exitCode === null) {
            await Promise.race([once(browser, "exit"), delay(1500)]);
            if (browser.exitCode === null) browser.kill();
        }
        if (app.exitCode === null) {
            const stopped = once(app, "exit");
            app.kill();
            await stopped;
        }
        await rm(directory, {recursive: true, force: true, maxRetries: 8});
    }
}

const modes = ["sw", "webgl2", "fallback"];
if (serviceClasspath) modes.push("services");
const selected = process.env.PUREFX_SMOKE_MODE;
assert(!selected || modes.includes(selected), "Unknown web smoke mode");
for (const mode of selected ? [selected] : modes)
    await exercise(mode, mode !== "sw");
