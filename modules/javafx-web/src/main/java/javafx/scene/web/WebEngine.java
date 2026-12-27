/*
 * Copyright (c) 2011, 2024, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package javafx.scene.web;

import com.sun.javafx.tk.Toolkit;
import java.io.File;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Objects;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Worker;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Rectangle2D;
import javafx.print.PrinterJob;
import javafx.util.Callback;
import netscape.javascript.JSException;
import org.glavo.purefx.internal.web.*;
import org.glavo.purefx.internal.interop.NativeViewHost;
import org.w3c.dom.Document;

import static org.glavo.purefx.internal.web.WebViewBridgeScripts.escapeJsString;

/// Controls a browser on the JavaFX application thread. Native child engines need
/// a visible WebView before navigation can begin. A live DOM is unavailable.
public final class WebEngine {
    private final PureWebEngineProvider provider;
    private final WebView view;
    private final WebHistory history = new WebHistory(this);
    private final LoadWorker worker = new LoadWorker();
    private final ReadOnlyObjectWrapper<Document> document = new ReadOnlyObjectWrapper<>(this, "document");
    private final ReadOnlyStringWrapper location = new ReadOnlyStringWrapper(this, "location", "");
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title");
    private final ScriptBridge scripts = new ScriptBridge();
    private WebViewEngine browser;
    private NativeViewHost slot;
    private Page page;
    private WebHistory.Entry target;
    private boolean pending;
    private boolean started;
    private long generation;
    private float width, height, scale;

    record Page(String url, String html) {}

    public WebEngine() { this((WebView) null); }

    public WebEngine(String url) {
        this();
        if (url != null) load(url);
    }

    WebEngine(WebView view) {
        checkThread();
        this.view = view;
        provider = PureWebEngineProvider.select();
        javaScriptEnabled.addListener(obs -> applySettings());
        userAgent.addListener(obs -> applySettings());
        userStyleSheetLocation.addListener(obs -> applySettings());
    }

    static void checkThread() { Toolkit.getToolkit().checkFxUserThread(); }

    public final Worker<Void> getLoadWorker() { return worker; }
    /// Returns null. Multiprocess browsers do not expose a live Java DOM.
    public final Document getDocument() { return null; }
    public final ReadOnlyObjectProperty<Document> documentProperty() { return document.getReadOnlyProperty(); }
    public final String getLocation() { return location.get(); }
    public final ReadOnlyStringProperty locationProperty() { return location.getReadOnlyProperty(); }
    public final String getTitle() { return title.get(); }
    public final ReadOnlyStringProperty titleProperty() { return title.getReadOnlyProperty(); }
    public WebHistory getHistory() { return history; }

    private final BooleanProperty javaScriptEnabled = new SimpleBooleanProperty(this, "javaScriptEnabled", true);
    public final boolean isJavaScriptEnabled() { return javaScriptEnabled.get(); }
    public final void setJavaScriptEnabled(boolean value) { javaScriptEnabled.set(value); }
    public final BooleanProperty javaScriptEnabledProperty() { return javaScriptEnabled; }

    private final StringProperty userStyleSheetLocation = new SimpleStringProperty(this, "userStyleSheetLocation", null);
    public final String getUserStyleSheetLocation() { return userStyleSheetLocation.get(); }
    public final void setUserStyleSheetLocation(String value) { userStyleSheetLocation.set(value); }
    public final StringProperty userStyleSheetLocationProperty() { return userStyleSheetLocation; }

    private final StringProperty userAgent = new SimpleStringProperty(this, "userAgent", null);
    public final String getUserAgent() { return userAgent.get(); }
    public final void setUserAgent(String value) { userAgent.set(value); }
    public final StringProperty userAgentProperty() { return userAgent; }

    private final ObjectProperty<File> userDataDirectory = new SimpleObjectProperty<>(this, "userDataDirectory", null);
    public final File getUserDataDirectory() { return userDataDirectory.get(); }
    public final void setUserDataDirectory(File value) { userDataDirectory.set(value); }
    public final ObjectProperty<File> userDataDirectoryProperty() { return userDataDirectory; }

    private final ObjectProperty<EventHandler<WebEvent<String>>> onAlert
            = new SimpleObjectProperty<>(this, "onAlert");

    public final EventHandler<WebEvent<String>> getOnAlert() { return onAlert.get(); }

    public final void setOnAlert(EventHandler<WebEvent<String>> handler) { onAlert.set(handler); }

    /**
     * JavaScript {@code alert} handler property. This handler is invoked
     * when a script running on the Web page calls the {@code alert} function.
     * @return the onAlert property
     */
    public final ObjectProperty<EventHandler<WebEvent<String>>> onAlertProperty() { return onAlert; }


    private final ObjectProperty<EventHandler<WebEvent<String>>> onStatusChanged
            = new SimpleObjectProperty<>(this, "onStatusChanged");

    public final EventHandler<WebEvent<String>> getOnStatusChanged() { return onStatusChanged.get(); }

    public final void setOnStatusChanged(EventHandler<WebEvent<String>> handler) { onStatusChanged.set(handler); }

    /**
     * JavaScript status handler property. This handler is invoked when
     * a script running on the Web page sets {@code window.status} property.
     * @return the onStatusChanged property
     */
    public final ObjectProperty<EventHandler<WebEvent<String>>> onStatusChangedProperty() { return onStatusChanged; }


    private final ObjectProperty<EventHandler<WebEvent<Rectangle2D>>> onResized
            = new SimpleObjectProperty<>(this, "onResized");

    public final EventHandler<WebEvent<Rectangle2D>> getOnResized() { return onResized.get(); }

    public final void setOnResized(EventHandler<WebEvent<Rectangle2D>> handler) { onResized.set(handler); }

    /**
     * JavaScript window resize handler property. This handler is invoked
     * when a script running on the Web page moves or resizes the
     * {@code window} object.
     * @return the onResized property
     */
    public final ObjectProperty<EventHandler<WebEvent<Rectangle2D>>> onResizedProperty() { return onResized; }


    private final ObjectProperty<EventHandler<WebEvent<Boolean>>> onVisibilityChanged
            = new SimpleObjectProperty<>(this, "onVisibilityChanged");

    public final EventHandler<WebEvent<Boolean>> getOnVisibilityChanged() { return onVisibilityChanged.get(); }

    public final void setOnVisibilityChanged(EventHandler<WebEvent<Boolean>> handler) { onVisibilityChanged.set(handler); }

    /**
     * JavaScript window visibility handler property. This handler is invoked
     * when a script running on the Web page changes visibility of the
     * {@code window} object.
     * @return the onVisibilityChanged property
     */
    public final ObjectProperty<EventHandler<WebEvent<Boolean>>> onVisibilityChangedProperty() { return onVisibilityChanged; }


    private final ObjectProperty<Callback<PopupFeatures, WebEngine>> createPopupHandler
            = new SimpleObjectProperty<>(this, "createPopupHandler",
            p -> WebEngine.this);

    public final Callback<PopupFeatures, WebEngine> getCreatePopupHandler() { return createPopupHandler.get(); }

    public final void setCreatePopupHandler(Callback<PopupFeatures, WebEngine> handler) { createPopupHandler.set(handler); }

    /**
     * JavaScript popup handler property. This handler is invoked when a script
     * running on the Web page requests a popup to be created.
     * <p>To satisfy this request a handler may create a new {@code WebEngine},
     * attach a visibility handler and optionally a resize handler, and return
     * the newly created engine. To block the popup, a handler should return
     * {@code null}.
     * <p>By default, a popup handler is installed that opens popups in this
     * {@code WebEngine}.
     *
     * @return the createPopupHandler property
     *
     * @see PopupFeatures
     */
    public final ObjectProperty<Callback<PopupFeatures, WebEngine>> createPopupHandlerProperty() { return createPopupHandler; }


    private final ObjectProperty<Callback<String, Boolean>> confirmHandler
            = new SimpleObjectProperty<>(this, "confirmHandler");

    public final Callback<String, Boolean> getConfirmHandler() { return confirmHandler.get(); }

    public final void setConfirmHandler(Callback<String, Boolean> handler) { confirmHandler.set(handler); }

    /**
     * JavaScript {@code confirm} handler property. This handler is invoked
     * when a script running on the Web page calls the {@code confirm} function.
     * <p>An implementation may display a dialog box with Yes and No options,
     * and return the user's choice.
     *
     * @return the confirmHandler property
     */
    public final ObjectProperty<Callback<String, Boolean>> confirmHandlerProperty() { return confirmHandler; }


    private final ObjectProperty<Callback<PromptData, String>> promptHandler
            = new SimpleObjectProperty<>(this, "promptHandler");

    public final Callback<PromptData, String> getPromptHandler() { return promptHandler.get(); }

    public final void setPromptHandler(Callback<PromptData, String> handler) { promptHandler.set(handler); }

    /**
     * JavaScript {@code prompt} handler property. This handler is invoked
     * when a script running on the Web page calls the {@code prompt} function.
     * <p>An implementation may display a dialog box with an text field,
     * and return the user's input.
     *
     * @return the promptHandler property
     * @see PromptData
     */
    public final ObjectProperty<Callback<PromptData, String>> promptHandlerProperty() { return promptHandler; }

    /**
     * The event handler called when an error occurs.
     *
     * @defaultValue {@code null}
     * @since JavaFX 8.0
     */
    private final ObjectProperty<EventHandler<WebErrorEvent>> onError =
            new SimpleObjectProperty<>(this, "onError");

    public final EventHandler<WebErrorEvent> getOnError() {
        return onError.get();
    }

    public final void setOnError(EventHandler<WebErrorEvent> handler) {
        onError.set(handler);
    }

    public final ObjectProperty<EventHandler<WebErrorEvent>> onErrorProperty() {
        return onError;
    }


    public void load(String url) {
        navigate(new Page(url == null || url.isEmpty() ? "about:blank" : url, null), null);
    }

    public void loadContent(String content) { loadContent(content, "text/html"); }

    public void loadContent(String content, String contentType) {
        Objects.requireNonNull(content);
        if ("text/html".equalsIgnoreCase(contentType)) {
            navigate(new Page("", content), null);
        } else {
            load("data:" + contentType + ";base64," + Base64.getEncoder().encodeToString(
                    content.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }
    }

    public void reload() {
        checkThread();
        if (page != null) navigate(page, history.current());
    }

    void navigate(Page next, WebHistory.Entry entry) {
        checkThread();
        worker.cancel();
        generation++;
        page = next;
        target = entry;
        pending = true;
        started = false;
        scripts.reset();
        location.set(next.url());
        title.set(null);
        worker.begin();
        if (view == null || browser != null || !provider.needsWindow()) start();
    }

    private void start() {
        try {
            ensureBrowser();
            if (!pending) return;
            if (!worker.isRunning()) worker.begin();
            pending = false;
            if (page.html() != null) browser.loadHtml(page.html(), null);
            else browser.loadUrl(page.url());
        } catch (RuntimeException | LinkageError error) {
            fail(error);
        }
    }

    private void ensureBrowser() {
        if (browser != null) return;
        if (provider.needsWindow() && (view == null || view.getScene() == null
                || view.getScene().getWindow() == null || !view.getScene().getWindow().isShowing())) {
            throw new JSException("This backend needs a visible WebView");
        }
        File directory = getUserDataDirectory();
        var config = new WebViewConfig(directory == null ? null : directory.toPath(), getUserAgent(),
                view != null && (view.getPageFill() == null || !view.getPageFill().isOpaque()), false, false);
        var host = new Host();
        browser = provider.create(config, host);
        host.owner = browser;
        try {
            if (provider.nativeChild()) {
                slot = new NativeViewHost(view, provider.id(), config.transparentBackground());
                browser.attach(slot);
            } else {
                browser.attach(view);
            }
            configure();
        } catch (RuntimeException | Error e) {
            browser.close();
            closeSlot();
            browser = null;
            throw e;
        }
    }

    void sync(float outputScale) {
        if (worker.getState() == Worker.State.FAILED && !pending) return;
        if (browser == null || pending) start();
        if (browser == null) return;
        if (width != view.getWidth() || height != view.getHeight() || scale != outputScale) {
            width = (float) view.getWidth();
            height = (float) view.getHeight();
            scale = outputScale;
            browser.resize(width, height, scale);
        }
        if (slot != null) slot.sync(view);
        browser.sync(view);
    }

    private void closeSlot() {
        if (slot != null) slot.close();
        slot = null;
    }

    void detach() {
        if (browser == null) return;
        WebViewEngine old = browser;
        browser = null;
        width = height = scale = 0;
        generation++;
        scripts.reset();
        view.showShared(false);
        try { old.close(); } finally { closeSlot(); }
        if (page != null && !pending) {
            pending = true;
            target = history.current();
        }
    }

    void input(Event event) { if (browser != null) browser.input(event); }
    void focus(boolean focused) { if (browser != null) browser.setFocused(focused); }

    private void configure() {
        browser.configure(isJavaScriptEnabled(), getUserAgent(), view == null || view.isContextMenuEnabled(),
                view == null ? 1 : view.getZoom());
    }

    void applySettings() {
        checkThread();
        if (browser == null) return;
        configure();
        if (isJavaScriptEnabled()) injectStyles();
    }

    private void injectStyles() {
        String css = "";
        String source = getUserStyleSheetLocation();
        if (source != null) {
            try {
                if (source.startsWith("data:text/css;base64,")) {
                    css = new String(Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1)),
                            java.nio.charset.StandardCharsets.UTF_8);
                } else if (source.startsWith("file:") || source.startsWith("jar:file:") || source.startsWith("jrt:")) {
                    try (var in = URI.create(source).toURL().openStream()) {
                        css = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    }
                }
            } catch (Exception e) {
                report(e);
            }
        }
        browser.evaluateJs("""
                (() => {
                    const root = document.documentElement;
                    if (!root) return;
                    let style = document.getElementById('__purefx_style');
                    if (!style) {
                        style = document.createElement('style');
                        style.id = '__purefx_style';
                        root.appendChild(style);
                    }
                    style.textContent = %s;
                    document.oncontextmenu = %s ? null : () => false;
                })()
                """.formatted(escapeJsString("html {font-size:" + (view == null ? 100 : view.getFontScale() * 100)
                        + "%;}\n" + css), view == null || view.isContextMenuEnabled()));
    }

    /// Evaluates a script with a bounded nested event loop. Reentrant calls from
    /// script callbacks are rejected. Only explicit Consumer callbacks can cross into Java.
    public Object executeScript(String script) {
        checkThread();
        if (!isJavaScriptEnabled()) return null;
        ensureBrowser();
        return scripts.evaluate(browser, script);
    }

    public void print(PrinterJob job) {
        checkThread();
        if (view == null || provider.nativeChild()) {
            throw new UnsupportedOperationException("Printing requires an offscreen WebView");
        }
        job.printPage(view);
    }

    private void report(Throwable error) {
        if (getOnError() != null) getOnError().handle(new WebErrorEvent(this, WebErrorEvent.ANY,
                error.getMessage(), error));
    }

    private void fail(Throwable error) {
        pending = false;
        worker.exception.set(error);
        worker.message.set(error.getMessage());
        worker.updateState(Worker.State.FAILED);
        report(error);
    }

    private void changed(WebViewState state) {
        if (worker.getState() == Worker.State.CANCELLED) return;
        if (state.loading()) {
            if (!worker.isRunning()) {
                target = null;
                page = new Page(state.url(), null);
                scripts.reset();
                worker.begin();
            }
            started = true;
            worker.updateProgress(state.progress());
        }
        if (page == null || worker.getState() == Worker.State.CANCELLED) return;
        if (page.html() == null && !state.url().isEmpty() && !"about:blank".equals(state.url())) {
            location.set(state.url());
            page = new Page(state.url(), null);
        }
        title.set(state.title());
        if (!state.loading() && worker.isRunning()) {
            if (!started && state.progress() < 1) return;
            if (isJavaScriptEnabled()) injectStyles();
            history.commit(page, target, getTitle());
            worker.updateProgress(1);
            worker.updateState(Worker.State.SUCCEEDED);
        } else if (!worker.isRunning()) {
            history.updateTitle(getTitle());
        }
    }

    private final class Host implements WebViewHostCallbacks {
        WebViewEngine owner;

        private void dispatch(Runnable action) {
            long ticket = generation;
            Platform.runLater(() -> {
                if (owner == browser && generation == ticket) action.run();
            });
        }

        @Override public void onStateChanged(WebViewState state) { dispatch(() -> changed(state)); }
        @Override public void onFailure(Throwable e) { dispatch(() -> fail(e)); }

        @Override public void onTexture(int w, int h, java.util.function.LongSupplier handle,
                                        java.util.function.Supplier<ByteBuffer> pixels, Runnable release) {
            if (view == null || browser != owner) {
                release.run();
                return;
            }
            view.showShared(true);
            view.shared.submit(w, h, handle, pixels, release);
        }

        @Override public void onFrame(int w, int h, ByteBuffer pixels, Rectangle2D dirty) {
            if (view != null && browser == owner) view.paint(w, h, pixels, dirty);
        }

        @Override public String dialog(String kind, String message, String defaultValue) {
            String[] result = {null};
            scripts.callback(() -> {
                if (kind.contains("PROMPT")) {
                    if (getPromptHandler() != null) result[0] = getPromptHandler().call(new PromptData(message, defaultValue));
                } else if (kind.contains("CONFIRM")) {
                    if (getConfirmHandler() != null && Boolean.TRUE.equals(getConfirmHandler().call(message))) result[0] = "";
                } else {
                    if (getOnAlert() != null) getOnAlert().handle(new WebEvent<>(WebEngine.this, WebEvent.ALERT, message));
                    result[0] = "";
                }
            });
            return result[0];
        }

        @Override public void onPopupRequested(URI uri) {
            dispatch(() -> {
                if (getCreatePopupHandler() == null) return;
                var popup = getCreatePopupHandler().call(new PopupFeatures(true, true, true, true));
                if (popup != null) popup.load(uri.toString());
            });
        }

        @Override public void onMessageFromJs(String channel, String payload) {
            dispatch(() -> scripts.callback(() -> {
                switch (channel) {
                    case "alert" -> {
                        if (getOnAlert() != null) getOnAlert().handle(new WebEvent<>(WebEngine.this, WebEvent.ALERT, payload));
                    }
                    case "status" -> {
                        if (getOnStatusChanged() != null) getOnStatusChanged().handle(
                                new WebEvent<>(WebEngine.this, WebEvent.STATUS_CHANGED, payload));
                    }
                    case "resize" -> {
                        String[] dimensions = payload.split(",");
                        if (getOnResized() != null && dimensions.length == 2) {
                            try {
                                getOnResized().handle(new WebEvent<>(WebEngine.this, WebEvent.RESIZED,
                                        new Rectangle2D(0, 0, Double.parseDouble(dimensions[0]), Double.parseDouble(dimensions[1]))));
                            } catch (IllegalArgumentException ignored) {}
                        }
                    }
                    default -> scripts.message(channel, payload);
                }
            }));
        }
    }

    private final class LoadWorker implements Worker<Void> {

        private final ReadOnlyObjectWrapper<State> state = new ReadOnlyObjectWrapper<>(this, "state", State.READY);
        @Override public final State getState() { checkThread(); return state.get(); }
        @Override public final ReadOnlyObjectProperty<State> stateProperty() { checkThread(); return state.getReadOnlyProperty(); }
        private void updateState(State value) {
            checkThread();
            running.set(value == State.SCHEDULED || value == State.RUNNING);
            this.state.set(value);
        }

        private final ReadOnlyObjectWrapper<Void> value = new ReadOnlyObjectWrapper<>(this, "value", null);
        @Override public final Void getValue() { checkThread(); return value.get(); }
        @Override public final ReadOnlyObjectProperty<Void> valueProperty() { checkThread(); return value.getReadOnlyProperty(); }

        private final ReadOnlyObjectWrapper<Throwable> exception = new ReadOnlyObjectWrapper<>(this, "exception");
        @Override public final Throwable getException() { checkThread(); return exception.get(); }
        @Override public final ReadOnlyObjectProperty<Throwable> exceptionProperty() { checkThread(); return exception.getReadOnlyProperty(); }

        private final ReadOnlyDoubleWrapper workDone = new ReadOnlyDoubleWrapper(this, "workDone", -1);
        @Override public final double getWorkDone() { checkThread(); return workDone.get(); }
        @Override public final ReadOnlyDoubleProperty workDoneProperty() { checkThread(); return workDone.getReadOnlyProperty(); }

        private final ReadOnlyDoubleWrapper totalWorkToBeDone = new ReadOnlyDoubleWrapper(this, "totalWork", -1);
        @Override public final double getTotalWork() { checkThread(); return totalWorkToBeDone.get(); }
        @Override public final ReadOnlyDoubleProperty totalWorkProperty() { checkThread(); return totalWorkToBeDone.getReadOnlyProperty(); }

        private final ReadOnlyDoubleWrapper progress = new ReadOnlyDoubleWrapper(this, "progress", -1);
        @Override public final double getProgress() { checkThread(); return progress.get(); }
        @Override public final ReadOnlyDoubleProperty progressProperty() { checkThread(); return progress.getReadOnlyProperty(); }
        private void updateProgress(double p) {
            totalWorkToBeDone.set(100.0);
            workDone.set(p * 100.0);
            progress.set(p);
        }

        private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(this, "running", false);
        @Override public final boolean isRunning() { checkThread(); return running.get(); }
        @Override public final ReadOnlyBooleanProperty runningProperty() { checkThread(); return running.getReadOnlyProperty(); }

        private final ReadOnlyStringWrapper message = new ReadOnlyStringWrapper(this, "message", "");
        @Override public final String getMessage() { return message.get(); }
        @Override public final ReadOnlyStringProperty messageProperty() { return message.getReadOnlyProperty(); }

        private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title", "WebEngine Loader");
        @Override public final String getTitle() { return title.get(); }
        @Override public final ReadOnlyStringProperty titleProperty() { return title.getReadOnlyProperty(); }

        void begin() {
            exception.set(null);
            message.set("");
            updateProgress(0);
            updateState(State.SCHEDULED);
            if (isRunning()) updateState(State.RUNNING);
        }

        @Override public boolean cancel() {
            checkThread();
            if (!isRunning()) return false;
            generation++;
            pending = false;
            updateState(State.CANCELLED);
            if (browser != null) browser.stop();
            return true;
        }
    }
}
