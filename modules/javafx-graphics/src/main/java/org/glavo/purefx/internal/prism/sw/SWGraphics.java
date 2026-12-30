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

import com.sun.glass.ui.Screen;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.FontStrike;
import com.sun.javafx.geom.*;
import com.sun.javafx.geom.transform.Affine3D;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.javafx.scene.text.GlyphList;
import com.sun.javafx.sg.prism.NGCamera;
import com.sun.javafx.sg.prism.NGPerspectiveCamera;
import com.sun.javafx.sg.prism.NGLightBase;
import com.sun.javafx.sg.prism.NodePath;
import com.sun.prism.*;
import com.sun.prism.Texture.WrapMode;
import com.sun.prism.paint.*;

public final class SWGraphics implements ReadbackGraphics, GlyphMaskCache.Sink {
    private final SWRTTexture target;
    private final SWContext context;
    private final RasterCommands batch;
    private final Affine3D tx = new Affine3D();
    private final Rectangle full, clip = new Rectangle(), blitBounds = new Rectangle();
    private Rectangle requested = new Rectangle();
    private boolean clipExposed;
    private final RectBounds bounds = new RectBounds();
    private final RoundRectangle2D rect = new RoundRectangle2D();
    private final Ellipse2D ellipse = new Ellipse2D();
    private final Line2D line = new Line2D();
    private boolean clipped, preCulling, aa = true, depth, depthTest, state3D;
    private float extraAlpha = 1, scaleX = 1, scaleY = 1;
    private int clipIndex, alpha = 255;
    private Paint paint = Color.WHITE;
    private BasicStroke stroke = new BasicStroke(1, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER, 10);
    private CompositeMode mode = CompositeMode.SRC_OVER;
    private RectBounds nodeBounds;
    private NodePath root;
    private NGCamera camera = NGCamera.INSTANCE;
    private NGLightBase[] lights;
    private SWTexture pattern;

    SWGraphics(SWRTTexture target) {
        this.target = target;
        context = target.factory.context;
        batch = target.commands();
        full = new Rectangle(target.getContentWidth(), target.getContentHeight());
        setClipRect(null);
    }

    @Override
    public Screen getAssociatedScreen() {
        return target.getAssociatedScreen();
    }

    @Override
    public SWResourceFactory getResourceFactory() {
        return target.factory;
    }

    @Override
    public SWRTTexture getRenderTarget() {
        return target;
    }

    @Override
    public void sync() {
        target.flush();
    }

    @Override
    public BaseTransform getTransformNoClone() {
        return tx;
    }

    @Override
    public void setTransform(BaseTransform transform) {
        if (transform == null)
            tx.setToIdentity();
        else
            tx.setTransform(transform);
    }

    @Override
    public void setTransform(double xx, double yx, double xy, double yy, double x, double y) {
        tx.setTransform(xx, yx, xy, yy, x, y);
    }

    @Override
    public void setTransform3D(double xx, double xy, double xz, double x,
            double yx, double yy, double yz, double y,
            double zx, double zy, double zz, double z) {
        tx.setTransform(xx, xy, xz, x, yx, yy, yz, y, zx, zy, zz, z);
    }

    @Override
    public void transform(BaseTransform other) {
        tx.concatenate(other);
    }

    @Override
    public void translate(float x, float y) {
        tx.translate(x, y);
    }

    @Override
    public void translate(float x, float y, float z) {
        tx.translate(x, y, z);
    }

    @Override
    public void scale(float x, float y) {
        tx.scale(x, y);
    }

    @Override
    public void scale(float x, float y, float z) {
        tx.scale(x, y, z);
    }

    @Override
    public void setPerspectiveTransform(GeneralTransform3D perspective) {}

    @Override
    public void setCamera(NGCamera camera) {
        this.camera = camera;
    }

    @Override
    public NGCamera getCameraNoClone() {
        return camera;
    }

    @Override
    public void setDepthTest(boolean value) {
        depthTest = value;
    }

