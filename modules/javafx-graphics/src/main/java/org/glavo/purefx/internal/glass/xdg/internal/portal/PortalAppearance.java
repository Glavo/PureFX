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

package org.glavo.purefx.internal.glass.xdg.internal.portal;

import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusConnection;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusMessage;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue;
import org.glavo.purefx.internal.glass.spi.host.ColorScheme;
import org.glavo.purefx.internal.glass.spi.host.SystemAppearance;
import org.glavo.purefx.internal.glass.spi.host.SystemAppearanceCapability;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.s;
import static org.glavo.purefx.internal.glass.xdg.internal.portal.PortalFileDialog.DESKTOP;
import static org.glavo.purefx.internal.glass.xdg.internal.portal.PortalFileDialog.SERVICE;

/// Live desktop preferences delivered on the owning event loop.
@NotNullByDefault
public final class PortalAppearance implements SystemAppearanceCapability {
    /// Portal settings API.
    private static final String SETTINGS = "org.freedesktop.portal.Settings";

    /// Standardized appearance keys.
    private static final String APPEARANCE = "org.freedesktop.appearance";

    /// Optional animation preference.
    private static final String GNOME = "org.gnome.desktop.interface";

    /// Serializes preference updates with other host events.
    private final Executor executor;

    /// Most recent platform snapshot.
    private volatile SystemAppearance current = SystemAppearance.DEFAULT;

    /// Optional listener on the platform thread.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Unique owner of the settings service.
    private volatile @Nullable String sender;

    /// Subscribes before resolving the portal owner and reading the initial preferences.
    public PortalAppearance(@Nullable DBusConnection bus, Executor executor) {
        this.executor = executor;
        if (bus == null)
            return;
        String ownerRule = "type='signal',sender='org.freedesktop.DBus',interface='org.freedesktop.DBus',"
                + "member='NameOwnerChanged',arg0='" + SERVICE + "'";
        bus.addSignalListener(ownerRule, this::ownerChanged);
        String rule = "type='signal',sender='" + SERVICE + "',interface='" + SETTINGS + "',member='SettingChanged'";
        bus.addSignalListener(rule, this::changed).whenComplete((_, _) -> {
            bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus",
                    "GetNameOwner", s(SERVICE)).thenAccept(reply -> {
                        if (reply.type() == 2 && !reply.body().isEmpty()
                                && reply.body().getFirst().signature().equals("s")) {
                            sender = reply.body().getFirst().text();
                        }
                    });
            read(bus, APPEARANCE, "color-scheme", "ReadOne");
            read(bus, APPEARANCE, "accent-color", "ReadOne");
            read(bus, APPEARANCE, "contrast", "ReadOne");
            read(bus, GNOME, "enable-animations", "ReadOne");
        });
    }

    /// Tracks portal desktop service restarts so SettingChanged remains bound across unique-name changes.
    private void ownerChanged(DBusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals("org.freedesktop.DBus") && signal.member().equals("NameOwnerChanged")
                && body.size() == 3 && SERVICE.equals(body.get(0).text()) && body.get(2).signature().equals("s")) {
            String nextOwner = body.get(2).text();
            sender = nextOwner.isEmpty() ? null : nextOwner;
        }
    }

    /// Legacy Read wraps its result in an extra variant.
    private void read(DBusConnection bus, String group, String key, String method) {
        bus.call(SERVICE, DESKTOP, SETTINGS, method, s(group), s(key)).thenAccept(reply -> {
            if (method.equals("ReadOne") && reply.errorName().equals("org.freedesktop.DBus.Error.UnknownMethod")) {
                read(bus, group, key, "Read");
            } else if (reply.type() == 2 && reply.body().size() == 1) {
                sender = reply.sender();
                update(group, key, reply.body().getFirst().unwrap().unwrap());
            }
        });
    }

    /// Ignores unrelated bus traffic.
    private void changed(DBusMessage signal) {
        var body = signal.body();
        if (signal.sender().equals(sender) && signal.path().equals(DESKTOP)
                && signal.iface().equals(SETTINGS) && signal.member().equals("SettingChanged")
                && body.size() == 3 && body.get(0).signature().equals("s") && body.get(1).signature().equals("s")
                && body.get(2).signature().equals("v")) {
            update(body.get(0).text(), body.get(1).text(), body.get(2).unwrap());
        }
    }

    /// Updates only the field addressed by a supported setting.
    static @Nullable Integer accent(DBusValue value) {
        int rgb = 0xff;
        if (!value.signature().equals("(ddd)") || value.items().size() != 3)
            return null;
        for (var channel : value.items()) {
            double scalar = channel.number().doubleValue();
            if (!(scalar >= 0 && scalar <= 1))
                return null;
            rgb = (rgb << 8) | (int) Math.round(255 * scalar);
        }
        return rgb;
    }

    private void update(String group, String key, DBusValue value) {
        executor.execute(() -> {
            ColorScheme scheme = current.colorScheme();
            Integer accent = current.accentARGB();
            boolean contrast = current.highContrast();
            boolean reduced = current.reducedMotion();
            if (APPEARANCE.equals(group) && value.signature().equals("u")) {
                boolean enabled = value.number().intValue() == 1;
                if ("color-scheme".equals(key))
                    scheme = enabled ? ColorScheme.DARK : ColorScheme.LIGHT;
                else if ("contrast".equals(key))
                    contrast = enabled;
                else
                    return;
            } else if (APPEARANCE.equals(group) && "accent-color".equals(key)
                    && value.signature().equals("(ddd)")) {
                accent = accent(value);
            } else if (GNOME.equals(group) && "enable-animations".equals(key) && value.signature().equals("b")) {
                reduced = !value.bool();
            } else
                return;
            var next = new SystemAppearance(scheme, contrast, reduced, accent);
            if (next.equals(current))
                return;
            current = next;
            if (listener != null)
                listener.accept(next);
        });
    }

    /// Defaults to light until a preference is available.
    @Override
    public SystemAppearance currentAppearance() {
        return current;
    }

    /// Replaces the platform-thread observer.
    @Override
    public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        this.listener = listener;
    }
}
