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

package org.glavo.purefx.internal.glass.win32.internal;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static org.glavo.purefx.internal.glass.win32.internal.OLETransfer.Method.*;

/// OLE drag and clipboard objects. A process-wide trampoline retains no window or content.
@SuppressWarnings("restricted")
final class OLETransfer implements AutoCloseable {
    private static final int POINTER = Win32ABI.CURRENT.ptrSize;
    private static final int FORMAT_SIZE = POINTER == 8 ? 32 : 20;
    private static final int MEDIUM_SIZE = 3 * POINTER;
    private static final int TYMED_HGLOBAL = 1;
    private static final int DATA = 0x10e, SOURCE = 0x121, TARGET = 0x122;
    private static final int DV_E_FORMATETC = 0x80040064;
    private static final int E_FAIL = 0x80004005;
    private static final Map<Long, OLETransfer> LIVE = new ConcurrentHashMap<>();

    enum Method {
        QUERY(ADDRESS, ADDRESS), ADD(), RELEASE(),
        ENTER(ADDRESS, JAVA_INT, Win32ABI.POINT_LAYOUT, ADDRESS),
        OVER(JAVA_INT, Win32ABI.POINT_LAYOUT, ADDRESS),
        LEAVE(), DROP(ADDRESS, JAVA_INT, Win32ABI.POINT_LAYOUT, ADDRESS),
        CONTINUE(JAVA_INT, JAVA_INT), FEEDBACK(JAVA_INT),
        GET(ADDRESS, ADDRESS), GET_HERE(ADDRESS, ADDRESS), CAN_GET(ADDRESS),
        CANONICAL(ADDRESS, ADDRESS), SET(ADDRESS, ADDRESS, JAVA_INT), ENUM(JAVA_INT, ADDRESS),
        ADVISE(ADDRESS, JAVA_INT, ADDRESS, ADDRESS), UNADVISE(JAVA_INT), ENUM_ADVISE(ADDRESS);

        final MemorySegment stub;
        final FunctionDescriptor descriptor;

        Method(MemoryLayout... parameters) {
            descriptor = FunctionDescriptor.of(JAVA_INT, ADDRESS).appendArgumentLayouts(parameters);
            try {
                var method = MethodHandles.lookup().findVirtual(Method.class, "dispatch",
                        MethodType.methodType(int.class, Object[].class)).bindTo(this);
                stub = Linker.nativeLinker().upcallStub(method.asCollector(Object[].class, parameters.length + 1)
                        .asType(descriptor.toMethodType()), descriptor, Arena.global(), WindowsABI.options());
            } catch (ReflectiveOperationException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }

        private int dispatch(Object[] args) {
            try {
                var object = LIVE.get(((MemorySegment) args[0]).address());
                return object.call(this, args);
            } catch (Throwable failure) {
                return this == ADD || this == RELEASE ? 0 : E_FAIL;
            }
        }
    }

    private static final MethodHandle GET_DATA = Linker.nativeLinker().downcallHandle(GET.descriptor,
            WindowsABI.options());
    private static final MemorySegment TARGET_TABLE = table(ENTER, OVER, LEAVE, DROP);
    private static final MemorySegment SOURCE_TABLE = table(CONTINUE, FEEDBACK);
    private static final MemorySegment DATA_TABLE = table(GET, GET_HERE, CAN_GET, CANONICAL, SET, ENUM, ADVISE,
            UNADVISE, ENUM_ADVISE);

    private static MemorySegment table(Method... methods) {
        var table = Arena.global().allocate(ADDRESS, 3 + methods.length);
        table.setAtIndex(ADDRESS, 0, QUERY.stub);
        table.setAtIndex(ADDRESS, 1, ADD.stub);
        table.setAtIndex(ADDRESS, 2, RELEASE.stub);
        for (int i = 0; i < methods.length; i++)
            table.setAtIndex(ADDRESS, i + 3, methods[i].stub);
        return table.asReadOnly();
    }

    private final AtomicInteger references = new AtomicInteger(1);
    private final Arena arena = Arena.ofShared();
    private final int iid;
    private final MemorySegment self;
    private final Map<Integer, byte[]> formats = new LinkedHashMap<>();
    private @Nullable Win32Surface window;
    private @Nullable DropTargetHandler handler;
    private DataTransfer payload = DataTransfer.empty();
    private DataTransfer source = DataTransfer.empty();

    private OLETransfer(int iid, MemorySegment table) {
        this.iid = iid;
        self = arena.allocateFrom(ADDRESS, table);
        LIVE.put(self.address(), this);
    }

