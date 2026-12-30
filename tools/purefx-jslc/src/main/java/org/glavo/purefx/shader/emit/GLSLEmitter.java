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

package org.glavo.purefx.shader.emit;

import org.glavo.purefx.shader.ir.*;
import org.glavo.purefx.shader.ir.Expr.*;
import org.glavo.purefx.shader.ir.Stmt.*;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Emits desktop and ES shaders from the same stage interfaces and parameter layout.
@NotNullByDefault
@SuppressWarnings("exports")
public final class GLSLEmitter {
    /// Output source buffer for one entry point.
    private final StringBuilder source = new StringBuilder();

    /// ESSL 1.00 requires uniform array subscripts to use the loop counter directly.
    private @Nullable Assign loopAlias;

    /// Target language features.
    private final boolean legacy;
    private final boolean explicitLocations;
    private final boolean namedBlocks;

    /// Active shader stage being emitted.
    private @Nullable ShaderStage stage;

    /// Current indentation depth.
    private int depth;

    /// Whether the current function must return a value after a discard.
    private boolean returnsValue;

    /// Declared return type of the current helper function, or null for void/entry points.
    private @Nullable ShaderType currentReturnType;

    /// Whether the current entry point writes a dual-source secondary color output.
    private final boolean dualSource;

    /// Emits a standalone vertex or fragment shader with `void main()` and its reachable helpers.
    public static String emit(ShaderModule module, String entryName, GLSLProfile profile) {
        var reachable = ShaderValidator.reachable(module, entryName);
        var entry = reachable.getLast();
        return new GLSLEmitter(module, reachable, entry, profile).source.toString();
    }

    /// Emits header, uniform block, combined samplers, stage interface, helpers, and `main()`.
    private GLSLEmitter(ShaderModule module, List<ShaderFunction> functions, ShaderFunction entry,
            GLSLProfile profile) {
        legacy = profile.legacy();
        namedBlocks = profile != GLSLProfile.GLSL_140;
        explicitLocations = !legacy && profile != GLSLProfile.GLSL_140;
        this.dualSource = entry.stage() == ShaderStage.FRAGMENT
                && entry.outputs().stream().anyMatch(output -> output.blendIndex() != 0);
        if (dualSource && !explicitLocations)
            throw new IllegalArgumentException("Dual-source outputs require a modern shader profile");
        if (profile == GLSLProfile.ESSL_100) {
            line("#version 100");
            line("#ifdef GL_FRAGMENT_PRECISION_HIGH");
            line("precision highp float;");
            line("#else");
            line("precision mediump float;");
            line("#endif");
        } else if (profile == GLSLProfile.GLSL_120) {
            line("#version 120");
        } else if (profile == GLSLProfile.GLSL_140) {
            line("#version 140");
        } else if (profile == GLSLProfile.GLSL_330) {
            line("#version 330 core");
        } else {
            line("#version 300 es");
            if (dualSource) {
                line("#extension GL_EXT_blend_func_extended : require");
            }
            line("precision highp float;");
            line("precision highp int;");
        }
        line("");

        for (var block : module.uniforms()) {
            if (legacy) {
                for (var field : block.fields()) {
                    line("uniform " + type(field.type()) + " " + parameter(block, field) + field.suffix() + ";");
                }
                continue;
            }
            line("layout(std140) uniform " + block.name() + " {");
            for (var field : block.fields()) {
                var t = field.type();
                // std140 booleans are encoded as 32-bit unsigned ints matching WGSL/MSL packing.
                var storage = t.isBool() ? ShaderType.vector(ShaderType.UINT, t.componentCount()) : t;
                String name = namedBlocks ? field.name() : parameter(block, field);
                line("    " + type(storage) + " " + name + field.suffix() + ";");
            }
            line(namedBlocks ? "} " + instance(block) + ";" : "};");
        }
        for (var tex : module.textures()) {
            line("uniform " + samplerType(tex.componentType()) + " " + tex.name() + ";");
        }
        if (!module.uniforms().isEmpty() || !module.textures().isEmpty()) {
            line("");
        }

        emitStageInterface(entry);
        for (var fn : functions) {
            function(fn, fn == entry);
        }
    }

