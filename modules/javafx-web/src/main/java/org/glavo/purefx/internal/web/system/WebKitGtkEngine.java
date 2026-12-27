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

import org.glavo.purefx.internal.web.*;
import org.glavo.purefx.internal.interop.NativeViewHost;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.web.system.WebViewSystemMetadata.*;

import java.util.concurrent.atomic.AtomicLong;

/// GTK3 popup reparented into the application's XCB child.
@SuppressWarnings("restricted")
public final class WebKitGtkEngine implements WebViewEngine {
    /// Libraries loaded only on the X11 path.
    private static SymbolLookup libraries;
    /// Process-local callback identifiers.
    private static final AtomicLong IDS = new AtomicLong();
    /// Live views, indexed by callback token.
    private static final Map<Long, WebKitGtkEngine> LIVE = new ConcurrentHashMap<>();
    /// Outstanding JavaScript operations.
    private static final Map<Long, CompletableFuture<String>> PENDING = new ConcurrentHashMap<>();
    /// Active view counts per event loop so multiple views share one GLib polling timer.
    private static final Map<java.util.concurrent.Executor, java.util.concurrent.atomic.AtomicInteger> POLL_COUNTS = new ConcurrentHashMap<>();
    /// Current view token.
    private final MemorySegment token = MemorySegment.ofAddress(IDS.incrementAndGet());
    /// Scripts belonging to this view.
    private final Set<Long> scripts = ConcurrentHashMap.newKeySet();
    /// Latest navigation loading flag used when title changes independently of load events.
    private volatile boolean loading;
    /// Native callback entry points live beyond asynchronous teardown.
    private static final class Hooks {
        /// Signal dispatch.
        static final MemorySegment MESSAGE = stub("vppp", MethodHandles.lookup().in(WebKitGtkEngine.class), "message", Arena.global());
        /// Load state.
        static final MemorySegment LOAD = stub("vpip", MethodHandles.lookup().in(WebKitGtkEngine.class), "load", Arena.global());
        /// Dynamic title notification.
        static final MemorySegment TITLE = stub("vppp", MethodHandles.lookup().in(WebKitGtkEngine.class), "titleChanged", Arena.global());
        /// Scheme dispatch.
        static final MemorySegment RESOURCE = stub("vpp", MethodHandles.lookup().in(WebKitGtkEngine.class), "resource", Arena.global());
        /// Script completion.
        static final MemorySegment RESULT = stub("vppp", MethodHandles.lookup().in(WebKitGtkEngine.class), "result", Arena.global());
        /// Popup navigation policy.
        static final MemorySegment CREATE = stub("pppp", MethodHandles.lookup().in(WebKitGtkEngine.class), "create", Arena.global());
    }
    /// Application preferences.
    private final WebViewConfig config;
    /// Browser callbacks.
    private final WebViewHostCallbacks host;
    /// UI event loop.
    private final java.util.concurrent.Executor loop;
    /// Native resources.
    private MemorySegment window = NULL, web = NULL, context = NULL;
    /// Child slot.
    private NativeViewHost slot;
    /// GLib scheduling lifetime.
    private volatile boolean closed;
    /// GTK startup runs once on the UI thread.
    private static boolean initialized;

    /// Captures the owner's event loop.
    public WebKitGtkEngine(WebViewConfig config, WebViewHostCallbacks host, java.util.concurrent.Executor loop) {
        this.config = config;
        this.host = host;
        this.loop = loop;
    }

