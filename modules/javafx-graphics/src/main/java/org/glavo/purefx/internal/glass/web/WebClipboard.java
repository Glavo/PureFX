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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.spi.clipboard.*;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

final class WebClipboard implements ClipboardCapability {
    private final WebSessionManager sessions;
    private DataTransfer data = DataTransfer.empty();
    private Runnable listener;

    WebClipboard(WebSessionManager sessions) {
        this.sessions = sessions;
    }

    @Override
    public void write(DataTransfer data) {
        this.data = data;
        var message = new HashMap<String, Object>();
        message.put("type", "clipboard");
        if (data.hasMIME(DataTransfer.TEXT_PLAIN))
            message.put("text", data.getText());
        if (data.hasMIME(DataTransfer.TEXT_HTML))
            message.put("html", data.getHTML());
        if (data.hasMIME(DataTransfer.IMAGE_PNG))
            message.put("image", Base64.getEncoder().encodeToString(data.getBytes(DataTransfer.IMAGE_PNG)));
        sessions.control(message);
    }

    void paste(Map<String, Object> event) {
        var builder = DataTransfer.builder();
        if (event.get("text") instanceof String text)
            builder.putText(text);
        if (event.get("html") instanceof String html)
            builder.putHTML(html);
        if (event.get("image") instanceof String image)
            builder.putBytes(DataTransfer.IMAGE_PNG, Base64.getDecoder().decode(image));
        data = builder.build();
        if (listener != null)
            listener.run();
    }

    @Override public void setChangeListener(Runnable listener) { this.listener = listener; }
    @Override public boolean hasFormat(String mime) { return data.hasMIME(mime); }
    @Override public CompletableFuture<DataTransfer> readAsync() { return CompletableFuture.completedFuture(data); }
}