    static @Nullable OLETransfer register(Win32Surface window, DropTargetHandler handler) {
        var target = new OLETransfer(TARGET, TARGET_TABLE);
        target.window = window;
        target.handler = handler;
        if (RegisterDragDrop.number(window.hwnd, target.self) >= 0)
            return target;
        target.close();
        return null;
    }

    void revoke() {
        handler = null;
        RevokeDragDrop.number(window.hwnd);
        window = null;
        close();
    }

    static int drag(DataTransfer data, int actions) {
        try (var object = new OLETransfer(DATA, DATA_TABLE);
                var source = new OLETransfer(SOURCE, SOURCE_TABLE);
                var temp = Arena.ofConfined()) {
            object.prepare(data);
            var effect = temp.allocate(JAVA_INT);
            int hr = DoDragDrop.number(object.self, source.self, actions & 7, effect);
            return hr == 0x40100 ? effect.get(JAVA_INT, 0) & 7 : 0;
        }
    }

    static boolean publish(DataTransfer data) {
        if (!SHCreateStdEnumFmtEtc.available())
            return false;
        try (var object = new OLETransfer(DATA, DATA_TABLE)) {
            object.prepare(data);
            if (OleSetClipboard.number(object.self) < 0)
                return false;
            return OleFlushClipboard.number() >= 0;
        }
    }

    private void prepare(DataTransfer data) {
        source = data;
        for (String mime : data.mimeTypes()) {
            int format = Win32Clipboard.format(mime);
            formats.put(format, Win32Clipboard.serialize(data, format, mime));
        }
        byte[] files = WindowDesktop.dropFiles(data);
        if (files != null)
            formats.put(15, files);
        if (data.hasMIME(DataTransfer.IMAGE_PNG)) {
            formats.put(17, Win32Clipboard.serialize(data, 17, DataTransfer.IMAGE_PNG));
        }
    }

    @Override
    public void close() {
        release();
    }

    private int release() {
        int remaining = references.decrementAndGet();
        if (remaining == 0) {
            LIVE.remove(self.address());
            arena.close();
        }
        return remaining;
    }

    private int query(MemorySegment guid, MemorySegment result) {
        guid = guid.reinterpret(16);
        result = result.reinterpret(POINTER);
        int id = guid.get(JAVA_INT_UNALIGNED, 0);
        if ((id == 0 || id == iid) && guid.get(JAVA_INT_UNALIGNED, 4) == 0
                && guid.get(JAVA_LONG_UNALIGNED, 8) == 0x46000000000000c0L) {
            result.set(ADDRESS, 0, self);
            references.incrementAndGet();
            return 0;
        }
        result.set(ADDRESS, 0, NULL);
        return 0x80004002;
    }

    private int call(Method method, Object[] args) {
        return switch (method) {
            case QUERY -> query((MemorySegment) args[1], (MemorySegment) args[2]);
            case ADD -> references.incrementAndGet();
            case RELEASE -> release();
            case CONTINUE -> (int) args[1] != 0 ? 0x40101 : ((int) args[2] & 0x13) == 0 ? 0x40100 : 0;
            case FEEDBACK -> 0x40102;
            case GET, CAN_GET -> {
                var format = ((MemorySegment) args[1]).reinterpret(FORMAT_SIZE);
                byte[] content = formats.get(Short.toUnsignedInt(format.get(JAVA_SHORT, 0)));
                if (content == null || (format.get(JAVA_INT, POINTER * 2L + 8) & TYMED_HGLOBAL) == 0
                        || format.get(JAVA_INT, POINTER * 2L) != 1
                        || format.get(JAVA_INT, POINTER * 2L + 4) != -1)
                    yield DV_E_FORMATETC;
                if (method == GET) {
                    var medium = ((MemorySegment) args[2]).reinterpret(MEDIUM_SIZE);
                    medium.fill((byte) 0);
                    medium.set(JAVA_INT, 0, TYMED_HGLOBAL);
                    medium.set(ADDRESS, POINTER, Win32Clipboard.allocate(content));
                }
                yield 0;
            }
            case ENUM -> enumerate((int) args[1], (MemorySegment) args[2]);
            case ENTER, OVER, LEAVE, DROP -> drop(method, args);
            case ADVISE, UNADVISE, ENUM_ADVISE -> 0x80040003;
            default -> 0x80004001;
        };
    }

    private static void format(MemorySegment format, int id) {
        format.fill((byte) 0);
        format.set(JAVA_SHORT, 0, (short) id);
        format.set(JAVA_INT, 2L * POINTER, 1);
        format.set(JAVA_INT, 2L * POINTER + 4, -1);
        format.set(JAVA_INT, 2L * POINTER + 8, TYMED_HGLOBAL);
    }

