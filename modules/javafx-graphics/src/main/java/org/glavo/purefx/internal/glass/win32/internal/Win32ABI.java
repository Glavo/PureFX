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

package org.glavo.purefx.internal.glass.win32.internal;

import java.lang.foreign.*;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

/// Windows SDK layouts for one pointer width, independent of the build host.
@NotNullByDefault
public final class Win32ABI {
    /// Distinct name preserves pointer-sized integers when generating both sets of descriptors.
    static final ValueLayout PTR_INT = (ADDRESS.byteSize() == 8 ? JAVA_LONG : JAVA_INT).withName("INT_PTR");

    /// Two signed coordinates passed by value.
    public static final StructLayout POINT_LAYOUT = structLayout(JAVA_INT.withName("x"), JAVA_INT.withName("y"));

    /// LOGFONTW has the same layout on all Windows architectures.
    private static final StructLayout LOG_FONT = structLayout(
            JAVA_INT.withName("lfHeight"), JAVA_INT.withName("lfWidth"), JAVA_INT.withName("lfEscapement"),
            JAVA_INT.withName("lfOrientation"), JAVA_INT.withName("lfWeight"),
            JAVA_BYTE.withName("lfItalic"), JAVA_BYTE.withName("lfUnderline"), JAVA_BYTE.withName("lfStrikeOut"),
            JAVA_BYTE.withName("lfCharSet"), JAVA_BYTE.withName("lfOutPrecision"),
            JAVA_BYTE.withName("lfClipPrecision"),
            JAVA_BYTE.withName("lfQuality"), JAVA_BYTE.withName("lfPitchAndFamily"),
            sequenceLayout(32, JAVA_CHAR).withName("lfFaceName"));
    /// NONCLIENTMETRICSW includes the padded border width starting with Windows Vista.
    public static final StructLayout NON_CLIENT_METRICS = structLayout(
            JAVA_INT.withName("cbSize"), JAVA_INT.withName("iBorderWidth"),
            JAVA_INT.withName("iScrollWidth"), JAVA_INT.withName("iScrollHeight"),
            JAVA_INT.withName("iCaptionWidth"), JAVA_INT.withName("iCaptionHeight"), LOG_FONT.withName("lfCaptionFont"),
            JAVA_INT.withName("iSmCaptionWidth"), JAVA_INT.withName("iSmCaptionHeight"),
            LOG_FONT.withName("lfSmCaptionFont"),
            JAVA_INT.withName("iMenuWidth"), JAVA_INT.withName("iMenuHeight"), LOG_FONT.withName("lfMenuFont"),
            LOG_FONT.withName("lfStatusFont"), LOG_FONT.withName("lfMessageFont"),
            JAVA_INT.withName("iPaddedBorderWidth"));
    /// Layouts used by the current process.
    public static final Win32ABI CURRENT = of((int) ADDRESS.byteSize());

    /// Pointer size and alignment in bytes.
    public final int ptrSize;

    /// Window class registration.
    public final StructLayout wndClass;

    /// Queued message.
    public final StructLayout msg;

    /// BeginPaint output.
    public final StructLayout paint;

    /// Mouse tracking request.
    public final StructLayout track;

    /// Icon creation parameters.
    public final StructLayout icon;

    /// Common Item Dialog filter pair.
    public final StructLayout filter;

    /// Explorer file dialog parameters.
    public final StructLayout openFile;

    /// Shell folder dialog parameters.
    public final StructLayout browse;

    /// High contrast preferences.
    public final StructLayout contrast;

    /// Selects the Windows x86 or 64-bit data model.
    public static Win32ABI of(int ptrSize) {
        if (ptrSize != 4 && ptrSize != 8)
            throw new IllegalArgumentException("Invalid pointer width");
        return new Win32ABI(ptrSize);
    }

    /// Only field widths and alignment depend on the target architecture.
    private Win32ABI(int ptrSize) {
        this.ptrSize = ptrSize;
        var p = ptrSize == 8 ? JAVA_LONG.withByteAlignment(8) : JAVA_INT;
        var d = JAVA_INT;
        var w = JAVA_SHORT;
        wndClass = layout(d.withName("cbSize"), d.withName("style"), p.withName("lpfnWndProc"),
                d.withName("cbClsExtra"), d.withName("cbWndExtra"), p.withName("hInstance"), p.withName("hIcon"),
                p.withName("hCursor"), p.withName("hbrBackground"), p.withName("lpszMenuName"),
                p.withName("lpszClassName"), p.withName("hIconSm"));
        msg = layout(p.withName("hwnd"), d.withName("message"), p.withName("wParam"), p.withName("lParam"),
                d.withName("time"), POINT_LAYOUT.withName("pt"));
        paint = layout(p.withName("hdc"), d.withName("fErase"), sequenceLayout(4, d).withName("rcPaint"),
                d.withName("fRestore"), d.withName("fIncUpdate"),
                sequenceLayout(32, JAVA_BYTE).withName("rgbReserved"));
        track = layout(d.withName("cbSize"), d.withName("dwFlags"), p.withName("hwndTrack"), d.withName("dwHoverTime"));
        icon = layout(d.withName("fIcon"), d.withName("xHotspot"), d.withName("yHotspot"),
                p.withName("hbmMask"), p.withName("hbmColor"));
        filter = layout(p.withName("pszName"), p.withName("pszSpec"));
        openFile = layout(d.withName("lStructSize"), p.withName("hwndOwner"), p.withName("hInstance"),
                p.withName("lpstrFilter"), p.withName("lpstrCustomFilter"), d.withName("nMaxCustFilter"),
                d.withName("nFilterIndex"), p.withName("lpstrFile"), d.withName("nMaxFile"),
                p.withName("lpstrFileTitle"), d.withName("nMaxFileTitle"), p.withName("lpstrInitialDir"),
                p.withName("lpstrTitle"), d.withName("Flags"), w.withName("nFileOffset"), w.withName("nFileExtension"),
                p.withName("lpstrDefExt"), p.withName("lCustData"), p.withName("lpfnHook"),
                p.withName("lpTemplateName"),
                p.withName("pvReserved"), d.withName("dwReserved"), d.withName("FlagsEx"));
        browse = layout(p.withName("hwndOwner"), p.withName("pidlRoot"), p.withName("pszDisplayName"),
                p.withName("lpszTitle"), d.withName("ulFlags"), p.withName("lpfn"), p.withName("lParam"),
                d.withName("iImage"));
        contrast = layout(d.withName("cbSize"), d.withName("dwFlags"), p.withName("lpszDefaultScheme"));
    }

    /// Inserts padding before aligned members and at the end of array elements.
    private static StructLayout layout(MemoryLayout... fields) {
        var members = new ArrayList<MemoryLayout>();
        long size = 0, alignment = 1;
        for (var field : fields) {
            alignment = Math.max(alignment, field.byteAlignment());
            long gap = -size & (field.byteAlignment() - 1);
            if (gap != 0)
                members.add(paddingLayout(gap));
            members.add(field);
            size += gap + field.byteSize();
        }
        long tail = -size & (alignment - 1);
        if (tail != 0)
            members.add(paddingLayout(tail));
        return structLayout(members.toArray(MemoryLayout[]::new));
    }

    /// Byte offset of a named SDK field.
    public static long offset(StructLayout layout, String name) {
        return layout.byteOffset(PathElement.groupElement(name));
    }

}
