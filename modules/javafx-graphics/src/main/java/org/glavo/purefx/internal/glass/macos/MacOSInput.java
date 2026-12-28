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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.clipboard.*;
import org.glavo.purefx.internal.glass.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.*;

/// Routes NSEvent, drag destination and NSTextInputClient messages.
@NotNullByDefault
final class MacOSInput {
    /// Owner of the input context.
    private final MacOSSurface surface;

    /// Editor connection.
    final MacOSIMEState ime;

    /// True when AppKit routed the active keystroke through doCommandBySelector:.
    private boolean command;
    private @Nullable String pendingKey;
    private boolean literal;
    private boolean dragging;
    private long operations;
    private int result;

    /// Aggregate callback return slots outlive the native invocation.
    private final MemorySegment range, candidate;

    /// Allocates bounded result slots.
    MacOSInput(MacOSSurface surface) {
        this.surface = surface;
        ime = new MacOSIMEState(this::discardMarkedText);
        range = surface.lifetime.allocate(RANGE);
        candidate = surface.lifetime.allocate(RECT);
    }

    /// Clears AppKit's buffered marked text on deactivation or cancellation.
    private void discardMarkedText() {
        var ctx = ptr(surface.view, "inputContext");
        if (ctx.address() != 0)
            send(ctx, "discardMarkedText");
    }

    /// Converts NSNotFound and document indices.
    private static int index(MemorySegment span) {
        long n = span.get(JAVA_LONG, 0);
        return n < 0 || n > Integer.MAX_VALUE ? -1 : (int) n;
    }

    /// Extracts plain text from attributed or plain strings.
    private static String plain(MemorySegment value) {
        return text(responds(value, "string") ? ptr(value, "string") : value);
    }

    /// Returns native carriers matching each installed selector.
    Object dispatch(String name, Object[] args) {
        var event = args.length > 2 ? (MemorySegment) args[2] : NULL;
        switch (name) {
            case "draggingSession:sourceOperationMaskForDraggingContext:" -> {
                return operations;
            }
            case "draggingSession:endedAtPoint:operation:" -> {
                result = switch ((int) (long) args[4]) {
                    case 1 -> 1;
                    case 16 -> 2;
                    case 2 -> 4;
                    default -> 0;
                };
                dragging = false;
                surface.host.loop.wakeUp();
            }
            case "hasMarkedText" -> {
                return (byte) (ime.marked.isEmpty() ? 0 : 1);
            }
            case "markedRange", "selectedRange" -> {
                boolean marked = name.equals("markedRange");
                range.set(JAVA_LONG, 0, marked ? ime.marked.isEmpty() ? Long.MAX_VALUE : ime.origin : ime.start);
                range.set(JAVA_LONG, 8, marked ? ime.marked.length() : ime.end - ime.start);
                return range;
            }
            case "validAttributesForMarkedText" -> {
                return ptr(cls("NSArray"), "array");
            }
            case "attributedSubstringForProposedRange:actualRange:" -> {
                return NULL;
            }
            case "doCommandBySelector:" -> {
                command = true;
                return NULL;
            }
            case "characterIndexForPoint:" -> {
                return (long) ime.start;
            }
            case "firstRectForCharacterRange:actualRange:" -> {
                try (var a = Arena.ofConfined()) {
                    return candidate.copyFrom(surface.screen(a, ime.caret));
                }
            }
            case "setMarkedText:selectedRange:replacementRange:" -> {
                var selection = (MemorySegment) args[3];
                var replacement = (MemorySegment) args[4];
                ime.setMarkedText(plain(event), index(selection), (int) selection.get(JAVA_LONG, 8),
                        index(replacement), (int) replacement.get(JAVA_LONG, 8));
            }
            case "insertText:replacementRange:" -> {
                var replacement = (MemorySegment) args[3];
                var text = plain(event);
                if (text.equals(pendingKey) && ime.marked.isEmpty() && index(replacement) < 0 && !ime.consumed)
                    literal = true;
                else
                    ime.insertText(text, index(replacement), (int) replacement.get(JAVA_LONG, 8));
            }
            case "unmarkText" -> ime.unmarkFromNative();
            case "keyDown:", "keyUp:", "flagsChanged:" -> key(event, name);
            case "cut:", "copy:", "paste:", "selectAll:" -> {
                if (!surface.enabled)
                    return NULL;
                int key = switch (name) {
                    case "cut:" -> 88;
                    case "copy:" -> 67;
                    case "paste:" -> 86;
                    default -> 65;
                };
                for (var action : List.of(HostKeyAction.DOWN, HostKeyAction.UP))
                    surface.listener.onKeyEvent(new HostKeyEvent(action, key, 0, null, 8, System.nanoTime()));
            }
            case "draggingEntered:", "draggingUpdated:", "draggingExited:", "performDragOperation:" -> {
                return drag(name, event);
            }
            default -> pointer(event, name);
        }
        return NULL;
    }

