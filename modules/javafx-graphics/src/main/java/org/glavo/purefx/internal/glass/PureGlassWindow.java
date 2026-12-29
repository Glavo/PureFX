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

import com.sun.glass.events.WindowEvent;
import com.sun.glass.ui.*;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.a11y.AccessibilityCapability;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.host.WindowInitialPlacement;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;

import static com.sun.glass.ui.Cursor.*;

/// A Glass window and its borrowed native handles. All operations run on the Glass event thread.
public final class PureGlassWindow extends Window implements SurfaceEventListener {
    WindowSurface surface;
    private WindowPlacementCapability placement;
    private NativeHandleCapability handles;
    private DesktopView client;
    private DesktopCursor imageCursor;
    private CursorShape cursor = CursorShape.DEFAULT;
    private boolean focusable = true;
    private boolean updating;
    private boolean closing;
    private int left, top;

    PureGlassWindow(Window owner, Screen screen, int mask) {
        super(owner, screen, mask);
        surface.setEventListener(this);
        var target = surface.queryCapability(DropTargetCapability.class);
        if (target != null)
            target.setDropHandler(event -> client == null ? DropEffect.NONE : client.drop(event));
        var accessibility = surface.queryCapability(AccessibilityCapability.class);
        if (accessibility != null)
            accessibility.setHandler(new DesktopAccessible.Tree(this, accessibility));
        if ((mask & EXTENDED) != 0) {
            var bar = surface.queryCapability(TitlebarCapability.class);
            if (bar != null) {
                bar.setTitlebarMode(TitlebarMode.MERGED);
                bar.setHitTestHandler((x, y) -> {
                    if (client == null || client.getEventHandler() == null)
                        return NonClientHitRegion.CLIENT;
                    return switch (client.getEventHandler().pickHeaderArea(x, y)) {
                        case DRAGBAR -> NonClientHitRegion.DRAG_AREA;
                        case ICONIFY -> NonClientHitRegion.MINIMIZE_BUTTON;
                        case MAXIMIZE -> NonClientHitRegion.MAXIMIZE_BUTTON;
                        case CLOSE -> NonClientHitRegion.CLOSE_BUTTON;
                        case null, default -> NonClientHitRegion.CLIENT;
                    };
                });
                var controls = bar.captionControlsInset();
                var inset = new javafx.geometry.Dimension2D(controls.width(), controls.height());
                var empty = new javafx.geometry.Dimension2D(0, 0);
                var metrics = new HeaderButtonMetrics(controls.x() == 0 ? inset : empty,
                        controls.x() == 0 ? empty : inset, controls.height());
                headerButtonHeightProperty().subscribe(height -> headerButtonMetrics
                        .set(height.doubleValue() == 0 ? HeaderButtonMetrics.EMPTY : metrics));
            }
        }
        if ((mask & POPUP) != 0)
            _setFocusable(getNativeHandle(), false);
    }

    @Override
    protected long _createWindow(long owner, long screen, int mask) {
        surface = (mask & POPUP) != 0 && getOwner() instanceof PureGlassWindow parent
                ? new DesktopPopup(parent)
                : DesktopApplication.current().host().createWindow(new WindowDescriptor("", new Size(320, 240),
                        (mask & MAXIMIZABLE) != 0, (mask & (TITLED | EXTENDED)) != 0,
                        WindowInitialPlacement.CENTER_PRIMARY, (mask & TRANSPARENT) != 0));
        try {
            if (owner != 0)
                surface.setOwner(owner);
            handles = surface.queryCapability(NativeHandleCapability.class);
            placement = surface.queryCapability(WindowPlacementCapability.class);
            long id = handles == null ? 0 : handles.nativeWindowHandle();
            return id != 0 ? id : surface.surfaceID();
        } catch (Throwable failure) {
            surface.close();
            throw failure;
        }
    }

    public static String platformName() {
        return Application.GetApplication() instanceof DesktopApplication app ? app.host().name() : "headless";
    }

    public org.glavo.purefx.internal.glass.spi.nativeview.NativeViewHostCapability nativeViewHost() {
        Application.checkEventThread();
        return surface.queryCapability(org.glavo.purefx.internal.glass.spi.nativeview.NativeViewHostCapability.class);
    }

    public NativeHandleCapability snapshotSurface() {
        Application.checkEventThread();
        return closing || isClosed() || handles == null ? null : handles.snapshot();
    }

