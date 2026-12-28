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

import java.util.*;

/// Shared document-start bridge with a two-string JSON wire format.
public final class WebViewBridgeScripts {
    /// Edge transport.
    public static final String WEBVIEW2_SHIM = shim("window.chrome.webview") + """
            if (window === window.top) window.chrome.webview.addEventListener('message', event => {
                const message = JSON.parse(event.data);
                window.__purefxDispatch(message.channel, message.payload);
            });
            """;
    /// Cocoa transport.
    public static final String WKWEBVIEW_SHIM = shim("window.webkit.messageHandlers.purefx");

    /// ES5 bridge for WebKit releases predating arrow functions and shorthand properties.
    public static final String LEGACY_WKWEBVIEW_SHIM = """
            (function () {
                if (window !== window.top) return;
                window.purefx = {postMessage: function (channel, payload) {
                    window.webkit.messageHandlers.purefx.postMessage(JSON.stringify({channel:String(channel), payload:String(payload)}));
                }};
                window.__purefxDispatch = function (channel, payload) {
                    var event = document.createEvent('CustomEvent');
                    event.initCustomEvent('purefx:message', false, false, {channel:channel, payload:payload});
                    return window.dispatchEvent(event);
                };
            })();
            """;
    /// GTK uses WebKit's message handler convention.
    public static final String WEBKITGTK_SHIM = WKWEBVIEW_SHIM;

    /// No instances.
    private WebViewBridgeScripts() {}

    /// Installs only in the main document.
    private static String shim(String target) {
        return """
                (() => {
                    if (window !== window.top) return;
                    window.purefx = {postMessage(channel, payload) {
                        %s.postMessage(JSON.stringify({channel:String(channel), payload:String(payload)}));
                    }};
                    window.resizeTo = (width, height) => window.purefx.postMessage('resize', width + ',' + height);
                    Object.defineProperty(window, 'status', {
                        configurable: true,
                        get() { return this.__purefxStatus || ''; },
                        set(value) { this.__purefxStatus = String(value); window.purefx.postMessage('status', value); }
                    });
                    window.__purefxDispatch = (channel, payload) =>
                        window.dispatchEvent(new CustomEvent('purefx:message', {detail:{channel, payload}}));
                })();
                """.formatted(target);
    }

    /// Quotes JSON and JavaScript literals including inline script delimiters.
    public static String escapeJsString(String text) {
        var out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\')
                out.append('\\').append(c);
            else if (c < 32 || c == '<' || c == 0x2028 || c == 0x2029 || Character.isSurrogate(c))
                out.append("\\u").append(HexFormat.of().toHexDigits(c));
            else
                out.append(c);
        }
        return out.append('"').toString();
    }

    /// Encodes a single message.
    public static String encodeMessage(String channel, String payload) {
        return "{\"channel\":" + escapeJsString(channel) + ",\"payload\":" + escapeJsString(payload) + "}";
    }

    /// Invokes the document bridge with data-only arguments.
    public static String dispatch(String channel, String payload) {
        return "window.__purefxDispatch(" + escapeJsString(channel) + "," + escapeJsString(payload) + ")";
    }

    /// Decoded application message.
    public record Message(String channel, String payload) {}

    /// Rejects malformed, duplicate or trailing fields.
    public static Message decodeMessage(String json) {
        var parser = new Parser(json);
        parser.expect('{');
        var fields = new HashMap<String, String>();
        for (int i = 0; i < 2; i++) {
            if (i != 0)
                parser.expect(',');
            String name = parser.string();
            parser.expect(':');
            fields.put(name, parser.string());
        }
        parser.expect('}');
        if (!json.substring(parser.index).isBlank() || !fields.keySet().equals(Set.of("channel", "payload")))
            throw new IllegalArgumentException("Invalid message fields");
        return new Message(fields.get("channel"), fields.get("payload"));
    }

    /// Bounded flat JSON reader.
    public static String unquote(String result) {
        return result.startsWith("\"") ? new Parser(result).string() : result;
    }

    private static final class Parser {
        /// Source text.
        private final String text;

        /// Next character.
        private int index;

        /// Starts at the opening brace.
        Parser(String text) {
            this.text = text;
        }

        /// Rejects truncated escapes.
        char next() {
            if (index >= text.length())
                throw new IllegalArgumentException("Truncated message");
            return text.charAt(index++);
        }

        /// Consumes a structural character.
        void expect(char c) {
            char value;
            do {
                value = next();
            } while (" \n\r\t".indexOf(value) >= 0);
            if (value != c)
                throw new IllegalArgumentException("Invalid message");
        }

        /// Reads one quoted string.
        String string() {
            expect('"');
            var out = new StringBuilder();
            for (char c = next(); c != '"'; c = next()) {
                if (c < 32)
                    throw new IllegalArgumentException("Control character");
                if (c == '\\') {
                    char escape = next();
                    if (escape == 'u') {
                        int code = 0;
                        for (int i = 0; i < 4; i++)
                            code = code * 16 + HexFormat.fromHexDigit(next());
                        c = (char) code;
                    } else {
                        int pos = "\"\\/bfnrt".indexOf(escape);
                        if (pos < 0)
                            throw new IllegalArgumentException("Invalid escape");
                        c = "\"\\/\b\f\n\r\t".charAt(pos);
                    }
                }
                out.append(c);
            }
            return out.toString();
        }
    }

    /// Single validated response header.
    public static String headers(WebResourceResponse response) {
        if (response.mimeType().chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException("Invalid MIME type");
        return "Content-Type: " + response.mimeType() + "\r\n";
    }
}
