/*
 * Copyright (c) 2009, 2024, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package com.sun.javafx.iio.jpeg;

import com.sun.javafx.iio.ImageFrame;
import com.sun.javafx.iio.ImageMetadata;
import com.sun.javafx.iio.ImageStorage.ImageType;
import com.sun.javafx.iio.common.ImageLoaderImpl;
import com.sun.javafx.iio.common.ImageTools;
import org.glavo.purefx.internal.iio.jpeg.JPEGDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

public final class JPEGImageLoader extends ImageLoaderImpl {
    private JPEGDecoder decoder;

    JPEGImageLoader(InputStream input) throws IOException {
        super(JPEGDescriptor.getInstance());
        if (input == null) {
            throw new IllegalArgumentException("input == null!");
        }
        decoder = new JPEGDecoder(input);
    }

    @Override
    public synchronized void dispose() {
        decoder = null;
    }

    @Override
    public ImageFrame load(int imageIndex, double width, double height, boolean preserveAspectRatio,
                           boolean smooth, float screenPixelScale, float imagePixelScale) throws IOException {
        ImageTools.validateMaxDimensions(width, height, imagePixelScale);
        if (imageIndex != 0) {
            return null;
        }

        JPEGDecoder image;
        synchronized (this) {
            if (decoder == null) {
                throw new IllegalStateException("JPEG loader is disposed or has already been used");
            }
            image = decoder;
            decoder = null;
        }
        int[] size = ImageTools.computeDimensions(image.width(), image.height(),
                (int) (width * imagePixelScale), (int) (height * imagePixelScale), preserveAspectRatio);
        ImageMetadata metadata = new ImageMetadata(null, true, null, null, null, null, null,
                size[0], size[1], null, null, null);
        updateImageMetadata(metadata);
        updateImageProgress(0);
        ByteBuffer pixels = ByteBuffer.wrap(image.decode(size[0], size[1], this::updateImageProgress));
        if (image.width() != size[0] || image.height() != size[1]) {
            pixels = ImageTools.scaleImage(pixels, image.width(), image.height(), image.bands(),
                    size[0], size[1], smooth);
        }
        updateImageProgress(100);
        return new ImageFrame(image.bands() == 1 ? ImageType.GRAY : ImageType.RGB, pixels,
                size[0], size[1], size[0] * image.bands(), imagePixelScale, metadata);
    }
}