    /// Borrowed until the window closes. The display handle is the HINSTANCE, wl_display or XCB connection.
    public NativeHandleCapability nativeSurface() {
        Application.checkEventThread();
        if (closing || isClosed())
            throw new IllegalStateException("Window is closed");
        return handles;
    }

    @Override
    public long getNativeWindow() {
        if (surface instanceof DesktopPopup && handles != null) {
            Application.checkEventThread();
            return handles.nativeWindowHandle();
        }
        return super.getNativeWindow();
    }

    @Override
    protected boolean _close(long ptr) {
        if (closing)
            return true;
        closing = true;
        // A transient relationship alone does not destroy owned windows on every host.
        for (Window child : Window.getWindowsClone().reversed()) {
            if (child.getOwner() == this)
                child.close();
        }
        // Window.close has already disposed the view, so it cannot receive a focus event.
        var app = DesktopApplication.current();
        if (app.grabbed == this)
            app.grabbed = null;
        if (surface.lifecycleState() != SurfaceLifecycleState.CLOSED) {
            surface.setEventListener(null);
            surface.close();
        }
        notifyDestroy();
        return true;
    }

    @Override
    protected boolean _setView(long ptr, View view) {
        if (client != null)
            client.detach();
        client = (DesktopView) view;
        return true;
    }

    @Override
    protected void _updateViewSize(long ptr) {
        if (isVisible())
            updateGeometry(surface.metrics());
    }

    private Rect bounds(SurfaceMetrics metrics) {
        if (placement != null)
            return placement.screenBounds();
        return new Rect(getScreen().fromPlatformX(getX()), getScreen().fromPlatformY(getY()),
                metrics.logicalSize().width(), metrics.logicalSize().height());
    }

    private void updateGeometry(SurfaceMetrics metrics) {
        if (updating || closing || isClosed())
            return;
        updating = true;
        try {
            var frame = bounds(metrics);
            var screen = getScreen();
            float best = 0;
            for (var candidate : Screen.getScreens()) {
                float overlap = Math.max(0, Math.min(frame.maxX(), candidate.getX() + candidate.getWidth())
                        - Math.max(frame.x(), candidate.getX())) * Math.max(0,
                                Math.min(frame.maxY(), candidate.getY() + candidate.getHeight())
                                        - Math.max(frame.y(), candidate.getY()));
                if (overlap > best) {
                    screen = candidate;
                    best = overlap;
                }
            }
            if (screen != getScreen())
                setScreen(screen);
            float scale = metrics.scaleFactor();
            if (getPlatformScaleX() != scale)
                notifyScaleChanged(scale, scale, scale, scale);
            int x = screen.toPlatformX(frame.x()), y = screen.toPlatformY(frame.y());
            int w = Math.round(frame.width() * scale), h = Math.round(frame.height() * scale);
            left = surface.clientX();
            top = surface.clientY();
            if (x != getX() || y != getY())
                notifyMove(x, y);
            if (w > 0 && h > 0 && (w != getWidth() || h != getHeight())) {
                notifyResize(isMaximized() ? WindowEvent.MAXIMIZE : WindowEvent.RESIZE, w, h);
            }
            if (client != null)
                client.resize(metrics.physicalSize().width(), metrics.physicalSize().height());
        } finally {
            updating = false;
        }
    }

    int clientX() {
        return left;
    }

    int clientY() {
        return top;
    }

    // Glass stores window positions in screen pixels, but Quantum interprets
    // absolute input coordinates using the window scale, which can be fractional.
    int inputOriginX() {
        var screen = getScreen();
        return screen.getPlatformX() + Math.round((getX() - screen.getPlatformX())
                * (getPlatformScaleX() / screen.getPlatformScaleX())) + left;
    }

    int inputOriginY() {
        var screen = getScreen();
        return screen.getPlatformY() + Math.round((getY() - screen.getPlatformY())
                * (getPlatformScaleY() / screen.getPlatformScaleY())) + top;
    }

