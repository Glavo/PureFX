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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Correlates portal responses, including signals arriving before the method return.
@NotNullByDefault
final class PortalRequests {
    /// Shared portal destination.
    static final String SERVICE = "org.freedesktop.portal.Desktop";

    /// Portal entry point.
    static final String DESKTOP = "/org/freedesktop/portal/desktop";

    /// Request response interface.
    private static final String REQUEST = "org.freedesktop.portal.Request";

    /// Null when the desktop has no session bus.
    private final @Nullable DBusConnection bus;

    /// Includes requests awaiting a response after a successful method return.
    private final Set<CompletableFuture<@Nullable DBusMessage>> pending = ConcurrentHashMap.newKeySet();

    /// Cancels outstanding requests when the host disconnects.
    PortalRequests(@Nullable DBusConnection bus) {
        this.bus = bus;
        if (bus != null)
            bus.disconnected().whenComplete((_, _) -> pending.forEach(result -> result.complete(null)));
    }

    /// Accepts results only from the service that returned the request handle.
    CompletableFuture<@Nullable DBusMessage> invoke(String iface, String method,
            java.util.function.Function<String, DBusValue[]> arguments) {
        return invoke(iface, method, arguments, false);
    }

    /// Optionally preserves service absence for native fallback decisions.
    CompletableFuture<@Nullable DBusMessage> invoke(String iface, String method,
            java.util.function.Function<String, DBusValue[]> arguments, boolean reportUnavailable) {
        if (bus == null)
            return CompletableFuture.completedFuture(null);
        var result = new CompletableFuture<@Nullable DBusMessage>();
        pending.add(result);
        result.whenComplete((_, _) -> pending.remove(result));
        if (bus.disconnected().isDone()) {
            result.complete(null);
            return result;
        }
        String token = "purefx_" + UUID.randomUUID().toString().replace("-", "");
        String sender = bus.uniqueName().substring(1).replace('.', '_');
        String predicted = DESKTOP + "/request/" + sender + "/" + token;
        var reply = new CompletableFuture<DBusMessage>();
        String rule = "type='signal',sender='" + SERVICE + "',interface='" + REQUEST + "',member='Response'";
        bus.addSignalListener(rule, signal -> {
            if (!REQUEST.equals(signal.iface()) || !"Response".equals(signal.member()))
                return;
            if (!reply.isDone() && !signal.path().equals(predicted))
                return;
            reply.thenAccept(handle -> {
                if (handle.sender().equals(signal.sender()) && handle.body().getFirst().text().equals(signal.path())) {
                    result.complete(signal);
                }
            }).exceptionally(_ -> {
                result.complete(null);
                return null;
            });
        }).thenCompose(remove -> {
            result.whenComplete((_, _) -> remove.run());
            return bus.call(SERVICE, DESKTOP, iface, method, arguments.apply(token));
        }).whenComplete((message, error) -> {
            if (reportUnavailable && error == null && message.type() == 3
                    && Set.of("org.freedesktop.DBus.Error.UnknownMethod", "org.freedesktop.DBus.Error.ServiceUnknown",
                            "org.freedesktop.DBus.Error.UnknownInterface", "org.freedesktop.DBus.Error.UnknownObject",
                            "org.freedesktop.DBus.Error.NameHasNoOwner").contains(message.errorName())) {
                result.completeExceptionally(new UnsupportedOperationException(message.errorName()));
            } else if (error != null || message.type() != 2 || message.body().size() != 1
                    || !"o".equals(message.body().getFirst().signature())) {
                result.complete(null);
            } else {
                reply.complete(message);
            }
        });
        return result;
    }

}
