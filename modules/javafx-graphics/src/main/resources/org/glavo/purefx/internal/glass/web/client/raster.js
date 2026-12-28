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

// R, surface, sequence, backing width/height, tile x/y, PNG. All integers are big-endian.
export async function raster(data, findCanvas, send) {
    const header = new DataView(data);
    const id = header.getUint32(1);
    const sequence = header.getUint32(5);
    const canvas = findCanvas(id);
    if (canvas) {
        const image = await createImageBitmap(new Blob([new Uint8Array(data, 25)], {type: "image/png"}));
        try {
            const width = header.getUint32(9), height = header.getUint32(13);
            const x = header.getUint32(17), y = header.getUint32(21);
            if (canvas.width !== width) canvas.width = width;
            if (canvas.height !== height) canvas.height = height;
            const context = canvas.getContext("2d");
            context.clearRect(x, y, image.width, image.height);
            context.drawImage(image, x, y);
        } finally {
            image.close();
        }
    }
    send({type: "ack", id, sequence});
}
