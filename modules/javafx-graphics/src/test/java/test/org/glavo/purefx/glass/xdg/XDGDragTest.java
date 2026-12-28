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

package test.org.glavo.purefx.glass.xdg;

import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.xdg.internal.XDGDropFormats;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class XDGDragTest {
    @Test
    void hoverAdvertisesOnlyTheOfferedTypes() {
        assertTrue(XDGDropFormats.preview(false, false).mimeTypes().isEmpty());
        var text = XDGDropFormats.preview(true, false);
        assertEquals(Set.of(DataTransfer.TEXT_PLAIN), text.mimeTypes());
        assertEquals("", text.getText());
        var files = XDGDropFormats.preview(false, true);
        assertEquals(Set.of(DataTransfer.TEXT_URI_LIST), files.mimeTypes());
        assertArrayEquals(new byte[0], files.getBytes(DataTransfer.TEXT_URI_LIST));
        assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_URI_LIST),
                XDGDropFormats.preview(true, true).mimeTypes());
    }

    @Test
    void keyboardPreferenceRespectsSourceActions() {
        assertEquals(1, XDGDropFormats.preferredAction(7, 0));
        assertEquals(2, XDGDropFormats.preferredAction(7, 1));
        assertEquals(4, XDGDropFormats.preferredAction(7, 3));
        assertEquals(1, XDGDropFormats.preferredAction(1, 1));
        assertEquals(2, XDGDropFormats.preferredAction(2, 0));
        assertEquals(0, XDGDropFormats.preferredAction(0, 0));
    }

    @Test
    void waylandDoesNotTreatLinkAsAsk() {
        assertEquals(0, XDGDropFormats.waylandActions(4));
        assertEquals(3, XDGDropFormats.waylandActions(7));
    }
}
