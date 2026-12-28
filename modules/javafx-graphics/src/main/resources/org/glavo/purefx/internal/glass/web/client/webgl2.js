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

// Keep opcodes and field order in sync with WebGL2Batch.
const RESET = 0, TEXTURE = 1, UPLOAD = 2, BUFFER = 3, DATA = 4, PROGRAM = 5, SURFACE = 6, DELETE = 7;
const BEGIN = 8, END = 9, VIEWPORT = 10, SCISSOR = 11, DISABLE_SCISSOR = 12, CLEAR = 13;
const PIPELINE = 14, TEXTURE_UNIT = 15, UNIFORM = 16, DRAW = 17, BLIT = 18, PRESENT = 19, READBACK = 20;
const decoder = new TextDecoder();

class Batch {
    constructor(packet) {
        this.view = new DataView(packet);
        this.offset = 1;
    }

    opcode() {
        return this.view.getUint8(this.offset++);
    }

    int() {
        const n = this.view.getInt32(this.offset);
        this.offset += 4;
        return n;
    }

    float() {
        const n = this.view.getFloat32(this.offset);
        this.offset += 4;
        return n;
    }

    bytes() {
        const n = this.int();
        const data = new Uint8Array(this.view.buffer, this.offset, n);
        this.offset += n;
        return data;
    }

    string() {
        return decoder.decode(this.bytes());
    }
}

