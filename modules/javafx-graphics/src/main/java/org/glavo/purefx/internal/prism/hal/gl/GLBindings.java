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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;

/// Strictly typed `invokeExact` FFM bindings for shared OpenGL 3.3 Core and OpenGL ES 3.0 commands.
///
/// Required symbol addresses are verified eagerly during device creation, while unbound downcall
/// handles live in lazy per-signature `static final` holders so HotSpot C2 constant-folds `invokeExact`.
@NotNullByDefault
public final class GLBindings {
    /// Native pointer width for GL buffer offsets and sizes.
    private static final boolean PTR_64 = ADDRESS.byteSize() == 8;

    /// Both GLintptr and GLsizeiptr are signed.
    private static final ValueLayout GL_SIZEIPTR = PTR_64 ? JAVA_LONG : JAVA_INT;

    /// Returns the actual layout used in buffer command descriptors.
    public static ValueLayout bufferLayout() {
        return GL_SIZEIPTR;
    }

    static final int GL_MAX_TEXTURE_SIZE = 0x0D33;
    static final int GL_MAX_SAMPLES = 0x8D57;
    static final int GL_TEXTURE_SWIZZLE_A = 0x8E45;
    static final int GL_REPEAT = 0x2901;
    static final int GL_UNSIGNED_SHORT = 0x1403;
    static final int GL_RGBA32F = 0x8814;
    static final int GL_RENDERBUFFER = 0x8D41;
    static final int GL_DEPTH24_STENCIL8 = 0x88F0;
    static final int GL_DEPTH_STENCIL_ATTACHMENT = 0x821A;
    static final int GL_DEPTH_STENCIL = 0x84F9;
    static final int GL_UNSIGNED_INT_24_8 = 0x84FA;
    static final int GL_FRONT_AND_BACK = 0x0408;
    static final int GL_LINE = 0x1B01;
    static final int GL_FILL = 0x1B02;
    static final int GL_STENCIL_BUFFER_BIT = 0x0400;
    static final int GL_DEPTH_BUFFER_BIT = 0x00000100;
    static final int GL_COLOR_BUFFER_BIT = 0x00004000;
    static final int GL_NO_ERROR = 0;
    static final int GL_ZERO = 0;
    static final int GL_ONE = 1;
    static final int GL_LINE_LOOP = 0x0002;
    static final int GL_TRIANGLES = 0x0004;
    static final int GL_TRIANGLE_STRIP = 0x0005;
    static final int GL_LESS = 0x0201;
    static final int GL_LEQUAL = 0x0203;
    static final int GL_GREATER = 0x0204;
    static final int GL_GEQUAL = 0x0206;
    static final int GL_ALWAYS = 0x0207;
    static final int GL_FRONT = 0x0404;
    static final int GL_BACK = 0x0405;
    static final int GL_CW = 0x0900;
    static final int GL_CCW = 0x0901;
    static final int GL_SRC_COLOR = 0x0300;
    static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    static final int GL_SRC_ALPHA = 0x0302;
    static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    static final int GL_DST_ALPHA = 0x0304;
    static final int GL_ONE_MINUS_DST_ALPHA = 0x0305;
    static final int GL_SRC1_COLOR = 0x88F9;
    static final int GL_ONE_MINUS_SRC1_COLOR = 0x88FA;
    static final int GL_SRC1_ALPHA = 0x8589;
    static final int GL_ONE_MINUS_SRC1_ALPHA = 0x88FB;
    static final int GL_FUNC_ADD = 0x8006;

    static final int GL_BLEND = 0x0BE2;
    static final int GL_CULL_FACE = 0x0B44;
    static final int GL_DEPTH_TEST = 0x0B71;
    static final int GL_SCISSOR_TEST = 0x0C11;
    static final int GL_FRAMEBUFFER_SRGB = 0x8DB9;

    static final int GL_VENDOR = 0x1F00;
    static final int GL_RENDERER = 0x1F01;
    static final int GL_VERSION = 0x1F02;
    static final int GL_EXTENSIONS = 0x1F03;
    static final int GL_NUM_EXTENSIONS = 0x821D;

    static final int GL_UNPACK_ALIGNMENT = 0x0CF5;
    static final int GL_UNPACK_ROW_LENGTH = 0x0CF2;
    static final int GL_PACK_ALIGNMENT = 0x0D05;
    static final int GL_NEAREST = 0x2600;
    static final int GL_LINEAR = 0x2601;
    static final int GL_CLAMP_TO_EDGE = 0x812F;
    static final int GL_TEXTURE_MAG_FILTER = 0x2800;
    static final int GL_TEXTURE_MIN_FILTER = 0x2801;
    static final int GL_TEXTURE_WRAP_S = 0x2802;
    static final int GL_TEXTURE_WRAP_T = 0x2803;
    static final int GL_TEXTURE_WRAP_R = 0x8072;
    static final int GL_TEXTURE_BASE_LEVEL = 0x813C;
    static final int GL_TEXTURE_MAX_LEVEL = 0x813D;
    static final int GL_TEXTURE0 = 0x84C0;
    static final int GL_TEXTURE_2D = 0x0DE1;

