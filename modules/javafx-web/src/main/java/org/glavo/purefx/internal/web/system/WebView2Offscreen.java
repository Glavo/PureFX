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

package org.glavo.purefx.internal.web.system;

import javafx.event.Event;
import javafx.scene.Cursor;
import javafx.scene.input.*;
import javafx.scene.web.WebView;
import org.glavo.purefx.internal.interop.NativeViewHost;
import org.glavo.purefx.internal.web.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.web.WebViewBridgeScripts.escapeJsString;

/// WebView2 composition controller with scene-local input and no visible child window.
public final class WebView2Offscreen extends WebView2Engine {
    /// Borrowed until detachment.
    private WebView channel;

    /// Owned visual and capture session.
    private WebView2Capture capture;

    /// ICoreWebView2CompositionController retained until close.
    private MemorySegment composition = NULL;

    /// Physical pixels per pointer unit.
    private float scale = 1;

    /// Creates a detached browser.
    public WebView2Offscreen(WebViewConfig config, WebViewHostCallbacks host) {
        super(config, host);
    }

    @Override
    public void attach(WebView view) {
        channel = Objects.requireNonNull(view);
        open(NativeViewHost.parentHandle(view));
    }

    /// Connects the invisible visual before navigation begins.
    void bind(MemorySegment value) {
        com("ip", value, 1);
        composition = value;
        capture = new WebView2Capture(host);
        check(com("ipp", value, 4, capture.visual()));
        listen(value, 9, "9da43ccc-26e1-4dad-b56c-d8961c94c571",
                ignored -> channel.setCursor(switch (number(value, 8)) {
                    case 32649 -> Cursor.HAND;
                    case 32513 -> Cursor.TEXT;
                    case 32515 -> Cursor.CROSSHAIR;
                    case 32644 -> Cursor.H_RESIZE;
                    case 32645 -> Cursor.V_RESIZE;
                    case 32646 -> Cursor.MOVE;
                    case 32648 -> Cursor.DEFAULT;
                    default -> Cursor.DEFAULT;
                }));
    }

    /// Disconnects the visual before releasing the browser.
    void unbind() {
        if (composition.address() != 0) {
            com("ipp", composition, 4, NULL);
            release(composition);
            composition = NULL;
        }
        if (capture != null)
            capture.close();
        capture = null;
        channel = null;
    }

    /// Keeps capture in physical pixels.
    void resizeVisual(int width, int height) {
        if (capture != null)
            capture.resize(width, height);
    }

    /// Tracks the host's scale for pointer coordinates.
    @Override
    public void resize(float width, float height, float scale) {
        this.scale = scale;
        super.resize(width, height, scale);
    }

    @Override
    public void input(Event event) {
        if (composition.address() == 0)
            return;
        if (event instanceof MouseEvent e) {
            var type = e.getEventType();
            int kind = 0x200;
            if (type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_RELEASED) {
                kind = switch (e.getButton()) {
                    case PRIMARY -> 0x201;
                    case SECONDARY -> 0x204;
                    case MIDDLE -> 0x207;
                    default -> 0;
                };
                if (kind == 0)
                    return;
                if (type == MouseEvent.MOUSE_RELEASED)
                    kind++;
            } else if (type == MouseEvent.MOUSE_EXITED) {
                mouse(0x2a3, 0, 0, 0);
                return;
            } else if (type != MouseEvent.MOUSE_MOVED && type != MouseEvent.MOUSE_DRAGGED)
                return;
            int flags = (e.isPrimaryButtonDown() ? 1 : 0) | (e.isSecondaryButtonDown() ? 2 : 0)
                    | (e.isMiddleButtonDown() ? 16 : 0) | (e.isShiftDown() ? 4 : 0) | (e.isControlDown() ? 8 : 0);
            mouse(kind, flags, 0, point(e.getX(), e.getY()));
        } else if (event instanceof ScrollEvent e) {
            long xy = point(e.getX(), e.getY());
            if (e.getDeltaY() != 0)
                mouse(0x20a, 0, (int) Math.round(e.getDeltaY() * 2.5), xy);
            if (e.getDeltaX() != 0)
                mouse(0x20e, 0, (int) Math.round(-e.getDeltaX() * 2.5), xy);
        } else if (event instanceof KeyEvent e) {
            if (e.getEventType() == KeyEvent.KEY_TYPED) {
                if (!e.getCharacter().isEmpty() && e.getCharacter().charAt(0) >= 32)
                    insert(e.getCharacter());
            } else {
                int mods = (e.isAltDown() ? 1 : 0) | (e.isControlDown() ? 2 : 0)
                        | (e.isMetaDown() ? 4 : 0) | (e.isShiftDown() ? 8 : 0);
                String type = e.getEventType() == KeyEvent.KEY_RELEASED ? "keyUp" : "rawKeyDown";
                input("Input.dispatchKeyEvent", "{\"type\":\"" + type + "\",\"windowsVirtualKeyCode\":"
                        + e.getCode().getCode() + ",\"modifiers\":" + mods + "}");
            }
        } else if (event instanceof InputMethodEvent e) {
            if (!e.getCommitted().isEmpty())
                insert(e.getCommitted());
            StringBuilder composing = new StringBuilder();
            e.getComposed().forEach(run -> composing.append(run.getText()));
            int caret = Math.clamp(e.getCaretPosition(), 0, composing.length());
            input("Input.imeSetComposition", "{\"text\":" + escapeJsString(composing.toString())
                    + ",\"selectionStart\":" + caret + ",\"selectionEnd\":" + caret + "}");
        }
        event.consume();
    }

    private long point(double x, double y) {
        return WebView2Capture.pair((int) Math.round(x * scale), (int) Math.round(y * scale));
    }

    /// Forwards one sample to SendMouseInput.
    private void mouse(int kind, int flags, int data, long point) {
        check(com("ipiiil", composition, 5, kind, flags, data, point));
    }

    /// Keeps native keyboard focus in PureFX so accelerators and traversal remain routed.
    @Override
    public void setFocused(boolean focused) {
        submit(() -> input("Emulation.setFocusEmulationEnabled", "{\"enabled\":" + focused + "}"));
    }

    /// Commits one printable text or IME transaction.
    private void insert(String text) {
        input("Input.insertText", "{\"text\":" + escapeJsString(text) + "}");
    }

}
