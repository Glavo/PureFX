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

package org.glavo.purefx.internal.prism.sw;

import com.sun.prism.paint.Gradient;

import java.util.LinkedHashMap;

final class GradientCache {
    private final LinkedHashMap<Gradient, int[]> ramps = new LinkedHashMap<>(32, .75f, true);

    int[] get(Gradient gradient) {
        int[] ramp = ramps.get(gradient);
        if (ramp != null)
            return ramp;
        var stops = gradient.getStops();
        ramp = new int[1025];
        int index = 0;
        for (int i = 0; i <= 1024; i++) {
            float t = i / 1024f;
            while (index + 1 < stops.size() && t >= stops.get(index + 1).getOffset())
                index++;
            var a = stops.get(index);
            var b = stops.get(Math.min(index + 1, stops.size() - 1));
            float span = b.getOffset() - a.getOffset();
            int weight = span <= 0 ? 0 : Math.clamp(Math.round(256 * (t - a.getOffset()) / span), 0, 256);
            ramp[i] = ARGB.lerp(a.getColor().getIntArgbPre(), b.getColor().getIntArgbPre(), weight);
        }
        if (ramps.size() == 256)
            ramps.pollFirstEntry();
        ramps.put(gradient, ramp);
        return ramp;
    }

    void clear() {
        ramps.clear();
    }
}
