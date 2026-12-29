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

package test.org.glavo.purefx.ffi;

import org.glavo.purefx.internal.ffi.UnixABI;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UnixABITest {
    @Test
    void unixConventionsMatchSystemHeaders() {
        check("Linux", "ipli", 11, 0xc2);
        for (String name : List.of("FreeBSD", "OpenBSD", "NetBSD", "DragonFly", "DragonFlyBSD"))
            check(name, "ipii", 35, 0xa02);
        for (String name : List.of("SunOS", "Solaris", "illumos"))
            check(name, "ipli", 11, 0x502);
        assertThrows(UnsupportedOperationException.class, () -> UnixABI.forOS("UnknownBSD"));
    }

    private static void check(String name, String poll, int eagain, int flags) {
        var abi = UnixABI.forOS(name);
        assertEquals(poll, abi.pollSignature());
        assertEquals(eagain, abi.eagain());
        assertEquals(flags, abi.shmFlags());
    }
}
