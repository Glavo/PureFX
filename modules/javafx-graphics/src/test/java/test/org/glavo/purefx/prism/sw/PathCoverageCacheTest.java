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

package test.org.glavo.purefx.prism.sw;

import com.sun.javafx.geom.GeneralShapePair;
import com.sun.javafx.geom.Line2D;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.PathIterator;
import com.sun.javafx.geom.RoundRectangle2D;
import com.sun.javafx.geom.ShapePair;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;
import org.glavo.purefx.internal.prism.sw.PathCoverageCache;
import org.junit.jupiter.api.Test;

import static com.sun.javafx.geom.transform.BaseTransform.IDENTITY_TRANSFORM;
import static com.sun.prism.BasicStroke.*;
import static org.junit.jupiter.api.Assertions.*;

class PathCoverageCacheTest {
    private final PathCoverageCache cache = new PathCoverageCache();

    private static void rect(Path2D path, float left, float top, float right, float bottom) {
        path.moveTo(left, top);
        path.lineTo(right, top);
        path.lineTo(right, bottom);
        path.lineTo(left, bottom);
        path.closePath();
    }

    @Test
    void exactAreaAndImplicitClosureAcrossMicrotiles() {
        var path = new Path2D();
        path.moveTo(-4, -4);
        path.lineTo(16, -4);
        path.lineTo(-4, 16);
        var fill = cache.get(path, null, IDENTITY_TRANSFORM, 11, 10, true);
        for (int y = 0; y < 10; y++) {
            for (int x = 0; x < 11; x++) {
                assertEquals(x + y < 11 ? 255 : x + y == 11 ? 128 : 0, fill.alpha(x, y));
            }
        }
        assertEquals(0, fill.alpha(-1, 0));
        assertEquals(0, fill.alpha(11, 0));
        assertEquals(0, fill.alpha(0, 10));
        assertNull(cache.get(path, null, BaseTransform.getTranslateInstance(-30, 0), 10, 10, true));

        var hard = cache.get(path, null, IDENTITY_TRANSFORM, 11, 10, false);
        assertNotSame(fill, hard);
        assertEquals(255, hard.alpha(6, 5));
        assertEquals(0, hard.alpha(7, 5));
    }

    @Test
    void windingRuleAndSourceChangesDoNotInvalidatePublishedCoverage() {
        var path = new Path2D(PathIterator.WIND_EVEN_ODD);
        rect(path, 1.25f, 3.5f, 28.25f, 17.75f);
        rect(path, 6, 6, 18, 12);
        var even = cache.get(path, null, IDENTITY_TRANSFORM, 33, 20, true);
        assertSame(even, cache.get(path.copy(), null, IDENTITY_TRANSFORM, 33, 20, true));
        assertEquals(96, even.alpha(1, 3));
        assertEquals(128, even.alpha(10, 3));
        assertEquals(0, even.alpha(10, 10));
        path.setWindingRule(PathIterator.WIND_NON_ZERO);
        var winding = cache.get(path, null, IDENTITY_TRANSFORM, 33, 20, true);
        assertEquals(255, winding.alpha(10, 10));
        path.reset();
        cache.clear();
        assertEquals(0, even.alpha(10, 10));
        assertEquals(255, winding.alpha(10, 10));
    }

    @Test
    void tileAndPointSamplingAgreeForSparseCurvesAndEmptyBands() {
        var path = new Path2D(PathIterator.WIND_EVEN_ODD);
        for (int i = 0; i < 8; i++) {
            float x = i * 10;
            path.moveTo(x, 5);
            path.quadTo(x + 5, 30, x + 9, 5);
            path.curveTo(x + 3, 2, x, 20, x + 9, 18);
            path.closePath();
        }
        rect(path, 2, 40, 85, 55);
        var coverage = cache.get(path, null, BaseTransform.getTranslateInstance(.3, -.65), 77, 52, true);
        byte[] tile = new byte[32 * 32];
        for (int y = -3; y < 56; y += 17) {
            for (int x = -3; x < 84; x += 19) {
                coverage.copy(x, y, 32, 32, tile);
                for (int i = 0; i < tile.length; i++) {
                    assertEquals(coverage.alpha(x + i % 32, y + i / 32), tile[i] & 255);
                }
            }
        }
        assertEquals(0, coverage.alpha(14, 30));
        assertEquals(255, coverage.alpha(23, 48));
    }

