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

package org.glavo.purefx.internal.interop;

import java.util.LinkedHashSet;
import java.util.List;

/// Shared object names in system loader search order.
public final class UnixLibraryNames {
    private UnixLibraryNames() {}

    public static List<String> candidates(List<String> names) {
        return candidates(System.getProperty("os.name"), names);
    }

    /// Only an unversioned request permits a generic AIX archive member.
    public static List<String> candidates(String os, List<String> names) {
        if (!"AIX".equalsIgnoreCase(os))
            return names;

        var result = new LinkedHashSet<String>();
        for (String name : names) {
            result.add(name);
            int suffix = name.lastIndexOf(".so");
            if (suffix <= 0 || name.contains("/") || name.contains("(")
                    || (suffix + 3 != name.length() && name.charAt(suffix + 3) != '.'))
                continue;
            String archive = name.substring(0, suffix) + ".a";
            result.add(archive + "(" + name + ")");
            if (name.endsWith(".so")) {
                result.add(archive + "(shr_64.o)");
                result.add(archive + "(shr64.o)");
                result.add(archive + "(shr.o)");
            }
        }
        return List.copyOf(result);
    }
}
