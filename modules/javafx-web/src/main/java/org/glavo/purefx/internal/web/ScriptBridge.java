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

package org.glavo.purefx.internal.web;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import netscape.javascript.JSException;
import netscape.javascript.JSObject;

import static org.glavo.purefx.internal.web.WebViewBridgeScripts.escapeJsString;

/// Page-scoped handles. No reflection or arbitrary Java method dispatch.
public final class ScriptBridge {
    private static final ThreadLocal<Boolean> IN_CALLBACK = ThreadLocal.withInitial(() -> false);
    private final Map<String, Consumer<String>> callbacks = new HashMap<>();
    private int generation;
    private boolean waiting;

    public void reset() {
        callbacks.clear();
        generation++;
    }

    public void callback(Runnable action) {
        boolean previous = IN_CALLBACK.get();
        IN_CALLBACK.set(true);
        try {
            action.run();
        } finally {
            IN_CALLBACK.set(previous);
        }
    }

    public void message(String channel, String payload) {
        var receiver = callbacks.get(channel);
        if (receiver != null)
            receiver.accept(payload);
    }

    public Object evaluate(WebViewEngine engine, String script) {
        if (waiting || IN_CALLBACK.get())
            throw new JSException("Reentrant script execution");
        String program = """
                (() => {
                    try {
                        const v = (0,eval)(%s);
                        if (v === null) return 'n';
                        switch (typeof v) {
                            case 'undefined': return 'u';
                            case 'string': return 's' + v;
                            case 'number': return 'd' + v;
                            case 'boolean': return 'b' + v;
                            default: return 'o' + ((window.__purefxObjects ||= []).push(v) - 1);
                        }
                    } catch (e) { return 'e' + String(e); }
                })()
                """.formatted(escapeJsString(script));
        int ticket = generation;
        waiting = true;
        try {
            var future = engine.evaluateJs(program).orTimeout(
                    Math.max(1L, Long.getLong("purefx.web.scriptTimeoutMillis", 5000L)), TimeUnit.MILLISECONDS);
            if (!future.isDone()) {
                if (!Platform.canStartNestedEventLoop())
                    throw new JSException("Cannot block during layout or animation");
                var key = new Object();
                future.whenComplete((value, error) -> Platform.runLater(() -> Platform.exitNestedEventLoop(key, null)));
                Platform.enterNestedEventLoop(key);
            }
            if (generation != ticket)
                throw new JSException("Page changed during script execution");
            String result = WebViewBridgeScripts.unquote(future.join());
            if (result.isEmpty() || result.equals("null"))
                throw new JSException("Script returned no result");
            String value = result.substring(1);
            return switch (result.charAt(0)) {
                case 'n' -> null;
                case 'u' -> "undefined";
                case 's' -> value;
                case 'b' -> Boolean.valueOf(value);
                case 'd' -> number(value);
                case 'o' -> new Handle(engine, Integer.parseInt(value));
                default -> throw new JSException(value);
            };
        } catch (CompletionException e) {
            throw new JSException(e.getCause());
        } finally {
            waiting = false;
        }
    }

    private static Number number(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException ignored) {
            return Double.valueOf(value);
        }
    }

    private final class Handle extends JSObject {
        private final int page = generation;
        private final WebViewEngine engine;
        private final String reference;

        Handle(WebViewEngine engine, int index) {
            this.engine = engine;
            reference = "window.__purefxObjects[" + index + "]";
        }

        private Object run(String expression) {
            if (page != generation || !Platform.isFxApplicationThread())
                throw new JSException("Invalid script context");
            return evaluate(engine, expression);
        }

        @SuppressWarnings("unchecked")
        private String encode(Object value) {
            if (value == null)
                return "null";
            if (value instanceof String s)
                return escapeJsString(s);
            if (value instanceof Boolean b)
                return b.toString();
            if (value instanceof Number n)
                return Double.toString(n.doubleValue());
            if (value instanceof Handle h && h.engine == engine && h.page == page)
                return h.reference;
            if (value instanceof Consumer<?> c) {
                String id = UUID.randomUUID().toString();
                callbacks.put(id, (Consumer<String>) c);
                return "(payload => window.purefx.postMessage('" + id + "',String(payload)))";
            }
            throw new JSException("Only primitives, page handles and Consumer<String> are supported");
        }

        private String member(String name) {
            return reference + "[" + escapeJsString(name) + "]";
        }

        @Override
        public Object call(String name, Object... args) {
            return run(member(name) + Stream.of(args).map(this::encode).collect(Collectors.joining(",", "(", ")")));
        }

        @Override
        public Object eval(String script) {
            return run("(function(){return eval(" + escapeJsString(script) + ")}).call(" + reference + ")");
        }

        @Override
        public Object getMember(String name) {
            return run(member(name));
        }

        @Override
        public void setMember(String name, Object value) {
            run("void (" + member(name) + "=" + encode(value) + ")");
        }

        @Override
        public void removeMember(String name) {
            run("delete " + member(name));
        }

        @Override
        public Object getSlot(int index) {
            return getMember(Integer.toString(index));
        }

        @Override
        public void setSlot(int index, Object value) {
            setMember(Integer.toString(index), value);
        }
    }
}