    @Override
    protected void _setBounds(long ptr, int x, int y, boolean xSet, boolean ySet, int w, int h,
            int cw, int ch, float xGravity, float yGravity) {
        var metrics = surface.metrics();
        var frame = bounds(metrics);
        float scale = getPlatformScaleX();
        float width = w > 0 ? w / scale
                : cw > 0 ? cw / scale + Math.max(0, frame.width() - metrics.logicalSize().width()) : frame.width();
        float height = h > 0 ? h / scale
                : ch > 0 ? ch / scale + Math.max(0, frame.height() - metrics.logicalSize().height()) : frame.height();
        // Invert Window.setBounds using the same scale it applied to the position.
        var screen = getScreen();
        float px = xSet ? screen.getX() + (x - screen.getPlatformX()) / scale
                : frame.x() - xGravity * (width - frame.width());
        float py = ySet ? screen.getY() + (y - screen.getPlatformY()) / getPlatformScaleY()
                : frame.y() - yGravity * (height - frame.height());
        int oldX = getX(), oldY = getY();
        if (placement != null && width > 0 && height > 0)
            placement.setScreenBounds(new Rect(px, py, width, height));
        var actual = surface.metrics();
        updateGeometry(actual);
        // Stage setters already published the requested position. Restore the
        // actual origin for popup anchors when a constrained window did not move.
        if (isVisible() && getX() == oldX && getY() == oldY
                && ((xSet && x != oldX) || (ySet && y != oldY)))
            notifyMove(oldX, oldY);
        // sizeToScene has already applied the preferred size to the scene.
        // A constrained window may keep its old extent and emit no resize event.
        if (client != null && isVisible() && metrics.physicalSize().equals(actual.physicalSize())
                && ((w <= 0 && cw > 0 && cw != client.getWidth())
                || (h <= 0 && ch > 0 && ch != client.getHeight())))
            client.reportSize();
    }

    @Override
    protected boolean _setVisible(long ptr, boolean visible) {
        surface.setVisible(visible);
        if (surface instanceof DesktopPopup) {
            handles = surface.queryCapability(NativeHandleCapability.class);
            if (visible)
                showCursor(DesktopApplication.current().cursorVisible);
        }
        if (visible)
            updateGeometry(surface.metrics());
        return visible;
    }

    @Override
    public void onLifecycleChanged(SurfaceLifecycleState state) {
        if (state == SurfaceLifecycleState.CLOSED && !closing && !isClosed()) {
            closing = true;
            if (client != null)
                client.detach();
            notifyDestroy();
        }
    }

    @Override
    public void onMoved() {
        updateGeometry(surface.metrics());
    }

    @Override
    public void onMetricsChanged(SurfaceMetrics metrics) {
        updateGeometry(metrics);
    }

    @Override
    public void onWindowStateChanged(boolean minimized, boolean maximized) {
        int type = minimized ? WindowEvent.MINIMIZE : maximized ? WindowEvent.MAXIMIZE : WindowEvent.RESTORE;
        if (minimized != isMinimized() || maximized != isMaximized())
            notifyResize(type, getWidth(), getHeight());
    }

    @Override
    public void onCloseRequested() {
        if (!closing)
            notifyClose();
    }

    @Override
    public void onFocusChanged(boolean focused) {
        if (!focused && isFocused() && DesktopApplication.current().grabbed == this)
            _ungrabFocus(0);
        if (focused && !isEnabled())
            notifyFocusDisabled();
        else if (focused != isFocused())
            notifyFocus(focused ? WindowEvent.FOCUS_GAINED : WindowEvent.FOCUS_LOST);
    }

    @Override
    public void onPaintRequested() {
        if (client != null)
            client.repaint();
    }

    @Override
    public void onPointerEvent(HostPointerEvent event) {
        if (client == null || !isEnabled())
            return;
        if (event.action() == HostPointerAction.DOWN) {
            var grabbed = DesktopApplication.current().grabbed;
            if (grabbed != null && grabbed != this && !isPopup())
                grabbed._ungrabFocus(0);
        }
        if (client != null)
            client.pointer(event);
    }

    @Override
    public void onKeyEvent(HostKeyEvent event) {
        if (client != null && isEnabled())
            client.key(event);
    }

    @Override
    protected boolean _minimize(long ptr, boolean value) {
        surface.setMinimized(value);
        return true;
    }

    @Override
    protected boolean _maximize(long ptr, boolean value, boolean wasMaximized) {
        surface.setMaximized(value);
        return true;
    }

    @Override
    protected boolean _setTitle(long ptr, String title) {
        surface.setTitle(title);
        return true;
    }

    @Override
    protected boolean _setResizable(long ptr, boolean value) {
        surface.setResizable(value);
        return true;
    }

    @Override
    protected boolean _setMinimumSize(long ptr, int w, int h) {
        surface.setSizeLimits(w, h, getMaximumWidth(), getMaximumHeight());
        return true;
    }

