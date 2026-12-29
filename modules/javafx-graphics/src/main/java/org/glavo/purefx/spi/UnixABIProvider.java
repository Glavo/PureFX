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

package org.glavo.purefx.spi;

import java.util.Objects;
import java.util.Optional;

/// Supplies LP64 conventions for an XDG host without a built-in mapping.
/// All sizes and offsets are in bytes. Implementations must match the host C headers.
@FunctionalInterface
public interface UnixABIProvider {
    /// Returns an empty result for an unrecognized `os.name`.
    Optional<Profile> find(String osName);

    /// Native errno values and conventions shared by the window and clipboard transports.
    record Profile(int eintr, int eagain, Descriptors descriptors, Poll poll, SharedMemory sharedMemory,
                   Optional<SystemV> systemV) {
        public Profile {
            Objects.requireNonNull(descriptors);
            Objects.requireNonNull(poll);
            Objects.requireNonNull(sharedMemory);
            Objects.requireNonNull(systemV);
        }
    }

    /// F_SETFD, FD_CLOEXEC and the maximum atomic pipe write.
    record Descriptors(int setFD, int closeOnExec, int pipeBuf) {
        public Descriptors {
            if (pipeBuf <= 0)
                throw new IllegalArgumentException("Invalid PIPE_BUF");
        }
    }

    /// Width of nfds_t, pollfd layout and masks for POLLIN, POLLOUT and POLLERR | POLLHUP | POLLNVAL.
    record Poll(int countBytes, PollFD layout, int input, int output, int disconnect) {
        public Poll {
            Objects.requireNonNull(layout);
            if (countBytes != 4 && countBytes != 8)
                throw new IllegalArgumentException("Invalid nfds_t width");
            if (input == 0 || output == 0 || disconnect == 0 || (input & output) != 0
                    || ((input | output) & disconnect) != 0 || ((input | output | disconnect) & ~0xffff) != 0)
                throw new IllegalArgumentException("Invalid poll masks");
        }
    }

    /// Native pollfd with an int descriptor and two short event fields.
    record PollFD(int size, int alignment, int fd, int events, int revents) {
        public static final PollFD STANDARD = new PollFD(8, 4, 0, 4, 6);

        public PollFD {
            if (alignment < 4 || Integer.bitCount(alignment) != 1 || size < 8 || size % alignment != 0
                    || fd < 0 || fd > size - 4 || fd % 4 != 0
                    || events < 0 || events > size - 2 || events % 2 != 0
                    || revents < 0 || revents > size - 2 || revents % 2 != 0
                    || events == revents || events / 4 == fd / 4 || revents / 4 == fd / 4)
                throw new IllegalArgumentException("Invalid pollfd layout");
        }
    }

    /// O_RDWR | O_CREAT | O_EXCL, mode_t width, PROT_READ | PROT_WRITE and MAP_SHARED.
    /// A zero MFD_CLOEXEC disables memfd_create.
    record SharedMemory(int openFlags, int modeBytes, int readWrite, int mapShared, int memfdCloexec) {
        public SharedMemory {
            if (modeBytes != 2 && modeBytes != 4)
                throw new IllegalArgumentException("Invalid mode_t width");
        }
    }

    /// Optional X11 MIT-SHM support. Values correspond to key_t, IPC_PRIVATE, IPC_CREAT and IPC_RMID.
    record SystemV(int keyBytes, long privateKey, int create, int remove) {
        public SystemV {
            if (keyBytes != 4 && keyBytes != 8)
                throw new IllegalArgumentException("Invalid key_t width");
        }
    }
}
