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

package org.glavo.purefx.internal.ffi;

import java.util.Locale;

/// LP64 conventions used by the XDG event loop and Wayland shared memory.
public enum UnixABI {
    LINUX("ipli", 11, 0x00c2),
    BSD("ipii", 35, 0x0a02),
    SUNOS("ipli", 11, 0x0502);

    private final String pollSignature;
    private final int eagain;
    private final int shmFlags;

    UnixABI(String pollSignature, int eagain, int shmFlags) {
        this.pollSignature = pollSignature;
        this.eagain = eagain;
        this.shmFlags = shmFlags;
    }

    public static UnixABI current() {
        return forOS(System.getProperty("os.name"));
    }

    public static UnixABI forOS(String os) {
        return switch (os.toLowerCase(Locale.ROOT)) {
            case "linux" -> LINUX;
            case "freebsd", "openbsd", "netbsd", "dragonfly", "dragonflybsd" -> BSD;
            case "sunos", "solaris", "illumos" -> SUNOS;
            default -> throw new UnsupportedOperationException("Unknown Unix ABI on " + os);
        };
    }

    /// The width of nfds_t varies independently of pointer size.
    public String pollSignature() {
        return pollSignature;
    }

    public int eagain() {
        return eagain;
    }

    /// O_RDWR | O_CREAT | O_EXCL for shm_open.
    public int shmFlags() {
        return shmFlags;
    }
}
