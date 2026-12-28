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
import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.PureGPUDevice;
import org.glavo.purefx.internal.prism.hal.PureGPUHALProvider;

public final class D3D11GPUHALProvider implements PureGPUHALProvider {
    @Override
    public boolean supports(String name) {
        return name.equals("d3d11");
    }

    @Override
    public PureGPUDevice createDevice(String name, NativeHandleCapability target) {
        if (!supports(name) || !System.getProperty("os.name").startsWith("Windows")) {
            throw new UnsupportedOperationException("D3D11 requires Windows");
        }
        WindowsABI.requireSupported();
        if (!Call.compilerAvailable() && !DXBC.hasPackagedShaders()) {
            throw new UnsupportedOperationException("Neither DXBC resources nor D3DCompiler are available");
        }
        if (Boolean.getBoolean("purefx.d3d11.warp"))
            return new D3D11Device(true);
        try {
            return new D3D11Device(false);
        } catch (RuntimeException hardware) {
            try {
                return new D3D11Device(true);
            } catch (RuntimeException software) {
                software.addSuppressed(hardware);
                throw software;
            }
        }
    }
}
