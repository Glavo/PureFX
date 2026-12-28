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
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// Process-wide Objective-C classes with per-object routing on the AppKit thread.
@NotNullByDefault
final class MacOSClasses {
    /// Receiver lifetime ends before native release.
    static final Map<Long, MacOSSurface> ROUTES = new HashMap<>();

    /// Screen observers live independently of visible windows.
    static final Map<Long, MacOSPlatformHost> SCREEN_OBSERVERS = new HashMap<>();

    /// Live application menu targets indexed by receiver.
    static final Map<Long, MacOSAppMenu> MENUS = new HashMap<>();

    /// Zero-filled fallback for stale aggregate queries.
    private static final MemorySegment ZERO = Arena.global().allocate(32, 8);

    /// Class registration is permanent.
    private static boolean installed;

    /// Static registration only.
    private MacOSClasses() {}

    /// Allocates an unregistered Objective-C subclass.
    private static MemorySegment subclass(String base, String name) {
        try (var a = Arena.ofConfined()) {
            var type = (MemorySegment) call("objc_allocateClassPair", cls(base), a.allocateFrom(name), 0L);
            if (type.address() == 0)
                throw new IllegalStateException("Cannot allocate " + name);
            return type;
        }
    }

    /// ABI encodings for Objective-C introspection.
    private static String encoding(char type) {
        return switch (type) {
            case 'N' -> "{_NSRange=QQ}";
            case 'P' -> "{CGPoint=dd}";
            case 'R' -> "{CGRect={CGPoint=dd}{CGSize=dd}}";
            case 'p' -> "@";
            case 'l' -> "q";
            case 'b' -> System.getProperty("os.arch").equals("aarch64") ? "B" : "c";
            default -> "v";
        };
    }

    /// Registers methods sharing a signature and a guarded receiver lookup.
    private static void methods(MemorySegment type, String sig, String names) {
        for (String name : names.split(" ")) {
            var imp = stub(sig, args -> {
                @Nullable
                MacOSSurface surface = null;
                try {
                    long receiver = ((MemorySegment) args[0]).address();
                    if (name.equals("appMenuAction:") || name.equals("menuWillOpen:") || name.equals("menuDidClose:")) {
                        @Nullable
                        var owner = MENUS.get(receiver);
                        if (owner != null)
                            owner.dispatch(name, (MemorySegment) args[2]);
                        return NULL;
                    }
                    if (SCREEN_OBSERVERS.containsKey(receiver)) {
                        @Nullable
                        var host = SCREEN_OBSERVERS.get(receiver);
                        if (host != null) {
                            try {
                                if (name.equals("applicationShouldTerminate:") || name.equals("quitRequested:")) {
                                    host.requestQuit();
                                    return name.equals("applicationShouldTerminate:") ? 0L : NULL;
                                }
                                if (name.equals("screensChanged:"))
                                    host.displays.refresh();
                                else if (name.equals("clipboardChanged:"))
                                    host.desktop.checkClipboard();
                                else
                                    host.desktop.refresh();
                            } catch (Throwable error) {
                                host.report(error);
                            }
                        }
                        return NULL;
                    }
                    if (name.equals("isFlipped") || name.equals("acceptsFirstResponder"))
                        return (byte) 1;
                    if (name.equals("makeBackingLayer")) {
                        return ptr(cls("CALayer"), "layer");
                    }
                    surface = ROUTES.get(receiver);
                    if (name.equals("canBecomeKeyWindow") || name.equals("canBecomeMainWindow"))
                        return (byte) (surface != null && surface.enabled && surface.focusable ? 1 : 0);
                    if (surface != null)
                        return surface.dispatch(receiver, name, args);
                } catch (Throwable ex) {
                    if (surface != null)
                        surface.host.report(ex);
                    else
                        ex.printStackTrace();
                }
                return switch (sig.charAt(0)) {
                    case 'b' -> (byte) 0;
                    case 'l' -> 0L;
                    case 'N', 'R' -> ZERO;
                    default -> NULL;
                };
            });
            StringBuilder types = new StringBuilder(encoding(sig.charAt(0))).append("@:");
            for (int i = 3; i < sig.length(); i++)
                types.append(encoding(sig.charAt(i)));
            if (name.endsWith("actualRange:"))
                types.replace(types.length() - 1, types.length(), "^{_NSRange=QQ}");
            if (name.equals("doCommandBySelector:"))
                types.setCharAt(types.length() - 1, ':');
            try (var a = Arena.ofConfined()) {
                if ((byte) call("class_addMethod", type, sel(name), imp, a.allocateFrom(types.toString())) == 0)
                    throw new IllegalStateException("Cannot register " + name);
            }
        }
    }

