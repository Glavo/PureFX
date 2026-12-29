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

package org.glavo.purefx.internal.prism.hal.metal;

import org.glavo.purefx.internal.glass.macos.internal.MacOSObjC;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.Arrays;
import java.util.List;

import static java.lang.foreign.MemoryLayout.structLayout;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// Metal's additional by-value arguments to objc_msgSend. All return values are scalar.
public final class MetalCalls {
    private static final StructLayout SIZE = structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG);
    private static final StructLayout SCISSOR = structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
    private static final StructLayout VIEWPORT = structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE,
            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);
    private static final StructLayout CLEAR = structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);

    enum Operation {
        DEVICE(FunctionDescriptor.of(ADDRESS)),
        ALLOCATE(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG)),
        BIND_BUFFER(message(ADDRESS, JAVA_LONG, JAVA_LONG)),
        VIEW(message(VIEWPORT)),
        CLIP(message(SCISSOR)),
        COLOR(message(CLEAR)),
        DRAW(message(JAVA_LONG, JAVA_LONG, JAVA_LONG, ADDRESS, JAVA_LONG)),
        TRIANGLE(message(JAVA_LONG, JAVA_LONG, JAVA_LONG)),
        UPLOAD(message(ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, SIZE, ADDRESS, JAVA_LONG, JAVA_LONG, SIZE)),
        DOWNLOAD(message(ADDRESS, JAVA_LONG, JAVA_LONG, SIZE, SIZE, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG));

        final FunctionDescriptor descriptor;

        Operation(FunctionDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        private static FunctionDescriptor message(MemoryLayout... parameters) {
            return FunctionDescriptor.ofVoid(ADDRESS, ADDRESS).appendArgumentLayouts(parameters);
        }
    }

    private MetalCalls() {}

    /// Enumerates the ABI without loading Apple frameworks on the build host.
    public static List<FunctionDescriptor> downcalls() {
        return Arrays.stream(Operation.values()).map(op -> op.descriptor).toList();
    }

    private static final class Native {
        static MethodHandle link(MemorySegment address, Operation op) {
            return Linker.nativeLinker().downcallHandle(address, op.descriptor);
        }
    }

    private static final class MetalFramework {
        static final SymbolLookup LOOKUP = SymbolLookup.libraryLookup(
                "/System/Library/Frameworks/Metal.framework/Metal", Arena.global());
    }

    private static final class DeviceHolder {
        static final MethodHandle MH = Native.link(
                MetalFramework.LOOKUP.find("MTLCreateSystemDefaultDevice").orElseThrow(), Operation.DEVICE);
    }

    private static final class AllocateHolder {
        static final MemorySegment SEL = sel("newBufferWithLength:options:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.ALLOCATE);
    }

    private static final class BindBufferHolder {
        static final MemorySegment SEL_VERTEX_BYTES = sel("setVertexBytes:length:atIndex:");
        static final MemorySegment SEL_FRAGMENT_BYTES = sel("setFragmentBytes:length:atIndex:");
        static final MemorySegment SEL_VERTEX_BUFFER = sel("setVertexBuffer:offset:atIndex:");
        static final MemorySegment SEL_FRAGMENT_BUFFER = sel("setFragmentBuffer:offset:atIndex:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.BIND_BUFFER);
    }

    private static final class ViewHolder {
        static final MemorySegment SEL = sel("setViewport:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.VIEW);
    }

    private static final class ClipHolder {
        static final MemorySegment SEL = sel("setScissorRect:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.CLIP);
    }

    private static final class ColorHolder {
        static final MemorySegment SEL = sel("setClearColor:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.COLOR);
    }

    private static final class DrawHolder {
        static final MemorySegment SEL = sel("drawIndexedPrimitives:indexCount:indexType:indexBuffer:indexBufferOffset:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.DRAW);
    }

    private static final class TriangleHolder {
        static final MemorySegment SEL = sel("drawPrimitives:vertexStart:vertexCount:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.TRIANGLE);
    }

    private static final class UploadHolder {
        static final MemorySegment SEL = sel("copyFromBuffer:sourceOffset:sourceBytesPerRow:sourceBytesPerImage:"
                + "sourceSize:toTexture:destinationSlice:destinationLevel:destinationOrigin:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.UPLOAD);
    }

    private static final class DownloadHolder {
        static final MemorySegment SEL = sel("copyFromTexture:sourceSlice:sourceLevel:sourceOrigin:sourceSize:"
                + "toBuffer:destinationOffset:destinationBytesPerRow:destinationBytesPerImage:");
        static final MethodHandle MH = Native.link(MacOSObjC.symbol("objc_msgSend"), Operation.DOWNLOAD);
    }

    static MemorySegment defaultDevice() {
        try {
            return (MemorySegment) DeviceHolder.MH.invokeExact();
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.DEVICE, failure);
        }
    }

    static MemorySegment buffer(MemorySegment device, long length) {
        try {
            return require((MemorySegment) AllocateHolder.MH.invokeExact(
                    device, AllocateHolder.SEL, length, 0L), "shared buffer");
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.ALLOCATE, failure);
        }
    }

    static void setVertexBytes(MemorySegment encoder, MemorySegment bytes, long length, long index) {
        try {
            BindBufferHolder.MH.invokeExact(encoder, BindBufferHolder.SEL_VERTEX_BYTES, bytes, length, index);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.BIND_BUFFER, failure);
        }
    }

    static void setFragmentBytes(MemorySegment encoder, MemorySegment bytes, long length, long index) {
        try {
            BindBufferHolder.MH.invokeExact(encoder, BindBufferHolder.SEL_FRAGMENT_BYTES, bytes, length, index);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.BIND_BUFFER, failure);
        }
    }

    static void setVertexBuffer(MemorySegment encoder, MemorySegment buffer, long offset, long index) {
        try {
            BindBufferHolder.MH.invokeExact(encoder, BindBufferHolder.SEL_VERTEX_BUFFER, buffer, offset, index);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.BIND_BUFFER, failure);
        }
    }

    static void setFragmentBuffer(MemorySegment encoder, MemorySegment buffer, long offset, long index) {
        try {
            BindBufferHolder.MH.invokeExact(encoder, BindBufferHolder.SEL_FRAGMENT_BUFFER, buffer, offset, index);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.BIND_BUFFER, failure);
        }
    }

    static void setViewport(MemorySegment encoder, MemorySegment viewport) {
        try {
            ViewHolder.MH.invokeExact(encoder, ViewHolder.SEL, viewport);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.VIEW, failure);
        }
    }

    static void setScissor(MemorySegment encoder, MemorySegment scissor) {
        try {
            ClipHolder.MH.invokeExact(encoder, ClipHolder.SEL, scissor);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.CLIP, failure);
        }
    }

    static void setClearColor(MemorySegment attachment, MemorySegment color) {
        try {
            ColorHolder.MH.invokeExact(attachment, ColorHolder.SEL, color);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.COLOR, failure);
        }
    }

    static void drawIndexed(MemorySegment encoder, long primitiveType, long indexCount, long indexType,
            MemorySegment indexBuffer, long indexBufferOffset) {
        try {
            DrawHolder.MH.invokeExact(encoder, DrawHolder.SEL, primitiveType, indexCount, indexType,
                    indexBuffer, indexBufferOffset);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.DRAW, failure);
        }
    }

    static void drawTriangles(MemorySegment encoder, long primitiveType, long vertexStart, long vertexCount) {
        try {
            TriangleHolder.MH.invokeExact(encoder, TriangleHolder.SEL, primitiveType, vertexStart, vertexCount);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.TRIANGLE, failure);
        }
    }

    static void upload(MemorySegment blit, MemorySegment staging, long srcOffset, long bytesPerRow,
            long bytesPerImage, MemorySegment srcSize, MemorySegment texture, long dstSlice, long dstLevel,
            MemorySegment dstOrigin) {
        try {
            UploadHolder.MH.invokeExact(blit, UploadHolder.SEL, staging, srcOffset, bytesPerRow, bytesPerImage,
                    srcSize, texture, dstSlice, dstLevel, dstOrigin);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.UPLOAD, failure);
        }
    }

    static void download(MemorySegment blit, MemorySegment texture, long srcSlice, long srcLevel,
            MemorySegment srcOrigin, MemorySegment srcSize, MemorySegment staging, long dstOffset,
            long bytesPerRow, long bytesPerImage) {
        try {
            DownloadHolder.MH.invokeExact(blit, DownloadHolder.SEL, texture, srcSlice, srcLevel, srcOrigin,
                    srcSize, staging, dstOffset, bytesPerRow, bytesPerImage);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + Operation.DOWNLOAD, failure);
        }
    }

    private static final class Selectors {
        static final MemorySegment SET_PIPELINE = sel("setRenderPipelineState:");
        static final MemorySegment SET_DEPTH = sel("setDepthStencilState:");
        static final MemorySegment SET_WINDING = sel("setFrontFacingWinding:");
        static final MemorySegment SET_CULL = sel("setCullMode:");
        static final MemorySegment SET_FILL = sel("setTriangleFillMode:");
        static final MemorySegment SET_FRAGMENT_TEXTURE = sel("setFragmentTexture:atIndex:");
        static final MemorySegment SET_FRAGMENT_SAMPLER = sel("setFragmentSamplerState:atIndex:");
        static final MemorySegment OBJECT_AT = sel("objectAtIndexedSubscript:");
    }

    static void setRenderPipelineState(MemorySegment encoder, MemorySegment state) {
        sendSel(encoder, Selectors.SET_PIPELINE, state);
    }

    static void setDepthStencilState(MemorySegment encoder, MemorySegment state) {
        sendSel(encoder, Selectors.SET_DEPTH, state);
    }

    static void setFrontFacingWinding(MemorySegment encoder, long winding) {
        sendSel(encoder, Selectors.SET_WINDING, winding);
    }

    static void setCullMode(MemorySegment encoder, long mode) {
        sendSel(encoder, Selectors.SET_CULL, mode);
    }

    static void setTriangleFillMode(MemorySegment encoder, long mode) {
        sendSel(encoder, Selectors.SET_FILL, mode);
    }

    static void setFragmentTexture(MemorySegment encoder, MemorySegment texture, long unit) {
        sendSel(encoder, Selectors.SET_FRAGMENT_TEXTURE, texture, unit);
    }

    static void setFragmentSamplerState(MemorySegment encoder, MemorySegment sampler, long unit) {
        sendSel(encoder, Selectors.SET_FRAGMENT_SAMPLER, sampler, unit);
    }

    static void property(MemorySegment receiver, String selector, long value) {
        msg("vl", receiver, selector, value);
    }

    static MemorySegment at(MemorySegment array, long index) {
        return ptrSel(array, Selectors.OBJECT_AT, index);
    }

    static MemorySegment descriptor(String type) {
        return require(ptr(cls(type), "new"), type);
    }

    static MemorySegment require(MemorySegment value, String label) {
        if (value.address() == 0)
            throw new IllegalStateException("Cannot create Metal " + label);
        return value;
    }

    static MemorySegment checked(MemorySegment result, MemorySegment error, String label) {
        if (result.address() != 0)
            return result;
        var cause = error.get(ADDRESS, 0);
        throw new IllegalStateException("Cannot compile " + label + ": " + text(ptr(cause, "localizedDescription")));
    }

    static void release(MemorySegment value) {
        if (value != null && value.address() != 0)
            send(value, "release");
    }
}
