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

package org.glavo.purefx.internal.web.jcef;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// Reflect only on public CEF interfaces. Implementations can be package-private.
final class CEF {
    private CEF() {}

    static Class<?> type(String name) {
        try {
            return CEF.class.getClassLoader().loadClass("org.cef." + name);
        } catch (ClassNotFoundException e) {
            throw new UnsupportedOperationException("Missing JCEF API " + name, e);
        }
    }

    static Object create(String type, Class<?>[] signature, Object... args) {
        try {
            return type(type).getConstructor(signature).newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(type, e);
        }
    }

    static Object call(String type, Object receiver, String name, Class<?>[] signature, Object... args) {
        try {
            return type(type).getMethod(name, signature).invoke(receiver, args);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(name, e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }

    static Object handler(String type, InvocationHandler callback) {
        Class<?> api = type("handler." + type);
        Map<String, Long> references = new ConcurrentHashMap<>();
        return Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] { api }, (proxy, method, args) -> {
            switch (method.getName()) {
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "PureFX " + type;
                case "setNativeRef":
                    references.put((String) args[0], (Long) args[1]);
                    return null;
                case "getNativeRef":
                    return references.getOrDefault((String) args[0], 0L);
                default:
                    Object result = callback.invoke(proxy, method, args);
                    if (result != null)
                        return result;
                    if (method.getReturnType() == boolean.class)
                        return false;
                    if (method.getReturnType() == int.class)
                        return 0;
                    return null;
            }
        });
    }
}