    static final int GL_UNSIGNED_BYTE = 0x1401;
    static final int GL_UNSIGNED_INT = 0x1405;
    static final int GL_FLOAT = 0x1406;
    static final int GL_HALF_FLOAT = 0x140B;
    static final int GL_DEPTH_COMPONENT = 0x1902;
    static final int GL_RED = 0x1903;
    static final int GL_RGBA = 0x1908;
    static final int GL_BGRA = 0x80E1;
    static final int GL_R8 = 0x8229;
    static final int GL_RGBA8 = 0x8058;
    static final int GL_SRGB8_ALPHA8 = 0x8C43;
    static final int GL_RGBA16F = 0x881A;
    static final int GL_DEPTH_COMPONENT32F = 0x8CAC;

    static final int GL_ARRAY_BUFFER = 0x8892;
    static final int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    static final int GL_UNIFORM_BUFFER = 0x8A11;
    static final int GL_COPY_READ_BUFFER = 0x8F36;
    static final int GL_COPY_WRITE_BUFFER = 0x8F37;
    static final int GL_STREAM_DRAW = 0x88E0;
    static final int GL_DYNAMIC_DRAW = 0x88E8;

    static final int GL_FRAMEBUFFER = 0x8D40;
    static final int GL_READ_FRAMEBUFFER = 0x8CA8;
    static final int GL_DRAW_FRAMEBUFFER = 0x8CA9;
    static final int GL_DEPTH_ATTACHMENT = 0x8D00;
    static final int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    static final int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
    static final int GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT = 0x8A34;

    static final int GL_FRAGMENT_SHADER = 0x8B30;
    static final int GL_VERTEX_SHADER = 0x8B31;
    static final int GL_COMPILE_STATUS = 0x8B81;
    static final int GL_LINK_STATUS = 0x8B82;
    static final int GL_INFO_LOG_LENGTH = 0x8B84;
    static final int GL_INVALID_INDEX = -1;

    static final int GL_PROGRAM_BINARY_RETRIEVABLE_HINT = 0x8257;
    static final int GL_PROGRAM_BINARY_LENGTH = 0x8741;
    static final int GL_NUM_PROGRAM_BINARY_FORMATS = 0x87FE;

    /// Downcall linker shared by all handles.
    private static final Linker LINKER = Linker.nativeLinker();

    private static final FunctionDescriptor DESC_VOID = FunctionDescriptor.ofVoid();
    private static final FunctionDescriptor DESC_VOID_I = FunctionDescriptor.ofVoid(JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_B = FunctionDescriptor.ofVoid(JAVA_BYTE);
    private static final FunctionDescriptor DESC_VOID_II = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_III = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_IIII = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_IIIII = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_IIIIIIIIII = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_IP = FunctionDescriptor.ofVoid(JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIP = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIPP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIIP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIPI = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_IIPPP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIIIIIP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIIIIIIIP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_IIIBIP = FunctionDescriptor.ofVoid(
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_BYTE, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_VOID_FFFF = FunctionDescriptor.ofVoid(
            JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT);
    private static final FunctionDescriptor DESC_VOID_ISIZEPI = FunctionDescriptor.ofVoid(
            JAVA_INT, GL_SIZEIPTR, ADDRESS, JAVA_INT);
    private static final FunctionDescriptor DESC_VOID_ISIZESIZEP = FunctionDescriptor.ofVoid(
            JAVA_INT, GL_SIZEIPTR, GL_SIZEIPTR, ADDRESS);
    private static final FunctionDescriptor DESC_INT = FunctionDescriptor.of(JAVA_INT);
    private static final FunctionDescriptor DESC_INT_I = FunctionDescriptor.of(JAVA_INT, JAVA_INT);
    private static final FunctionDescriptor DESC_INT_IP = FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS);
    private static final FunctionDescriptor DESC_PTR_I = FunctionDescriptor.of(ADDRESS, JAVA_INT);
    private static final FunctionDescriptor DESC_PTR_II = FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT);

    /// Default-ABI lazy `static final` downcall holders (used on all 64-bit platforms and non-WGL 32-bit).
    private static final class Sig {
        static final class Void {
            static final MethodHandle MH = bind(DESC_VOID, false);
        }

        static final class VoidI {
            static final MethodHandle MH = bind(DESC_VOID_I, false);
        }

        static final class VoidB {
            static final MethodHandle MH = bind(DESC_VOID_B, false);
        }

        static final class VoidII {
            static final MethodHandle MH = bind(DESC_VOID_II, false);
        }

        static final class VoidIII {
            static final MethodHandle MH = bind(DESC_VOID_III, false);
        }

        static final class VoidIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIII, false);
        }

