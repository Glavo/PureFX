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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.glass.spi.clipboard.ClipboardCapability;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;

import java.lang.foreign.Arena;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import static org.glavo.purefx.internal.glass.sdl.SDL.*;

final class SDLClipboard implements ClipboardCapability {
    private Runnable listener;
    private DataTransfer local = DataTransfer.empty();

    @Override
    public void write(DataTransfer data) {
        local = data;
        try (Arena arena = Arena.ofConfined()) {
            String text = Objects.requireNonNullElse(data.getText(), "");
            SDL_SetClipboardText.call(arena.allocateFrom(text));
        }
    }

    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        var pointer = SDL_GetClipboardText.pointer();
        if (pointer.address() != 0) {
            try {
                String text = string(pointer);
                if (!text.equals(Objects.requireNonNullElse(local.getText(), ""))) {
                    local = text.isEmpty() ? DataTransfer.empty() : DataTransfer.builder().putText(text).build();
                }
            } finally {
                SDL_free.call(pointer);
            }
        }
        return CompletableFuture.completedFuture(local);
    }

    @Override
    public boolean hasFormat(String mime) {
        return DataTransfer.TEXT_PLAIN.equals(mime) ? SDL_HasClipboardText.ok() : local.hasMIME(mime);
    }

    @Override
    public void setChangeListener(Runnable listener) {
        this.listener = listener;
    }

    void changed(boolean owner) {
        if (!owner) {
            local = DataTransfer.empty();
        }
        if (listener != null) {
            listener.run();
        }
    }
}
