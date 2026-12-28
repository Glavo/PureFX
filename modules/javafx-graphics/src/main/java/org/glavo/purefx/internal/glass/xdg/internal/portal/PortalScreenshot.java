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

package org.glavo.purefx.internal.glass.xdg.internal.portal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.*;
import org.glavo.purefx.internal.glass.spi.capture.*;
import org.glavo.purefx.internal.glass.spi.host.DisplayTopologyCapability;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.*;

/// Captures the virtual desktop through the portal and crops in screenshot coordinates.
@NotNullByDefault
public final class PortalScreenshot implements ScreenCaptureCapability {
    /// Shared request lifecycle.
    private final PortalRequests requests;

    /// Platform-thread topology.
    private final DisplayTopologyCapability topology;

    /// Missing portals resolve to cancelled captures.
    public PortalScreenshot(@Nullable DBusConnection bus, DisplayTopologyCapability topology) {
        requests = new PortalRequests(bus);
        this.topology = topology;
    }

    /// Captures only the requested output.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays())
            if (d.displayID() == id)
                return captureRegion(d.logicalBounds());
        return CompletableFuture.completedFuture(null);
    }

    /// Decodes outside both the D-Bus reader and the UI thread.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect bounds) {
        var desktop = topology.virtualDesktopLogicalBounds();
        var region = bounds.intersect(desktop);
        if (region.isEmpty())
            return CompletableFuture.completedFuture(null);
        return requests.invoke("org.freedesktop.portal.Screenshot", "Screenshot", token -> new DBusValue[] {
            s(""), array("{sv}", List.of(entry(s("handle_token"), v(s(token))),
                    entry(s("interactive"), v(b(false))), entry(s("modal"), v(b(false))))) })
                .thenApplyAsync(signal -> decode(signal, desktop, region));
    }

    /// Only local PNG files are accepted.
    private static @Nullable CapturedFrame decode(@Nullable DBusMessage signal, Rect desktop, Rect region) {
        if (signal == null)
            return null;
        try {
            if (signal.body().size() != 2 || signal.body().getFirst().number().intValue() != 0)
                return null;
            for (var option : signal.body().getLast().items()) {
                if (!option.items().getFirst().text().equals("uri"))
                    continue;
                var uri = java.net.URI.create(option.items().getLast().unwrap().text());
                if (!"file".equalsIgnoreCase(uri.getScheme()) || uri.getAuthority() != null)
                    return null;
                var path = Path.of(uri);
                if (!Files.isRegularFile(path) || Files.size(path) > (256L << 20))
                    return null;
                try (var input = Files.newInputStream(path)) {
                    var pixels = new Image(input);
                    if (pixels.isError() || pixels.getPixelReader() == null)
                        return null;
                    int width = (int) pixels.getWidth(), height = (int) pixels.getHeight();
                    float sx = width / desktop.width(), sy = height / desktop.height();
                    int x = Math.round((region.x() - desktop.x()) * sx),
                            y = Math.round((region.y() - desktop.y()) * sy);
                    int w = Math.min(width, Math.round((region.maxX() - desktop.x()) * sx)) - x;
                    int h = Math.min(height, Math.round((region.maxY() - desktop.y()) * sy)) - y;
                    if (w <= 0 || h <= 0)
                        return null;
                    var frame = CapturedFrame.allocate(w, h, true, sx);
                    try {
                        pixels.getPixelReader().getPixels(x, y, w, h, PixelFormat.getByteBgraInstance(),
                                frame.pixels().asByteBuffer(), frame.strideBytes());
                        return frame;
                    } catch (Throwable failure) {
                        frame.close();
                        throw failure;
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException invalid) {
            return null;
        }
        return null;
    }
}
