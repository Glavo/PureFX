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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.ime.*;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusConnection;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusMessage;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.*;

/// One focus context on the session bus. Unhandled keys return to the Glass queue.
public final class XCBInputMethod implements IMEInputCapability, AutoCloseable {
    private static final String FCITX = "org.freedesktop.portal.Fcitx";
    private static final String IBUS = "org.freedesktop.portal.IBus";
    private static final String IBUS_CONTEXT = "org.freedesktop.IBus.InputContext";
    private static final String FCITX_CONTEXT = "org.fcitx.Fcitx.InputContext1";
    private final DBusConnection bus;
    private final Executor executor;
    private final UnaryOperator<Rect> screen;
    private String peer, path;
    private Runnable unsubscribe;
    private Consumer<IMEEvent> listener;
    private boolean fcitx, composing, closed, active, opening;
    private IMEAnchor anchor;

    public XCBInputMethod(DBusConnection bus, Executor executor, UnaryOperator<Rect> screen) {
        this.bus = bus;
        this.executor = executor;
        this.screen = screen;
    }

    private String iface() {
        return fcitx ? FCITX_CONTEXT : IBUS_CONTEXT;
    }

    private CompletableFuture<DBusMessage> request(String member, DBusValue... args) {
        return bus.call(peer, path, iface(), member, args).orTimeout(3, TimeUnit.SECONDS);
    }

    private void open(boolean preferFcitx, boolean retry) {
        opening = true;
        fcitx = preferFcitx;
        var context = fcitx
                ? bus.call(FCITX, "/org/freedesktop/portal/inputmethod", "org.fcitx.Fcitx.InputMethod1",
                        "CreateInputContext", array("(ss)", List.of(struct(s("program"), s("PureFX")),
                                struct(s("display"), s("x11:" + System.getenv().getOrDefault("DISPLAY", ""))))))
                : bus.call(IBUS, "/org/freedesktop/IBus", "org.freedesktop.IBus.Portal",
                        "CreateInputContext", s("PureFX"));
        context.orTimeout(3, TimeUnit.SECONDS).whenCompleteAsync((reply, error) -> {
            opening = false;
            if (error != null || reply.type() != 2 || reply.body().isEmpty()
                    || !reply.body().getFirst().signature().equals("o")) {
                if (retry && active && !closed)
                    open(!preferFcitx, false);
                return;
            }
            peer = reply.sender();
            path = reply.body().getFirst().text();
            if (closed) {
                destroy();
                return;
            }
            var rule = "type='signal',sender='" + peer + "',path='" + path + "',interface='" + iface() + "'";
            bus.addSignalListener(rule, signal -> executor.execute(() -> signal(signal)))
                    .thenAcceptAsync(remove -> {
                        if (closed) {
                            remove.run();
                            return;
                        }
                        unsubscribe = remove;
                        if (fcitx)
                            request("SetCapability", t(2 | 16));
                        else
                            request("SetCapabilities", u(1 | 8));
                        if (active)
                            focus();
                    }, executor);
        }, executor);
    }

    private void focus() {
        request("FocusIn");
        if (anchor != null)
            updateAnchor(anchor);
    }

    @Override
    public void setActive(boolean enabled, IMEInputMode mode) {
        boolean next = enabled && mode != IMEInputMode.PASSWORD;
        if (next == active || closed)
            return;
        active = next;
        if (active) {
            if (unsubscribe != null)
                focus();
            else if (!opening && peer == null)
                open(!System.getenv().getOrDefault("XMODIFIERS", "").contains("ibus"), true);
        } else {
            if (unsubscribe != null)
                request("FocusOut");
            cancelComposition();
            anchor = null;
        }
    }

    @Override
    public void updateAnchor(IMEAnchor anchor) {
        this.anchor = anchor;
        if (!active || unsubscribe == null)
            return;
        var r = screen.apply(anchor.caretLogical());
        request(fcitx ? "SetCursorRect" : "SetCursorLocation", i(Math.round(r.x())), i(Math.round(r.y())),
                i(Math.max(1, Math.round(r.width()))), i(Math.max(1, Math.round(r.height()))));
    }

    public void filter(int key, int code, int state, boolean release, int time, Runnable unhandled) {
        if (!active || unsubscribe == null || bus.disconnected().isDone()) {
            unhandled.run();
            return;
        }
        var reply = fcitx
                ? request("ProcessKeyEvent", u(key), u(code), u(state), b(release), u(time))
                : request("ProcessKeyEvent", u(key), u(code - 8), u(release ? state | (1 << 30) : state));
        reply.whenCompleteAsync((result, error) -> {
            if (!closed && active && (error != null || result.type() != 2 || result.body().isEmpty()
                    || !result.body().getFirst().equals(b(true))))
                unhandled.run();
        }, executor);
    }

    private void signal(DBusMessage message) {
        if (!active || closed || !message.sender().equals(peer) || !message.path().equals(path)
                || !message.iface().equals(iface()))
            return;
        var body = message.body();
        switch (message.member()) {
            case "CommitString", "CommitText" -> {
                if (body.isEmpty())
                    return;
                String text = fcitx ? body.getFirst().text() : ibusText(body.getFirst());
                composing = false;
                emit(IMEEventKind.COMMIT, text, text.length());
            }
            case "UpdateFormattedPreedit" -> {
                if (body.size() != 2 || !body.getFirst().signature().equals("a(si)"))
                    return;
                var builder = new StringBuilder();
                for (var run : body.getFirst().items())
                    builder.append(run.items().getFirst().text());
                String text = builder.toString();
                int cursor = body.get(1).number().intValue();
                int pos = 0;
                while (pos < text.length() && cursor > 0) {
                    int cp = text.codePointAt(pos);
                    cursor -= cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
                    if (cursor >= 0)
                        pos += Character.charCount(cp);
                }
                preedit(text, pos);
            }
            case "UpdatePreeditText", "UpdatePreeditTextWithMode" -> {
                if (body.size() < 3)
                    return;
                String text = body.get(2).bool() ? ibusText(body.getFirst()) : "";
                int count = Math.clamp(body.get(1).number().intValue(), 0, text.codePointCount(0, text.length()));
                preedit(text, text.offsetByCodePoints(0, count));
            }
            case "HidePreeditText" -> preedit("", 0);
        }
    }

    private static String ibusText(DBusValue wrapped) {
        var values = wrapped.unwrap().items();
        return values.size() > 2 && values.get(2).signature().equals("s") ? values.get(2).text() : "";
    }

    private void preedit(String text, int caret) {
        if (!composing && !text.isEmpty())
            emit(IMEEventKind.START_COMPOSITION, "", 0);
        if (composing && text.isEmpty())
            emit(IMEEventKind.CANCEL, "", 0);
        composing = !text.isEmpty();
        if (composing)
            emit(IMEEventKind.UPDATE_PREEDIT, text, caret);
    }

    private void emit(IMEEventKind kind, String text, int caret) {
        if (listener != null)
            listener.accept(new IMEEvent(kind, text, -1, -1, List.of(), caret, caret));
    }

    @Override
    public void cancelComposition() {
        if (unsubscribe != null)
            request("Reset");
        preedit("", 0);
    }

    @Override
    public void setListener(Consumer<IMEEvent> listener) {
        this.listener = listener;
    }

    private void destroy() {
        if (fcitx)
            request("DestroyIC");
        else
            bus.call(peer, path, "org.freedesktop.IBus.Service", "Destroy");
    }

    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        if (unsubscribe != null)
            unsubscribe.run();
        if (peer != null)
            destroy();
    }
}
