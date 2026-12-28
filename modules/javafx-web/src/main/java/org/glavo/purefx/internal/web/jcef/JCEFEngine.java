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

package org.glavo.purefx.internal.web.jcef;

import com.sun.javafx.tk.Toolkit;
import java.awt.Canvas;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.input.*;
import org.glavo.purefx.internal.web.*;

import static org.glavo.purefx.internal.web.jcef.CEF.*;

/// Windowless CEF with an explicit render handler. No native AWT peer is created.
final class JCEFEngine implements WebViewEngine {
    private static final Class<?>[] NONE = {};
    private static final String BROWSER = "browser.CefBrowser";
    private static final String ROUTER = "browser.CefMessageRouter";
    private static final String SHIM = """
            window.resizeTo = (w,h) => window.purefx.postMessage("resize", w + "," + h);
            window.purefx = {postMessage(channel,payload) {
                window.cefQuery({request:JSON.stringify({channel:String(channel),payload:String(payload)})});
            }};
            """;
    private static Object app;
    private final WebViewHostCallbacks host;
    private final Object client, router, browser;
    private final Component source = new Canvas();
    private final Map<String, CompletableFuture<String>> pending = new ConcurrentHashMap<>();
    private final Queue<Runnable> commands = new ArrayDeque<>();
    private volatile boolean closed;
    private boolean ready;
    private volatile boolean contextMenu = true;
    private boolean javaScript = true;
    private String userAgent;
    private Object devTools;
    private volatile int width = 800, height = 600;
    private volatile float scale = 1;
    private volatile Point origin = new Point();
    private String title = "";
    private boolean loading;
    private final CEFPixels pixels;