    /// Declares vertex inputs, inter-stage varyings, and fragment outputs for the target entry.
    private void emitStageInterface(ShaderFunction entry) {
        if (entry.stage() == ShaderStage.VERTEX) {
            for (var input : entry.inputs()) {
                if (input.builtIn() == null) {
                    String qualifier = explicitLocations ? "layout(location = " + input.location() + ") in "
                            : legacy ? "attribute " : "in ";
                    line(qualifier + type(input.type()) + " " + attribute(input) + ";");
                }
            }
            for (var output : entry.outputs()) {
                if (output.builtIn() == null) {
                    line((legacy ? "varying " : output.flat() ? "flat out " : "out ") + type(output.type())
                            + " v_loc" + output.location() + ";");
                }
            }
        } else if (entry.stage() == ShaderStage.FRAGMENT) {
            for (var input : entry.inputs()) {
                if (input.builtIn() == null) {
                    line((legacy ? "varying " : input.flat() ? "flat in " : "in ") + type(input.type())
                            + " v_loc" + input.location() + ";");
                }
            }
            if (legacy)
                return;
            if (dualSource) {
                for (var output : entry.outputs()) {
                    if (output.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
                        line("layout(location = 0, index = " + output.blendIndex() + ") out "
                                + type(output.type()) + " fragColor" + output.blendIndex() + ";");
                    }
                }
            } else {
                for (var output : entry.outputs()) {
                    if (output.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
                        line((explicitLocations ? "layout(location = 0) " : "")
                                + "out " + type(output.type()) + " fragColor;");
                    } else if (output.builtIn() == null) {
                        line("layout(location = " + output.location() + ") out " + type(output.type())
                                + " fragOut" + output.location() + ";");
                    }
                }
            }
        }
    }

    /// Appends one indented line terminated with LF.
    private void line(String text) {
        if (!text.isEmpty())
            source.append("    ".repeat(depth)).append(text);
        source.append('\n');
    }

    private String attribute(StageInput input) {
        return explicitLocations ? "a_" + input.name() : "a" + input.location();
    }

    /// Legacy GL reflects active uniforms by block binding and byte offset in the shared buffer.
    private static String parameter(UniformBlock block, UniformField field) {
        return "p" + block.binding() + "_" + block.offsetBytes(block.fields().indexOf(field)) + "_" + field.name();
    }

    /// Scoped instance name for a uniform block.
    private static String instance(UniformBlock block) {
        return "uniform_" + block.name();
    }

    /// GLSL 330 / ESSL 300 sampler spelling for a 2D texture component type.
    private static String samplerType(ShaderType component) {
        return switch (component) {
            case INT -> "isampler2D";
            case UINT -> "usampler2D";
            case FLOAT -> "sampler2D";
            default -> throw new IllegalArgumentException("Unsupported sampler component type: " + component);
        };
    }

    /// Native GLSL scalar, vector, or square matrix type spelling.
    private static String type(@Nullable ShaderType t) {
        if (t == null)
            return "void";
        if (t.isMatrix()) {
            int n = t.std140Size() / 16;
            return "mat" + n;
        }
        if (t.isVector()) {
            String prefix = switch (t.componentType()) {
                case FLOAT -> "vec";
                case INT -> "ivec";
                case UINT -> "uvec";
                case BOOL -> "bvec";
                default -> throw new AssertionError(t);
            };
            return prefix + t.componentCount();
        }
        return switch (t) {
            case FLOAT -> "float";
            case INT -> "int";
            case UINT -> "uint";
            case BOOL -> "bool";
            default -> throw new AssertionError(t);
        };
    }

    /// Emits a helper or the entry point mapped to `void main()`.
    private void function(ShaderFunction f, boolean isEntry) {
        stage = f.stage();
        currentReturnType = f.returnType();
        returnsValue = currentReturnType != null;
        line("");
        if (isEntry) {
            line("void main() {");
        } else {
            String args = f.parameters().stream()
                    .map(p -> type(p.type()) + " v_" + p.name())
                    .collect(Collectors.joining(", "));
            line(type(f.returnType()) + " " + f.name() + "(" + args + ") {");
        }
        depth++;
        if (!body(f.body()) && returnsValue) {
            line("return " + zeroValue(Objects.requireNonNull(f.returnType())) + ";");
        }
        depth--;
        line("}");
    }

