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

package test.org.glavo.purefx.glass.xdg;

import org.glavo.purefx.internal.glass.spi.ime.IMEEvent;
import org.glavo.purefx.internal.glass.spi.ime.IMEEventKind;
import org.glavo.purefx.internal.glass.spi.ime.IMEInputMode;
import org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBInputMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
final class XCBInputMethodTest {
    @Test
    void fcitx() throws Exception {
        exercise(true);
    }

    @Test
    void ibus() throws Exception {
        exercise(false);
    }

    private void exercise(boolean fcitx) throws Exception {
        try (var bus = new MockBus();
                var connection = bus.connect();
                var ime = new XCBInputMethod(connection, Runnable::run, r -> r)) {
            var events = new LinkedBlockingQueue<IMEEvent>();
            ime.setListener(events::add);
            ime.setActive(true, IMEInputMode.TEXT);
            var create = bus.take();
            if (create.destination().endsWith("Fcitx") != fcitx) {
                bus.error(create, "org.freedesktop.DBus.Error.ServiceUnknown");
                create = bus.take();
            }
            assertEquals("CreateInputContext", create.member());
            assertEquals(fcitx, create.destination().endsWith("Fcitx"));
            String path = "/context_1";
            bus.reply(create, o(path));
            var capability = bus.take();
            assertEquals(fcitx ? "SetCapability" : "SetCapabilities", capability.member());
            bus.reply(capability);
            var focus = bus.take();
            assertEquals("FocusIn", focus.member());
            bus.reply(focus);
            var fallback = new LinkedBlockingQueue<Boolean>();
            ime.filter(97, 38, 0, false, 0, () -> fallback.add(true));
            var key = bus.take();
            assertEquals("ProcessKeyEvent", key.member());
            assertEquals(fcitx ? u(38) : u(30), key.body().get(1));
            String text = "\ud83d\ude00ab";
            var wrapped = v(struct(s("IBusText"), array("{sv}", List.of()), s(text)));
            if (fcitx) {
                bus.signal(path, key.iface(), "UpdateFormattedPreedit", array("(si)", List.of(struct(s(text), i(0)))),
                        i(4));
            } else {
                bus.signal(path, key.iface(), "UpdatePreeditText", wrapped, u(1), b(true));
            }
            bus.reply(key, b(true));
            assertEquals(IMEEventKind.START_COMPOSITION, events.take().kind());
            var preedit = events.take();
            assertEquals(IMEEventKind.UPDATE_PREEDIT, preedit.kind());
            assertEquals(2, preedit.selectionStartUTF16());
            bus.signal(path, key.iface(), fcitx ? "CommitString" : "CommitText", fcitx ? s(text) : wrapped);
            assertEquals(text, events.take().text());
            ime.filter(97, 38, 0, true, 0, () -> fallback.add(false));
            bus.reply(bus.take(), b(false));
            assertEquals(Boolean.FALSE, fallback.poll(5, TimeUnit.SECONDS));
        }
    }
}