    /// Sends committed text once, retaining physical control keys for shortcuts.
    private void key(MemorySegment event, String name) {
        if (!surface.enabled)
            return;
        int scan = Short.toUnsignedInt((short) msg("s", event, "keyCode"));
        int code = MacOSKeymap.key(scan);
        long rawFlags = number(event, "modifierFlags");
        int mods = MacOSKeymap.modifiers(rawFlags);
        boolean flags = name.equals("flagsChanged:");
        boolean down = flags ? (code == 20 ? (rawFlags & (1L << 16)) != 0 : (mods & switch (code) {
            case 16 -> 1;
            case 17 -> 2;
            case 18 -> 4;
            default -> 8;
        }) != 0) : name.equals("keyDown:");
        @Nullable
        String chars = null;
        if (down && !flags && (mods & 10) == 0) {
            if (ime.enabled) {
                ime.consumed = command = literal = false;
                pendingKey = text(ptr(event, "characters"));
                try {
                    send(surface.view, "interpretKeyEvents:", ptr(cls("NSArray"), "arrayWithObject:", event));
                    if (ime.consumed || (!command && !literal))
                        return;
                    if (literal)
                        chars = pendingKey;
                } finally {
                    pendingKey = null;
                }
            } else {
                var value = text(ptr(event, "characters"));
                if (!value.isEmpty() && !Character.isISOControl(value.charAt(0))
                        && (value.charAt(0) < 0xf700 || value.charAt(0) > 0xf8ff))
                    chars = value;
            }
        }
        var action = !down ? HostKeyAction.UP
                : !flags && flag(event, "isARepeat") ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        surface.listener.onKeyEvent(new HostKeyEvent(action, code, scan, chars, mods, System.nanoTime()));
    }

    /// Transforms AppKit window coordinates to flipped logical points.
    private MemorySegment local(Arena a, MemorySegment event, String selector) {
        return (MemorySegment) msg("PPp", surface.view, "convertPoint:fromView:", a, msg("P", event, selector, a),
                NULL);
    }

    int startDrag(MemorySegment event, DataTransfer data, int actions) {
        if (dragging || actions == 0)
            return 0;
        var items = MacOSDesktop.pasteboardItems(data);
        long count = number(items, "count");
        if (count == 0)
            return 0;
        var payload = ptr(cls("NSMutableArray"), "array");
        var icon = ptr(cls("NSImage"), "imageNamed:", str("NSMultipleDocuments"));
        try (var arena = Arena.ofConfined()) {
            var point = local(arena, event, "locationInWindow");
            var frame = box(arena, at(point, 0) - 8, at(point, 1) - 8, 24, 24);
            for (long i = 0; i < count; i++) {
                var writer = (MemorySegment) msg("pl", items, "objectAtIndex:", i);
                var item = ptr(ptr(cls("NSDraggingItem"), "alloc"), "initWithPasteboardWriter:", writer);
                try {
                    msg("vRp", item, "setDraggingFrame:contents:", frame, icon);
                    send(payload, "addObject:", item);
                } finally {
                    send(item, "release");
                }
            }
        }
        operations = (actions & 1) | ((actions & 2) << 3) | ((actions & 4) >> 1);
        result = 0;
        dragging = true;
        try {
            var session = ptr(surface.view, "beginDraggingSessionWithItems:event:source:", payload, event,
                    surface.view);
            if (session.address() != 0)
                surface.host.loop
                        .runNestedLoop(() -> dragging && surface.lifecycleState() != SurfaceLifecycleState.CLOSED);
            return result;
        } finally {
            operations = 0;
            dragging = false;
        }
    }