    /// Probes only the native X11 stack, without starting GTK.
    public static synchronized boolean available() {
        if (libraries != null) return true;
        try {
            SymbolLookup lookup = name -> Optional.empty();
            for (String name : List.of("libwebkit2gtk-4.1.so.0", "libgtk-3.so.0", "libgdk-3.so.0",
                    "libglib-2.0.so.0", "libX11.so.6"))
                lookup = lookup.or(SymbolLookup.libraryLookup(name, Arena.global()));
            if (lookup.find("webkit_web_view_evaluate_javascript").isEmpty()) return false;
            libraries = lookup;
            return true;
        } catch (IllegalArgumentException | UnsatisfiedLinkError unavailable) { return false; }
    }
    /// Resolves a GTK function.
    private static MemorySegment fn(String name) { return symbol(Objects.requireNonNull(libraries), name); }
    /// Reads an object property.
    private static MemorySegment ptr(String name, MemorySegment obj) { return (MemorySegment)call("pp", fn(name), obj); }
    /// Calls a void object method.
    private static void invoke(String name, MemorySegment obj) { call("vp", fn(name), obj); }
    /// Connects a signal to this view.
    private void connect(Arena arena, MemorySegment obj, String name, MemorySegment callback) {
        call("lpppppi", fn("g_signal_connect_data"), obj, arena.allocateFrom(name), callback, token, NULL, 0);
    }
    /// Creates an isolated context and reparents its realized window.
    @Override public void attach(NativeViewHost value) {
        var handle = value;
        if (closed || slot != null)
            throw new IllegalStateException("Expected an XCB child");
        slot = value;
        LIVE.put(token.address(), this);
        try (var a = Arena.ofConfined()) {
            if (!initialized) {
                call("vp", fn("gdk_set_allowed_backends"), a.allocateFrom("x11"));
                if ((int)call("ipp", fn("gtk_init_check"), NULL, NULL) == 0)
                    throw new IllegalStateException("Cannot initialize GTK");
                initialized = true;
            }
            context = (MemorySegment)call("p", fn(config.incognito() ? "webkit_web_context_new_ephemeral" : "webkit_web_context_new"));
            var schemes = new HashSet<>(host.registeredSchemes());
            schemes.add("purefx");
            for (var scheme : schemes)
                call("vppppp", fn("webkit_web_context_register_uri_scheme"), context, a.allocateFrom(scheme),
                        Hooks.RESOURCE, token, NULL);
            window = (MemorySegment)call("pi", fn("gtk_window_new"), 1);
            web = ptr("webkit_web_view_new_with_context", context);
            var settings = ptr("webkit_web_view_get_settings", web);
            call("vpi", fn("webkit_settings_set_enable_developer_extras"), settings, config.devToolsEnabled() ? 1 : 0);
            if (config.userAgent() != null) call("vpp", fn("webkit_settings_set_user_agent"), settings, a.allocateFrom(config.userAgent()));
            if (config.transparentBackground()) call("vpp", fn("webkit_web_view_set_background_color"), web, a.allocate(32, 8));
            var manager = ptr("webkit_web_view_get_user_content_manager", web);
            connect(a, manager, "script-message-received::purefx", Hooks.MESSAGE);
            connect(a, web, "load-changed", Hooks.LOAD);
            connect(a, web, "notify::title", Hooks.TITLE);
            connect(a, web, "create", Hooks.CREATE);
            call("ipp", fn("webkit_user_content_manager_register_script_message_handler"), manager, a.allocateFrom("purefx"));
            var script = (MemorySegment)call("ppiipp", fn("webkit_user_script_new"),
                    a.allocateFrom(WebViewBridgeScripts.WEBKITGTK_SHIM), 1, 0, NULL, NULL);
            call("vpp", fn("webkit_user_content_manager_add_script"), manager, script);
            invoke("webkit_user_script_unref", script);
            call("vpp", fn("gtk_container_add"), window, web);
            invoke("gtk_widget_realize", window);
            var gdk = ptr("gtk_widget_get_window", window);
            var display = ptr("gdk_x11_display_get_xdisplay", ptr("gdk_window_get_display", gdk));
            long xid = (long)call("lp", fn("gdk_x11_window_get_xid"), gdk);
            call("ipllii", fn("XReparentWindow"), display, xid, handle.nativeHandle(), 0, 0);
            invoke("gtk_widget_show_all", window);
            if (POLL_COUNTS.computeIfAbsent(loop, key -> new java.util.concurrent.atomic.AtomicInteger())
                    .getAndIncrement() == 0) {
                schedule(loop);
            }
        } catch (RuntimeException | Error failure) { close(); throw failure; }
    }