    @Test
    void strokeCacheSnapshotsCapsDashesAndAlignment() {
        var line = new Line2D(4, 8, 36, 8);
        float[] dash = { 4, 4 };
        var stroke = new BasicStroke(2, CAP_BUTT, JOIN_MITER, 10, dash, 0);
        var a = cache.get(line, stroke, IDENTITY_TRANSFORM, 40, 16, true);
        assertEquals(255, a.alpha(7, 7));
        assertEquals(0, a.alpha(8, 7));
        dash[0] = 2;
        assertEquals(0, cache.get(line, stroke, IDENTITY_TRANSFORM, 40, 16, true).alpha(7, 7));
        dash[0] = 4;
        assertSame(a, cache.get(line, stroke, IDENTITY_TRANSFORM, 40, 16, true));

        var round = new BasicStroke(4, CAP_ROUND, JOIN_ROUND, 10);
        var square = new BasicStroke(4, CAP_SQUARE, JOIN_BEVEL, 10);
        int corner = cache.get(line, round, IDENTITY_TRANSFORM, 40, 16, true).alpha(2, 6);
        assertTrue(corner > 0 && corner < 255);
        assertEquals(255, cache.get(line, square, IDENTITY_TRANSFORM, 40, 16, true).alpha(2, 6));

        var rect = new RoundRectangle2D(4, 4, 20, 10, 0, 0);
        var inner = new BasicStroke(TYPE_INNER, 2, CAP_BUTT, JOIN_MITER, 10);
        var outer = new BasicStroke(TYPE_OUTER, 2, CAP_BUTT, JOIN_MITER, 10);
        assertEquals(255, cache.get(rect, inner, IDENTITY_TRANSFORM, 32, 20, true).alpha(4, 8));
        assertEquals(0, cache.get(rect, outer, IDENTITY_TRANSFORM, 32, 20, true).alpha(4, 8));
    }

    @Test
    void denseVerticalStripsAndGeneralShapePairs() {
        var path = new Path2D();
        for (int i = 0; i < 256; i++)
            rect(path, 2 * i, 0, 2 * i + 1, 19);
        var stripes = cache.get(path, null, IDENTITY_TRANSFORM, 511, 17, true);
        for (int x = 0; x < 511; x++)
            assertEquals(x % 2 == 0 ? 255 : 0, stripes.alpha(x, 16));

        var pair = new GeneralShapePair(new RoundRectangle2D(2, 2, 20, 20, 0, 0),
                new RoundRectangle2D(4, 4, 8, 8, 0, 0), ShapePair.TYPE_SUBTRACT);
        var difference = cache.get(pair, null, IDENTITY_TRANSFORM, 24, 24, true);
        assertEquals(255, difference.alpha(2, 4));
        assertEquals(0, difference.alpha(5, 5));
    }

    @Test
    void retainedRangesRemainUsableAfterLRUEviction() {
        var path = new Path2D();
        rect(path, 0, 0, 2, 2);
        var oldest = cache.get(path, null, IDENTITY_TRANSFORM, 4096, 10, true);
        var offset = BaseTransform.getTranslateInstance(1, 0);
        var hot = cache.get(path, null, offset, 4096, 10, true);
        for (int i = 2; i <= 2048; i++) {
            cache.get(path, null, BaseTransform.getTranslateInstance(i, 0), 4096, 10, true);
            assertSame(hot, cache.get(path, null, offset, 4096, 10, true));
        }
        assertNotSame(oldest, cache.get(path, null, IDENTITY_TRANSFORM, 4096, 10, true));
        assertEquals(255, oldest.alpha(0, 1));
    }
}
