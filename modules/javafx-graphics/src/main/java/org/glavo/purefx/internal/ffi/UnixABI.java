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

import org.glavo.purefx.spi.UnixABIProvider;
import org.glavo.purefx.spi.UnixABIProvider.*;

import java.util.Locale;
import java.util.Optional;
import java.util.ServiceLoader;

/// Built-in LP64 profiles take precedence over external providers.
public final class UnixABI {
    private static final String HOST = System.getProperty("os.name");
    private static final Descriptors LINUX_FDS = new Descriptors(2, 1, 4096);
    private static final Descriptors BSD_FDS = new Descriptors(2, 1, 512);
    private static final Poll POLL_LONG = new Poll(8, PollFD.STANDARD, 1, 4, 0x38);
    private static final Poll POLL_INT = new Poll(4, PollFD.STANDARD, 1, 4, 0x38);
    private static final Optional<SystemV> BSD_IPC = Optional.of(new SystemV(8, 0, 01000, 0));

    private static final Profile LINUX = new Profile(4, 11, LINUX_FDS, POLL_LONG,
            new SharedMemory(0xc2, 4, 3, 1, 1), Optional.of(new SystemV(4, 0, 01000, 0)));
    private static final Profile FREEBSD = new Profile(4, 35, BSD_FDS, POLL_INT,
            new SharedMemory(0xa02, 2, 3, 1, 1), BSD_IPC);
    private static final Profile OPENBSD = new Profile(4, 35, BSD_FDS, POLL_INT,
            new SharedMemory(0xa02, 4, 3, 1, 0), BSD_IPC);
    private static final Profile NETBSD = new Profile(4, 35, BSD_FDS, POLL_INT,
            new SharedMemory(0xa02, 4, 3, 1, 1), BSD_IPC);
    private static final Profile DRAGONFLY = new Profile(4, 35, BSD_FDS, POLL_INT,
            new SharedMemory(0xa02, 2, 3, 1, 0), BSD_IPC);
    private static final Profile SUNOS = new Profile(4, 11, new Descriptors(2, 1, 5120), POLL_LONG,
            new SharedMemory(0x502, 4, 3, 1, 0), Optional.of(new SystemV(4, 0, 01000, 10)));

    private static final Profile AIX = new Profile(4, 11, new Descriptors(2, 1, 32768),
            new Poll(4, PollFD.STANDARD, 1, 2, 0xe000),
            new SharedMemory(0x502, 4, 3, 1, 0), Optional.of(new SystemV(4, -1, 020000, 0)));
    // Hurd does not define a fixed PIPE_BUF. Limit writes to _POSIX_PIPE_BUF.
    private static final Profile HURD = new Profile(0x40000004, 0x40000023, new Descriptors(2, 1, 512), POLL_LONG,
            new SharedMemory(0x33, 4, 6, 0x10, 0), Optional.of(new SystemV(4, 0, 01000, 0)));

    // Haiku's libroot uses negative status_t values for errno by default.
    private static final Profile HAIKU = new Profile(Integer.MIN_VALUE + 10, Integer.MIN_VALUE + 11,
            new Descriptors(4, 1, 4096), new Poll(8, PollFD.STANDARD, 1, 2, 0x1084),
            new SharedMemory(0x302, 4, 3, 1, 0), Optional.empty());
    // relibc represents shared segments with process-local descriptors, not X11 SHM IDs.
    private static final Profile REDOX = new Profile(4, 11, new Descriptors(2, 0x0100_0000, 4096), POLL_LONG,
            new SharedMemory(0x0a03_0000, 4, 6, 1, 0), Optional.empty());

    private UnixABI() {}

    private static final class Host {
        static final Optional<Profile> PROFILE = resolve(HOST);
    }

    public static Profile current() {
        return forOS(HOST);
    }

    public static Profile forOS(String os) {
        var profile = os.equals(HOST) ? Host.PROFILE : resolve(os);
        if (profile.isEmpty())
            throw new UnsupportedOperationException("Unknown Unix ABI on " + os);
        return profile.get();
    }

    private static Optional<Profile> resolve(String os) {
        return switch (os.toLowerCase(Locale.ROOT)) {
            case "linux" -> Optional.of(LINUX);
            case "freebsd" -> Optional.of(FREEBSD);
            case "openbsd" -> Optional.of(OPENBSD);
            case "netbsd" -> Optional.of(NETBSD);
            case "dragonfly", "dragonflybsd" -> Optional.of(DRAGONFLY);
            case "sunos", "solaris", "illumos" -> Optional.of(SUNOS);
            case "aix" -> Optional.of(AIX);
            case "gnu", "gnu/hurd", "gnu hurd", "hurd" -> Optional.of(HURD);
            case "haiku", "haikuos", "haiku os" -> Optional.of(HAIKU);
            case "redox", "redoxos", "redox os" -> Optional.of(REDOX);
            default -> {
                for (var provider : ServiceLoader.load(UnixABIProvider.class)) {
                    var profile = provider.find(os);
                    if (profile.isPresent())
                        yield profile;
                }
                yield Optional.empty();
            }
        };
    }
}