    /// Zero initializer matching GLSL 330 / ESSL 300 constructor rules.
    private static String zeroValue(ShaderType t) {
        if (t.isBool())
            return t.isScalar() ? "false" : type(t) + "(false)";
        if (t.isUnsignedInt())
            return t.isScalar() ? "0u" : type(t) + "(0u)";
        if (t.isSignedInt())
            return t.isScalar() ? "0" : type(t) + "(0)";
        return t.isScalar() ? "0.0" : type(t) + "(0.0)";
    }

    /// Emits structured statements and reports whether all paths return or discard.
    private boolean body(List<Stmt> statements) {
        boolean done = false;
        for (var stmt : statements) {
            switch (stmt) {
                case VarDecl d -> line(type(d.type()) + " v_" + d.name() + " = "
                        + (d.init() == null ? zeroValue(d.type()) : expr(d.init())) + ";");
                case Assign a -> {
                    line("v_" + a.targetName() + (a.swizzle() == null ? "" : "." + a.swizzle())
                            + " = " + expr(a.value()) + ";");
                    if (loopAlias != null && a != loopAlias && a.targetName().equals(loopAlias.targetName()))
                        loopAlias = null;
                }
                case StageOutputWrite w -> writeOutput(w);
                case If i -> {
                    line("if (" + expr(i.condition()) + ") {");
                    depth++;
                    boolean left = body(i.thenBody());
                    depth--;
                    boolean right = false;
                    if (!i.elseBody().isEmpty()) {
                        line("} else {");
                        depth++;
                        right = body(i.elseBody());
                        depth--;
                    }
                    line("}");
                    if (left && right)
                        done = true;
                }
                case ForRange loop -> {
                    String name = "v_" + loop.loopVar();
                    line("for (int " + name + " = " + TextEmitterSupport.integer(loop.startInclusive()) + "; " + name
                            + " < " + TextEmitterSupport.integer(loop.endExclusive()) + "; " + name + "++) {");
                    depth++;
                    Assign previous = loopAlias;
                    loopAlias = legacy && !loop.body().isEmpty() && loop.body().getFirst() instanceof Assign alias
                            && alias.value() instanceof VarRef ref && ref.name().equals(loop.loopVar()) ? alias : null;
                    body(loop.body());
                    loopAlias = previous;
                    depth--;
                    line("}");
                }
                case Return r -> {
                    line(r.value() == null ? "return;" : "return " + expr(r.value()) + ";");
                    done = true;
                }
                case Discard _ -> {
                    line("discard;");
                    if (returnsValue && currentReturnType != null) {
                        // Guarded for unreachable helper safety.
                        line("return " + zeroValue(currentReturnType) + ";");
                    }
                    done = true;
                }
            }
        }
        return done;
    }

    /// Writes a stage output, preserving the projection supplied by Prism.
    private void writeOutput(StageOutputWrite w) {
        var out = w.output();
        if (out.builtIn() == ShaderBuiltIn.POSITION) {
            line("gl_Position = " + expr(w.value()) + ";");
        } else if (out.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
            String target = legacy ? "gl_FragColor" : dualSource ? "fragColor" + out.blendIndex() : "fragColor";
            line(target + " = " + expr(w.value()) + ";");
        } else if (stage == ShaderStage.FRAGMENT) {
            line("fragOut" + out.location() + " = " + expr(w.value()) + ";");
        } else {
            line("v_loc" + out.location() + " = " + expr(w.value()) + ";");
        }
    }

    /// Broadcasts a scalar expression to the requested vector width when needed.
    private String broadcast(Expr e, int width) {
        String value = expr(e);
        if (!e.type().isScalar() || width == 1)
            return value;
        return type(ShaderType.vector(e.type(), width)) + "(" + value + ")";
    }

    /// Formats an argument list, optionally widening scalars to match the target vector width.
    private String args(List<Expr> values, int width) {
        return values.stream().map(arg -> broadcast(arg, width)).collect(Collectors.joining(", "));
    }

