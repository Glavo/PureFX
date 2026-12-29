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
import org.glavo.purefx.internal.prism.hal.HALDevice;
import org.glavo.purefx.internal.prism.hal.HALProvider;

public final class WebGL2Provider implements HALProvider {
    // A new session invalidates command buffers even when the transport is shared.
    record Session(WebGL2Transport transport, long generation) {}

    static volatile Session session = new Session(null, 0);

    /// A new generation has no pixels from the previous browser frame.
    public static long generation() {
        return session.generation();
    }

    public static boolean deferFrame(long window) {
        var transport = session.transport();
        return transport != null && transport.deferFrame(window);
    }

    public static synchronized void setTransport(WebGL2Transport transport) {
        session = new Session(transport, session.generation() + 1);
    }

    /// Schedule a resource reset on the render thread before the next frame.
    public static synchronized void requestReplay() {
        setTransport(session.transport());
    }

    @Override
    public boolean supports(String name) {
        return "webgl2".equals(name);
    }

    @Override
    public HALDevice createDevice(String name, NativeHandleCapability target) {
        if (!supports(name))
            throw new UnsupportedOperationException(name);
        return new WebGL2Device();
    }
}