    /// Accepts standard drag operations according to the application handler.
    private Object drag(String name, MemorySegment event) {
        var action = switch (name) {
            case "draggingEntered:" -> DropAction.ENTER;
            case "draggingUpdated:" -> DropAction.OVER;
            case "draggingExited:" -> DropAction.LEAVE;
            default -> DropAction.DROP;
        };
        var effect = DropEffect.NONE;
        try (var a = Arena.ofConfined()) {
            if (surface.enabled && surface.drop != null) {
                var point = event.address() == 0 ? box(a, 0, 0) : local(a, event, "draggingLocation");
                var data = event.address() == 0 ? DataTransfer.empty()
                        : MacOSDesktop.read(ptr(event, "draggingPasteboard"), true);
                effect = surface.drop
                        .onDropEvent(new HostDropEvent(action, (float) at(point, 0), (float) at(point, 1), data,
                                MacOSKeymap.modifiers(number(cls("NSEvent"), "modifierFlags"))));
            }
        }
        if (action == DropAction.DROP)
            return (byte) (effect == DropEffect.NONE ? 0 : 1);
        if (action == DropAction.LEAVE)
            return NULL;
        return switch (effect) {
            case NONE -> 0L;
            case COPY -> 1L;
            case LINK -> 2L;
            case MOVE -> 16L;
        };
    }

    /// Preserves high-resolution trackpad deltas in logical points.
    private void pointer(MemorySegment event, String name) {
        if (!surface.enabled)
            return;
        try (var a = Arena.ofConfined()) {
            var point = local(a, event, "locationInWindow");
            float x = (float) at(point, 0), y = (float) at(point, 1);
            var action = switch (name) {
                case "mouseEntered:" -> HostPointerAction.ENTER;
                case "mouseExited:" -> HostPointerAction.LEAVE;
                case "magnifyWithEvent:" -> HostPointerAction.MAGNIFY;
                case "rotateWithEvent:" -> HostPointerAction.ROTATE;
                case "scrollWheel:" -> HostPointerAction.SCROLL;
                default -> name.endsWith("Down:") ? HostPointerAction.DOWN
                        : name.endsWith("Up:") ? HostPointerAction.UP : HostPointerAction.MOVE;
            };
            if (action != HostPointerAction.LEAVE && action != HostPointerAction.UP && !surface.accepts(x, y))
                return;
            if (action == HostPointerAction.ENTER || action == HostPointerAction.LEAVE)
                surface.applyCursor(action == HostPointerAction.ENTER);
            if (name.equals("mouseDown:") && surface.titlebarMode() == TitlebarMode.MERGED && surface.hit != null &&
                    surface.hit.apply(x, y) == NonClientHitRegion.DRAG_AREA
                    && responds(surface.window, "performWindowDragWithEvent:")) {
                send(surface.window, "performWindowDragWithEvent:", event);
                return;
            }
            int button = action == HostPointerAction.DOWN || action == HostPointerAction.UP
                    ? 1 << (int) number(event, "buttonNumber")
                    : 0;
            int buttons = (int) number(cls("NSEvent"), "pressedMouseButtons");
            int modifiers = MacOSKeymap.modifiers(number(event, "modifierFlags"));
            if (action == HostPointerAction.MAGNIFY || action == HostPointerAction.ROTATE) {
                boolean magnify = action == HostPointerAction.MAGNIFY;
                float scale = magnify ? (float) Math.clamp(1.0 + (double) msg("d", event, "magnification"), 0.05, 20.0)
                        : 1f;
                float rotation = magnify ? 0f : (float) -Math.toRadians(floatVal(event, "rotation"));
                surface.listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                        0, 0, 0, buttons, modifiers, System.nanoTime(), HostScrollSource.TRACKPAD,
                        MacOSKeymap.scrollPhase((int) number(event, "phase")), true, false, scale, rotation));
            } else if (action == HostPointerAction.SCROLL) {
                boolean precise = flag(event, "hasPreciseScrollingDeltas");
                int momentum = (int) number(event, "momentumPhase");
                int phase = momentum != 0 ? momentum : (int) number(event, "phase");
                float scale = precise ? -1 : -40;
                float dx = scale * (float) (double) msg("d", event, "scrollingDeltaX");
                float dy = scale * (float) (double) msg("d", event, "scrollingDeltaY");
                surface.listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                        dx, dy, button, buttons, modifiers, System.nanoTime(),
                        precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL,
                        MacOSKeymap.scrollPhase(phase), precise, momentum != 0));
            } else {
                surface.listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                        0, 0, button, buttons, modifiers, System.nanoTime()));
            }
        }
    }
}
