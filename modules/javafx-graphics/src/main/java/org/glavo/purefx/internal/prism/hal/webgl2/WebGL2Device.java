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

package org.glavo.purefx.internal.prism.hal.webgl2;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.*;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import static org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Batch.*;

/// A device outlives browser connections. Only the render thread visits the resource registry.
final class WebGL2Device implements HALDevice {
    private static final GPUAdapterInfo INFO = new GPUAdapterInfo("Web", "WebGL 2", "ESSL 300", 8192, 1, true);
    private final Thread owner = Thread.currentThread();
    private final LinkedHashSet<WebGL2Resource> resources = new LinkedHashSet<>();
    final WebGL2History history = new WebGL2History();
    private final WebGL2Encoder encoder = new WebGL2Encoder(this);
    private WebGL2Provider.Session session;
    private WebGL2Batch batch;
    private int nextId;
    private boolean closed;

    void checkOpen() {
        if (owner != Thread.currentThread())
            throw new IllegalStateException("Wrong GPU thread");
        if (closed)
            throw new IllegalStateException("Closed WebGL 2 device");
    }

    private <T extends WebGL2Resource> T register(T resource) {
        var out = batch();
        resource.id = ++nextId;
        resources.add(resource);
        if (out != null)
            resource.define(out);
        return resource;
    }

    void release(WebGL2Resource resource) {
        checkOpen();
        var out = batch();
        if (resources.remove(resource)) {
            history.release(resource);
            encoder.forget(resource);
            if (out != null)
                out.command(DELETE, resource.id);
            resource.id = 0;
        }
    }

    WebGL2Batch batch() {
        checkOpen();
        var current = WebGL2Provider.session;
        if (current.transport() == null || !current.transport().connected()) {
            batch = null;
            session = null;
        } else if (current != session) {
            session = current;
            batch = new WebGL2Batch();
            batch.command(RESET);
            for (var resource : resources)
                resource.define(batch);
            if (history.replay(batch)) {
                for (var resource : resources)
                    if (resource instanceof WebGL2Buffer buffer && buffer.size > 0)
                        buffer.write(batch);
            }
            encoder.restore(batch);
        } else if (batch == null) {
            batch = new WebGL2Batch();
        }
        return batch;
    }

    void command(int opcode) {
        var out = batch();
        if (out != null)
            out.command(opcode);
    }

    void command(int opcode, int a) {
        var out = batch();
        if (out != null)
            out.command(opcode, a);
    }

    void command(int opcode, int a, int b) {
        var out = batch();
        if (out != null)
            out.command(opcode, a, b);
    }

    void command(int opcode, int a, int b, int c) {
        var out = batch();
        if (out != null)
            out.command(opcode, a, b, c);
    }

    void command(int opcode, int a, int b, int c, int d) {
        var out = batch();
        if (out != null)
            out.command(opcode, a, b, c, d);
    }

    void command(int opcode, int a, int b, int c, int d, int e) {
        var out = batch();
        if (out != null)
            out.command(opcode, a, b, c, d, e);
    }

    void command(int opcode, int[] args) {
        var out = batch();
        if (out != null)
            out.command(opcode, args);
    }

    void flush(boolean present) {
        var out = batch;
        batch = null;
        if (out == null || out.size() <= 1 || session != WebGL2Provider.session)
            return;
        if (present)
            session.transport().present(out.toByteArray());
        else
            session.transport().send(out.toByteArray());
    }

    byte[] readback(int request, int id, int x, int y, int width, int height) {
        var out = batch();
        if (out == null)
            throw new IllegalStateException("WebGL 2 readback requires a connected browser");
        int length = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        out.command(READBACK, request, id, x, y, width, height);
        batch = null;
        var pixels = session.transport().readback(out.toByteArray(), request, length);
        if (pixels == null || pixels.length != length)
            throw new IllegalStateException("Invalid WebGL 2 readback response");
        return pixels;
    }

    @Override
    public long cacheGeneration() {
        return WebGL2Provider.generation();
    }

    @Override
    public GPUAdapterInfo info() {
        return INFO;
    }

    @Override
    public HALTexture createTexture(HALTexture.Format format, int width, int height, boolean renderTarget, int samples) {
        if (width < 1 || height < 1 || width > INFO.maxTextureSize() || height > INFO.maxTextureSize()
                || (samples < 0 || samples > 1) || renderTarget && format == HALTexture.Format.DEPTH24_STENCIL8)
            throw new IllegalArgumentException("Unsupported WebGL 2 texture");
        return register(new WebGL2Texture(this, format, width, height));
    }

    @Override
    public HALSurface createSurface(NativeHandleCapability handle, int width, int height) {
        return register(new WebGL2Surface(this, handle.nativeWindowHandle(), width, height));
    }

    @Override
    public HALBuffer createBuffer(HALBuffer.Kind kind, int capacity) {
        if (capacity <= 0)
            throw new IllegalArgumentException("Invalid buffer capacity");
        return register(new WebGL2Buffer(this, Objects.requireNonNull(kind), capacity));
    }

    @Override
    public HALPipelineState createPipeline(String vertex, String fragment, HALPipelineState.Layout layout,
            List<String> samplers) {
        return register(new WebGL2PipelineState(this, vertex, fragment, layout, samplers));
    }

    @Override
    public HALCommandEncoder encoder() {
        checkOpen();
        return encoder;
    }

    @Override
    public void close() {
        if (closed)
            return;
        checkOpen();
        for (var resource : resources)
            resource.id = 0;
        resources.clear();
        history.reset();
        batch = null;
        if (session != null && session == WebGL2Provider.session && session.transport().connected()) {
            var reset = new WebGL2Batch();
            reset.command(RESET);
            session.transport().send(reset.toByteArray());
        }
        closed = true;
    }
}