    @Override
    public boolean isDepthTest() {
        return depthTest;
    }

    @Override
    public void setDepthBuffer(boolean value) {
        depth = value;
    }

    @Override
    public boolean isDepthBuffer() {
        return depth;
    }

    @Override
    public boolean isAlphaTestShader() {
        return false;
    }

    @Override
    public void setAntialiasedShape(boolean value) {
        aa = value;
    }

    @Override
    public boolean isAntialiasedShape() {
        return aa;
    }

    @Override
    public RectBounds getFinalClipNoClone() {
        return bounds;
    }

    @Override
    public Rectangle getClipRect() {
        return clipped ? new Rectangle(requested) : null;
    }

    @Override
    public Rectangle getClipRectNoClone() {
        if (!clipped)
            return null;
        clipExposed = true;
        return requested;
    }

    @Override
    public void setHasPreCullingBits(boolean value) {
        preCulling = value;
    }

    @Override
    public boolean hasPreCullingBits() {
        return preCulling;
    }

    @Override
    public void setClipRect(Rectangle value) {
        clipped = value != null;
        clip.setBounds(full);
        if (clipped) {
            // NGNode retains the old clip while recursively rendering children.
            if (clipExposed && value != requested) {
                requested = new Rectangle();
                clipExposed = false;
            }
            requested.setBounds(value);
            clip.intersectWith(value);
        }
        bounds.setBounds(clip.x, clip.y, clip.x + clip.width, clip.y + clip.height);
    }

    @Override
    public void setClipRectIndex(int index) {
        clipIndex = index;
    }

    @Override
    public int getClipRectIndex() {
        return clipIndex;
    }

    @Override
    public float getExtraAlpha() {
        return extraAlpha;
    }

    @Override
    public void setExtraAlpha(float value) {
        extraAlpha = Math.clamp(value, 0, 1);
        alpha = Math.round(extraAlpha * 255);
    }

    @Override
    public void setLights(NGLightBase[] lights) {
        this.lights = lights;
    }

    @Override
    public NGLightBase[] getLights() {
        return lights;
    }

    @Override
    public Paint getPaint() {
        return paint;
    }

    @Override
    public void setPaint(Paint paint) {
        this.paint = paint;
    }

    @Override
    public BasicStroke getStroke() {
        return stroke;
    }

    @Override
    public void setStroke(BasicStroke stroke) {
        this.stroke = stroke;
    }

    @Override
    public void setCompositeMode(CompositeMode mode) {
        this.mode = mode;
    }

    @Override
    public CompositeMode getCompositeMode() {
        return mode;
    }

    @Override
    public void setNodeBounds(RectBounds bounds) {
        nodeBounds = bounds;
    }

    @Override
    public void setRenderRoot(NodePath root) {
        this.root = root;
    }

    @Override
    public NodePath getRenderRoot() {
        return root;
    }

    @Override
    public void setState3D(boolean flag) {
        state3D = flag;
    }

    @Override
    public boolean isState3D() {
        return state3D;
    }

    @Override
    public void setup3DRendering() {}

    @Override
    public void setPixelScaleFactors(float x, float y) {
        scaleX = x;
        scaleY = y;
    }

    @Override
    public float getPixelScaleFactorX() {
        return scaleX;
    }

    @Override
    public float getPixelScaleFactorY() {
        return scaleY;
    }

    @Override
    public void clear() {
        clear(Color.TRANSPARENT);
    }

    @Override
    public void clear(Color color) {
        RasterPaint p = batch.rect(clip, CompositeMode.SRC, false, 0, 0, full.width, full.height, 0, 0, 0);
        if (p != null)
            p.solid(color.getIntArgbPre(), 255);
        target.clearDepth(clip);
        if (!clipped || !color.isOpaque())
            target.setOpaque(color.isOpaque());
    }

