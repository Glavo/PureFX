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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.macos.internal.MacOSMenuShortcut;
import org.glavo.purefx.internal.glass.spi.host.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static java.lang.foreign.MemorySegment.NULL;

/// Owns an AppKit target for the lifetime of the installed menu.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSAppMenu implements AppMenuCapability {
    /// Owning application thread.
    private final MacOSPlatformHost host;

    /// Retained original menu, including standard responder actions.
    private MemorySegment original = NULL;

    /// NSMenuItem targets are non-retaining.
    private MemorySegment target = NULL;

    /// Actions keyed by native sender rather than visible title.
    private final Map<Long, Runnable> actions = new HashMap<>();

    private final Map<Long, AppMenu> submenus = new HashMap<>();

    /// Creates a dormant menu owner.
    MacOSAppMenu(MacOSPlatformHost host) {
        this.host = host;
    }

    /// AppKit must be accessed from its event thread.
    private void checkThread() {
        if (!host.loop.isPlatformThread())
            throw new IllegalStateException("Expected AppKit thread");
    }

    @Override
    public void setApplicationMenu(@Unmodifiable List<AppMenu> menus) {
        checkThread();
        clearApplicationMenu();
        try (var pool = pool()) {
            original = ptr(ptr(host.loop.app, "mainMenu"), "retain");
            target = ptr(cls("PureFXScreenObserver"), "new");
            MacOSClasses.MENUS.put(target.address(), this);
            var bar = ptr(original, "copy");
            try {
                for (long i = number(bar, "numberOfItems") - 1; i > 0; i--)
                    msg("vl", bar, "removeItemAtIndex:", i);
                for (var menu : menus) {
                    var item = ptr(bar, "addItemWithTitle:action:keyEquivalent:", str(menu.title()), NULL, str(""));
                    set(item, "setEnabled:", menu.enabled());
                    populate(item, menu);
                }
                send(host.loop.app, "setMainMenu:", bar);
            } catch (RuntimeException | Error failure) {
                clearApplicationMenu();
                throw failure;
            } finally {
                send(bar, "release");
            }
        }
    }

    /// Attaches a retained submenu before relinquishing temporary ownership.
    private void populate(MemorySegment parent, AppMenu definition) {
        var menu = ptr(ptr(cls("NSMenu"), "alloc"), "initWithTitle:", str(definition.title()));
        try {
            set(menu, "setAutoenablesItems:", false);
            send(parent, "setSubmenu:", menu);
            submenus.put(menu.address(), definition);
            send(menu, "setDelegate:", target);
            for (var entry : definition.items()) {
                if (entry.separator()) {
                    send(menu, "addItem:", ptr(cls("NSMenuItem"), "separatorItem"));
                    continue;
                }
                boolean leaf = entry.submenu() == null;
                var key = MacOSMenuShortcut.parse(entry.shortcut());
                var item = ptr(menu, "addItemWithTitle:action:keyEquivalent:", str(entry.label()),
                        leaf ? sel("appMenuAction:") : NULL, str(key.key()));
                msg("vl", item, "setKeyEquivalentModifierMask:", key.modifiers());
                msg("vl", item, "setState:", entry.checked() ? 1L : 0L);
                set(item, "setEnabled:", entry.enabled());
                if (entry.icon() != null)
                    MacOSPixels.setIcon(item, "setImage:", entry.icon());
                if (!leaf)
                    populate(item, entry.submenu());
                else if (entry.enabled()) {
                    send(item, "setTarget:", target);
                    actions.put(item.address(), entry.action());
                }
            }
        } finally {
            send(menu, "release");
        }
    }

    /// Lifecycle events run synchronously. Commands run after menu tracking ends.
    void dispatch(String selector, MemorySegment sender) {
        long id = sender.address();
        @Nullable
        var definition = submenus.get(id);
        if (definition != null) {
            if (selector.equals("menuWillOpen:"))
                definition.opening().run();
            else
                definition.closed().run();
        } else {
            @Nullable
            var action = actions.get(id);
            if (action != null)
                host.loop.post(action);
        }
    }

    @Override
    public void clearApplicationMenu() {
        checkThread();
        if (original.address() == 0)
            return;
        try (var pool = pool()) {
            for (long address : submenus.keySet())
                send(MemorySegment.ofAddress(address), "setDelegate:", NULL);
            submenus.clear();
            send(host.loop.app, "setMainMenu:", original);
            MacOSClasses.MENUS.remove(target.address());
            actions.clear();
            send(target, "release");
            send(original, "release");
            target = original = NULL;
        }
    }
}
