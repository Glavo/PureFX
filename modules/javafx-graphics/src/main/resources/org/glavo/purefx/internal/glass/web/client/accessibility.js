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

const roles = {WINDOW: "group", TEXT: "generic", TEXT_FIELD: "textbox", IMAGE: "img", LIVE_REGION: "status"};

export function project({id, nodes}, win, send) {
    if (!win) return;
    let tree = win.querySelector(".accessibility");
    if (!tree) {
        tree = document.createElement("div");
        tree.className = "accessibility";
        Object.assign(tree.style, {position: "absolute", top: 0, height: "1px", width: "1px",
            overflow: "hidden", clipPath: "inset(50%)"});
        win.append(tree);
    }
    const fragment = document.createDocumentFragment();
    const elements = new Map([[0, fragment]]);
    for (const item of nodes) {
        const element = document.createElement("div");
        const role = roles[item.role] || item.role.toLowerCase().replaceAll("_", "");
        element.setAttribute("role", role);
        if (item.name) element.setAttribute("aria-label", item.name);
        if (!(item.flags & 1)) element.setAttribute("aria-disabled", "true");
        if (item.flags & 512) element.setAttribute("aria-selected", "true");
        if (item.flags & 1024) element.setAttribute("aria-expanded", "true");
        if (["checkbox", "radio", "switch"].includes(role))
            element.setAttribute("aria-checked", !!(item.flags & (128 | 512)));
        for (const [attribute, value] of [["now", item.value], ["min", item.min], ["max", item.max]])
            if (value != null) element.setAttribute("aria-value" + attribute, value);
        element.onclick = event => {
            event.stopPropagation();
            send({type: "aria", id, node: item.id});
        };
        element.onfocus = () => send({type: "aria", id, node: item.id, focus: true});
        element.tabIndex = -1;
        elements.set(item.id, element);
        elements.get(item.parent)?.append(element);
    }
    tree.replaceChildren(fragment);
}