    @Override
    protected boolean _setMaximumSize(long ptr, int w, int h) {
        surface.setSizeLimits(getMinimumWidth(), getMinimumHeight(), w, h);
        return true;
    }

    @Override
    protected void _setEnabled(long ptr, boolean value) {
        surface.setEnabled(value);
    }

    @Override
    protected void _setFocusable(long ptr, boolean value) {
        focusable = value;
        surface.setFocusable(value);
    }

    @Override
    protected boolean _requestFocus(long ptr, int event) {
        if (closing || !isEnabled() || !focusable || event == WindowEvent.FOCUS_LOST)
            return false;
        surface.requestFocus();
        return true;
    }

    @Override
    protected boolean _grabFocus(long ptr) {
        var app = DesktopApplication.current();
        if (app.grabbed != null && app.grabbed != this)
            app.grabbed._ungrabFocus(0);
        app.grabbed = this;
        return true;
    }

    @Override
    protected void _ungrabFocus(long ptr) {
        var app = DesktopApplication.current();
        if (app.grabbed == this) {
            app.grabbed = null;
            notifyFocusUngrab();
        }
    }

    @Override
    protected void _toFront(long ptr) {
        if (!closing)
            surface.toFront();
    }

    @Override
    protected void _toBack(long ptr) {
        surface.toBack();
    }

    @Override
    protected void _setLevel(long ptr, int level) {
        surface.setAlwaysOnTop(level != Level.NORMAL);
        notifyLevelChanged(level);
    }

    @Override
    protected void _setAlpha(long ptr, float alpha) {
        surface.setAlpha(alpha);
    }

    @Override
    protected boolean _setMenubar(long ptr, long id) {
        return false;
    }

    @Override
    protected boolean _setBackground(long ptr, float r, float g, float b) {
        return false;
    }

    @Override
    protected void _setIcon(long ptr, Pixels pixels) {
        if (pixels == null) {
            surface.clearWindowIcon();
            return;
        }
        var rgba = DesktopClipboard.straightPixels(pixels, true);
        surface.setWindowIcon(new TrayIconImage(pixels.getWidth(), pixels.getHeight(), rgba));
    }

    @Override
    protected void _setCursor(long ptr, Cursor value) {
        imageCursor = value instanceof DesktopCursor image ? image : null;
        cursor = switch (value.getType()) {
            case CURSOR_NONE -> CursorShape.NONE;
            case CURSOR_TEXT -> CursorShape.TEXT;
            case CURSOR_POINTING_HAND -> CursorShape.POINTER;
            case CURSOR_CROSSHAIR -> CursorShape.CROSSHAIR;
            case CURSOR_OPEN_HAND -> CursorShape.GRAB;
            case CURSOR_CLOSED_HAND -> CursorShape.GRABBING;
            case CURSOR_WAIT -> CursorShape.WAIT;
            case CURSOR_MOVE -> CursorShape.MOVE;
            case CURSOR_RESIZE_LEFT, CURSOR_RESIZE_RIGHT, CURSOR_RESIZE_LEFTRIGHT -> CursorShape.RESIZE_EW;
            case CURSOR_RESIZE_UP, CURSOR_RESIZE_DOWN, CURSOR_RESIZE_UPDOWN -> CursorShape.RESIZE_NS;
            case CURSOR_RESIZE_NORTHEAST, CURSOR_RESIZE_SOUTHWEST -> CursorShape.RESIZE_NESW;
            case CURSOR_RESIZE_NORTHWEST, CURSOR_RESIZE_SOUTHEAST -> CursorShape.RESIZE_NWSE;
            default -> CursorShape.DEFAULT;
        };
        showCursor(DesktopApplication.current().cursorVisible);
    }

    void showCursor(boolean show) {
        var service = surface.queryCapability(CursorCapability.class);
        if (service == null)
            return;
        if (show && imageCursor != null)
            service.setCursor(imageCursor.image, imageCursor.x, imageCursor.y);
        else
            service.setCursor(show ? cursor : CursorShape.NONE);
    }

    @Override
    protected void _requestInput(long ptr, String text, int type, double width, double height,
            double xx, double xy, double xz, double xt, double yx, double yy, double yz, double yt,
            double zx, double zy, double zz, double zt) {
        if (client != null)
            client.input(true);
    }

    @Override
    protected void _releaseInput(long ptr) {
        if (client != null)
            client.input(false);
    }
}
