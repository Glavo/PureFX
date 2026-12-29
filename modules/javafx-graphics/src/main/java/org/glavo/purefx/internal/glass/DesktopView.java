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

package org.glavo.purefx.internal.glass;

import com.sun.glass.events.*;
import com.sun.glass.ui.*;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.ime.*;
import org.glavo.purefx.internal.glass.spi.surface.*;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Map;

final class DesktopView extends View {
    private PureGlassWindow owner;
    private IMEInputCapability ime;
    private boolean editing;
    private int buttons;
    private int lastWidth, lastHeight;
    private static final ValueLayout.OfInt BGRA = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private ByteOrder previousOrder;
    private int[] previous;
    private boolean forceFull;
    private double totalScale = 1, totalAngle;

    @Override
    protected long _create(Map capabilities) {
        return 1;
    }

    @Override
    protected long _getNativeView(long ptr) {
        if (owner == null || owner.isClosed())
            return 0;
        var handles = owner.nativeSurface();
        return handles == null ? owner.getNativeHandle() : handles.nativeViewHandle();
    }

    @Override
    protected int _getX(long ptr) {
        return owner == null ? 0 : owner.clientX();
    }

    @Override
    protected int _getY(long ptr) {
        return owner == null ? 0 : owner.clientY();
    }

    @Override
    protected void _setParent(long ptr, long parent) {
        if (parent == 0)
            detach();
        else {
            owner = (PureGlassWindow) getWindow();
            ime = owner.surface.queryCapability(IMEInputCapability.class);
            if (ime != null) {
                ime.setListener(this::composition);
                input(editing);
            }
        }
    }

    private boolean pointerInside;
    private int mouseX, mouseY;

    void detach() {
        if (pointerInside && owner != null && !isClosed()) {
            pointerInside = false;
            notifyMouse(MouseEvent.EXIT, MouseEvent.BUTTON_NONE, mouseX, mouseY,
                    owner.inputOriginX() + mouseX, owner.inputOriginY() + mouseY,
                    0, false, false);
        }
        if (ime != null && owner.surface.lifecycleState() != SurfaceLifecycleState.CLOSED) {
            ime.setListener(null);
            ime.setActive(false, IMEInputMode.TEXT);
        }
        ime = null;
        owner = null;
        previous = null;
        forceFull = false;
        lastWidth = 0;
        lastHeight = 0;
    }

    @Override
    protected boolean _close(long ptr) {
        detach();
        return true;
    }

    @Override
    protected void _scheduleRepaint(long ptr) {
        Application.invokeLater(this::repaint);
    }

    @Override
    protected void _begin(long ptr) {}

    @Override
    protected void _end(long ptr) {}

    @Override
    protected long _getNativeFrameBuffer(long ptr) {
        return 0;
    }

    void resize(int width, int height) {
        if (width > 0 && height > 0 && (width != getWidth() || height != getHeight()))
            notifyResize(width, height);
    }

    void reportSize() {
        notifyView(ViewEvent.RESIZE);
    }

    void repaint() {
        if (owner != null) {
            forceFull = true;
            notifyRepaint(0, 0, getWidth(), getHeight());
        }
    }

