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

package org.glavo.purefx.internal.prism.hal.d3d11;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.*;

/// COM slot signatures include the interface pointer. Class loading never opens a DLL.
/// Each unique ABI shape lives in a lazy `static final` holder so C2 constant-folds `invokeExact`.
public enum Call {
    D3D11CreateDevice("d3d11.dll", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS,
            ADDRESS, ADDRESS),
    CreateDXGIFactory1("dxgi.dll", JAVA_INT, ADDRESS, ADDRESS),
    EnumAdapters1(12, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS),
    GetDesc1(10, JAVA_INT, ADDRESS, ADDRESS),
    D3DCompile("d3dcompiler_47.dll", JAVA_INT, ADDRESS, Size.LAYOUT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS,
            JAVA_INT, JAVA_INT, ADDRESS, ADDRESS),
    Release(2, JAVA_INT, ADDRESS),
    GetBufferPointer(3, ADDRESS, ADDRESS),
    GetBufferSize(4, Size.LAYOUT, ADDRESS),
    CreateBuffer(3, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateTexture2D(5, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateShaderResourceView(7, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateRenderTargetView(9, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateDepthStencilView(10, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateInputLayout(11, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, Size.LAYOUT, ADDRESS),
    CreateVertexShader(12, JAVA_INT, ADDRESS, ADDRESS, Size.LAYOUT, ADDRESS, ADDRESS),
    CreatePixelShader(15, JAVA_INT, ADDRESS, ADDRESS, Size.LAYOUT, ADDRESS, ADDRESS),
    CreateBlendState(20, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    CreateDepthStencilState(21, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    CreateRasterizerState(22, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    CreateSamplerState(23, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    OpenSharedResource(28, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    CreateQuery(24, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    VSSetConstantBuffers(7, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    PSSetShaderResources(8, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    PSSetShader(9, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    PSSetSamplers(10, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    VSSetShader(11, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    DrawIndexed(12, null, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT),
    Map(14, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS),
    Unmap(15, null, ADDRESS, ADDRESS, JAVA_INT),
    PSSetConstantBuffers(16, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    IASetInputLayout(17, null, ADDRESS, ADDRESS),
    IASetVertexBuffers(18, null, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS),
    IASetIndexBuffer(19, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    IASetPrimitiveTopology(24, null, ADDRESS, JAVA_INT),
    End(28, null, ADDRESS, ADDRESS),
    GetData(29, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    OMSetRenderTargets(33, null, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    OMSetBlendState(35, null, ADDRESS, ADDRESS, ADDRESS, JAVA_INT),
    OMSetDepthStencilState(36, null, ADDRESS, ADDRESS, JAVA_INT),
    RSSetState(43, null, ADDRESS, ADDRESS),
    RSSetViewports(44, null, ADDRESS, JAVA_INT, ADDRESS),
    RSSetScissorRects(45, null, ADDRESS, JAVA_INT, ADDRESS),
    CopySubresourceRegion(46, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT,
            ADDRESS),
    CopyResource(47, null, ADDRESS, ADDRESS, ADDRESS),
    UpdateSubresource(48, null, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, JAVA_INT),
    ClearRenderTargetView(50, null, ADDRESS, ADDRESS, ADDRESS),
    ClearDepthStencilView(53, null, ADDRESS, ADDRESS, JAVA_INT, JAVA_FLOAT, JAVA_BYTE),
    ClearState(110, null, ADDRESS),
    Flush(111, null, ADDRESS),
    CreateSwapChain(10, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    Present(8, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT),
    CreateSwapChainForHwnd(15, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
    GetBuffer(9, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, ADDRESS),
    ResizeBuffers(13, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT),

    CheckMultisampleQualityLevels(30, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
    ResolveSubresource(57, null, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT);

    private static final class Size {
        static final MemoryLayout LAYOUT = ADDRESS.byteSize() == 4 ? JAVA_INT : JAVA_LONG;
    }

    private final Object binding;
    private final FunctionDescriptor descriptor;

    Call(Object binding, @Nullable MemoryLayout result, MemoryLayout... arguments) {
        this.binding = binding;
        descriptor = result == null ? FunctionDescriptor.ofVoid(arguments) : FunctionDescriptor.of(result, arguments);
    }

    public FunctionDescriptor signature() {
        return descriptor;
    }

    static boolean isCompilerLoaded() {
        return Native.compilerLoaded;
    }

    static @Nullable String detectedCompilerName() {
        for (String dll : Native.COMPILER_DLLS) {
            if (Files.isRegularFile(Native.SYSTEM_DIR.resolve(dll)))
                return dll;
        }
        return null;
    }

    static @Nullable String preferredCompilerName() {
        return Native.compilerLoaded ? Native.D3DCompilerLibrary.NAME : detectedCompilerName();
    }

    static boolean compilerAvailable() {
        return Native.D3DCompilerLibrary.SYMBOL != null;
    }

    static String compilerName() {
        return Native.D3DCompilerLibrary.NAME;
    }

    static boolean isD3D11Loaded() {
        return Native.d3d11Loaded;
    }

    static boolean isCompileResolved() {
        return Native.compileResolved;
    }

    static boolean isResizeBuffersResolved() {
        return Native.resizeBuffersResolved;
    }

    static boolean isComIntPPPPResolved() {
        return Native.comIntPPPPResolved;
    }

    private static final class Native {
        private static final String[] COMPILER_DLLS = { "d3dcompiler_47.dll", "d3dcompiler_43.dll" };
        private static final Path SYSTEM_DIR = Path.of(
                System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32");
        private static volatile boolean d3d11Loaded;
        private static volatile boolean compilerLoaded;
        private static volatile boolean compileResolved;
        private static volatile boolean resizeBuffersResolved;
        private static volatile boolean comIntPPPPResolved;

        private static final class D3D11Library {
            static final SymbolLookup LOOKUP;
            static {
                LOOKUP = openLibrary("d3d11.dll");
                d3d11Loaded = true;
            }
        }

        private static final class DXGILibrary {
            static final SymbolLookup LOOKUP = openLibrary("dxgi.dll");
        }

        private static final class D3DCompilerLibrary {
            static final @Nullable MemorySegment SYMBOL;
            static final @Nullable String NAME;

            static {
                WindowsABI.requireSupported();
                MemorySegment found = null;
                String loaded = null;
                for (String dll : COMPILER_DLLS) {
                    try {
                        var symbol = openLibrary(dll).find("D3DCompile");
                        if (symbol.isEmpty())
                            continue;
                        found = symbol.get();
                        loaded = dll;
                        break;
                    } catch (IllegalArgumentException | UnsatisfiedLinkError missing) {
                        // Older Windows releases may only provide the legacy compiler.
                    }
                }
                SYMBOL = found;
                NAME = loaded;
                compilerLoaded = found != null;
            }
        }

        @SuppressWarnings("restricted")
        private static SymbolLookup openLibrary(String dll) {
            WindowsABI.requireSupported();
            return SymbolLookup.libraryLookup(SYSTEM_DIR.resolve(dll), Arena.global());
        }

        @SuppressWarnings("restricted")
        private static MethodHandle downcall(@Nullable MemorySegment symbol, FunctionDescriptor descriptor) {
            WindowsABI.requireSupported();
            var linker = Linker.nativeLinker();
            return symbol == null
                    ? linker.downcallHandle(descriptor, WindowsABI.options())
                    : linker.downcallHandle(symbol, descriptor, WindowsABI.options());
        }

        private static MethodHandle com(FunctionDescriptor descriptor) {
            return downcall(null, descriptor);
        }

        private static MethodHandle dll(SymbolLookup lookup, Call call) {
            return downcall(lookup.find(call.name()).orElseThrow(), call.descriptor);
        }

        // DLL export holders.
        private static final class D3D11CreateDeviceHolder {
            static final MethodHandle MH = dll(D3D11Library.LOOKUP, D3D11CreateDevice);
        }

        private static final class CreateDXGIFactory1Holder {
            static final MethodHandle MH = dll(DXGILibrary.LOOKUP, CreateDXGIFactory1);
        }

        private static final class D3DCompileHolder {
            static final MethodHandle MH;
            static {
                var symbol = D3DCompilerLibrary.SYMBOL;
                if (symbol == null)
                    throw new UnsupportedOperationException("D3DCompile unavailable");
                var raw = downcall(symbol, D3DCompile.descriptor);
                MH = ADDRESS.byteSize() == 4
                        ? MethodHandles.explicitCastArguments(raw, raw.type().changeParameterType(1, long.class))
                        : raw;
                compileResolved = true;
            }
        }

        // Per-signature COM vtable holders (1-to-1 with typed dispatch overloads).
        private static final class ComIntP {
            static final MethodHandle MH = com(Release.descriptor);
        }

        private static final class ComPtrP {
            static final MethodHandle MH = com(GetBufferPointer.descriptor);
        }

        private static final class ComSizeP {
            static final MethodHandle MH;
            static {
                var raw = com(GetBufferSize.descriptor);
                MH = ADDRESS.byteSize() == 4 ? raw.asType(raw.type().changeReturnType(long.class)) : raw;
            }
        }

        private static final class ComIntPP {
            static final MethodHandle MH = com(GetDesc1.descriptor);
        }

        private static final class ComIntPIP {
            static final MethodHandle MH = com(EnumAdapters1.descriptor);
        }

        private static final class ComIntPPP {
            static final MethodHandle MH = com(CreateBlendState.descriptor);
        }

        private static final class ComIntPPPP {
            static final MethodHandle MH;
            static {
                MH = com(CreateBuffer.descriptor);
                comIntPPPPResolved = true;
            }
        }

        private static final class ComCreateInputLayout {
            static final MethodHandle MH;
            static {
                var raw = com(CreateInputLayout.descriptor);
                MH = ADDRESS.byteSize() == 4
                        ? MethodHandles.explicitCastArguments(raw, raw.type().changeParameterType(5, long.class))
                        : raw;
            }
        }

        private static final class ComCreateShader {
            static final MethodHandle MH;
            static {
                var raw = com(CreateVertexShader.descriptor);
                MH = ADDRESS.byteSize() == 4
                        ? MethodHandles.explicitCastArguments(raw, raw.type().changeParameterType(3, long.class))
                        : raw;
            }
        }

        private static final class ComIntPPIIIP {
            static final MethodHandle MH = com(Map.descriptor);
        }

        private static final class ComIntPPPII {
            static final MethodHandle MH = com(GetData.descriptor);
        }

        private static final class ComIntPII {
            static final MethodHandle MH = com(Present.descriptor);
        }

        private static final class ComIntPPPPPPP {
            static final MethodHandle MH = com(CreateSwapChainForHwnd.descriptor);
        }

        private static final class ComIntPIPP {
            static final MethodHandle MH = com(GetBuffer.descriptor);
        }

        private static final class ComIntPIIIII {
            static final MethodHandle MH;
            static {
                MH = com(ResizeBuffers.descriptor);
                resizeBuffersResolved = true;
            }
        }

        private static final class ComIntPIIP {
            static final MethodHandle MH = com(CheckMultisampleQualityLevels.descriptor);
        }

        private static final class ComVoidP {
            static final MethodHandle MH = com(ClearState.descriptor);
        }

        private static final class ComVoidPI {
            static final MethodHandle MH = com(IASetPrimitiveTopology.descriptor);
        }

        private static final class ComVoidPP {
            static final MethodHandle MH = com(IASetInputLayout.descriptor);
        }

        private static final class ComVoidPPI {
            static final MethodHandle MH = com(Unmap.descriptor);
        }

        private static final class ComVoidPPP {
            static final MethodHandle MH = com(CopyResource.descriptor);
        }

        private static final class ComVoidPIP {
            static final MethodHandle MH = com(RSSetViewports.descriptor);
        }

        private static final class ComVoidPIIP {
            static final MethodHandle MH = com(VSSetConstantBuffers.descriptor);
        }

        private static final class ComVoidPPPI {
            static final MethodHandle MH = com(PSSetShader.descriptor);
        }

        private static final class ComVoidPIII {
            static final MethodHandle MH = com(DrawIndexed.descriptor);
        }

        private static final class ComVoidPIIPPP {
            static final MethodHandle MH = com(IASetVertexBuffers.descriptor);
        }

        private static final class ComVoidPPII {
            static final MethodHandle MH = com(IASetIndexBuffer.descriptor);
        }

        private static final class ComVoidPIPP {
            static final MethodHandle MH = com(OMSetRenderTargets.descriptor);
        }

        private static final class ComVoidPPIIIIPIP {
            static final MethodHandle MH = com(CopySubresourceRegion.descriptor);
        }

        private static final class ComVoidPPIPII {
            static final MethodHandle MH = com(UpdateSubresource.descriptor);
        }

        private static final class ComVoidPPIFB {
            static final MethodHandle MH = com(ClearDepthStencilView.descriptor);
        }

        private static final class ComVoidPPIPII_Resolve {
            static final MethodHandle MH = com(ResolveSubresource.descriptor);
        }
    }

    private static final class Slot {
        MemorySegment owner, entry;
    }

    private final ThreadLocal<Slot> last = ThreadLocal.withInitial(Slot::new);

    @SuppressWarnings("restricted")
    private MemorySegment fn(MemorySegment self) {
        if (self.address() == 0)
            throw new IllegalStateException("Null interface in " + name());
        var slot = last.get();
        if (slot.owner != self) {
            int index = (int) binding;
            long width = ADDRESS.byteSize();
            slot.entry = self.reinterpret(width).get(ADDRESS, 0)
                    .reinterpret(width * (index + 1)).getAtIndex(ADDRESS, index);
            slot.owner = self;
        }
        return slot.entry;
    }

    int checked(int hr) {
        if (hr < 0)
            throw new IllegalStateException(name() + " failed: 0x" + Integer.toHexString(hr));
        return hr;
    }

    @SuppressWarnings("restricted")
    static MemorySegment blob(MemorySegment pointer) {
        return GetBufferPointer.pointer(pointer).reinterpret(GetBufferSize.size(pointer));
    }

    int result(MemorySegment a0, int a1, MemorySegment a2, int a3, MemorySegment a4, int a5, int a6, MemorySegment a7,
            MemorySegment a8, MemorySegment a9) {
        try {
            return (int) Native.D3D11CreateDeviceHolder.MH.invokeExact(a0, a1, a2, a3, a4, a5, a6, a7, a8, a9);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, MemorySegment a1) {
        try {
            if (binding instanceof String)
                return (int) Native.CreateDXGIFactory1Holder.MH.invokeExact(a0, a1);
            return (int) Native.ComIntPP.MH.invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1) {
        checked(result(a0, a1));
    }

    int result(MemorySegment a0, int a1, MemorySegment a2) {
        try {
            return (int) Native.ComIntPIP.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, long a1, MemorySegment a2, MemorySegment a3, MemorySegment a4, MemorySegment a5,
            MemorySegment a6, int a7, int a8, MemorySegment a9, MemorySegment a10) {
        try {
            return (int) Native.D3DCompileHolder.MH.invokeExact(a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, a10);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0) {
        try {
            return (int) Native.ComIntP.MH.invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    MemorySegment pointer(MemorySegment a0) {
        try {
            return (MemorySegment) Native.ComPtrP.MH.invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    long size(MemorySegment a0) {
        try {
            return (long) Native.ComSizeP.MH.invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3) {
        try {
            return (int) Native.ComIntPPPP.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3) {
        checked(result(a0, a1, a2, a3));
    }

    int result(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4, MemorySegment a5) {
        try {
            return (int) Native.ComCreateInputLayout.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4, MemorySegment a5) {
        checked(result(a0, a1, a2, a3, a4, a5));
    }

    int result(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3, MemorySegment a4) {
        try {
            return (int) Native.ComCreateShader.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3, MemorySegment a4) {
        checked(result(a0, a1, a2, a3, a4));
    }

    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            return (int) Native.ComIntPPP.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        checked(result(a0, a1, a2));
    }

    void run(MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            Native.ComVoidPIIP.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, MemorySegment a2, int a3) {
        try {
            Native.ComVoidPPPI.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, int a1, int a2, int a3) {
        try {
            Native.ComVoidPIII.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, MemorySegment a5) {
        try {
            return (int) Native.ComIntPPIIIP.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, MemorySegment a5) {
        checked(result(a0, a1, a2, a3, a4, a5));
    }

    void run(MemorySegment a0, MemorySegment a1, int a2) {
        try {
            Native.ComVoidPPI.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1) {
        try {
            Native.ComVoidPP.MH.invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, int a1, int a2, MemorySegment a3, MemorySegment a4, MemorySegment a5) {
        try {
            Native.ComVoidPIIPPP.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, int a2, int a3) {
        try {
            Native.ComVoidPPII.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, int a1) {
        try {
            Native.ComVoidPI.MH.invokeExact(fn(a0), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, int a3, int a4) {
        try {
            return (int) Native.ComIntPPPII.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        try {
            Native.ComVoidPIPP.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, int a1, MemorySegment a2) {
        try {
            Native.ComVoidPIP.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, int a2, int a3, int a4, int a5, MemorySegment a6, int a7,
            MemorySegment a8) {
        try {
            Native.ComVoidPPIIIIPIP.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6, a7, a8);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try {
            Native.ComVoidPPP.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, MemorySegment a4, int a5, int a6) {
        try {
            Native.ComVoidPPIPII.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, int a2, float a3, byte a4) {
        try {
            Native.ComVoidPPIFB.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0) {
        try {
            Native.ComVoidP.MH.invokeExact(fn(a0), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, int a1, int a2) {
        try {
            return (int) Native.ComIntPII.MH.invokeExact(fn(a0), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, int a1, int a2) {
        checked(result(a0, a1, a2));
    }

    int result(MemorySegment a0, MemorySegment a1, MemorySegment a2, MemorySegment a3, MemorySegment a4,
            MemorySegment a5, MemorySegment a6) {
        try {
            return (int) Native.ComIntPPPPPPP.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5, a6);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int result(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        try {
            return (int) Native.ComIntPIPP.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, int a1, MemorySegment a2, MemorySegment a3) {
        checked(result(a0, a1, a2, a3));
    }

    int result(MemorySegment a0, int a1, int a2, int a3, int a4, int a5) {
        try {
            return (int) Native.ComIntPIIIII.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void check(MemorySegment a0, int a1, int a2, int a3, int a4, int a5) {
        checked(result(a0, a1, a2, a3, a4, a5));
    }

    int result(MemorySegment a0, int a1, int a2, MemorySegment a3) {
        try {
            return (int) Native.ComIntPIIP.MH.invokeExact(fn(a0), a0, a1, a2, a3);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    void run(MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, int a4, int a5) {
        try {
            Native.ComVoidPPIPII_Resolve.MH.invokeExact(fn(a0), a0, a1, a2, a3, a4, a5);
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }
}
