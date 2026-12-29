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

import assert from "node:assert/strict";

export async function verifyServices({page, evaluate, wait, click}) {
    const positioned = (x, y) => `(() => {
        const frame = document.querySelector(".window:not([hidden]) iframe");
        if (!frame || frame.contentDocument !== null || frame.sandbox.value !== "allow-scripts") return false;
        const box = frame.getBoundingClientRect();
        return box.x === ${x} && box.y === ${y} && box.width === 320 && box.height === 180;
    })()`;
    await wait('document.title === "Frame ready"', "inline script and postMessage");
    assert.equal(await evaluate("isSecureContext"), false);
    await wait(positioned(20, 90), "sandboxed iframe placement");
    await evaluate(`(() => {
        const start = AudioBufferSourceNode.prototype.start;
        window.playedBuffers = 0;
        AudioBufferSourceNode.prototype.start = function (...args) {
            const buffer = this.buffer;
            if (buffer?.sampleRate === 48000 && buffer.numberOfChannels === 2
                    && buffer.getChannelData(0).some(sample => Math.abs(sample) > 0.1)) {
                this.addEventListener("ended", () => {
                    if (this.context.state === "running") window.playedBuffers++;
                });
            }
            return start.apply(this, args);
        };
    })()`);
    await click(70, 40);
    await wait(positioned(60, 110), "updated iframe placement");
    await wait("window.playedBuffers >= 2", "non-silent Web Audio playback");
    await page("Page.reload", {ignoreCache: true});
    await wait("window.playedBuffers === undefined && " + positioned(60, 110), "iframe replay on reconnect");
}