    @Override
    public void clearQuad(float x1, float y1, float x2, float y2) {
        var tx = planeTransform();
        if (tx == null)
            return;
        RasterPaint p = quad(tx, x1, y1, x2, y2, CompositeMode.CLEAR);
        if (p != null)
            p.solid(0, 255);
        target.setOpaque(false);
    }

    // A plane at constant clip depth projects to an affine transform, even
    // under a perspective camera. Leave the model transform intact for meshes.
    private BaseTransform planeTransform() {
        if (!(camera instanceof NGPerspectiveCamera))
            return tx;
        var p = camera.getProjViewTx(null);
        p.scale(camera.getViewWidth() / full.width, camera.getViewHeight() / full.height, 1).mul(tx);
        // The camera rotates by pi around X, leaving round-off in the Y coefficients.
        if (Math.abs(p.get(8)) > 1e-12 || Math.abs(p.get(9)) > 1e-12 ||
                Math.abs(p.get(12)) > 1e-12 || Math.abs(p.get(13)) > 1e-12)
            return tx;
        double w = p.get(15);
        if (w <= 0 || Math.abs(p.get(11)) > w)
            return null;
        double sx = full.width / (2 * w), sy = -full.height / (2 * w);
        return BaseTransform.getInstance(sx * p.get(0), sy * p.get(4), sx * p.get(1), sy * p.get(5),
                sx * (p.get(3) + w), sy * (p.get(7) - w));
    }

    private static boolean axisAligned(BaseTransform tx) {
        return tx.getMxy() == 0 && tx.getMyx() == 0;
    }

    private RasterPaint quad(BaseTransform tx, float x, float y, float x2, float y2, CompositeMode composite) {
        if (axisAligned(tx)) {
            double a = tx.getMxx() * x + tx.getMxt(), b = tx.getMyy() * y + tx.getMyt();
            double c = tx.getMxx() * x2 + tx.getMxt(), d = tx.getMyy() * y2 + tx.getMyt();
            return batch.rect(clip, composite, aa, Math.min(a, c), Math.min(b, d), Math.max(a, c), Math.max(b, d), 0, 0,
                    0);
        }
        rect.setRoundRect(Math.min(x, x2), Math.min(y, y2), Math.abs(x2 - x), Math.abs(y2 - y), 0, 0);
        return batch.path(clip, composite, coverage(tx, rect, null));
    }

    private PathCoverageCache.Coverage coverage(BaseTransform tx, Shape shape, BasicStroke outline) {
        return context.paths.get(shape, outline, tx, full.width, full.height, aa);
    }

    private void preparePaint() {
        if (paint instanceof ImagePattern image) {
            pattern = (SWTexture) target.factory.getCachedTexture(image.getImage(), WrapMode.REPEAT);
        }
    }

    private void apply(BaseTransform tx, RasterPaint p, float x, float y, float w, float h) {
        try {
            if (p == null)
                return;
            if (nodeBounds != null) {
                x = nodeBounds.getMinX();
                y = nodeBounds.getMinY();
                w = nodeBounds.getWidth();
                h = nodeBounds.getHeight();
            }
            if (paint instanceof Color solid)
                p.solid(solid.getIntArgbPre(), alpha);
            else if (paint instanceof Gradient gradient)
                p.gradient(gradient, context.gradients, tx, x, y, w, h, alpha);
            else if (pattern != null)
                p.pattern((ImagePattern) paint, pattern, tx, x, y, w, h, alpha);
            else
                p.solid(0, 255);
        } finally {
            if (pattern != null) {
                pattern.unlock();
                pattern = null;
            }
        }
    }

    private void path(Shape shape, BasicStroke outline) {
        var tx = planeTransform();
        if (tx == null)
            return;
        RasterPaint p;
        if (shape instanceof Path2D path && PathCoverageCache.canBatch(path, outline)) {
            preparePaint();
            p = batch.path(clip, mode, path, outline, tx, aa);
        } else {
            var coverage = coverage(tx, shape, outline);
            if (coverage == null)
                return;
            preparePaint();
            p = batch.path(clip, mode, coverage);
        }
        if (paint.isProportional() && nodeBounds == null) {
            var b = shape.getBounds();
            apply(tx, p, b.getMinX(), b.getMinY(), b.getWidth(), b.getHeight());
        } else
            apply(tx, p, 0, 0, 1, 1);
    }