    private int enumerate(int direction, MemorySegment result) {
        if (direction != 1 || !SHCreateStdEnumFmtEtc.available())
            return 0x80004001;
        try (var temp = Arena.ofConfined()) {
            var array = temp.allocate((long) formats.size() * FORMAT_SIZE, POINTER);
            int index = 0;
            for (int id : formats.keySet())
                format(array.asSlice(index++ * FORMAT_SIZE, FORMAT_SIZE), id);
            return SHCreateStdEnumFmtEtc.number(formats.size(), array, result);
        }
    }

    private int drop(Method method, Object[] args) {
        var target = window;
        var receiver = handler;
        if (target == null || receiver == null || !target.loop.isPlatformThread())
            return E_FAIL;
        try {
            if (method == LEAVE) {
                receiver.onDropEvent(new HostDropEvent(DropAction.LEAVE, 0, 0, payload, 0));
                return 0;
            }
            int index = method == OVER ? 1 : 2;
            var point = (MemorySegment) args[index + 1];
            var output = ((MemorySegment) args[index + 2]).reinterpret(4);
            int allowed = output.get(JAVA_INT, 0);
            output.set(JAVA_INT, 0, 0);
            if (method == ENTER || method == DROP)
                payload = read((MemorySegment) args[1]);
            try (var temp = Arena.ofConfined()) {
                var client = temp.allocate(Win32ABI.POINT_LAYOUT).copyFrom(point);
                ScreenToClient.exactCheck(target.hwnd, client);
                float scale = target.metrics().scaleFactor();
                var action = method == ENTER ? DropAction.ENTER : method == OVER ? DropAction.OVER : DropAction.DROP;
                var effect = receiver.onDropEvent(new HostDropEvent(action, client.get(JAVA_INT, 0) / scale,
                        client.get(JAVA_INT, 4) / scale, payload, target.input.modifiers()));
                int chosen = switch (effect) {
                    case COPY -> 1;
                    case MOVE -> 2;
                    case LINK -> 4;
                    default -> 0;
                };
                output.set(JAVA_INT, 0, chosen & allowed);
            }
            return 0;
        } catch (Throwable failure) {
            target.loop.report(failure);
            return E_FAIL;
        } finally {
            if (method == DROP || method == LEAVE)
                payload = DataTransfer.empty();
        }
    }

    /// IDataObject.GetData returns an owned STGMEDIUM even for in-process drags.
    private static DataTransfer read(MemorySegment data) throws Throwable {
        var own = LIVE.get(data.address());
        if (own != null && own.iid == DATA)
            return own.source;
        var result = DataTransfer.builder();
        var table = data.reinterpret(POINTER).get(ADDRESS, 0);
        var get = table.reinterpret(4L * POINTER).getAtIndex(ADDRESS, 3);
        try (var temp = Arena.ofConfined()) {
            var format = temp.allocate(FORMAT_SIZE, POINTER);
            var medium = temp.allocate(MEDIUM_SIZE, POINTER);
            int html = Win32Clipboard.format(DataTransfer.TEXT_HTML);
            int png = Win32Clipboard.format(DataTransfer.IMAGE_PNG);
            for (int id : new int[] { 13, 15, html, png }) {
                format(format, id);
                int hr = (int) GET_DATA.invokeExact(get, data, format, medium);
                if (hr < 0)
                    continue;
                try {
                    if (medium.get(JAVA_INT, 0) != TYMED_HGLOBAL)
                        continue;
                    var handle = medium.get(ADDRESS, POINTER);
                    if (id == 15) {
                        var files = WindowDesktop.readFiles(handle);
                        if (files != null)
                            result.putBytes(DataTransfer.TEXT_URI_LIST, files);
                        continue;
                    }
                    long size = GlobalSize.result(handle);
                    if (size <= 0 || size > Integer.MAX_VALUE)
                        continue;
                    var ptr = GlobalLock.handle(handle);
                    try {
                        var bytes = ptr.reinterpret(size);
                        if (id == 13) {
                            long end = 0;
                            while (end + 2 <= size && bytes.get(JAVA_SHORT, end) != 0)
                                end += 2;
                            result.putText(new String(bytes.asSlice(0, end).toArray(JAVA_BYTE), UTF_16LE));
                        } else if (id == html) {
                            result.putHTML(CFHTMLCodec.decode(bytes.toArray(JAVA_BYTE)));
                        } else
                            result.putBytes(DataTransfer.IMAGE_PNG, bytes.toArray(JAVA_BYTE));
                    } finally {
                        GlobalUnlock.number(handle);
                    }
                } finally {
                    ReleaseStgMedium.invoke(medium);
                }
            }
        }
        return result.build();
    }
}