    /// At most one shared polling turn per active host event loop.
    private static void schedule(java.util.concurrent.Executor targetLoop) {
        CompletableFuture.delayedExecutor(16, TimeUnit.MILLISECONDS).execute(() -> {
            var count = POLL_COUNTS.get(targetLoop);
            if (count == null || count.get() <= 0) return;
            targetLoop.execute(() -> {
                var active = POLL_COUNTS.get(targetLoop);
                if (active == null || active.get() <= 0) return;
                for (int i = 0; i < 64; i++) {
                    var still = POLL_COUNTS.get(targetLoop);
                    if (still == null || still.get() <= 0) return;
                    if (WebViewSystemMetadata.iteration(fn("g_main_context_iteration"), NULL, 0) == 0) break;
                }
                schedule(targetLoop);
            });
        });
    }
    /// Delivers a JavaScript string from WebKit.
    private static void message(MemorySegment manager, MemorySegment data, MemorySegment id) {
        try {
            var owner = LIVE.get(id.address());
            if (owner == null || owner.closed || data.address() == 0) return;
            var js = ptr("webkit_javascript_result_get_js_value", data);
            if (js.address() == 0) return;
            var text = ptr("jsc_value_to_string", js);
            if (text.address() == 0) return;
            try {
                var msg = WebViewBridgeScripts.decodeMessage(utf8(text));
                owner.host.onMessageFromJs(msg.channel(), msg.payload());
            } finally { invoke("g_free", text); }
        } catch (Throwable ignored) { }
    }
    /// Suppresses unmanaged popups and forwards their target URI to the host callback.
    private static MemorySegment create(MemorySegment view, MemorySegment action, MemorySegment id) {
        try {
            var owner = LIVE.get(id.address());
            if (owner != null && !owner.closed && action.address() != 0) {
                var req = ptr("webkit_navigation_action_get_request", action);
                if (req.address() != 0) {
                    var raw = utf8(ptr("webkit_uri_request_get_uri", req));
                    if (!raw.isEmpty()) owner.host.onPopupRequested(URI.create(raw));
                }
            }
        } catch (Throwable ignored) { }
        return NULL;
    }
    /// Publishes navigation state.
    private static void load(MemorySegment view, int event, MemorySegment id) {
        try {
            var owner = LIVE.get(id.address());
            if (owner == null || owner.closed || view.address() == 0) return;
            boolean busy = event != 3;
            owner.loading = busy;
            owner.host.onStateChanged(new WebViewState(utf8(ptr("webkit_web_view_get_uri", view)),
                    utf8(ptr("webkit_web_view_get_title", view)), busy, busy ? 0 : 1,
                    (int)call("ip", fn("webkit_web_view_can_go_back"), view) != 0,
                    (int)call("ip", fn("webkit_web_view_can_go_forward"), view) != 0));
        } catch (Throwable ignored) { }
    }
    /// Publishes dynamic title updates triggered via {@code notify::title}.
    private static void titleChanged(MemorySegment view, MemorySegment pspec, MemorySegment id) {
        try {
            var owner = LIVE.get(id.address());
            if (owner == null || owner.closed || view.address() == 0) return;
            boolean busy = owner.loading;
            owner.host.onStateChanged(new WebViewState(utf8(ptr("webkit_web_view_get_uri", view)),
                    utf8(ptr("webkit_web_view_get_title", view)), busy, busy ? 0 : 1,
                    (int)call("ip", fn("webkit_web_view_can_go_back"), view) != 0,
                    (int)call("ip", fn("webkit_web_view_can_go_forward"), view) != 0));
        } catch (Throwable ignored) { }
    }
    /// Responds with a GLib-owned copy of application bytes and preserves HTTP status when supported.
    private static void resource(MemorySegment request, MemorySegment id) {
        try (var a = Arena.ofConfined()) {
            var owner = LIVE.get(id.address());
            if (owner == null || owner.closed || request.address() == 0) return;
            WebResourceResponse response;
            try {
                var resolved = owner.host.resolveScheme(new WebResourceRequest(
                        URI.create(utf8(ptr("webkit_uri_scheme_request_get_uri", request)))));
                response = resolved != null ? resolved : new WebResourceResponse(404, "text/plain", new byte[0]);
            } catch (RuntimeException failure) {
                response = new WebResourceResponse(500, "text/plain", new byte[0]);
            }
            var data = response.body();
            var bytes = (MemorySegment)call("ppl", fn("g_bytes_new"), data.length == 0 ? NULL :
                    a.allocateFrom(JAVA_BYTE, data), (long)data.length);
            var stream = ptr("g_memory_input_stream_new_from_bytes", bytes);
            invoke("g_bytes_unref", bytes);
            try {
                var lib = Objects.requireNonNull(libraries);
                var respNew = lib.find("webkit_uri_scheme_response_new");
                var finishWithResp = lib.find("webkit_uri_scheme_request_finish_with_response");
                var setStatus = lib.find("webkit_uri_scheme_response_set_status");
                var setContentType = lib.find("webkit_uri_scheme_response_set_content_type");
                if (respNew.isPresent() && finishWithResp.isPresent() && setStatus.isPresent() && setContentType.isPresent()) {
                    var resp = (MemorySegment)call("ppl", respNew.get(), stream, (long)data.length);
                    try {
                        call("vpip", setStatus.get(), resp, response.status(),
                                a.allocateFrom(response.status() == 200 ? "OK" : "Response"));
                        call("vpp", setContentType.get(), resp, a.allocateFrom(response.mimeType()));
                        call("vppp", finishWithResp.get(), request, resp, NULL);
                    } finally { invoke("g_object_unref", resp); }
                } else {
                    call("vpplp", fn("webkit_uri_scheme_request_finish"), request, stream, (long)data.length,
                            a.allocateFrom(response.mimeType()));
                }
            } finally { invoke("g_object_unref", stream); }
        } catch (Throwable ignored) { }
    }
    /// Serializes JSC results as JSON.
    private static void result(MemorySegment view, MemorySegment data, MemorySegment id) {
        CompletableFuture<String> future = null;
        try {
            future = PENDING.remove(id.address());
            if (future == null) return;
            for (var owner : LIVE.values()) owner.scripts.remove(id.address());
            var value = (MemorySegment)call("pppp", fn("webkit_web_view_evaluate_javascript_finish"), view, data, NULL);
            if (value.address() == 0) { future.completeExceptionally(new IllegalStateException("Script failed")); return; }
            try {
                var json = (MemorySegment)call("ppi", fn("jsc_value_to_json"), value, 0);
                if (json.address() == 0) future.complete("null");
                else try { future.complete(utf8(json)); } finally { invoke("g_free", json); }
            } finally { invoke("g_object_unref", value); }
        } catch (Throwable failure) {
            if (future != null) future.completeExceptionally(failure);
        }
    }
    /// Loads a URL.
    @Override public void loadUrl(String url) {
        if (closed || web.address() == 0) return;
        try (var a = Arena.ofConfined()) { call("vpp", fn("webkit_web_view_load_uri"), web, a.allocateFrom(url)); }
    }
    /// Loads an inline document.
    @Override public void loadHtml(String html, String base) {
        if (closed || web.address() == 0) return;
        try (var a = Arena.ofConfined()) {
            call("vppp", fn("webkit_web_view_load_html"), web, a.allocateFrom(html), base == null ? NULL : a.allocateFrom(base));
        }
    }
    /// Reloads the current page.
    @Override public void configure(boolean js, String agent, boolean menu, double zoom) {
        if (closed || web.address() == 0) return;
        var settings = ptr("webkit_web_view_get_settings", web);
        call("vpi", fn("webkit_settings_set_enable_javascript"), settings, js ? 1 : 0);
        if (zoom > 0) call("vpd", fn("webkit_web_view_set_zoom_level"), web, zoom);
        try (var a = Arena.ofConfined()) {
            call("vpp", fn("webkit_settings_set_user_agent"), settings, agent == null ? NULL : a.allocateFrom(agent));
        }
    }

