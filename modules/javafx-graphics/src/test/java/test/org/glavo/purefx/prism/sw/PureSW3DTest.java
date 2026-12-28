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

import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.Vec3d;
import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.javafx.sg.prism.NGDefaultCamera;
import com.sun.javafx.sg.prism.NGParallelCamera;
import com.sun.prism.Graphics;
import com.sun.prism.Image;
import com.sun.prism.MeshView;
import com.sun.prism.PhongMaterial;
import com.sun.prism.Texture;
import com.sun.prism.TextureMap;
import com.sun.prism.impl.BaseMesh;
import com.sun.prism.paint.Color;
import org.glavo.purefx.internal.prism.sw.PureSWRTTexture;
import org.glavo.purefx.internal.prism.sw.PureSWResourceFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PureSW3DTest {
    private static final int SIZE = 128;
    private static final float Q = (float) Math.sqrt(.5);
    private final PureSWResourceFactory factory = new PureSWResourceFactory(null);
    private final BaseMesh mesh = (BaseMesh) factory.createMesh();
    private final MeshView view = factory.createMeshView(mesh);
    private final PhongMaterial material = factory.createPhongMaterial();
    private final PureSWRTTexture target = factory.createRTTexture(SIZE, SIZE, Texture.WrapMode.CLAMP_TO_EDGE);
    private final Graphics g = target.createGraphics();

    PureSW3DTest() {
        g.setDepthBuffer(true);
        g.setDepthTest(true);
        view.setMaterial(material);
        view.setAmbientLight(1, 1, 1);
        float[] vertices = {
            0, SIZE, 0, 0, 1, 0, Q, 0, Q,
            SIZE, SIZE, 0, 1, 1, 0, Q, 0, Q,
            SIZE, 0, 0, 1, 0, 0, Q, 0, Q,
            0, 0, 0, 0, 0, 0, Q, 0, Q
        };
        assertTrue(mesh.buildNativeGeometry(vertices, vertices.length, new short[] { 0, 1, 2, 2, 3, 0 }, 6));
    }

    @AfterEach
    void dispose() {
        g.sync();
        target.dispose();
        view.dispose();
        material.dispose();
        mesh.dispose();
        factory.dispose();
    }

    private void layer(int z, float red, float green, float blue, float alpha) {
        g.setTransform(null);
        g.translate(0, 0, z);
        material.setDiffuseColor(red, green, blue, alpha);
        view.render(g);
    }

    private int pixel(int x, int y) {
        return target.getPixels()[y * SIZE + x];
    }

    @Test
    void sortsTransparencyAndCoversSharedEdgesOnceAcrossTiles() {
        g.clear(Color.BLACK);
        layer(-10, 1, 0, 0, .5f);
        layer(10, 0, 0, 1, .5f);
        layer(20, 0, 1, 0, 1);
        layer(30, 1, 1, 1, .5f);
        for (int pixel : target.getPixels())
            assertEquals(0xff803f40, pixel);
        g.setDepthTest(false);
        layer(-10, 1, 0, 0, 1);
        layer(10, 0, 0, 1, 1);
        assertEquals(0xff0000ff, pixel(32, 32));
    }

    @Test
    void clearsOnlyClippedDepthAndPreserves2DOrder() {
        layer(-5, 1, 0, 0, 1);
        g.setClipRect(new Rectangle(60, 60, 8, 8));
        g.clear();
        g.setClipRect(null);
        layer(5, 0, 1, 0, 1);
        g.setPaint(Color.BLUE);
        g.fillRect(63, 63, 2, 2);
        assertEquals(0xffff0000, pixel(59, 60));
        assertEquals(0xff00ff00, pixel(60, 60));
        assertEquals(0xff0000ff, pixel(64, 64));
        assertEquals(0xff00ff00, pixel(67, 67));
        assertEquals(0xffff0000, pixel(68, 67));
    }

    @Test
    void clipsNearPlaneAndHonorsCullAndWireframe() {
        g.setTransform3D(1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1, -SIZE);
        view.render(g);
        assertEquals(0, pixel(63, 50));
        assertEquals(0xffffffff, pixel(64, 50));
        g.clear();
        view.setCullingMode(MeshView.CULL_FRONT);
        layer(0, 1, 1, 1, 1);
        assertEquals(0, pixel(32, 32));
        view.setCullingMode(MeshView.CULL_NONE);
        view.setWireframe(true);
        view.render(g);
        assertEquals(0xffffffff, pixel(0, 32));
        assertEquals(0, pixel(32, 32));
    }

    @Test
    void correctsTextureCoordinatesBeforeSampling() {
        var camera = new NGParallelCamera();
        camera.setViewWidth(SIZE);
        camera.setViewHeight(SIZE);
        camera.setProjViewTransform(new GeneralTransform3D().set(new double[] {
            1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1, 1
        }));
        g.setCamera(camera);
        float[] vertices = {
            -1, -1, 0, .25f, .5f, 0, Q, 0, Q,
            3, -3, 2, .75f, .5f, 0, Q, 0, Q,
            -1, 1, 0, .25f, .5f, 0, Q, 0, Q
        };
        assertTrue(mesh.buildNativeGeometry(vertices, vertices.length, new int[] { 0, 1, 2 }, 3));
        var map = new TextureMap(PhongMaterial.MapType.DIFFUSE);
        map.setImage(Image.fromIntArgbPreData(new int[] { 0xffff0000, 0xff0000ff }, 2, 1));
        material.setTextureMap(map);
        view.render(g);
        // Screen-space weight at the blue vertex is about 1/2, corrected weight is about 1/4.
        int argb = pixel(63, 96);
        assertEquals(191, argb >> 16 & 255, 2);
        assertEquals(64, argb & 255, 2);
        map.getImage().setArgb(0, 0, 0xff00ff00);
        view.render(g);
        assertEquals(191, pixel(63, 96) >> 8 & 255, 2);
    }

    @Test
    void computesBlinnPhongHighlightsAndPointLightAttenuation() {
        g.setCamera(new NGDefaultCamera());
        g.getCameraNoClone().setPosition(new Vec3d(32.5, 32.5, -20));
        view.setAmbientLight(0, 0, 0);
        view.setLight(0, 32.5f, 32.5f, -10, 1, 1, 1, 1, 1, .1f, 0, 1, 30, 0, 0, 1, 0, 180, 0);
        material.setSpecularColor(true, 0, 1, 0, 32);
        layer(0, 1, 0, 0, 1);
        int pixel = pixel(32, 32);
        assertEquals(128, pixel >> 16 & 255, 1);
        assertEquals(128, pixel >> 8 & 255, 1);
        assertEquals(0xff000000, pixel(90, 90));
    }
}
