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

import com.sun.javafx.geom.transform.Affine2D;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.geom.transform.NoninvertibleTransformException;
import com.sun.prism.paint.*;

/// Captured device-to-paint mapping. Mutable only on the submitting thread.
final class RasterPaint {
    private static final int SOLID = 0, LINEAR = 1, RADIAL = 2, IMAGE = 3, MAPPED = 4;
    private final Affine2D inverse = new Affine2D();
    final TextureSampler texture = new TextureSampler();
    private int type, spread, alpha;
    int color;
    private int[] ramp;
    private double ux, uy, u0, vx, vy, v0;
    private double fx, fy, denominator;
    private double ax, ay, bx, by, cx, cy, dx, dy;
    private double opacity, delta;

    void release() {
        texture.release();
        ramp = null;
    }

    boolean solid() {
        return type == SOLID;
    }

    int copyAlpha() {
        return type == IMAGE && texture.aligned && opacity == 1 && delta == 0 ? alpha : -1;
    }

    void solid(int argb, int alpha) {
        type = SOLID;
        color = ARGB.scale(argb, alpha);
    }

    private boolean invert(BaseTransform tx, BaseTransform extra) {
        inverse.setTransform(tx.getMxx(), tx.getMyx(), tx.getMxy(), tx.getMyy(), tx.getMxt(), tx.getMyt());
        if (extra != null)
            inverse.concatenate(extra);
        try {
            inverse.invert();
            return true;
        } catch (NoninvertibleTransformException ignored) {
            solid(0, 255);
            return false;
        }
    }

    private void map(double x, double y, double w, double h) {
        ux = inverse.getMxx() / w;
        uy = inverse.getMxy() / w;
        u0 = (inverse.getMxt() - x) / w;
        vx = inverse.getMyx() / h;
        vy = inverse.getMyy() / h;
        v0 = (inverse.getMyt() - y) / h;
    }

    void gradient(Gradient gradient, GradientCache cache, BaseTransform tx, double x, double y,
            double w, double h, int alpha) {
        if (!invert(tx, gradient.getGradientTransformNoClone()))
            return;
        this.alpha = alpha;
        spread = gradient.getSpreadMethod();
        ramp = cache.get(gradient);
        if (!gradient.isProportional()) {
            x = y = 0;
            w = h = 1;
        }
        if (gradient instanceof LinearGradient line) {
            type = LINEAR;
            double a = x + w * line.getX1(), b = y + h * line.getY1();
            double sx = w * (line.getX2() - line.getX1()), sy = h * (line.getY2() - line.getY1());
            double norm = sx * sx + sy * sy;
            if (norm == 0) {
                solid(ramp[1024], alpha);
                return;
            }
            ux = (sx * inverse.getMxx() + sy * inverse.getMyx()) / norm;
            uy = (sx * inverse.getMxy() + sy * inverse.getMyy()) / norm;
            u0 = (sx * (inverse.getMxt() - a) + sy * (inverse.getMyt() - b)) / norm;
        } else {
            type = RADIAL;
            var radial = (RadialGradient) gradient;
            double angle = Math.toRadians(radial.getFocusAngle());
            double distance = Math.clamp(radial.getFocusDistance(), -.99999, .99999);
            fx = distance * Math.cos(angle);
            fy = distance * Math.sin(angle);
            denominator = 1 - distance * distance;
            map(x + w * radial.getCenterX(), y + h * radial.getCenterY(), w * radial.getRadius(),
                    h * radial.getRadius());
        }
    }

    void pattern(ImagePattern pattern, PureSWTexture source, BaseTransform tx,
            double x, double y, double w, double h, int alpha) {
        if (!invert(tx, pattern.getPatternTransformNoClone()))
            return;
        if (!pattern.isProportional()) {
            x = y = 0;
            w = h = 1;
        }
        map(x + w * pattern.getX(), y + h * pattern.getY(),
                w * pattern.getWidth() / source.getContentWidth(), h * pattern.getHeight() / source.getContentHeight());
        image(source, source.data(), alpha);
        texture.aligned = false;
    }

    private void image(PureSWTexture source, Object data, int alpha) {
        type = IMAGE;
        this.alpha = alpha;
        opacity = 1;
        delta = 0;
        texture.set(source, data, Math.hypot(ux, uy), Math.hypot(vx, vy));
        if (ux == 1 && vy == 1 && vx == 0 && uy == 0 && u0 == (int) u0 && v0 == (int) v0 && texture.pixels != null) {
            texture.aligned = true;
            texture.offsetX = (int) u0;
            texture.offsetY = (int) v0;
        }
    }

    void image(PureSWTexture source, Object data, BaseTransform tx, int alpha,
            double x, double y, double w, double h, double sx, double sy, double sw, double sh,
            double top, double bottom) {
        if (!invert(tx, null))
            return;
        map(x, y, w, h);
        ux *= sw;
        uy *= sw;
        u0 = u0 * sw + sx;
        vx *= sh;
        vy *= sh;
        v0 = v0 * sh + sy;
        image(source, data, alpha);
        delta = sh == 0 ? 0 : (bottom - top) / sh;
        opacity = top - delta * sy;
    }

    void mapped(PureSWTexture source, Object data, BaseTransform tx, int alpha,
            double x, double y, double w, double h, double x0, double y0, double x1, double y1,
            double x2, double y2, double x3, double y3) {
        if (!invert(tx, null))
            return;
        type = MAPPED;
        this.alpha = alpha;
        map(x, y, w, h);
        int tw = source.getPhysicalWidth(), th = source.getPhysicalHeight();
        ax = x0 * tw;
        ay = y0 * th;
        bx = (x1 - x0) * tw;
        by = (y1 - y0) * th;
        cx = (x2 - x0) * tw;
        cy = (y2 - y0) * th;
        dx = (x3 - x2 - x1 + x0) * tw;
        dy = (y3 - y2 - y1 + y0) * th;
        texture.set(source, data, Math.hypot(bx * ux + cx * vx, bx * uy + cx * vy),
                Math.hypot(by * ux + cy * vx, by * uy + cy * vy));
    }

    int sample(double x, double y) {
        if (type == SOLID)
            return color;
        double u = ux * x + uy * y + u0;
        double v = vx * x + vy * y + v0;
        if (type == IMAGE) {
            int a = delta == 0 && opacity == 1 ? alpha : Math.clamp((int) ((opacity + v * delta) * alpha + .5), 0, 255);
            return ARGB.scale(texture.sample(u, v), a);
        }
        if (type == MAPPED) {
            return ARGB.scale(texture.sample(ax + bx * u + cx * v + dx * u * v, ay + by * u + cy * v + dy * u * v),
                    alpha);
        }
        double t = u;
        if (type == RADIAL) {
            double a = u - fx, b = v - fy, dot = fx * a + fy * b;
            t = (dot + Math.sqrt(dot * dot + denominator * (a * a + b * b))) / denominator;
        }
        if (spread == Gradient.REPEAT)
            t -= Math.floor(t);
        else if (spread == Gradient.REFLECT)
            t = 1 - Math.abs(1 - (t - 2 * Math.floor(t / 2)));
        return ARGB.scale(ramp[Math.clamp((int) (t * 1024 + .5), 0, 1024)], alpha);
    }
}
