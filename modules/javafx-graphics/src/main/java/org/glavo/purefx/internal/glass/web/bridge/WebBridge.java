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

package org.glavo.purefx.internal.glass.web.bridge;

import com.sun.javafx.stage.WindowHelper;
import com.sun.javafx.tk.quantum.WindowStage;
import javafx.stage.Window;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/// Optional module integration. All operations except audio run on the FX thread.
public final class WebBridge {
    private static final Map<Integer, Consumer<Map<String, Object>>> frames = new HashMap<>();
    private static Consumer<Map<String, Object>> messages;
    private static volatile Consumer<byte[]> audio;

    private WebBridge() {}

    public static void install(Consumer<Map<String, Object>> json, Consumer<byte[]> binary) {
        messages = json;
        audio = binary;
    }

    public static void close() {
        frames.clear();
        messages = null;
        audio = null;
    }

    public static long windowId(Window window) {
        return WindowHelper.getPeer(window) instanceof WindowStage stage
                ? stage.getPlatformWindow().getNativeWindow() : 0;
    }

    public static void attach(int id, Consumer<Map<String, Object>> listener) {
        frames.put(id, listener);
    }

    public static void detach(int id) {
        frames.remove(id);
    }

    public static void reset() {
        var reset = Map.<String, Object>of("type", "reset");
        for (var frame : Map.copyOf(frames).values())
            frame.accept(reset);
    }

    public static void receive(Map<String, Object> event) {
        if (event.get("id") instanceof Number id) {
            var frame = frames.get(id.intValue());
            if (frame != null)
                frame.accept(event);
        }
    }

    public static void send(Map<String, Object> event) {
        if (messages != null)
            messages.accept(event);
    }

    public static void audio(byte[] frame) {
        var sink = audio;
        if (sink != null)
            sink.accept(frame);
    }
}