// One GL context owns resources shared between stages, including popups.
export function createWebGL2(canvasForWindow, sendBinary, onRestored) {
    const canvas = document.createElement('canvas');
    const gl = canvas.getContext('webgl2', {alpha: true, premultipliedAlpha: true, antialias: false, depth: false});
    if (!gl) return null;

    const resources = new Map();
    const bufferTargets = [gl.ARRAY_BUFFER, gl.ELEMENT_ARRAY_BUFFER, gl.UNIFORM_BUFFER];
    const formats = [
        [gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE],
        [gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE],
        [gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE],
        [gl.DEPTH24_STENCIL8, gl.DEPTH_STENCIL, gl.UNSIGNED_INT_24_8],
        [gl.RGBA32F, gl.RGBA, gl.FLOAT]
    ];
    const blends = [
        [gl.ZERO, gl.ZERO], null, [gl.ONE, gl.ONE_MINUS_SRC_ALPHA], [gl.ZERO, gl.ONE_MINUS_SRC_ALPHA],
        [gl.ONE, gl.ONE], [gl.DST_ALPHA, gl.ZERO], [gl.ZERO, gl.SRC_ALPHA]
    ];

    let parallel, samplers, target, pipeline, wireframe, clipped;
    let generation = 0;
    let ready = false;

    function initialize() {
        parallel = gl.getExtension('KHR_parallel_shader_compile');
        gl.getExtension('OES_texture_float_linear');
        gl.getExtension('EXT_color_buffer_float');
        gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
        gl.pixelStorei(gl.PACK_ALIGNMENT, 1);
        gl.frontFace(gl.CW);
        gl.depthFunc(gl.LEQUAL);
        samplers = [0, 1, 2, 3].map(flags => {
            const s = gl.createSampler();
            const filter = flags & 1 ? gl.LINEAR : gl.NEAREST;
            const wrap = flags & 2 ? gl.REPEAT : gl.CLAMP_TO_EDGE;
            gl.samplerParameteri(s, gl.TEXTURE_MIN_FILTER, filter);
            gl.samplerParameteri(s, gl.TEXTURE_MAG_FILTER, filter);
            gl.samplerParameteri(s, gl.TEXTURE_WRAP_S, wrap);
            gl.samplerParameteri(s, gl.TEXTURE_WRAP_T, wrap);
            return s;
        });
    }
    initialize();

    canvas.addEventListener('webglcontextlost', event => {
        event.preventDefault();
        generation++;
        ready = false;
        resources.clear();
    });
    canvas.addEventListener('webglcontextrestored', () => {
        initialize();
        onRestored();
    });

    function release(id) {
        const r = resources.get(id);
        resources.delete(id);
        if (r === pipeline) {
            gl.useProgram(null);
            pipeline = null;
        }
        if (r === target) target = null;
        if (r.texture) gl.deleteTexture(r.texture);
        if (r.fbo) gl.deleteFramebuffer(r.fbo);
        if (r.depth) gl.deleteRenderbuffer(r.depth);
        if (r.buffer) gl.deleteBuffer(r.buffer);
        if (r.program) gl.deleteProgram(r.program);
    }

    function createTexture(format, width, height) {
        const texture = gl.createTexture();
        gl.activeTexture(gl.TEXTURE15);
        gl.bindTexture(gl.TEXTURE_2D, texture);
        gl.texStorage2D(gl.TEXTURE_2D, 1, formats[format][0], width, height);
        gl.bindTexture(gl.TEXTURE_2D, null);
        return {texture, format, width, height};
    }

    function upload(image, x, y, w, h, data) {
        const [, format, type] = formats[image.format];
        // WebGL has no texture swizzle. Match GL's RED -> ALPHA for masks.
        if (image.format === 2) {
            const rgba = new Uint8Array(data.length * 4);
            for (let i = 0; i < data.length; i++)
                rgba[4 * i] = rgba[4 * i + 3] = data[i];
            data = rgba;
        }
        if (type === gl.FLOAT) data = new Float32Array(data.slice().buffer);
        if (type === gl.UNSIGNED_INT_24_8) data = new Uint32Array(data.slice().buffer);
        gl.activeTexture(gl.TEXTURE15);
        gl.bindTexture(gl.TEXTURE_2D, image.texture);
        gl.texSubImage2D(gl.TEXTURE_2D, 0, x, y, w, h, format, type, data);
        gl.bindTexture(gl.TEXTURE_2D, null);
    }

    function framebuffer(binding, image) {
        if (!image) {
            gl.bindFramebuffer(binding, null);
            return;
        }
        if (image.fbo) {
            gl.bindFramebuffer(binding, image.fbo);
            return;
        }
        image.fbo = gl.createFramebuffer();
        gl.bindFramebuffer(binding, image.fbo);
        gl.framebufferTexture2D(binding, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, image.texture, 0);
        if (gl.checkFramebufferStatus(binding) !== gl.FRAMEBUFFER_COMPLETE)
            throw new Error('Incomplete WebGL 2 framebuffer');
    }

    function ensureDepth() {
        if (target.depth) return;
        target.depth = gl.createRenderbuffer();
        gl.bindRenderbuffer(gl.RENDERBUFFER, target.depth);
        gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, target.width, target.height);
        gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, target.depth);
    }

    function compile(batch) {
        const layout = batch.int();
        const program = gl.createProgram();
        for (const type of [gl.VERTEX_SHADER, gl.FRAGMENT_SHADER]) {
            const shader = gl.createShader(type);
            gl.shaderSource(shader, batch.string());
            gl.compileShader(shader);
            gl.attachShader(program, shader);
            gl.deleteShader(shader);
        }
        gl.linkProgram(program);
        const units = Array.from({length: batch.int()}, () => batch.string());
        return {program, layout, units};
    }

    async function link(p, version) {
        const program = p.program;
        while (parallel && !gl.getProgramParameter(program, parallel.COMPLETION_STATUS_KHR)) {
            if (version !== generation || gl.isContextLost()) return;
            await new Promise(resolve => setTimeout(resolve, 1));
        }
        if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
            const messages = gl.getAttachedShaders(program).map(shader => gl.getShaderInfoLog(shader));
            throw new Error('WebGL 2 link failed: ' + gl.getProgramInfoLog(program) + messages.join('\n'));
        }
        gl.useProgram(program);
        ['VertexParams', 'FragmentParams'].forEach((name, index) => {
            const block = gl.getUniformBlockIndex(program, name);
            if (block !== gl.INVALID_INDEX) gl.uniformBlockBinding(program, block, index);
        });
        p.units.forEach((name, index) => {
            if (name) gl.uniform1i(gl.getUniformLocation(program, name), index);
        });
        p.linked = true;
    }

    function bindPipeline(p, blend, depth, cull, outline) {
        pipeline = p;
        wireframe = outline;
        gl.useProgram(p.program);
        if (blends[blend]) {
            gl.enable(gl.BLEND);
            gl.blendFunc(...blends[blend]);
        } else {
            gl.disable(gl.BLEND);
        }
        if (depth) {
            if (target) ensureDepth();
            gl.enable(gl.DEPTH_TEST);
        } else {
            gl.disable(gl.DEPTH_TEST);
        }
        if (cull) {
            gl.enable(gl.CULL_FACE);
            gl.cullFace(cull === 2 ? gl.BACK : gl.FRONT);
        } else {
            gl.disable(gl.CULL_FACE);
        }
    }

    function draw(vertices, indices, offset, count, size) {
        gl.bindBuffer(gl.ARRAY_BUFFER, vertices.buffer);
        gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, indices.buffer);
        gl.enableVertexAttribArray(0);
        gl.enableVertexAttribArray(1);
        gl.enableVertexAttribArray(2);
        if (pipeline.layout === 0) {
            gl.enableVertexAttribArray(3);
            gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 32, 0);
            gl.vertexAttribPointer(1, 4, gl.UNSIGNED_BYTE, true, 32, 12);
            gl.vertexAttribPointer(2, 2, gl.FLOAT, false, 32, 16);
            gl.vertexAttribPointer(3, 2, gl.FLOAT, false, 32, 24);
        } else {
            gl.disableVertexAttribArray(3);
            gl.vertexAttribPointer(0, 3, gl.FLOAT, false, 36, 0);
            gl.vertexAttribPointer(1, 2, gl.FLOAT, false, 36, 12);
            gl.vertexAttribPointer(2, 4, gl.FLOAT, false, 36, 20);
        }
        const type = size === 4 ? gl.UNSIGNED_INT : gl.UNSIGNED_SHORT;
        if (wireframe) {
            for (let i = 0; i + 2 < count; i += 3)
                gl.drawElements(gl.LINE_LOOP, 3, type, offset + i * size);
        } else {
            gl.drawElements(gl.TRIANGLES, count, type, offset);
        }
    }

    function blit(src, dst, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1) {
        gl.disable(gl.SCISSOR_TEST);
        framebuffer(gl.READ_FRAMEBUFFER, src);
        framebuffer(gl.DRAW_FRAMEBUFFER, dst);
        gl.blitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, gl.COLOR_BUFFER_BIT, gl.NEAREST);
        framebuffer(gl.FRAMEBUFFER, target);
        if (clipped) gl.enable(gl.SCISSOR_TEST);
    }

    function present(surface, src) {
        const {windowId, width, height} = surface;
        const view = canvasForWindow(windowId);
        if (!view) return;
        if (canvas.width !== width) canvas.width = width;
        if (canvas.height !== height) canvas.height = height;
        // Only the default framebuffer has its top row at NDC +1.
        blit(src, null, 0, src.height, src.width, 0, 0, 0, width, height);
        if (view.width !== width) view.width = width;
        if (view.height !== height) view.height = height;
        const ctx = view.getContext('2d');
        ctx.save();
        ctx.globalCompositeOperation = 'copy';
        ctx.drawImage(canvas, 0, 0);
        ctx.restore();
    }

    function readback(request, src, x, y, width, height) {
        const reply = new Uint8Array(5 + width * height * 4);
        reply[0] = 66;
        new DataView(reply.buffer).setInt32(1, request);
        framebuffer(gl.READ_FRAMEBUFFER, src);
        gl.readPixels(x, y, width, height, gl.RGBA, gl.UNSIGNED_BYTE, reply.subarray(5));
        framebuffer(gl.READ_FRAMEBUFFER, target);
        sendBinary(reply.buffer);
    }

    async function execute(packet, version) {
        if (version !== generation || gl.isContextLost()) return;
        const batch = new Batch(packet);
        if (!ready && batch.view.getUint8(1) !== RESET) return;
        const resource = () => resources.get(batch.int());
        let presented = false;
        while (batch.offset < packet.byteLength) {
            const opcode = batch.opcode();
            switch (opcode) {
                case RESET:
                    for (const id of resources.keys()) release(id);
                    target = pipeline = null;
                    ready = true;
                    clipped = false;
                    gl.disable(gl.SCISSOR_TEST);
                    break;
                case TEXTURE:
                    resources.set(batch.int(), createTexture(batch.int(), batch.int(), batch.int()));
                    break;
                case UPLOAD:
                    upload(resource(), batch.int(), batch.int(), batch.int(), batch.int(), batch.bytes());
                    break;
                case BUFFER: {
                    const id = batch.int(), type = bufferTargets[batch.int()];
                    const buffer = gl.createBuffer();
                    gl.bindBuffer(type, buffer);
                    gl.bufferData(type, batch.int(), gl.DYNAMIC_DRAW);
                    resources.set(id, {buffer, type});
                    break;
                }
                case DATA: {
                    const {type, buffer} = resource();
                    gl.bindBuffer(type, buffer);
                    gl.bufferSubData(type, 0, batch.bytes());
                    break;
                }
                case PROGRAM:
                    resources.set(batch.int(), compile(batch));
                    break;
                case SURFACE: {
                    const id = batch.int();
                    const windowId = batch.int() * 4294967296 + (batch.int() >>> 0);
                    resources.set(id, {windowId, width: batch.int(), height: batch.int()});
                    break;
                }
                case DELETE:
                    release(batch.int());
                    break;
                case BEGIN:
                    target = resource();
                    framebuffer(gl.FRAMEBUFFER, target);
                    if (batch.int()) ensureDepth();
                    gl.viewport(0, 0, target.width, target.height);
                    gl.disable(gl.SCISSOR_TEST);
                    clipped = false;
                    break;
                case END:
                    target = null;
                    framebuffer(gl.FRAMEBUFFER, null);
                    gl.disable(gl.SCISSOR_TEST);
                    clipped = false;
                    break;
                case VIEWPORT:
                    gl.viewport(batch.int(), batch.int(), batch.int(), batch.int());
                    break;
                case SCISSOR:
                    gl.scissor(batch.int(), batch.int(), batch.int(), batch.int());
                    gl.enable(gl.SCISSOR_TEST);
                    clipped = true;
                    break;
                case DISABLE_SCISSOR:
                    gl.disable(gl.SCISSOR_TEST);
                    clipped = false;
                    break;
                case CLEAR: {
                    gl.clearColor(batch.float(), batch.float(), batch.float(), batch.float());
                    const depth = batch.int();
                    if (depth) ensureDepth();
                    gl.clear(gl.COLOR_BUFFER_BIT | (depth ? gl.DEPTH_BUFFER_BIT : 0));
                    break;
                }
                case PIPELINE: {
                    const p = resource();
                    if (!p.linked) {
                        await link(p, version);
                        if (version !== generation || gl.isContextLost()) return;
                    }
                    bindPipeline(p, batch.int(), batch.int(), batch.int(), batch.int());
                    break;
                }
                case TEXTURE_UNIT: {
                    const unit = batch.int();
                    gl.activeTexture(gl.TEXTURE0 + unit);
                    gl.bindTexture(gl.TEXTURE_2D, resource()?.texture ?? null);
                    gl.bindSampler(unit, samplers[batch.int()]);
                    break;
                }
                case UNIFORM:
                    gl.bindBufferBase(gl.UNIFORM_BUFFER, batch.int(), resource()?.buffer ?? null);
                    break;
                case DRAW:
                    draw(resource(), resource(), batch.int(), batch.int(), batch.int());
                    break;
                case BLIT:
                    blit(resource(), resource(), batch.int(), batch.int(), batch.int(), batch.int(),
                        batch.int(), batch.int(), batch.int(), batch.int());
                    break;
                case PRESENT:
                    present(resource(), resource());
                    presented = true;
                    break;
                case READBACK:
                    readback(batch.int(), resource(), batch.int(), batch.int(), batch.int(), batch.int());
                    break;
                default:
                    throw new Error('Unknown WebGL 2 command ' + opcode);
            }
        }
        return presented;
    }

    let queue = Promise.resolve();
    return packet => {
        const version = generation;
        const result = queue.then(() => execute(packet, version));
        queue = result.catch(() => { ready = false; });
        return result;
    };
}