    @Override public void reload() { if (!closed && web.address() != 0) invoke("webkit_web_view_reload", web); }
    /// Cancels navigation.
    @Override public void stop() { if (!closed && web.address() != 0) invoke("webkit_web_view_stop_loading", web); }
    /// Navigates back.
    @Override public void goBack() { if (!closed && web.address() != 0) invoke("webkit_web_view_go_back", web); }
    /// Navigates forward.
    @Override public void goForward() { if (!closed && web.address() != 0) invoke("webkit_web_view_go_forward", web); }
    /// Executes asynchronously on the GTK context.
    @Override public CompletableFuture<String> evaluateJs(String script) {
        if (closed || web.address() == 0) return CompletableFuture.failedFuture(new IllegalStateException("WebView closed"));
        var future = new CompletableFuture<String>();
        long id = IDS.incrementAndGet();
        scripts.add(id);
        PENDING.put(id, future);
        try (var a = Arena.ofConfined()) {
            call("vpplppppp", fn("webkit_web_view_evaluate_javascript"), web, a.allocateFrom(script), -1L,
                    NULL, NULL, NULL, Hooks.RESULT, MemorySegment.ofAddress(id));
        }
        return future;
    }
    /// Delivers a page message.
    @Override public void postMessage(String channel, String payload) { evaluateJs(WebViewBridgeScripts.dispatch(channel, payload)); }
    /// Requests keyboard focus.
    @Override public void setFocused(boolean value) {
        if (closed || web.address() == 0) return;
        if (value) invoke("gtk_widget_grab_focus", web);
    }
    /// Resizes in GTK logical units.
    @Override public void resize(float w, float h, float scale) {
        if (closed || window.address() == 0) return;
        int factor = Math.max(1, (int)call("ip", fn("gtk_widget_get_scale_factor"), window));
        call("vpii", fn("gtk_window_resize"), window, Math.max(1, Math.round(w*scale/factor)), Math.max(1, Math.round(h*scale/factor)));
    }
    /// Stops scheduling turns and retires pending completions.
    @Override public void close() {
        if (closed) return;
        closed = true;
        LIVE.remove(token.address());
        var count = POLL_COUNTS.get(loop);
        if (count != null && count.decrementAndGet() <= 0) {
            POLL_COUNTS.remove(loop, count);
        }
        slot = null;
        for (long id : scripts) {
            var future = PENDING.remove(id);
            if (future != null) future.cancel(false);
        }
        scripts.clear();
        if (window.address() != 0) {
            invoke("gtk_widget_destroy", window);
            window = NULL;
            web = NULL;
        }
        if (context.address() != 0) {
            invoke("g_object_unref", context);
            context = NULL;
        }
    }
}