    /// Registers only after the main-thread guard.
    static synchronized void install() {
        if (installed)
            return;
        var observer = subclass("NSObject", "PureFXScreenObserver");
        methods(observer, "lppp", "applicationShouldTerminate:");
        methods(observer, "vppp",
                "quitRequested: screensChanged: clipboardChanged: appearanceChanged: appMenuAction: menuWillOpen: menuDidClose:");
        call("objc_registerClassPair", observer);
        var window = subclass("NSWindow", "PureFXWindow");
        methods(window, "bpp", "canBecomeKeyWindow canBecomeMainWindow");
        call("objc_registerClassPair", window);
        var view = subclass("NSView", "PureFXContentView");
        call("class_addProtocol", view, lookup("objc_getProtocol", "NSTextInputClient"));
        methods(view, "bpp", "isFlipped acceptsFirstResponder hasMarkedText");
        methods(view, "ppp", "makeBackingLayer validAttributesForMarkedText");
        methods(view, "vpp", "unmarkText viewDidChangeEffectiveAppearance");
        methods(view, "vppp", "mouseDown: mouseUp: mouseMoved: mouseDragged: rightMouseDown: rightMouseUp: "
                + "rightMouseDragged: otherMouseDown: otherMouseUp: otherMouseDragged: mouseEntered: mouseExited: "
                + "scrollWheel: magnifyWithEvent: rotateWithEvent: keyDown: keyUp: flagsChanged: doCommandBySelector: draggingExited: "
                + "copy: cut: paste: selectAll: appearanceChanged:");
        methods(view, "vpppNN", "setMarkedText:selectedRange:replacementRange:");
        methods(view, "vpppN", "insertText:replacementRange:");
        methods(view, "Npp", "markedRange selectedRange");
        methods(view, "RppNp", "firstRectForCharacterRange:actualRange:");
        methods(view, "pppNp", "attributedSubstringForProposedRange:actualRange:");
        methods(view, "lppP", "characterIndexForPoint:");
        call("class_addProtocol", view, lookup("objc_getProtocol", "NSDraggingSource"));
        methods(view, "lpppl", "draggingSession:sourceOperationMaskForDraggingContext:");
        methods(view, "vpppPl", "draggingSession:endedAtPoint:operation:");
        methods(view, "lppp", "draggingEntered: draggingUpdated:");
        methods(view, "bppp", "performDragOperation:");
        boolean accessible = MacOSAccessibility.isSupported();
        if (accessible) {
            methods(view, "bpp", "isAccessibilityElement");
            methods(view, "ppp", "accessibilityChildren");
            methods(view, "pppP", "accessibilityHitTest:");
        }
        call("objc_registerClassPair", view);
        var delegate = subclass("NSObject", "PureFXWindowDelegate");
        methods(delegate, "bppp", "windowShouldClose:");
        methods(delegate, "vppp",
                "windowDidResize: windowDidMove: windowDidChangeBackingProperties: windowDidBecomeKey: "
                        + "windowDidResignKey: windowDidMiniaturize: windowDidDeminiaturize:");
        call("objc_registerClassPair", delegate);
        if (accessible)
            installAccessibility();
        installed = true;
    }

    /// Registers semantic elements only when AppKit supplies their superclass.
    private static void installAccessibility() {
        var ax = subclass("NSAccessibilityElement", "PureFXAccessible");
        methods(ax, "ppp",
                "accessibilityRole accessibilityLabel accessibilityValue accessibilityChildren accessibilityParent");
        methods(ax, "bpp", "accessibilityPerformPress isAccessibilityFocused isAccessibilityEnabled "
                + "isAccessibilitySelected isAccessibilityExpanded isAccessibilityElement");
        methods(ax, "vppb", "setAccessibilityFocused:");
        methods(ax, "vppp", "setAccessibilityValue:");
        methods(ax, "Rpp", "accessibilityFrame");
        methods(ax, "pppl", "accessibilityChildAtIndex:");
        methods(ax, "ppppll", "accessibilityArrayAttributeValues:index:maxCount:");
        call("objc_registerClassPair", ax);
    }
}