    @Override
    protected void _uploadPixels(long ptr, Pixels pixels) {
        if (owner == null || owner.isClosed())
            return;
        int width = pixels.getWidth(), height = pixels.getHeight();
        var display = owner.surface.queryCapability(SoftwarePresentCapability.class);
        if (display == null)
            throw new IllegalStateException("No software presentation surface");
        try (var frame = display.acquireFrame(width, height)) {
            if (frame == null)
                return;
            var buffer = pixels.getPixels();
            var src = MemorySegment.ofBuffer(buffer);
            // Byte buffers contain BGRA bytes. Integer buffers contain packed ARGB words.
            var order = buffer instanceof IntBuffer ints ? ints.order() : ByteOrder.LITTLE_ENDIAN;
            var pixel = ValueLayout.JAVA_INT_UNALIGNED.withOrder(order);
            int stride = width * 4;
            if (frame.width() != width || frame.height() != height)
                return;
            var destination = frame.pixels();
            // QueuedPixelSource can drop intermediate frames. Compare against the last submitted image.
            boolean resized = previous == null || width != lastWidth || height != lastHeight;
            boolean full = resized || forceFull || previousOrder != order;
            if (resized)
                previous = new int[Math.multiplyExact(width, height)];
            var saved = MemorySegment.ofArray(previous);
            int top, bottom, left, right;
            if (full) {
                top = 0;
                bottom = height;
                left = 0;
                right = width;
            } else {
                top = height;
                bottom = 0;
                left = width;
                right = 0;
                for (int y = 0; y < height; y++) {
                    long start = (long) y * stride;
                    long mismatch = MemorySegment.mismatch(src, start, start + stride, saved, start, start + stride);
                    if (mismatch >= 0) {
                        int end = width;
                        while (end > mismatch / 4
                                && saved.getAtIndex(ValueLayout.JAVA_INT, y * width + end - 1) == src
                                        .getAtIndex(ValueLayout.JAVA_INT_UNALIGNED,
                                                y * width + end - 1))
                            end--;
                        left = Math.min(left, (int) (mismatch / 4));
                        right = Math.max(right, end);
                        top = Math.min(top, y);
                        bottom = y + 1;
                    }
                }
                if (bottom == 0)
                    return;
            }
            boolean partialCopy = !full && frame.retainsPreviousPixels();
            int copyLeft = partialCopy ? left : 0;
            int copyRight = partialCopy ? right : width;
            int copyTop = partialCopy ? top : 0;
            int copyBottom = partialCopy ? bottom : height;
            if (frame.bgraOrder()) {
                if (!partialCopy && frame.strideBytes() == stride) {
                    MemorySegment.copy(src, pixel, 0, destination, BGRA, 0, previous.length);
                } else {
                    for (int y = copyTop; y < copyBottom; y++) {
                        MemorySegment.copy(src, pixel, (long) y * stride + copyLeft * 4L,
                                destination, BGRA, (long) y * frame.strideBytes() + copyLeft * 4L,
                                copyRight - copyLeft);
                    }
                }
            } else {
                for (int y = copyTop; y < copyBottom; y++) {
                    long dstRow = (long) y * frame.strideBytes();
                    for (int x = copyLeft; x < copyRight; x++) {
                        int color = src.getAtIndex(pixel, y * width + x);
                        destination.set(BGRA, dstRow + x * 4L,
                                color & 0xff00ff00 | color >>> 16 & 255 | (color & 255) << 16);
                    }
                }
            }
            frame.present(new IntRect(left, top, right - left, bottom - top));
            if (full) {
                saved.copyFrom(src.asSlice(0, saved.byteSize()));
            } else {
                long dirtyBytes = (long) (right - left) * 4;
                for (int y = top; y < bottom; y++) {
                    long offset = (long) y * stride + left * 4L;
                    MemorySegment.copy(src, offset, saved, offset, dirtyBytes);
                }
            }
            forceFull = false;
            previousOrder = order;
            lastWidth = width;
            lastHeight = height;
        }
    }

    @Override
    protected boolean _enterFullscreen(long ptr, boolean animate, boolean keepRatio, boolean hideCursor) {
        if (owner == null)
            return false;
        owner.surface.setFullscreen(true);
        notifyView(ViewEvent.FULLSCREEN_ENTER);
        return true;
    }

    @Override
    protected void _exitFullscreen(long ptr, boolean animate) {
        if (owner != null)
            owner.surface.setFullscreen(false);
        notifyView(ViewEvent.FULLSCREEN_EXIT);
    }

    private static int modifiers(int mask, int buttons) {
        return mask & 1 | (mask & 14) << 1 | (buttons & 31) << 5;
    }

    void key(HostKeyEvent event) {
        int mods = modifiers(event.modifiersMask(), buttons);
        boolean up = event.action() == HostKeyAction.UP;
        char[] text = event.text() == null ? new char[0] : event.text().toCharArray();
        if (event.virtualKeyCode() != 0) {
            notifyKey(up ? KeyEvent.RELEASE : KeyEvent.PRESS, event.virtualKeyCode(), text, mods);
        }
        if (!up && text.length != 0)
            notifyKey(KeyEvent.TYPED, KeyEvent.VK_UNDEFINED, text, mods);
        if (editing)
            anchor();
    }