    @Override
    public void fill(Shape shape) {
        if (shape instanceof RoundRectangle2D r)
            fillRoundRect(r.x, r.y, r.width, r.height, r.arcWidth, r.arcHeight);
        else if (shape instanceof Ellipse2D e)
            fillEllipse(e.x, e.y, e.width, e.height);
        else
            path(shape, null);
    }

    @Override
    public void draw(Shape shape) {
        if (shape instanceof RoundRectangle2D r)
            drawRoundRect(r.x, r.y, r.width, r.height, r.arcWidth, r.arcHeight);
        else if (shape instanceof Ellipse2D e)
            drawEllipse(e.x, e.y, e.width, e.height);
        else if (shape instanceof Line2D l)
            drawLine(l.x1, l.y1, l.x2, l.y2);
        else
            path(shape, stroke);
    }

    @Override
    public void fillQuad(float x, float y, float x2, float y2) {
        var tx = planeTransform();
        if (tx == null)
            return;
        preparePaint();
        apply(tx, quad(tx, x, y, x2, y2, mode), x, y, x2 - x, y2 - y);
    }

    @Override
    public void fillRect(float x, float y, float w, float h) {
        if (w > 0 && h > 0)
            fillQuad(x, y, x + w, y + h);
    }

    @Override
    public void drawLine(float x, float y, float x2, float y2) {
        if (axisAligned(tx) && (x == x2 || y == y2) && stroke.getDashArray() == null &&
                stroke.getEndCap() != BasicStroke.CAP_ROUND && stroke.getType() == BasicStroke.TYPE_CENTERED) {
            float half = stroke.getLineWidth() * .5f;
            float cap = stroke.getEndCap() == BasicStroke.CAP_BUTT ? 0 : half;
            float dx = x == x2 ? half : cap, dy = x == x2 ? cap : half;
            fillQuad(Math.min(x, x2) - dx, Math.min(y, y2) - dy, Math.max(x, x2) + dx, Math.max(y, y2) + dy);
        } else {
            line.setLine(x, y, x2, y2);
            path(line, stroke);
        }
    }

    @Override
    public void drawRect(float x, float y, float w, float h) {
        drawRoundRect(x, y, w, h, 0, 0);
    }

    @Override
    public void fillRoundRect(float x, float y, float w, float h, float aw, float ah) {
        round(x, y, w, h, aw, ah, false, false);
    }

    @Override
    public void drawRoundRect(float x, float y, float w, float h, float aw, float ah) {
        round(x, y, w, h, aw, ah, true, false);
    }

    @Override
    public void fillEllipse(float x, float y, float w, float h) {
        round(x, y, w, h, w, h, false, true);
    }

    @Override
    public void drawEllipse(float x, float y, float w, float h) {
        round(x, y, w, h, w, h, true, true);
    }