    /// Reads a uniform member, unpacking std140 booleans stored as unsigned ints.
    private String uniform(UniformFieldRef ref) {
        if (legacy)
            return parameter(ref.block(), ref.field());
        String member = namedBlocks ? instance(ref.block()) + "." + ref.field().name()
                : parameter(ref.block(), ref.field());
        if (ref.type().isBool()) {
            var zero = zeroValue(ShaderType.vector(ShaderType.UINT, ref.type().componentCount()));
            return ref.type().isScalar() ? "(" + member + " != 0u)" : "notEqual(" + member + ", " + zero + ")";
        }
        return member;
    }

    /// Maps bit-reinterpretation casts to GLSL 330 / ESSL 300 built-ins.
    private String bitcast(Bitcast c) {
        var src = c.value().type().componentType();
        var dst = c.type().componentType();
        String v = expr(c.value());
        if (src == dst)
            return v;
        if (src == ShaderType.FLOAT && dst == ShaderType.UINT)
            return "floatBitsToUint(" + v + ")";
        if (src == ShaderType.FLOAT && dst == ShaderType.INT)
            return "floatBitsToInt(" + v + ")";
        if (src == ShaderType.UINT && dst == ShaderType.FLOAT)
            return "uintBitsToFloat(" + v + ")";
        if (src == ShaderType.INT && dst == ShaderType.FLOAT)
            return "intBitsToFloat(" + v + ")";
        return type(c.type()) + "(" + v + ")";
    }

    /// Lowers binary operators, using relational built-ins for vectors and truncated remainder for floats.
    private String binary(Binary b) {
        int n = b.type().componentCount();
        if (b.op() == BinaryOp.MOD && b.type().isFloat()) {
            String left = broadcast(b.left(), n);
            String right = broadcast(b.right(), n);
            return "((" + left + ") - (" + right + ") * trunc((" + left + ") / (" + right + ")))";
        }
        if (n > 1) {
            String rel = switch (b.op()) {
                case EQ -> "equal";
                case NE -> "notEqual";
                case LT -> "lessThan";
                case LE -> "lessThanEqual";
                case GT -> "greaterThan";
                case GE -> "greaterThanEqual";
                default -> null;
            };
            if (rel != null) {
                int w = Math.max(b.left().type().componentCount(), b.right().type().componentCount());
                return rel + "(" + broadcast(b.left(), w) + ", " + broadcast(b.right(), w) + ")";
            }
            if (b.op() == BinaryOp.AND || b.op() == BinaryOp.OR) {
                var uvec = ShaderType.vector(ShaderType.UINT, n);
                String op = b.op() == BinaryOp.AND ? "&" : "|";
                return "notEqual((" + type(uvec) + "(" + broadcast(b.left(), n) + ") " + op + " "
                        + type(uvec) + "(" + broadcast(b.right(), n) + ")), " + zeroValue(uvec) + ")";
            }
        }
        return "(" + expr(b.left()) + " " + TextEmitterSupport.symbol(b.op()) + " " + expr(b.right()) + ")";
    }

    /// Translates scalar and vector conditional selection for GLSL 330 / ESSL 300.
    private String select(Select s) {
        if (s.condition().type().isScalar()) {
            return "((" + expr(s.condition()) + ") ? (" + expr(s.whenTrue()) + ") : (" + expr(s.whenFalse()) + "))";
        }
        var t = s.whenTrue().type();
        var fvec = ShaderType.vector(ShaderType.FLOAT, t.componentCount());
        if (t.isFloat()) {
            return "mix(" + expr(s.whenFalse()) + ", " + expr(s.whenTrue()) + ", "
                    + type(fvec) + "(" + expr(s.condition()) + "))";
        }
        var parts = new StringJoiner(", ", type(t) + "(", ")");
        String c = expr(s.condition()), a = expr(s.whenTrue()), b = expr(s.whenFalse());
        for (int i = 0; i < t.componentCount(); i++) {
            parts.add("((" + c + ")[" + i + "] ? (" + a + ")[" + i + "] : (" + b + ")[" + i + "])");
        }
        return parts.toString();
    }

