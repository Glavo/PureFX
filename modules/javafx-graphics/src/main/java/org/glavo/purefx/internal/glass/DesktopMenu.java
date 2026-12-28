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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.Menu;
import com.sun.glass.ui.MenuItem;
import com.sun.glass.ui.Pixels;
import com.sun.glass.ui.delegate.MenuBarDelegate;
import com.sun.glass.ui.delegate.MenuDelegate;
import com.sun.glass.ui.delegate.MenuItemDelegate;
import org.glavo.purefx.internal.glass.spi.host.AppMenu;
import org.glavo.purefx.internal.glass.spi.host.AppMenuCapability;
import org.glavo.purefx.internal.glass.spi.host.AppMenuItem;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;

import java.util.ArrayList;
import java.util.List;

import static com.sun.glass.events.KeyEvent.*;

/// Mirrors Glass menus, coalescing related updates after the active native event.
final class DesktopMenu implements MenuBarDelegate, MenuDelegate, MenuItemDelegate {
    private final Menu menu;
    private final List<DesktopMenu> children = new ArrayList<>();
    private DesktopMenu parent;
    private AppMenuCapability service;
    private String title = "";
    private String shortcut = "";
    private boolean enabled;
    private boolean checked;
    private boolean queued;
    private MenuItem.Callback callback;
    private TrayIconImage icon;

    DesktopMenu() {
        this(null);
    }

    DesktopMenu(Menu menu) {
        this.menu = menu;
    }

    @Override
    public boolean createMenuBar() {
        var host = DesktopApplication.current().host();
        if (host != null)
            service = host.queryCapability(AppMenuCapability.class);
        enabled = true;
        return true;
    }

    @Override
    public boolean createMenu(String title, boolean enabled) {
        this.title = title == null ? "" : title;
        this.enabled = enabled;
        return true;
    }

    @Override
    public boolean createMenuItem(String title, MenuItem.Callback callback, int key, int modifiers,
            Pixels pixels, boolean enabled, boolean checked) {
        createMenu(title, enabled);
        this.callback = callback;
        this.checked = checked;
        setShortcut(key, modifiers);
        return setPixels(pixels);
    }

    @Override
    public boolean setTitle(String value) {
        title = value == null ? "" : value;
        return changed();
    }

    @Override
    public boolean setEnabled(boolean value) {
        if (enabled == value)
            return true;
        enabled = value;
        return changed();
    }

    @Override
    public boolean setChecked(boolean value) {
        checked = value;
        return changed();
    }

    @Override
    public boolean setCallback(MenuItem.Callback value) {
        callback = value;
        return true;
    }

    @Override
    public boolean setPixels(Pixels pixels) {
        icon = pixels == null ? null
                : new TrayIconImage(pixels.getWidth(), pixels.getHeight(),
                        DesktopClipboard.straightPixels(pixels, true));
        return changed();
    }

    @Override
    public boolean setShortcut(int key, int modifiers) {
        String name = switch (key) {
            case VK_ENTER -> "Enter";
            case VK_ESCAPE -> "Escape";
            case VK_DELETE -> "Delete";
            case VK_BACKSPACE -> "Backspace";
            case VK_TAB -> "Tab";
            case VK_SPACE -> "Space";
            case VK_UP -> "Up";
            case VK_DOWN -> "Down";
            case VK_LEFT -> "Left";
            case VK_RIGHT -> "Right";
            case VK_PLUS -> "Plus";
            default -> {
                if ((modifiers & MODIFIER_FUNCTION) != 0) {
                    if (key >= VK_F1 && key <= VK_F12)
                        yield "F" + (key - VK_F1 + 1);
                    if (key >= VK_F13 && key <= VK_F24)
                        yield "F" + (key - VK_F13 + 13);
                }
                yield key > 0 && Character.isValidCodePoint(key) ? Character.toString(key) : "";
            }
        };
        shortcut = ((modifiers & MODIFIER_COMMAND) != 0 ? "Cmd+" : "")
                + ((modifiers & MODIFIER_CONTROL) != 0 ? "Control+" : "")
                + ((modifiers & MODIFIER_SHIFT) != 0 ? "Shift+" : "")
                + ((modifiers & MODIFIER_ALT) != 0 ? "Alt+" : "") + name;
        return changed();
    }

    @Override
    public boolean insert(MenuDelegate child, int pos) {
        return add((DesktopMenu) child, pos);
    }

    @Override
    public boolean insert(MenuItemDelegate child, int pos) {
        return add((DesktopMenu) child, pos);
    }

    @Override
    public boolean remove(MenuDelegate child, int pos) {
        return detach((DesktopMenu) child, pos);
    }

    @Override
    public boolean remove(MenuItemDelegate child, int pos) {
        return detach((DesktopMenu) child, pos);
    }

    @Override
    public long getNativeMenu() {
        return 0;
    }

    private boolean add(DesktopMenu child, int pos) {
        if (child != null) {
            if (child.parent != null)
                return false;
            for (DesktopMenu p = this; p != null; p = p.parent)
                if (p == child)
                    return false;
        }
        children.add(pos, child);
        if (child != null)
            child.parent = this;
        return changed();
    }

    private boolean detach(DesktopMenu child, int pos) {
        if (children.get(pos) != child)
            return false;
        children.remove(pos);
        if (child != null)
            child.parent = null;
        return changed();
    }

    private boolean changed() {
        if (parent != null)
            return parent.changed();
        if (service != null && !queued) {
            queued = true;
            DesktopApplication.current().host().eventLoop().post(this::update);
        }
        return true;
    }

    private void update() {
        queued = false;
        // Glass preserves the host's application menu at index zero.
        if (children.size() < 2)
            service.clearApplicationMenu();
        else
            service.setApplicationMenu(children.stream().skip(1).map(DesktopMenu::snapshot).toList());
    }

    private AppMenu snapshot() {
        var entries = new ArrayList<AppMenuItem>();
        for (var child : children) {
            entries.add(child == null ? AppMenuItem.SEPARATOR
                    : new AppMenuItem(child.title, child.shortcut, child.enabled, child.checked, false,
                            child.menu == null ? null : child.snapshot(), child.icon, child::trigger));
        }
        return new AppMenu(title, enabled, entries, this::opening, this::closed);
    }

    private void trigger() {
        DesktopMenu node = this;
        while (node.enabled && node.parent != null)
            node = node.parent;
        if (node.service != null && callback != null)
            callback.action();
    }

    private void opening() {
        for (var item : new ArrayList<>(children)) {
            if (item != null && item.callback != null)
                item.callback.validate();
        }
        if (menu.getEventHandler() != null)
            menu.getEventHandler().handleMenuOpening(menu, System.nanoTime());
    }

    private void closed() {
        if (menu.getEventHandler() != null)
            menu.getEventHandler().handleMenuClosed(menu, System.nanoTime());
    }
}
