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

package org.glavo.purefx.smoke;

/// A single executable exercises both startup paths in separate processes.
public final class NativeProbe {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--desktop")) {
            DesktopGallery.main(new String[] { "--verify" });
        } else if (args.length > 0 && args[0].equals("--gpu")) {
            GPUProbe.main(java.util.Arrays.copyOfRange(args, 1, args.length));
        } else {
            System.setProperty("glass.platform", "headless");
            System.setProperty("prism.order", "sw");
            System.setProperty("purefx.sw.threads", "1");
            SnapshotProbe.main(args);
        }
    }
}