        static final class VoidIIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIIII, false);
        }

        static final class VoidIIIIIIIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIIIII, false);
        }

        static final class VoidIP {
            static final MethodHandle MH = bind(DESC_VOID_IP, false);
        }

        static final class VoidIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIP, false);
        }

        static final class VoidIIPP {
            static final MethodHandle MH = bind(DESC_VOID_IIPP, false);
        }

        static final class VoidIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIP, false);
        }

        static final class VoidIIPI {
            static final MethodHandle MH = bind(DESC_VOID_IIPI, false);
        }

        static final class VoidIIPPP {
            static final MethodHandle MH = bind(DESC_VOID_IIPPP, false);
        }

        static final class VoidIIIIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIP, false);
        }

        static final class VoidIIIIIIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIIIP, false);
        }

        static final class VoidIIIBIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIBIP, false);
        }

        static final class VoidFFFF {
            static final MethodHandle MH = bind(DESC_VOID_FFFF, false);
        }

        static final class VoidISizePI {
            static final MethodHandle MH = bind(DESC_VOID_ISIZEPI, false);
        }

        static final class VoidISizeSizeP {
            static final MethodHandle MH = bind(DESC_VOID_ISIZESIZEP, false);
        }

        static final class Int {
            static final MethodHandle MH = bind(DESC_INT, false);
        }

        static final class IntI {
            static final MethodHandle MH = bind(DESC_INT_I, false);
        }

        static final class IntIP {
            static final MethodHandle MH = bind(DESC_INT_IP, false);
        }

        static final class PtrI {
            static final MethodHandle MH = bind(DESC_PTR_I, false);
        }

        static final class PtrII {
            static final MethodHandle MH = bind(DESC_PTR_II, false);
        }
    }

    /// 32-bit Windows WGL `stdcall` lazy `static final` downcall holders (never loaded on 64-bit JVMs).
    private static final class WglSig {
        static final class Void {
            static final MethodHandle MH = bind(DESC_VOID, true);
        }

        static final class VoidI {
            static final MethodHandle MH = bind(DESC_VOID_I, true);
        }

        static final class VoidB {
            static final MethodHandle MH = bind(DESC_VOID_B, true);
        }

        static final class VoidII {
            static final MethodHandle MH = bind(DESC_VOID_II, true);
        }

        static final class VoidIII {
            static final MethodHandle MH = bind(DESC_VOID_III, true);
        }

        static final class VoidIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIII, true);
        }

        static final class VoidIIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIIII, true);
        }

        static final class VoidIIIIIIIIII {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIIIII, true);
        }

        static final class VoidIP {
            static final MethodHandle MH = bind(DESC_VOID_IP, true);
        }

        static final class VoidIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIP, true);
        }

        static final class VoidIIPP {
            static final MethodHandle MH = bind(DESC_VOID_IIPP, true);
        }

        static final class VoidIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIP, true);
        }

        static final class VoidIIPI {
            static final MethodHandle MH = bind(DESC_VOID_IIPI, true);
        }

        static final class VoidIIPPP {
            static final MethodHandle MH = bind(DESC_VOID_IIPPP, true);
        }

        static final class VoidIIIIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIP, true);
        }

        static final class VoidIIIIIIIIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIIIIIIP, true);
        }

        static final class VoidIIIBIP {
            static final MethodHandle MH = bind(DESC_VOID_IIIBIP, true);
        }

        static final class VoidFFFF {
            static final MethodHandle MH = bind(DESC_VOID_FFFF, true);
        }

        static final class VoidISizePI {
            static final MethodHandle MH = bind(DESC_VOID_ISIZEPI, true);
        }

        static final class VoidISizeSizeP {
            static final MethodHandle MH = bind(DESC_VOID_ISIZESIZEP, true);
        }

        static final class Int {
            static final MethodHandle MH = bind(DESC_INT, true);
        }

        static final class IntI {
            static final MethodHandle MH = bind(DESC_INT_I, true);
        }

        static final class IntIP {
            static final MethodHandle MH = bind(DESC_INT_IP, true);
        }

        static final class PtrI {
            static final MethodHandle MH = bind(DESC_PTR_I, true);
        }

        static final class PtrII {
            static final MethodHandle MH = bind(DESC_PTR_II, true);
        }
    }

    private final boolean wglStdcall;

    private final MemorySegment glBindBufferBase;
    private final MemorySegment glGenRenderbuffers;
    private final MemorySegment glDeleteRenderbuffers;
    private final MemorySegment glBindRenderbuffer;
    private final MemorySegment glRenderbufferStorageMultisample;
    private final MemorySegment glFramebufferRenderbuffer;
    private final @Nullable MemorySegment glPolygonMode;
    private final MemorySegment glGetError;
    private final MemorySegment glGetString;
    private final MemorySegment glGetStringi;
    private final MemorySegment glGetIntegerv;
    private final MemorySegment glEnable;
    private final MemorySegment glDisable;
    private final MemorySegment glViewport;
    private final MemorySegment glScissor;
    private final MemorySegment glClearColor;
    private final MemorySegment glClear;
    private final MemorySegment glBlendFuncSeparate;
    private final MemorySegment glBlendEquationSeparate;
    private final MemorySegment glPixelStorei;
    private final MemorySegment glFinish;

    private final MemorySegment glGenBuffers;
    private final MemorySegment glDeleteBuffers;
    private final MemorySegment glBindBuffer;
    private final MemorySegment glBufferData;
    private final MemorySegment glBufferSubData;

    private final MemorySegment glGenVertexArrays;
    private final MemorySegment glDeleteVertexArrays;
    private final MemorySegment glBindVertexArray;
    private final MemorySegment glEnableVertexAttribArray;
    private final MemorySegment glVertexAttribPointer;

    private final MemorySegment glGenTextures;
    private final MemorySegment glDeleteTextures;
    private final MemorySegment glActiveTexture;
    private final MemorySegment glBindTexture;
    private final MemorySegment glTexParameteri;
    private final MemorySegment glTexImage2D;
    private final MemorySegment glTexSubImage2D;
    private final MemorySegment glGenSamplers;
    private final MemorySegment glDeleteSamplers;
    private final MemorySegment glBindSampler;
    private final MemorySegment glSamplerParameteri;

    private final MemorySegment glGenFramebuffers;
    private final MemorySegment glDeleteFramebuffers;
    private final MemorySegment glBindFramebuffer;
    private final MemorySegment glFramebufferTexture2D;
    private final MemorySegment glCheckFramebufferStatus;
    private final MemorySegment glBlitFramebuffer;
    private final MemorySegment glReadPixels;

    private final MemorySegment glCreateShader;
    private final MemorySegment glDeleteShader;
    private final MemorySegment glShaderSource;
    private final MemorySegment glCompileShader;
    private final MemorySegment glGetShaderiv;
    private final MemorySegment glGetShaderInfoLog;
    private final MemorySegment glCreateProgram;
    private final MemorySegment glDeleteProgram;
    private final MemorySegment glAttachShader;
    private final MemorySegment glLinkProgram;
    private final MemorySegment glUseProgram;
    private final MemorySegment glGetProgramiv;
    private final MemorySegment glGetProgramInfoLog;
    private final MemorySegment glGetUniformBlockIndex;
    private final MemorySegment glUniformBlockBinding;
    private final MemorySegment glGetUniformLocation;
    private final MemorySegment glUniform1i;
    private final MemorySegment glDrawElements;
    private final MemorySegment glDepthMask;
    private final MemorySegment glDepthFunc;
    private final MemorySegment glFrontFace;
    private final MemorySegment glCullFace;

    private final @Nullable MemorySegment glGetProgramBinary;
    private final @Nullable MemorySegment glProgramBinary;
    private final @Nullable MemorySegment glProgramParameteri;

    /// Resolves every required core command and optional program binary command.
    GLBindings(GLPlatform platform) {
        this(platform, true);
    }

    /// Resolves symbols eagerly while allowing unit tests to skip live context version queries.
    GLBindings(GLPlatform platform, boolean verifyContext) {
        wglStdcall = !PTR_64 && platform instanceof WGLPlatform;

        glBindBufferBase = req(platform, "glBindBufferBase");
        glGenRenderbuffers = req(platform, "glGenRenderbuffers");
        glDeleteRenderbuffers = req(platform, "glDeleteRenderbuffers");
        glBindRenderbuffer = req(platform, "glBindRenderbuffer");
        glRenderbufferStorageMultisample = req(platform, "glRenderbufferStorageMultisample");
        glFramebufferRenderbuffer = req(platform, "glFramebufferRenderbuffer");
        glPolygonMode = platform.isGLES() ? null : req(platform, "glPolygonMode");
        glGetError = req(platform, "glGetError");
        glGetString = req(platform, "glGetString");
        glGetStringi = req(platform, "glGetStringi");
        glGetIntegerv = req(platform, "glGetIntegerv");
        if (verifyContext)
            requireContext(platform.isGLES());
        glEnable = req(platform, "glEnable");
        glDisable = req(platform, "glDisable");
        glViewport = req(platform, "glViewport");
        glScissor = req(platform, "glScissor");
        glClearColor = req(platform, "glClearColor");
        glClear = req(platform, "glClear");
        glBlendFuncSeparate = req(platform, "glBlendFuncSeparate");
        glBlendEquationSeparate = req(platform, "glBlendEquationSeparate");
        glPixelStorei = req(platform, "glPixelStorei");
        glFinish = req(platform, "glFinish");

        glGenBuffers = req(platform, "glGenBuffers");
        glDeleteBuffers = req(platform, "glDeleteBuffers");
        glBindBuffer = req(platform, "glBindBuffer");
        glBufferData = req(platform, "glBufferData");
        glBufferSubData = req(platform, "glBufferSubData");

        glGenVertexArrays = req(platform, "glGenVertexArrays");
        glDeleteVertexArrays = req(platform, "glDeleteVertexArrays");
        glBindVertexArray = req(platform, "glBindVertexArray");
        glEnableVertexAttribArray = req(platform, "glEnableVertexAttribArray");
        glVertexAttribPointer = req(platform, "glVertexAttribPointer");

        glGenTextures = req(platform, "glGenTextures");
        glDeleteTextures = req(platform, "glDeleteTextures");
        glActiveTexture = req(platform, "glActiveTexture");
        glBindTexture = req(platform, "glBindTexture");
        glTexParameteri = req(platform, "glTexParameteri");
        glTexImage2D = req(platform, "glTexImage2D");
        glTexSubImage2D = req(platform, "glTexSubImage2D");
        glGenSamplers = req(platform, "glGenSamplers");
        glDeleteSamplers = req(platform, "glDeleteSamplers");
        glBindSampler = req(platform, "glBindSampler");
        glSamplerParameteri = req(platform, "glSamplerParameteri");

        glGenFramebuffers = req(platform, "glGenFramebuffers");
        glDeleteFramebuffers = req(platform, "glDeleteFramebuffers");
        glBindFramebuffer = req(platform, "glBindFramebuffer");
        glFramebufferTexture2D = req(platform, "glFramebufferTexture2D");
        glCheckFramebufferStatus = req(platform, "glCheckFramebufferStatus");
        glBlitFramebuffer = req(platform, "glBlitFramebuffer");
        glReadPixels = req(platform, "glReadPixels");

        glCreateShader = req(platform, "glCreateShader");
        glDeleteShader = req(platform, "glDeleteShader");
        glShaderSource = req(platform, "glShaderSource");
        glCompileShader = req(platform, "glCompileShader");
        glGetShaderiv = req(platform, "glGetShaderiv");
        glGetShaderInfoLog = req(platform, "glGetShaderInfoLog");
        glCreateProgram = req(platform, "glCreateProgram");
        glDeleteProgram = req(platform, "glDeleteProgram");
        glAttachShader = req(platform, "glAttachShader");
        glLinkProgram = req(platform, "glLinkProgram");
        glUseProgram = req(platform, "glUseProgram");
        glGetProgramiv = req(platform, "glGetProgramiv");
        glGetProgramInfoLog = req(platform, "glGetProgramInfoLog");
        glGetUniformBlockIndex = req(platform, "glGetUniformBlockIndex");
        glUniformBlockBinding = req(platform, "glUniformBlockBinding");
        glGetUniformLocation = req(platform, "glGetUniformLocation");
        glUniform1i = req(platform, "glUniform1i");
        glDrawElements = req(platform, "glDrawElements");
        glDepthMask = req(platform, "glDepthMask");
        glDepthFunc = req(platform, "glDepthFunc");
        glFrontFace = req(platform, "glFrontFace");
        glCullFace = req(platform, "glCullFace");

        glGetProgramBinary = opt(platform, "glGetProgramBinary");
        glProgramBinary = opt(platform, "glProgramBinary");
        glProgramParameteri = opt(platform, "glProgramParameteri");
    }

    /// Rejects drivers that return an older or compatibility context despite the platform request.
    private void requireContext(boolean es) {
        try (var arena = java.lang.foreign.Arena.ofConfined()) {
            var info = arena.allocate(JAVA_INT, 3);
            getIntegerv(0x821B, info); // GL_MAJOR_VERSION
            getIntegerv(0x821C, info.asSlice(4)); // GL_MINOR_VERSION
            if (es) {
                if (info.get(JAVA_INT, 0) < 3)
                    throw new UnsupportedOperationException("Requires OpenGL ES 3.0");
                return;
            }
            getIntegerv(0x9126, info.asSlice(8)); // GL_CONTEXT_PROFILE_MASK
            if (!supportsCore(info.get(JAVA_INT, 0), info.get(JAVA_INT, 4), info.get(JAVA_INT, 8)))
                throw new UnsupportedOperationException("Requires OpenGL 3.3 Core");
        }
    }

    /// Requires at least OpenGL 3.3 and the core profile bit.
    public static boolean supportsCore(int major, int minor, int profileMask) {
        return (major > 3 || (major == 3 && minor >= 3)) && (profileMask & 1) != 0;
    }

    /// WGL commands on 32-bit Windows require `stdcall` options.
    private static MethodHandle bind(FunctionDescriptor descriptor, boolean wgl) {
        return wgl ? LINKER.downcallHandle(descriptor, WindowsABI.options())
                : LINKER.downcallHandle(descriptor);
    }

    /// Resolves a required GL entry point address or throws if unavailable.
    private static MemorySegment req(GLPlatform platform, String name) {
        var addr = platform.procAddress(name);
        if (addr.address() == 0) {
            throw new UnsupportedOperationException("Missing required OpenGL function: " + name);
        }
        return addr;
    }

    /// Resolves an optional GL entry point address, returning `null` if unavailable.
    private static @Nullable MemorySegment opt(GLPlatform platform, String name) {
        var addr = platform.procAddress(name);
        return addr.address() == 0 ? null : addr;
    }

    /// Whether program binary save/load entry points are all present.
    boolean hasProgramBinarySymbols() {
        return glGetProgramBinary != null && glProgramBinary != null && glProgramParameteri != null;
    }

    void bindBufferBase(int target, int slot, int buffer) {
        try {
            if (wglStdcall)
                WglSig.VoidIII.MH.invokeExact(glBindBufferBase, target, slot, buffer);
            else
                Sig.VoidIII.MH.invokeExact(glBindBufferBase, target, slot, buffer);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genRenderbuffers(int count, MemorySegment buffers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenRenderbuffers, count, buffers);
            else
                Sig.VoidIP.MH.invokeExact(glGenRenderbuffers, count, buffers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteRenderbuffers(int count, MemorySegment buffers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteRenderbuffers, count, buffers);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteRenderbuffers, count, buffers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindRenderbuffer(int target, int buffer) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBindRenderbuffer, target, buffer);
            else
                Sig.VoidII.MH.invokeExact(glBindRenderbuffer, target, buffer);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void renderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIII.MH.invokeExact(glRenderbufferStorageMultisample, target, samples, internalFormat,
                        width, height);
            else
                Sig.VoidIIIII.MH.invokeExact(glRenderbufferStorageMultisample, target, samples, internalFormat,
                        width, height);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void framebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int buffer) {
        try {
            if (wglStdcall)
                WglSig.VoidIIII.MH.invokeExact(glFramebufferRenderbuffer, target, attachment, renderbufferTarget,
                        buffer);
            else
                Sig.VoidIIII.MH.invokeExact(glFramebufferRenderbuffer, target, attachment, renderbufferTarget, buffer);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void polygonMode(int face, int mode) {
        if (glPolygonMode == null)
            throw new UnsupportedOperationException("glPolygonMode unavailable");
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glPolygonMode, face, mode);
            else
                Sig.VoidII.MH.invokeExact(glPolygonMode, face, mode);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int getError() {
        try {
            return wglStdcall
                    ? (int) WglSig.Int.MH.invokeExact(glGetError)
                    : (int) Sig.Int.MH.invokeExact(glGetError);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    MemorySegment getString(int name) {
        try {
            return wglStdcall
                    ? (MemorySegment) WglSig.PtrI.MH.invokeExact(glGetString, name)
                    : (MemorySegment) Sig.PtrI.MH.invokeExact(glGetString, name);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    MemorySegment getStringi(int name, int index) {
        try {
            return wglStdcall
                    ? (MemorySegment) WglSig.PtrII.MH.invokeExact(glGetStringi, name, index)
                    : (MemorySegment) Sig.PtrII.MH.invokeExact(glGetStringi, name, index);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getIntegerv(int pname, MemorySegment data) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGetIntegerv, pname, data);
            else
                Sig.VoidIP.MH.invokeExact(glGetIntegerv, pname, data);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void enable(int cap) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glEnable, cap);
            else
                Sig.VoidI.MH.invokeExact(glEnable, cap);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void disable(int cap) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glDisable, cap);
            else
                Sig.VoidI.MH.invokeExact(glDisable, cap);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void viewport(int x, int y, int w, int h) {
        try {
            if (wglStdcall)
                WglSig.VoidIIII.MH.invokeExact(glViewport, x, y, w, h);
            else
                Sig.VoidIIII.MH.invokeExact(glViewport, x, y, w, h);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void scissor(int x, int y, int w, int h) {
        try {
            if (wglStdcall)
                WglSig.VoidIIII.MH.invokeExact(glScissor, x, y, w, h);
            else
                Sig.VoidIIII.MH.invokeExact(glScissor, x, y, w, h);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void clearColor(float r, float g, float b, float a) {
        try {
            if (wglStdcall)
                WglSig.VoidFFFF.MH.invokeExact(glClearColor, r, g, b, a);
            else
                Sig.VoidFFFF.MH.invokeExact(glClearColor, r, g, b, a);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void clear(int mask) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glClear, mask);
            else
                Sig.VoidI.MH.invokeExact(glClear, mask);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void blendFuncSeparate(int srgb, int drgb, int sa, int da) {
        try {
            if (wglStdcall)
                WglSig.VoidIIII.MH.invokeExact(glBlendFuncSeparate, srgb, drgb, sa, da);
            else
                Sig.VoidIIII.MH.invokeExact(glBlendFuncSeparate, srgb, drgb, sa, da);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void blendEquationSeparate(int mrgb, int ma) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBlendEquationSeparate, mrgb, ma);
            else
                Sig.VoidII.MH.invokeExact(glBlendEquationSeparate, mrgb, ma);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void pixelStorei(int pname, int param) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glPixelStorei, pname, param);
            else
                Sig.VoidII.MH.invokeExact(glPixelStorei, pname, param);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void finish() {
        try {
            if (wglStdcall)
                WglSig.Void.MH.invokeExact(glFinish);
            else
                Sig.Void.MH.invokeExact(glFinish);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genBuffers(int n, MemorySegment buffers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenBuffers, n, buffers);
            else
                Sig.VoidIP.MH.invokeExact(glGenBuffers, n, buffers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteBuffers(int n, MemorySegment buffers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteBuffers, n, buffers);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteBuffers, n, buffers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindBuffer(int target, int buffer) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBindBuffer, target, buffer);
            else
                Sig.VoidII.MH.invokeExact(glBindBuffer, target, buffer);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /// Allocates a buffer whose size fits GLsizeiptr.
    void bufferData(int target, long size, MemorySegment data, int usage) {
        try {
            if (PTR_64) {
                Sig.VoidISizePI.MH.invokeExact(glBufferData, target, size, data, usage);
            } else if (wglStdcall) {
                WglSig.VoidISizePI.MH.invokeExact(glBufferData, target, Math.toIntExact(size), data, usage);
            } else {
                Sig.VoidISizePI.MH.invokeExact(glBufferData, target, Math.toIntExact(size), data, usage);
            }
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /// Updates an addressable range of the bound buffer.
    void bufferSubData(int target, long offset, long size, MemorySegment data) {
        try {
            if (PTR_64) {
                Sig.VoidISizeSizeP.MH.invokeExact(glBufferSubData, target, offset, size, data);
            } else if (wglStdcall) {
                WglSig.VoidISizeSizeP.MH.invokeExact(glBufferSubData, target, Math.toIntExact(offset),
                        Math.toIntExact(size), data);
            } else {
                Sig.VoidISizeSizeP.MH.invokeExact(glBufferSubData, target, Math.toIntExact(offset),
                        Math.toIntExact(size), data);
            }
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genVertexArrays(int n, MemorySegment arrays) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenVertexArrays, n, arrays);
            else
                Sig.VoidIP.MH.invokeExact(glGenVertexArrays, n, arrays);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteVertexArrays(int n, MemorySegment arrays) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteVertexArrays, n, arrays);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteVertexArrays, n, arrays);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindVertexArray(int array) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glBindVertexArray, array);
            else
                Sig.VoidI.MH.invokeExact(glBindVertexArray, array);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void enableVertexAttribArray(int index) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glEnableVertexAttribArray, index);
            else
                Sig.VoidI.MH.invokeExact(glEnableVertexAttribArray, index);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void vertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIBIP.MH.invokeExact(glVertexAttribPointer, index, size, type,
                        (byte) (normalized ? 1 : 0), stride, MemorySegment.ofAddress(offset));
            else
                Sig.VoidIIIBIP.MH.invokeExact(glVertexAttribPointer, index, size, type,
                        (byte) (normalized ? 1 : 0), stride, MemorySegment.ofAddress(offset));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genTextures(int n, MemorySegment textures) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenTextures, n, textures);
            else
                Sig.VoidIP.MH.invokeExact(glGenTextures, n, textures);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteTextures(int n, MemorySegment textures) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteTextures, n, textures);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteTextures, n, textures);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void activeTexture(int texture) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glActiveTexture, texture);
            else
                Sig.VoidI.MH.invokeExact(glActiveTexture, texture);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindTexture(int target, int texture) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBindTexture, target, texture);
            else
                Sig.VoidII.MH.invokeExact(glBindTexture, target, texture);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void texParameteri(int target, int pname, int param) {
        try {
            if (wglStdcall)
                WglSig.VoidIII.MH.invokeExact(glTexParameteri, target, pname, param);
            else
                Sig.VoidIII.MH.invokeExact(glTexParameteri, target, pname, param);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void texImage2D(int target, int level, int internalformat, int width, int height,
            int border, int format, int type, MemorySegment data) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIIIIIIP.MH.invokeExact(glTexImage2D, target, level, internalformat, width, height,
                        border, format, type, data);
            else
                Sig.VoidIIIIIIIIP.MH.invokeExact(glTexImage2D, target, level, internalformat, width, height,
                        border, format, type, data);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void texSubImage2D(int target, int level, int x, int y, int width, int height,
            int format, int type, MemorySegment data) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIIIIIIP.MH.invokeExact(glTexSubImage2D, target, level, x, y, width, height,
                        format, type, data);
            else
                Sig.VoidIIIIIIIIP.MH.invokeExact(glTexSubImage2D, target, level, x, y, width, height,
                        format, type, data);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genSamplers(int n, MemorySegment samplers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenSamplers, n, samplers);
            else
                Sig.VoidIP.MH.invokeExact(glGenSamplers, n, samplers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteSamplers(int n, MemorySegment samplers) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteSamplers, n, samplers);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteSamplers, n, samplers);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindSampler(int unit, int sampler) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBindSampler, unit, sampler);
            else
                Sig.VoidII.MH.invokeExact(glBindSampler, unit, sampler);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void samplerParameteri(int sampler, int pname, int param) {
        try {
            if (wglStdcall)
                WglSig.VoidIII.MH.invokeExact(glSamplerParameteri, sampler, pname, param);
            else
                Sig.VoidIII.MH.invokeExact(glSamplerParameteri, sampler, pname, param);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void genFramebuffers(int n, MemorySegment fbs) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glGenFramebuffers, n, fbs);
            else
                Sig.VoidIP.MH.invokeExact(glGenFramebuffers, n, fbs);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteFramebuffers(int n, MemorySegment fbs) {
        try {
            if (wglStdcall)
                WglSig.VoidIP.MH.invokeExact(glDeleteFramebuffers, n, fbs);
            else
                Sig.VoidIP.MH.invokeExact(glDeleteFramebuffers, n, fbs);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void bindFramebuffer(int target, int fb) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glBindFramebuffer, target, fb);
            else
                Sig.VoidII.MH.invokeExact(glBindFramebuffer, target, fb);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void framebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIII.MH.invokeExact(glFramebufferTexture2D, target, attachment, textarget, texture, level);
            else
                Sig.VoidIIIII.MH.invokeExact(glFramebufferTexture2D, target, attachment, textarget, texture, level);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int checkFramebufferStatus(int target) {
        try {
            return wglStdcall
                    ? (int) WglSig.IntI.MH.invokeExact(glCheckFramebufferStatus, target)
                    : (int) Sig.IntI.MH.invokeExact(glCheckFramebufferStatus, target);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void blitFramebuffer(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1,
            int mask, int filter) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIIIIIIII.MH.invokeExact(glBlitFramebuffer, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1,
                        mask, filter);
            else
                Sig.VoidIIIIIIIIII.MH.invokeExact(glBlitFramebuffer, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1,
                        mask, filter);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void readPixels(int x, int y, int width, int height, int format, int type, MemorySegment pixels) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIIIIP.MH.invokeExact(glReadPixels, x, y, width, height, format, type, pixels);
            else
                Sig.VoidIIIIIIP.MH.invokeExact(glReadPixels, x, y, width, height, format, type, pixels);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int createShader(int type) {
        try {
            return wglStdcall
                    ? (int) WglSig.IntI.MH.invokeExact(glCreateShader, type)
                    : (int) Sig.IntI.MH.invokeExact(glCreateShader, type);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteShader(int shader) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glDeleteShader, shader);
            else
                Sig.VoidI.MH.invokeExact(glDeleteShader, shader);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void shaderSource(int shader, int count, MemorySegment strings, MemorySegment lengths) {
        try {
            if (wglStdcall)
                WglSig.VoidIIPP.MH.invokeExact(glShaderSource, shader, count, strings, lengths);
            else
                Sig.VoidIIPP.MH.invokeExact(glShaderSource, shader, count, strings, lengths);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void compileShader(int shader) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glCompileShader, shader);
            else
                Sig.VoidI.MH.invokeExact(glCompileShader, shader);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getShaderiv(int shader, int pname, MemorySegment params) {
        try {
            if (wglStdcall)
                WglSig.VoidIIP.MH.invokeExact(glGetShaderiv, shader, pname, params);
            else
                Sig.VoidIIP.MH.invokeExact(glGetShaderiv, shader, pname, params);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getShaderInfoLog(int shader, int maxLength, MemorySegment length, MemorySegment infoLog) {
        try {
            if (wglStdcall)
                WglSig.VoidIIPP.MH.invokeExact(glGetShaderInfoLog, shader, maxLength, length, infoLog);
            else
                Sig.VoidIIPP.MH.invokeExact(glGetShaderInfoLog, shader, maxLength, length, infoLog);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int createProgram() {
        try {
            return wglStdcall
                    ? (int) WglSig.Int.MH.invokeExact(glCreateProgram)
                    : (int) Sig.Int.MH.invokeExact(glCreateProgram);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void deleteProgram(int program) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glDeleteProgram, program);
            else
                Sig.VoidI.MH.invokeExact(glDeleteProgram, program);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void attachShader(int program, int shader) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glAttachShader, program, shader);
            else
                Sig.VoidII.MH.invokeExact(glAttachShader, program, shader);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void linkProgram(int program) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glLinkProgram, program);
            else
                Sig.VoidI.MH.invokeExact(glLinkProgram, program);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void useProgram(int program) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glUseProgram, program);
            else
                Sig.VoidI.MH.invokeExact(glUseProgram, program);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getProgramiv(int program, int pname, MemorySegment params) {
        try {
            if (wglStdcall)
                WglSig.VoidIIP.MH.invokeExact(glGetProgramiv, program, pname, params);
            else
                Sig.VoidIIP.MH.invokeExact(glGetProgramiv, program, pname, params);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getProgramInfoLog(int program, int maxLength, MemorySegment length, MemorySegment infoLog) {
        try {
            if (wglStdcall)
                WglSig.VoidIIPP.MH.invokeExact(glGetProgramInfoLog, program, maxLength, length, infoLog);
            else
                Sig.VoidIIPP.MH.invokeExact(glGetProgramInfoLog, program, maxLength, length, infoLog);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int getUniformBlockIndex(int program, MemorySegment name) {
        try {
            return wglStdcall
                    ? (int) WglSig.IntIP.MH.invokeExact(glGetUniformBlockIndex, program, name)
                    : (int) Sig.IntIP.MH.invokeExact(glGetUniformBlockIndex, program, name);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void uniformBlockBinding(int program, int blockIndex, int bindingPoint) {
        try {
            if (wglStdcall)
                WglSig.VoidIII.MH.invokeExact(glUniformBlockBinding, program, blockIndex, bindingPoint);
            else
                Sig.VoidIII.MH.invokeExact(glUniformBlockBinding, program, blockIndex, bindingPoint);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    int getUniformLocation(int program, MemorySegment name) {
        try {
            return wglStdcall
                    ? (int) WglSig.IntIP.MH.invokeExact(glGetUniformLocation, program, name)
                    : (int) Sig.IntIP.MH.invokeExact(glGetUniformLocation, program, name);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void uniform1i(int location, int v0) {
        try {
            if (wglStdcall)
                WglSig.VoidII.MH.invokeExact(glUniform1i, location, v0);
            else
                Sig.VoidII.MH.invokeExact(glUniform1i, location, v0);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void drawElements(int mode, int count, int type, long offsetBytes) {
        try {
            if (wglStdcall)
                WglSig.VoidIIIP.MH.invokeExact(glDrawElements, mode, count, type,
                        MemorySegment.ofAddress(offsetBytes));
            else
                Sig.VoidIIIP.MH.invokeExact(glDrawElements, mode, count, type, MemorySegment.ofAddress(offsetBytes));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void depthMask(boolean flag) {
        try {
            if (wglStdcall)
                WglSig.VoidB.MH.invokeExact(glDepthMask, (byte) (flag ? 1 : 0));
            else
                Sig.VoidB.MH.invokeExact(glDepthMask, (byte) (flag ? 1 : 0));
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void depthFunc(int func) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glDepthFunc, func);
            else
                Sig.VoidI.MH.invokeExact(glDepthFunc, func);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void frontFace(int mode) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glFrontFace, mode);
            else
                Sig.VoidI.MH.invokeExact(glFrontFace, mode);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void cullFace(int mode) {
        try {
            if (wglStdcall)
                WglSig.VoidI.MH.invokeExact(glCullFace, mode);
            else
                Sig.VoidI.MH.invokeExact(glCullFace, mode);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void programParameteri(int program, int pname, int value) {
        if (glProgramParameteri == null)
            return;
        try {
            if (wglStdcall)
                WglSig.VoidIII.MH.invokeExact(glProgramParameteri, program, pname, value);
            else
                Sig.VoidIII.MH.invokeExact(glProgramParameteri, program, pname, value);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void getProgramBinary(int program, int bufSize, MemorySegment length, MemorySegment binaryFormat,
            MemorySegment binary) {
        if (glGetProgramBinary == null)
            throw new UnsupportedOperationException("glGetProgramBinary unavailable");
        try {
            if (wglStdcall)
                WglSig.VoidIIPPP.MH.invokeExact(glGetProgramBinary, program, bufSize, length, binaryFormat, binary);
            else
                Sig.VoidIIPPP.MH.invokeExact(glGetProgramBinary, program, bufSize, length, binaryFormat, binary);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    void programBinary(int program, int binaryFormat, MemorySegment binary, int length) {
        if (glProgramBinary == null)
            throw new UnsupportedOperationException("glProgramBinary unavailable");
        try {
            if (wglStdcall)
                WglSig.VoidIIPI.MH.invokeExact(glProgramBinary, program, binaryFormat, binary, length);
            else
                Sig.VoidIIPI.MH.invokeExact(glProgramBinary, program, binaryFormat, binary, length);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /// Propagates errors and wraps checked throwables from `invokeExact`.
    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r)
            return r;
        if (t instanceof Error e)
            throw e;
        return new IllegalStateException("OpenGL downcall failed", t);
    }
}
