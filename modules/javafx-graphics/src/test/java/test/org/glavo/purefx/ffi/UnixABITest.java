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
import org.glavo.purefx.internal.glass.PurePlatformRegistry;
import org.glavo.purefx.internal.glass.xdg.internal.PollFDs;
import org.glavo.purefx.spi.UnixABIProvider;
import org.glavo.purefx.spi.UnixABIProvider.*;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.lang.foreign.ValueLayout.*;

import static org.junit.jupiter.api.Assertions.*;

public class UnixABITest {
    @Test
    void unixConventionsMatchSystemHeaders() {
        check("Linux", 8, 11, 0xc2);
        for (String name : List.of("FreeBSD", "OpenBSD", "NetBSD", "DragonFly", "DragonFlyBSD"))
            check(name, 4, 35, 0xa02);
        for (String name : List.of("SunOS", "Solaris", "illumos"))
            check(name, 8, 11, 0x502);
        assertThrows(UnsupportedOperationException.class, () -> UnixABI.forOS("UnknownBSD"));
    }

    @Test
    void sharedMemoryUsesNativeTypesAndRemovalCommands() {
        var linux = UnixABI.forOS("Linux");
        assertEquals(4, linux.systemV().orElseThrow().keyBytes());
        assertEquals(4096, linux.descriptors().pipeBuf());
        for (String os : List.of("FreeBSD", "NetBSD", "OpenBSD", "DragonFly")) {
            var abi = UnixABI.forOS(os);
            assertEquals(8, abi.systemV().orElseThrow().keyBytes());
            assertEquals(512, abi.descriptors().pipeBuf());
        }
        assertEquals(2, UnixABI.forOS("FreeBSD").sharedMemory().modeBytes());
        assertEquals(4, UnixABI.forOS("OpenBSD").sharedMemory().modeBytes());
        assertEquals(10, UnixABI.forOS("illumos").systemV().orElseThrow().remove());
    }

    @Test
    void aixUsesHighPollBitsAndPrivateIPCKeys() {
        check("AIX", 4, 11, 0x502);
        var abi = UnixABI.forOS("aix");
        assertEquals(32768, abi.descriptors().pipeBuf());
        assertEquals(2, abi.poll().output());
        assertEquals(0x2000 | 0x4000 | 0x8000, abi.poll().disconnect());
        assertEquals(new SystemV(4, -1, 020000, 0), abi.systemV().orElseThrow());
    }

    @Test
    void hurdUsesMachErrorsAndMappingFlags() {
        for (String name : List.of("GNU", "GNU/Hurd", "GNU Hurd", "Hurd"))
            check(name, 8, 0x40000023, 0x33);
        var abi = UnixABI.forOS("GNU");
        assertEquals(0x40000004, abi.eintr());
        assertEquals(512, abi.descriptors().pipeBuf());
        assertEquals(6, abi.sharedMemory().readWrite());
        assertEquals(0x10, abi.sharedMemory().mapShared());
        assertEquals(0, abi.sharedMemory().memfdCloexec());
    }

    @Test
    void haikuUsesLibrootErrorsAndDistinctPollMasks() {
        check("Haiku", 8, Integer.MIN_VALUE + 11, 0x302);
        var abi = UnixABI.forOS("HaikuOS");
        assertEquals(Integer.MIN_VALUE + 10, abi.eintr());
        assertEquals(4, abi.descriptors().setFD());
        assertEquals(2, abi.poll().output());
        assertEquals(0x04 | 0x80 | 0x1000, abi.poll().disconnect());
        assertTrue(abi.systemV().isEmpty());
    }

    @Test
    void redoxUsesRelibcOpenAndMappingFlags() {
        check("Redox", 8, 11, 0x0003_0000 | 0x0200_0000 | 0x0800_0000);
        var abi = UnixABI.forOS("Redox OS");
        assertEquals(0x0100_0000, abi.descriptors().closeOnExec());
        assertEquals(6, abi.sharedMemory().readWrite());
        assertEquals(0, abi.sharedMemory().memfdCloexec());
        assertTrue(abi.systemV().isEmpty());
    }

    public static final class TestProvider implements UnixABIProvider {
        @Override
        public Optional<Profile> find(String name) {
            if (!name.equals("TestUnix") && !name.equals("Linux"))
                return Optional.empty();
            return Optional.of(new Profile(7, 9, new Descriptors(3, 2, 512),
                    new Poll(4, new PollFD(16, 8, 4, 10, 8), 2, 8, 0x70),
                    new SharedMemory(0x302, 4, 3, 1, 0), Optional.empty()));
        }
    }

    @Test
    void providerExtendsUnknownHostsWithoutOverridingBuiltIns() {
        PurePlatformRegistry.validateDesktop("xdg", "TestUnix", '/', Map.of("DISPLAY", ":1"), 8, false);
        assertEquals(4, UnixABI.forOS("Linux").eintr());
        var abi = UnixABI.forOS("TestUnix");
        assertTrue(abi.systemV().isEmpty());
        assertEquals(7, abi.eintr());
        var poll = abi.poll();
        try (var arena = Arena.ofConfined()) {
            var fds = new PollFDs(arena, poll.layout(), 2);
            fds.set(0, 15, poll.input());
            fds.set(1, 21, poll.output());
            assertEquals(32, fds.data().byteSize());
            assertEquals(15, fds.data().get(JAVA_INT, 4));
            assertEquals(21, fds.data().get(JAVA_INT, 20));
            assertEquals(8, fds.data().get(JAVA_SHORT, 26));
            fds.data().set(JAVA_SHORT, 24, (short) 0x8000);
            assertEquals(0x8000, fds.revents(1));
        }
    }

    @Test
    void invalidLayoutsAreRejectedBeforeNativeCalls() {
        assertThrows(IllegalArgumentException.class, () -> new PollFD(8, 4, 0, 2, 6));
        assertThrows(IllegalArgumentException.class, () -> new PollFD(8, 4, 0, 4, 8));
        assertThrows(IllegalArgumentException.class, () -> new PollFD(8, 3, 0, 4, 6));
        assertThrows(IllegalArgumentException.class, () -> new Poll(2, PollFD.STANDARD, 1, 4, 0x38));
        assertThrows(IllegalArgumentException.class, () -> new Poll(4, PollFD.STANDARD, 1, 4, 0x0c));
    }

    private static void check(String name, int countBytes, int eagain, int flags) {
        var abi = UnixABI.forOS(name);
        assertEquals(countBytes, abi.poll().countBytes());
        assertEquals(eagain, abi.eagain());
        assertEquals(flags, abi.sharedMemory().openFlags());
    }
}
