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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.spi.a11y.*;

import java.util.*;

/// Coalesce notifications until the current Glass dispatch completes.
final class WebAccessibility implements AccessibilityCapability {
    private final WebWindowSurface window;
    private AccessibilityBridgeHandler handler;
    private boolean attached, pending;
    private final Set<Long> published = new HashSet<>();

    WebAccessibility(WebWindowSurface window) {
        this.window = window;
    }

    @Override
    public void setHandler(AccessibilityBridgeHandler value) {
        detach();
        handler = value;
        if (window.host.sessions.online())
            attach();
    }

    void attach() {
        if (handler == null)
            return;
        if (!attached) {
            attached = true;
            handler.onClientAttached();
        }
        refresh();
    }

    void detach() {
        if (attached) {
            attached = false;
            handler.onClientDetached();
        }
        published.clear();
    }

    @Override
    public void notifyTreeUpdated(long version, List<Long> changed, Long focused) {
        refresh();
    }

    void refresh() {
        if (!attached || pending)
            return;
        pending = true;
        window.host.eventLoop().post(() -> {
            try {
                if (attached && window.acceptsInput())
                    project();
            } finally {
                pending = false;
            }
        });
    }

    void act(long node, boolean focus) {
        if (!attached || !published.contains(node))
            return;
        if (focus)
            handler.setFocus(node);
        else
            handler.invokeDefaultAction(node);
    }

    private void project() {
        published.clear();
        var nodes = new ArrayList<Map<String, Object>>();
        var root = handler.root();
        if (root != null)
            append(nodes, root, 0, 0);
        window.host.sessions.send(Map.of("type", "aria", "id", window.id, "nodes", nodes));
    }

    private void append(List<Map<String, Object>> nodes, A11yNodeSnapshot node, long parent, int depth) {
        if (node == null || depth > 64 || nodes.size() >= 4096 || !published.add(node.id()))
            return;
        var item = new HashMap<String, Object>();
        item.put("id", node.id());
        item.put("parent", parent);
        item.put("role", node.role().name());
        item.put("name", node.name());
        item.put("flags", node.flags());
        item.put("value", node.valueNow());
        item.put("min", node.valueMin());
        item.put("max", node.valueMax());
        nodes.add(item);
        for (long child : node.childIDs()) {
            if (nodes.size() >= 4096)
                break;
            append(nodes, handler.node(child), node.id(), depth + 1);
        }
    }
}
