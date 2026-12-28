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

import com.sun.glass.ui.Accessible;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.a11y.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static javafx.scene.AccessibleAttribute.*;

final class DesktopAccessible extends Accessible {
    private static long nextID;
    private long id = ++nextID;
    private Tree tree;

    @Override
    protected long getNativeAccessible() {
        return id;
    }

    @Override
    public void dispose() {
        if (tree != null)
            tree.nodes.remove(id);
        tree = null;
        id = 0;
        super.dispose();
    }

    @Override
    public void sendNotification(AccessibleAttribute notification) {
        if (tree != null && tree.attached) {
            tree.service.notifyTreeUpdated(++tree.version, List.of(id), tree.focusedNodeID());
        }
    }

    private DesktopAccessible child(Object value) {
        return value instanceof Node node && getAccessible(node) instanceof DesktopAccessible child ? child : null;
    }

    private boolean flag(AccessibleAttribute attribute) {
        return Boolean.TRUE.equals(getAttribute(attribute));
    }

    private Double number(AccessibleAttribute attribute) {
        return getAttribute(attribute) instanceof Number number ? number.doubleValue() : null;
    }

    private A11yRole role(AccessibleRole role) {
        if (role == null)
            return A11yRole.GROUP;
        return switch (role.name()) {
            case "PASSWORD_FIELD", "TEXT_AREA" -> A11yRole.TEXT_FIELD;
            case "CHECK_BOX" -> A11yRole.CHECKBOX;
            case "RADIO_BUTTON" -> A11yRole.RADIO;
            case "LIST_VIEW" -> A11yRole.LIST;
            case "TREE_VIEW" -> A11yRole.TREE;
            case "TABLE_VIEW" -> A11yRole.TABLE;
            case "TABLE_ROW" -> A11yRole.ROW;
            case "TABLE_CELL" -> A11yRole.CELL;
            case "IMAGE_VIEW" -> A11yRole.IMAGE;
            case "TOGGLE_BUTTON", "HYPERLINK" -> A11yRole.BUTTON;
            case "NODE", "PARENT" -> A11yRole.GROUP;
            default -> {
                try {
                    yield A11yRole.valueOf(role.name());
                } catch (IllegalArgumentException ignored) {
                    yield A11yRole.REGION;
                }
            }
        };
    }

    private A11yNodeSnapshot snapshot(Tree owner) {
        if (isDisposed())
            return null;
        owner.track(this);
        var role = (AccessibleRole) getAttribute(ROLE);
        boolean secure = role == AccessibleRole.PASSWORD_FIELD;
        int flags = flag(DISABLED) ? 0 : A11yFlag.ENABLED.mask();
        if (secure)
            flags |= A11yFlag.PASSWORD.mask();
        if (flag(FOCUSED))
            flags |= A11yFlag.FOCUSED.mask();
        if (flag(SELECTED))
            flags |= A11yFlag.SELECTED.mask();
        if (flag(EXPANDED))
            flags |= A11yFlag.EXPANDED.mask();
        if (!flag(EDITABLE))
            flags |= A11yFlag.READ_ONLY.mask();
        String text = !secure && getAttribute(TEXT) instanceof String label ? label : "";
        var children = new ArrayList<Long>();
        if (getAttribute(CHILDREN) instanceof List<?> items) {
            for (Object item : items) {
                var child = child(item);
                if (child != null && !child.isDisposed())
                    children.add(owner.track(child));
            }
        }
        var bounds = getAttribute(BOUNDS) instanceof Bounds b
                ? new Rect((float) b.getMinX() - owner.x(), (float) b.getMinY() - owner.y(),
                        (float) b.getWidth(), (float) b.getHeight())
                : Rect.EMPTY;
        return new A11yNodeSnapshot(id, role(role), text, text, bounds, flags, children,
                number(MIN_VALUE), number(MAX_VALUE), number(VALUE));
    }

    static final class Tree implements AccessibilityBridgeHandler {
        final Map<Long, DesktopAccessible> nodes = new HashMap<>();
        private final PureGlassWindow window;
        private final AccessibilityCapability service;
        private boolean attached;
        private long version;

        Tree(PureGlassWindow window, AccessibilityCapability service) {
            this.window = window;
            this.service = service;
        }

        private float x() {
            return window.getScreen().fromPlatformX(window.getX() + window.clientX());
        }

        private float y() {
            return window.getScreen().fromPlatformY(window.getY() + window.clientY());
        }

        private long track(DesktopAccessible peer) {
            nodes.put(peer.id, peer);
            peer.tree = this;
            return peer.id;
        }

        private DesktopAccessible scene() {
            var view = window.getView();
            return view != null && view.getEventHandler() != null
                    && view.getEventHandler().getSceneAccessible() instanceof DesktopAccessible peer ? peer : null;
        }

        @Override
        public void onClientAttached() {
            attached = true;
        }

        @Override
        public void onClientDetached() {
            attached = false;
            nodes.values().forEach(peer -> peer.tree = null);
            nodes.clear();
        }

        @Override
        public A11yNodeSnapshot root() {
            var peer = scene();
            return peer == null ? null : peer.snapshot(this);
        }

        @Override
        public A11yNodeSnapshot node(long id) {
            var peer = nodes.get(id);
            return peer == null ? null : peer.snapshot(this);
        }

        @Override
        public A11yNodeSnapshot hitTest(float x, float y) {
            var peer = scene();
            if (peer == null)
                return null;
            var item = peer.child(peer.getAttribute(NODE_AT_POINT, new Point2D(x + x(), y + y())));
            return item == null ? null : item.snapshot(this);
        }

        @Override
        public Long focusedNodeID() {
            var peer = scene();
            if (peer == null)
                return null;
            var focus = peer.child(peer.getAttribute(FOCUS_NODE));
            return focus == null ? null : track(focus);
        }

        private boolean perform(long id, AccessibleAction action, Object... args) {
            var peer = nodes.get(id);
            if (peer == null || peer.isDisposed() || peer.flag(DISABLED))
                return false;
            peer.executeAction(action, args);
            return true;
        }

        @Override
        public boolean invokeDefaultAction(long id) {
            return perform(id, AccessibleAction.FIRE);
        }

        @Override
        public boolean setFocus(long id) {
            return perform(id, AccessibleAction.REQUEST_FOCUS);
        }

        @Override
        public boolean setTextValue(long id, String text) {
            return perform(id, AccessibleAction.SET_TEXT, text);
        }

        @Override
        public boolean setNumericValue(long id, double value) {
            return perform(id, AccessibleAction.SET_VALUE, value);
        }

        @Override
        public boolean realizeVirtualItem(long id, int index) {
            var peer = nodes.get(id);
            return peer != null && peer.getAttribute(ITEM_AT_INDEX, index) instanceof Node item
                    && perform(id, AccessibleAction.SHOW_ITEM, item);
        }

        @Override
        public A11yNodeSnapshot virtualItem(long id, int index) {
            var peer = nodes.get(id);
            var item = peer == null ? null : peer.child(peer.getAttribute(ITEM_AT_INDEX, index));
            return item == null ? null : item.snapshot(this);
        }
    }
}