    void pointer(HostPointerEvent event) {
        float scale = owner.getPlatformScaleX();
        int x = Math.round(event.logicalX() * scale), y = Math.round(event.logicalY() * scale);
        int ax = owner.inputOriginX() + x, ay = owner.inputOriginY() + y;
        int previousButtons = buttons;
        buttons = event.buttonsMask();
        int mods = modifiers(event.modifiersMask(), buttons);
        var action = event.action();
        if (event.kind() == HostPointerKind.TOUCH) {
            int state = switch (action) {
                case DOWN -> TouchEvent.TOUCH_PRESSED;
                case UP, CANCEL -> TouchEvent.TOUCH_RELEASED;
                default -> TouchEvent.TOUCH_MOVED;
            };
            notifyBeginTouchEvent(mods, true, 1);
            notifyNextTouchEvent(state, event.pointerID(), x, y, ax, ay);
            notifyEndTouchEvent();
            return;
        }
        if (action == HostPointerAction.SCROLL) {
            notifyScroll(x, y, ax, ay, -event.scrollDeltaX() / 48, -event.scrollDeltaY() / 48, mods,
                    3, 3, 3, 3, 40, 40);
            return;
        }
        if (action == HostPointerAction.MAGNIFY || action == HostPointerAction.ROTATE) {
            int phase = switch (event.scrollPhase()) {
                case BEGAN -> GestureEvent.GESTURE_STARTED;
                case CANCELLED, ENDED -> GestureEvent.GESTURE_FINISHED;
                default -> GestureEvent.GESTURE_PERFORMED;
            };
            if (phase == GestureEvent.GESTURE_STARTED) {
                totalScale = 1;
                totalAngle = 0;
            }
            if (action == HostPointerAction.MAGNIFY) {
                totalScale *= event.gestureScale();
                notifyZoomGestureEvent(phase, mods, false, false, x, y, ax, ay, event.gestureScale(), 0, totalScale, 0);
            } else {
                double angle = Math.toDegrees(event.gestureRotationRadians());
                totalAngle += angle;
                notifyRotateGestureEvent(phase, mods, false, false, x, y, ax, ay, angle, totalAngle);
            }
            return;
        }
        int type = switch (action) {
            case ENTER -> MouseEvent.ENTER;
            case LEAVE -> MouseEvent.EXIT;
            case DOWN -> MouseEvent.DOWN;
            case UP, CANCEL -> MouseEvent.UP;
            default -> buttons == 0 ? MouseEvent.MOVE : MouseEvent.DRAG;
        };
        int bit = switch (action) {
            case CANCEL -> Integer.lowestOneBit(previousButtons);
            case MOVE -> Integer.lowestOneBit(buttons);
            default -> event.button();
        };
        int button = switch (bit) {
            case 1 -> MouseEvent.BUTTON_LEFT;
            case 2 -> MouseEvent.BUTTON_RIGHT;
            case 4 -> MouseEvent.BUTTON_OTHER;
            case 8 -> MouseEvent.BUTTON_BACK;
            case 16 -> MouseEvent.BUTTON_FORWARD;
            default -> MouseEvent.BUTTON_NONE;
        };
        boolean popup = button == MouseEvent.BUTTON_RIGHT
                && action == (com.sun.javafx.PlatformUtil.isWindows() ? HostPointerAction.UP : HostPointerAction.DOWN);
        pointerInside = type != MouseEvent.EXIT;
        mouseX = x;
        mouseY = y;
        notifyMouse(type, button, x, y, ax, ay, mods, popup, false);
        if (popup && owner != null)
            notifyMenu(x, y, ax, ay, false);
    }

    @Override
    protected void _enableInputMethodEvents(long ptr, boolean active) {
        input(active);
    }

    void input(boolean active) {
        editing = active;
        if (ime == null)
            return;
        ime.setActive(active, IMEInputMode.TEXT);
        // Editors can still be installing their input method requests during focus transfer.
        if (active)
            Application.invokeLater(() -> {
                if (editing)
                    anchor();
            });
    }

    private void anchor() {
        if (ime == null || owner == null || getEventHandler() == null)
            return;
        var pos = notifyInputMethodCandidatePosRequest(0);
        float scale = owner.getPlatformScaleX();
        var rect = new Rect((float) (pos[0] - owner.getX() - owner.clientX()) / scale,
                (float) (pos[1] - owner.getY() - owner.clientY()) / scale, 1, 1);
        ime.updateAnchor(new IMEAnchor(rect, rect, IMETextOrientation.HORIZONTAL));
    }

    private void composition(IMEEvent event) {
        if (!editing || event.kind() == IMEEventKind.START_COMPOSITION)
            return;
        String text = event.kind() == IMEEventKind.CANCEL ? "" : event.text();
        int count = Math.max(1, event.clauses().size());
        int[] ranges = new int[count + 1];
        byte[] attrs = new byte[count];
        for (int i = 0; i < event.clauses().size(); i++) {
            var clause = event.clauses().get(i);
            ranges[i] = clause.startUTF16();
            attrs[i] = clause.targetClause() ? IME_ATTR_TARGET_CONVERTED : IME_ATTR_INPUT;
        }
        ranges[count] = text.length();
        notifyInputMethod(text, ranges, ranges, attrs,
                event.kind() == IMEEventKind.COMMIT ? text.length() : 0, event.selectionEndUTF16(), 0);
        anchor();
    }

    DropEffect drop(HostDropEvent e) {
        var app = DesktopApplication.current();
        app.dropData = e.data();
        float scale = owner.getPlatformScaleX();
        int x = Math.round(e.logicalX() * scale), y = Math.round(e.logicalY() * scale);
        int ax = owner.inputOriginX() + x, ay = owner.inputOriginY() + y;
        int preferred = (e.modifiersMask() & 1) != 0 ? Clipboard.ACTION_MOVE : Clipboard.ACTION_COPY;
        int result = switch (e.action()) {
            case ENTER -> notifyDragEnter(x, y, ax, ay, preferred);
            case OVER -> notifyDragOver(x, y, ax, ay, preferred);
            case LEAVE -> {
                notifyDragLeave();
                yield Clipboard.ACTION_NONE;
            }
            case DROP -> notifyDragDrop(x, y, ax, ay, preferred);
        };
        if (e.action() == DropAction.DROP || e.action() == DropAction.LEAVE)
            app.dropData = null;
        return switch (result) {
            case Clipboard.ACTION_COPY -> DropEffect.COPY;
            case Clipboard.ACTION_MOVE -> DropEffect.MOVE;
            case Clipboard.ACTION_REFERENCE -> DropEffect.LINK;
            default -> DropEffect.NONE;
        };
    }
}