    /// Translates intrinsic calls, expanding `saturate` to `clamp(..., 0.0, 1.0)`.
    private String intrinsic(IntrinsicCall call) {
        if (call.op() == Intrinsic.SATURATE) {
            int n = call.type().componentCount();
            String zero = n == 1 ? "0.0" : type(ShaderType.vector(ShaderType.FLOAT, n)) + "(0.0)";
            String one = n == 1 ? "1.0" : type(ShaderType.vector(ShaderType.FLOAT, n)) + "(1.0)";
            return "clamp(" + expr(call.args().getFirst()) + ", " + zero + ", " + one + ")";
        }
        if (call.op() == Intrinsic.DOT || call.op() == Intrinsic.ALL || call.op() == Intrinsic.ANY) {
            return call.op().name().toLowerCase(Locale.ROOT) + "(" + args(call.args(), 1) + ")";
        }
        int width = call.type().componentCount();
        if (call.op() == Intrinsic.STEP) {
            width = Math.max(call.args().get(0).type().componentCount(), call.args().get(1).type().componentCount());
        }
        return call.op().name().toLowerCase(Locale.ROOT) + "(" + args(call.args(), width) + ")";
    }

    /// Translates a stage input reference to its GLSL built-in, attribute, or varying symbol.
    private String stageInput(StageInput input) {
        if (input.builtIn() == ShaderBuiltIn.VERTEX_INDEX)
            return "uint(gl_VertexID)";
        if (input.builtIn() == ShaderBuiltIn.FRAG_COORD)
            return "gl_FragCoord";
        return stage == ShaderStage.VERTEX ? attribute(input) : "v_loc" + input.location();
    }

    /// Translates an IR expression. Prism samples only level zero of non-mipmapped textures.
    private String expr(Expr e) {
        return switch (e) {
            case IntLit v -> TextEmitterSupport.integer(v.value());
            case UintLit v -> Integer.toUnsignedString(v.value()) + "u";
            case BoolLit v -> Boolean.toString(v.value());
            case FloatLit v -> formatFloat(v.value());
            case VarRef v -> "v_" + v.name();
            case UniformFieldRef v -> uniform(v);
            case ArrayElement v -> {
                Expr index = v.index();
                if (loopAlias != null && index instanceof VarRef ref && ref.name().equals(loopAlias.targetName()))
                    index = loopAlias.value();
                yield uniform(v.array()) + "[" + expr(index) + "]";
            }
            case StageInputRef v -> stageInput(v.input());
            case Construct c -> type(c.type()) + "(" + args(c.args(), 1) + ")";
            case Swizzle s -> "(" + expr(s.value()) + ")." + s.mask();
            case Cast c -> type(c.type()) + "(" + expr(c.value()) + ")";
            case Bitcast c -> bitcast(c);
            case Unary u -> "(" + switch (u.op()) {
                case NEG -> "-";
                case NOT -> u.value().type().isVector() ? "not" : "!";
                case BIT_NOT -> "~";
            } + "(" + expr(u.value()) + "))";
            case Binary b -> binary(b);
            case Select s -> select(s);
            case IntrinsicCall i -> intrinsic(i);
            case TexLoad t -> "texelFetch(" + t.texture().name() + ", " + expr(t.coord()) + ", 0)";
            case TexDimensions t -> "uvec2(textureSize(" + t.texture().name() + ", 0))";
            case TexSampleLOD t -> {
                if (!legacy)
                    yield "textureLod(" + t.texture().name() + ", " + expr(t.uv()) + ", " + expr(t.lod()) + ")";
                if (!(t.lod() instanceof FloatLit level && level.value() == 0))
                    throw new IllegalArgumentException("Legacy textures require level zero");
                yield "texture2D(" + t.texture().name() + ", " + expr(t.uv()) + ")";
            }
            case Call c -> c.functionName() + "(" + args(c.args(), 1) + ")";
        };
    }

    /// Formats a finite float literal valid in both GLSL 330 and ESSL 300 (no `f` suffix).
    private static String formatFloat(float v) {
        return Float.toString(v);
    }
}
