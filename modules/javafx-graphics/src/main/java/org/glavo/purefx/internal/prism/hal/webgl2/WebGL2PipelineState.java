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

package org.glavo.purefx.internal.prism.hal.webgl2;

import org.glavo.purefx.internal.prism.hal.HALPipelineState;

import java.util.List;

final class WebGL2PipelineState extends WebGL2Resource implements HALPipelineState {
    private final String vertex;
    private final String fragment;
    private final Layout layout;
    private final List<String> samplers;

    WebGL2PipelineState(WebGL2Device device, String vertex, String fragment, Layout layout, List<String> samplers) {
        super(device);
        this.vertex = vertex;
        this.fragment = fragment;
        this.layout = layout;
        this.samplers = List.copyOf(samplers);
    }

    @Override
    public Layout layout() {
        return layout;
    }

    boolean samples(int unit) {
        return unit < samplers.size() && !samplers.get(unit).isEmpty();
    }

    @Override
    void define(WebGL2Batch out) {
        out.command(WebGL2Batch.PROGRAM, id, layout.ordinal());
        out.string(vertex);
        out.string(fragment);
        out.integer(samplers.size());
        samplers.forEach(out::string);
    }
}
