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

package test.com.sun.scenario.effect.impl.prism.sw;

import com.sun.prism.RTTexture;
import com.sun.scenario.effect.impl.prism.sw.PSWDrawable;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.IntBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PSWDrawableTest {
    @Test
    void readbackStrideExcludesTheTransparentBorder() {
        var target = (RTTexture) Proxy.newProxyInstance(RTTexture.class.getClassLoader(),
                new Class<?>[] { RTTexture.class }, (_, method, args) -> switch (method.getName()) {
                    case "getPhysicalWidth" -> 6;
                    case "getPhysicalHeight" -> 5;
                    case "getContentWidth" -> 4;
                    case "getContentHeight" -> 3;
                    case "getPixels" -> null;
                    case "readPixels" -> {
                        ((IntBuffer) args[0]).put(11, 0xff123456);
                        yield true;
                    }
                    default -> throw new AssertionError(method);
                });
        var drawable = PSWDrawable.create(target);
        int stride = drawable.getScanlineStride();
        assertEquals(4, stride);
        assertEquals(0xff123456, drawable.getPixelArray()[2 * stride + 3]);
    }
}