    private void round(float x, float y, float w, float h, float aw, float ah, boolean outline, boolean oval) {
        // The raster command reserves a zero border for solid fills.
        if (w <= 0 || h <= 0 || (outline && stroke.getLineWidth() == 0))
            return;
        var tx = planeTransform();
        if (tx == null)
            return;
        double sx = Math.abs(tx.getMxx()), sy = Math.abs(tx.getMyy());
        if (!axisAligned(tx) || outline && (stroke.getDashArray() != null || sx != sy
                || (aw <= 0 || ah <= 0) && stroke.getLineJoin() != BasicStroke.JOIN_MITER)) {
            if (oval)
                ellipse.setFrame(x, y, w, h);
            else
                rect.setRoundRect(x, y, w, h, aw, ah);
            path(oval ? ellipse : rect, outline ? stroke : null);
            return;
        }
        double border = outline ? stroke.getLineWidth() * sx : 0;
        double expand = !outline ? 0 : switch (stroke.getType()) {
            case BasicStroke.TYPE_INNER -> 0;
            case BasicStroke.TYPE_OUTER -> border;
            default -> border * .5;
        };
        double l = tx.getMxx() * (tx.getMxx() < 0 ? x + w : x) + tx.getMxt();
        double t = tx.getMyy() * (tx.getMyy() < 0 ? y + h : y) + tx.getMyt();
        double rx = aw > 0 && ah > 0 ? aw * sx * .5 + expand : 0;
        double ry = aw > 0 && ah > 0 ? ah * sy * .5 + expand : 0;
        preparePaint();
        apply(tx, batch.rect(clip, mode, aa, l - expand, t - expand, l + w * sx + expand, t + h * sy + expand,
                rx, ry, border), x, y, w, h);
    }

    @Override
    public void drawString(GlyphList gl, FontStrike strike, float x, float y,
            Color selection, int start, int end) {
        var tx = planeTransform();
        if (tx == null)
            return;
        if (strike.getAAMode() == FontResource.AA_LCD &&
                (mode != CompositeMode.SRC_OVER || !(paint instanceof Color color) || !color.isOpaque()
                        || alpha != 255 || !tx.is2D())) {
            strike = strike.getFontResource().getStrike(strike.getSize(), strike.getTransform(),
                    FontResource.AA_GREYSCALE);
        }
        context.glyphs.draw(gl, strike, x, y, selection, start, end, tx, this);
    }

    @Override
    public void drawColorGlyph(GlyphList gl, FontStrike strike, float x, float y,
            Color selection, int start, int end) {
        drawString(gl, strike, x, y, selection, start, end);
    }

    @Override
    public Color foreground() {
        return paint instanceof Color color ? color : Color.BLACK;
    }

    @Override
    public void glyph(int x, int y, int width, int height, byte[] pixels, int count, Color override) {
        if (override == null && count != 4)
            preparePaint();
        RasterPaint p = batch.glyph(clip, mode, x, y, width, height, pixels, count, alpha);
        if (override != null || count == 4) {
            if (p != null)
                p.solid(override == null ? 0 : override.getIntArgbPre(), alpha);
        } else
            apply(planeTransform(), p, x, y, width, height);
    }

    private Object sourceData(SWTexture source) {
        if (source instanceof SWRTTexture rt)
            rt.flush();
        Object data = source.data();
        // A different context can recycle the source before this batch is flushed.
        if (source.factory.context != context || data == target.data())
            return data instanceof int[] pixels ? context.snapshot(pixels) : ((byte[]) data).clone();
        return data;
    }

    @Override
    public void drawTexture(Texture texture, float x, float y, float w, float h) {
        drawTexture(texture, x, y, x + w, y + h, 0, 0, w, h);
    }

    @Override
    public void drawTexture(Texture texture, float x, float y, float x2, float y2,
            float sx, float sy, float sx2, float sy2) {
        drawTextureVO(texture, 1, 1, x, y, x2, y2, sx, sy, sx2, sy2);
    }

    @Override
    public void drawTextureVO(Texture texture, float top, float bottom, float x, float y, float x2, float y2,
            float sx, float sy, float sx2, float sy2) {
        var tx = planeTransform();
        if (tx == null)
            return;
        var source = (SWTexture) texture;
        Object data = sourceData(source);
        var p = quad(tx, x, y, x2, y2, mode);
        if (p != null)
            p.image(source, data, tx, alpha, x, y, x2 - x, y2 - y,
                    sx, sy, sx2 - sx, sy2 - sy, top, bottom);
    }

    @Override
    public void drawTextureRaw(Texture texture, float x, float y, float x2, float y2,
            float u, float v, float u2, float v2) {
        int w = texture.getPhysicalWidth(), h = texture.getPhysicalHeight();
        drawTexture(texture, x, y, x2, y2, u * w, v * h, u2 * w, v2 * h);
    }