    private static Object application(WebViewConfig config) {
        if (app != null)
            return app;
        Object existing = call("CefApp", null, "getInstanceIfAny", NONE);
        if (existing != null)
            return app = existing;
        Object settings;
        String[] args;
        try {
            var api = JCEFEngine.class.getClassLoader().loadClass("com.jetbrains.cef.JCefAppConfig");
            var jbr = api.getMethod("getInstance").invoke(null);
            settings = api.getMethod("getCefSettings").invoke(jbr);
            args = (String[]) api.getMethod("getAppArgs").invoke(jbr);
        } catch (ClassNotFoundException standalone) {
            settings = create("CefSettings", NONE);
            args = new String[0];
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot configure JBR JCEF", e);
        }
        try {
            type("CefSettings").getField("windowless_rendering_enabled").setBoolean(settings, true);
            if (config.userAgent() != null)
                type("CefSettings").getField("user_agent").set(settings, config.userAgent());
            if (config.userDataDir() != null)
                type("CefSettings").getField("cache_path").set(settings,
                        config.userDataDir().toAbsolutePath().toString());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        call("CefApp", null, "startup", new Class<?>[] { String[].class }, (Object) args);
        app = call("CefApp", null, "getInstance", new Class<?>[] { String[].class, type("CefSettings") }, args,
                settings);
        Toolkit.getToolkit().addShutdownHook(() -> call("CefApp", app, "dispose", NONE));
        return app;
    }

    JCEFEngine(WebViewConfig config, WebViewHostCallbacks host) {
        this.host = host;
        userAgent = config.userAgent();
        pixels = new CEFPixels(host);
        client = call("CefApp", application(config), "createClient", NONE);
        try {
            for (String kind : List.of("LifeSpan", "Display", "Load", "JSDialog", "ContextMenu")) {
                String name = "Cef" + kind + "Handler";
                call("CefClient", client, "add" + kind + "Handler",
                        new Class<?>[] { type("handler." + name) }, handler(name, this::event));
            }
            router = call(ROUTER, null, "create", new Class<?>[] { type("handler.CefMessageRouterHandler") },
                    handler("CefMessageRouterHandler", this::event));
            call("CefClient", client, "addMessageRouter", new Class<?>[] { type(ROUTER) }, router);
            var rendering = create("browser.CefRendering$CefRenderingWithHandler",
                    new Class<?>[] { type("handler.CefRenderHandler"), Component.class },
                    handler("CefRenderHandler", this::event), source);
            browser = call("CefClient", client, "createBrowser",
                    new Class<?>[] { String.class, type("browser.CefRendering"), boolean.class },
                    "about:blank", rendering, config.transparentBackground());
            call(BROWSER, browser, "createImmediately", NONE);
        } catch (RuntimeException e) {
            call("CefClient", client, "dispose", NONE);
            throw e;
        }
    }

    private void fx(Runnable task) {
        Platform.runLater(() -> {
            if (!closed)
                task.run();
        });
    }

    private Object event(Object proxy, Method method, Object[] args) {
        try {
            switch (method.getName()) {
                case "getViewRect":
                    return new Rectangle(width, height);
                case "getScreenPoint": {
                    Point point = new Point((Point) args[1]);
                    point.translate(origin.x, origin.y);
                    return point;
                }
                case "getDeviceScaleFactor":
                    return (double) scale;
                case "getScreenInfo": {
                    var bounds = new Rectangle(width, height);
                    call("handler.CefScreenInfo", args[1], "Set", new Class<?>[] { double.class, int.class, int.class,
                        boolean.class, Rectangle.class, Rectangle.class }, (double) scale, 32, 8, false, bounds,
                            bounds);
                    return true;
                }
                case "onPopupShow":
                    pixels.show((boolean) args[1]);
                    break;
                case "onPopupSize":
                    pixels.popup((Rectangle) args[1], scale);
                    break;
                case "onPaint":
                    pixels.paint((boolean) args[1], (Rectangle[]) args[2], (ByteBuffer) args[3],
                            (int) args[4], (int) args[5]);
                    break;
                case "onAfterCreated":
                    fx(() -> {
                        ready = true;
                        while (!commands.isEmpty())
                            commands.remove().run();
                    });
                    break;
                case "onBeforePopup": {
                    String url = (String) args[2];
                    fx(() -> host.onPopupRequested(URI.create(url)));
                    return true;
                }
                case "onBeforeContextMenu": {
                    if (!contextMenu)
                        call("callback.CefMenuModel", args[3], "clear", NONE);
                    break;
                }
                case "onStatusMessage":
                    fx(() -> host.onMessageFromJs("status", (String) args[1]));
                    break;
                case "onTitleChange": {
                    title = Objects.toString(args[1], "");
                    if (!loading)
                        state(args[0], false);
                    break;
                }
                case "onLoadingStateChange":
                    state(args[0], (boolean) args[1]);
                    break;
                case "onLoadError": {
                    if (!args[2].toString().contains("ABORTED")
                            && (boolean) call("browser.CefFrame", args[1], "isMain", NONE)) {
                        fx(() -> host.onFailure(new IllegalStateException(args[2] + " " + args[3])));
                    }
                    break;
                }
                case "onJSDialog": {
                    fx(() -> {
                        String response = host.dialog(args[2].toString(), (String) args[3], (String) args[4]);
                        call("callback.CefJSDialogCallback", args[5], "Continue",
                                new Class<?>[] { boolean.class, String.class },
                                response != null, Objects.toString(response, ""));
                    });
                    return true;
                }
                case "onQuery": {
                    if (!(boolean) call("browser.CefFrame", args[1], "isMain", NONE))
                        return false;
                    var msg = WebViewBridgeScripts.decodeMessage((String) args[3]);
                    var script = pending.remove(msg.channel());
                    if (script != null)
                        script.complete(msg.payload());
                    else
                        fx(() -> host.onMessageFromJs(msg.channel(), msg.payload()));
                    call("callback.CefQueryCallback", args[5], "success", new Class<?>[] { String.class }, "");
                    return true;
                }
            }
        } catch (RuntimeException error) {
            fx(() -> host.onFailure(error));
        }
        return null;
    }

    private void state(Object sender, boolean busy) {
        String url = (String) call(BROWSER, sender, "getURL", NONE);
        if ("about:blank".equals(url) || url == null || url.isEmpty())
            return;
        loading = busy;
        var state = new WebViewState(url, title, busy, busy ? 0 : 1, false, false);
        fx(() -> {
            if (!busy && javaScript)
                execute(SHIM);
            host.onStateChanged(state);
        });
    }

    private void submit(Runnable task) {
        if (closed)
            return;
        if (ready)
            task.run();
        else
            commands.add(task);
    }

    private void execute(String script) {
        call(BROWSER, browser, "executeJavaScript", new Class<?>[] { String.class, String.class, int.class }, script,
                "", 0);
    }

    @Override
    public void loadUrl(String url) {
        submit(() -> call(BROWSER, browser, "loadURL", new Class<?>[] { String.class }, url));
    }

    @Override
    public void loadHtml(String html, String base) {
        loadUrl("data:text/html;charset=UTF-8;base64,"
                + Base64.getEncoder().encodeToString(html.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public void reload() {
        submit(() -> call(BROWSER, browser, "reload", NONE));
    }

    @Override
    public void stop() {
        submit(() -> call(BROWSER, browser, "stopLoad", NONE));
    }

    @Override
    public void goBack() {
        submit(() -> call(BROWSER, browser, "goBack", NONE));
    }

    @Override
    public void goForward() {
        submit(() -> call(BROWSER, browser, "goForward", NONE));
    }

    @Override
    public CompletableFuture<String> evaluateJs(String script) {
        String id = UUID.randomUUID().toString();
        var future = new CompletableFuture<String>();
        pending.put(id, future);
        future.orTimeout(10, TimeUnit.SECONDS).whenComplete((value, error) -> pending.remove(id));
        submit(() -> execute("window.cefQuery({request:JSON.stringify({channel:'" + id
                + "',payload:String(JSON.stringify((" + script + ")))})});"));
        return future;
    }

    @Override
    public void postMessage(String channel, String payload) {
        submit(() -> execute(WebViewBridgeScripts.dispatch(channel, payload)));
    }

    private void command(String method, String parameters) {
        if (devTools == null)
            devTools = call(BROWSER, browser, "getDevToolsClient", NONE);
        call("browser.CefDevToolsClient", devTools, "executeDevToolsMethod",
                new Class<?>[] { String.class, String.class }, method, parameters);
    }

    @Override
    public void configure(boolean js, String agent, boolean menu, double zoom) {
        contextMenu = menu;
        if (js != javaScript) {
            javaScript = js;
            submit(() -> command("Emulation.setScriptExecutionDisabled", "{\"value\":" + !js + "}"));
        }
        if (!Objects.equals(userAgent, agent)) {
            userAgent = agent;
            submit(() -> command("Emulation.setUserAgentOverride", "{\"userAgent\":"
                    + WebViewBridgeScripts.escapeJsString(Objects.toString(agent, "")) + "}"));
        }
        if (zoom > 0)
            submit(() -> call(BROWSER, browser, "setZoomLevel", new Class<?>[] { double.class },
                    Math.log(zoom) / Math.log(1.2)));
    }

    @Override
    public void setFocused(boolean value) {
        submit(() -> call(BROWSER, browser, "setFocus", new Class<?>[] { boolean.class }, value));
    }

    @Override
    public void resize(float w, float h, float scale) {
        width = Math.max(1, Math.round(w));
        height = Math.max(1, Math.round(h));
        this.scale = scale;
        source.setSize(width, height);
        submit(() -> call(BROWSER, browser, "wasResized", new Class<?>[] { int.class, int.class }, width, height));
    }

    @Override
    public void sync(javafx.scene.web.WebView view) {
        var point = view.localToScreen(0, 0);
        if (point != null)
            origin = new Point((int) point.getX(), (int) point.getY());
    }

    @Override
    public void input(Event event) {
        if (!ready)
            return;
        long time = System.currentTimeMillis();
        if (event instanceof MouseEvent e) {
            var kind = e.getEventType();
            int id = kind == MouseEvent.MOUSE_PRESSED ? 501
                    : kind == MouseEvent.MOUSE_RELEASED ? 502
                            : kind == MouseEvent.MOUSE_MOVED ? 503
                                    : kind == MouseEvent.MOUSE_ENTERED ? 504
                                            : kind == MouseEvent.MOUSE_EXITED ? 505
                                                    : kind == MouseEvent.MOUSE_DRAGGED ? 506 : 500;
            int buttons = (e.isPrimaryButtonDown() ? InputEvent.BUTTON1_DOWN_MASK : 0)
                    | (e.isMiddleButtonDown() ? InputEvent.BUTTON2_DOWN_MASK : 0)
                    | (e.isSecondaryButtonDown() ? InputEvent.BUTTON3_DOWN_MASK : 0);
            int button = switch (e.getButton()) {
                case PRIMARY -> 1;
                case MIDDLE -> 2;
                case SECONDARY -> 3;
                default -> 0;
            };
            var mouse = new java.awt.event.MouseEvent(source, id, time, buttons | modifiers(e.isShiftDown(),
                    e.isControlDown(), e.isAltDown(), e.isMetaDown()), (int) e.getX(), (int) e.getY(),
                    (int) e.getScreenX(), (int) e.getScreenY(), e.getClickCount(), e.isPopupTrigger(), button);
            call(BROWSER, browser, "sendMouseEvent", new Class<?>[] { java.awt.event.MouseEvent.class }, mouse);
        } else if (event instanceof ScrollEvent e) {
            double delta = e.getDeltaY() == 0 ? -e.getDeltaX() / 40 : -e.getDeltaY() / 40;
            var wheel = new MouseWheelEvent(source, 507, time, modifiers(e.isShiftDown() || e.getDeltaY() == 0,
                    e.isControlDown(), e.isAltDown(), e.isMetaDown()), (int) e.getX(), (int) e.getY(),
                    (int) e.getScreenX(), (int) e.getScreenY(), 0, false, 0, 3, (int) Math.signum(delta), delta);
            call(BROWSER, browser, "sendMouseWheelEvent", new Class<?>[] { MouseWheelEvent.class }, wheel);
        } else if (event instanceof KeyEvent e) {
            int id = e.getEventType() == KeyEvent.KEY_TYPED ? 400
                    : e.getEventType() == KeyEvent.KEY_PRESSED ? 401 : 402;
            var key = new java.awt.event.KeyEvent(source, id, time, modifiers(e.isShiftDown(), e.isControlDown(),
                    e.isAltDown(), e.isMetaDown()), id == 400 ? 0 : e.getCode().getCode(),
                    e.getCharacter().isEmpty() ? java.awt.event.KeyEvent.CHAR_UNDEFINED : e.getCharacter().charAt(0));
            call(BROWSER, browser, "sendKeyEvent", new Class<?>[] { java.awt.event.KeyEvent.class }, key);
        } else if (event instanceof InputMethodEvent e) {
            var range = type("misc.CefRange");
            var ints = new Class<?>[] { int.class, int.class };
            var replacement = create("misc.CefRange", ints, -1, -1);
            if (!e.getCommitted().isEmpty()) {
                call(BROWSER, browser, "ImeCommitText", new Class<?>[] { String.class, range, int.class },
                        e.getCommitted(), replacement, 0);
            }
            var text = new StringBuilder();
            e.getComposed().forEach(run -> text.append(run.getText()));
            int caret = Math.clamp(e.getCaretPosition(), 0, text.length());
            call(BROWSER, browser, "ImeSetComposition", new Class<?>[] { String.class, List.class, range, range },
                    text.toString(), List.of(), replacement, create("misc.CefRange", ints, caret, caret));
        }
        event.consume();
    }

    private static int modifiers(boolean shift, boolean ctrl, boolean alt, boolean meta) {
        return (shift ? InputEvent.SHIFT_DOWN_MASK : 0) | (ctrl ? InputEvent.CTRL_DOWN_MASK : 0)
                | (alt ? InputEvent.ALT_DOWN_MASK : 0) | (meta ? InputEvent.META_DOWN_MASK : 0);
    }

    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        pixels.close();
        commands.clear();
        pending.values().forEach(f -> f.cancel(false));
        if (devTools != null)
            call("browser.CefDevToolsClient", devTools, "close", NONE);
        call(BROWSER, browser, "close", new Class<?>[] { boolean.class }, true);
        call("CefClient", client, "dispose", NONE);
    }
}