    @Override
    public void drawMappedTextureRaw(Texture texture, float x, float y, float x2, float y2,
            float u, float v, float u1, float v1, float u2, float v2, float u3, float v3) {
        var tx = planeTransform();
        if (tx == null)
            return;
        var source = (SWTexture) texture;
        Object data = sourceData(source);
        var p = quad(tx, x, y, x2, y2, mode);
        if (p != null)
            p.mapped(source, data, tx, alpha, x, y, x2 - x, y2 - y, u, v, u1, v1, u2, v2, u3, v3);
    }

    @Override
    public void drawTexture3SliceH(Texture src, float x, float y, float r, float b,
            float sx, float sy, float sr, float sb,
            float a, float c, float sa, float sc) {
        drawTexture(src, x, y, a, b, sx, sy, sa, sb);
        drawTexture(src, a, y, c, b, sa, sy, sc, sb);
        drawTexture(src, c, y, r, b, sc, sy, sr, sb);
    }

    @Override
    public void drawTexture3SliceV(Texture src, float x, float y, float r, float b,
            float sx, float sy, float sr, float sb,
            float a, float c, float sa, float sc) {
        drawTexture(src, x, y, r, a, sx, sy, sr, sa);
        drawTexture(src, x, a, r, c, sx, sa, sr, sc);
        drawTexture(src, x, c, r, b, sx, sc, sr, sb);
    }

    @Override
    public void drawTexture9Slice(Texture src, float x, float y, float r, float b,
            float sx, float sy, float sr, float sb,
            float a, float u, float c, float v, float sa, float su, float sc, float sv) {
        drawTexture3SliceH(src, x, y, r, u, sx, sy, sr, su, a, c, sa, sc);
        drawTexture3SliceH(src, x, u, r, v, sx, su, sr, sv, a, c, sa, sc);
        drawTexture3SliceH(src, x, v, r, b, sx, sv, sr, sb, a, c, sa, sc);
    }

    @Override
    public void blit(RTTexture source, RTTexture destination,
            int sx, int sy, int sr, int sb, int x, int y, int r, int b) {
        var dest = destination == null ? target : (SWRTTexture) destination;
        var src = (SWRTTexture) source;
        int[] data = src.getPixels();
        if (src == dest || src.factory != dest.factory)
            data = dest.factory.context.snapshot(data);
        blitBounds.setBounds(0, 0, dest.getContentWidth(), dest.getContentHeight());
        var p = dest.commands().rect(blitBounds,
                CompositeMode.SRC, false, x, y, r, b, 0, 0, 0);
        if (p != null)
            p.image(src, data, BaseTransform.IDENTITY_TRANSFORM, 255, x, y, r - x, b - y,
                    sx, sy, sr - sx, sb - sy, 1, 1);
    }

    @Override
    public boolean canReadBack() {
        return true;
    }

    @Override
    public RTTexture readBack(Rectangle view) {
        int width = Math.max(1, view.width), height = Math.max(1, view.height);
        var output = context.acquireReadback(target.factory, width, height);
        if (output == null)
            return null;
        int[] src = target.getPixels(), dst = output.getPixels();
        int start = Math.max(0, view.x), end = Math.min(full.width, view.x + view.width);
        int top = Math.max(0, view.y), bottom = Math.min(full.height, view.y + view.height);
        if (end - start != width || bottom - top != height)
            java.util.Arrays.fill(dst, 0);
        if (start < end) {
            for (int y = top; y < bottom; y++) {
                System.arraycopy(src, y * target.getPhysicalWidth() + start,
                        dst, (y - view.y) * width + start - view.x, end - start);
            }
        }
        return output;
    }

    @Override
    public void releaseReadBackBuffer(RTTexture view) {
        if (view != null)
            context.releaseReadback((SWRTTexture) view);
    }
}
