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

package org.glavo.purefx.shader;

import com.sun.scenario.effect.compiler.model.*;
import com.sun.scenario.effect.compiler.tree.*;
import org.glavo.purefx.shader.ir.*;
import org.glavo.purefx.shader.ir.Expr;
import org.glavo.purefx.shader.ir.Expr.*;
import org.glavo.purefx.shader.ir.Stmt;

import java.util.*;

import static org.glavo.purefx.shader.ir.ShaderType.*;

/// Translates the typed JSL tree without depending on a target shader language.
public final class JSLToIRLowerer {
    private final Map<String, Expr> globals = new LinkedHashMap<>();
    private final Map<String, TextureBinding> textures = new LinkedHashMap<>();
    private final Map<String, SamplerBinding> samplers = new LinkedHashMap<>();

    static final List<StageInput> VARYINGS = List.of(
            input("jsl_vertexColor", VEC4, 0), input("pos0", VEC2, 1), input("pos1", VEC2, 2));
    private static final StageInput PIXEL = new StageInput("pixel", VEC4, ShaderBuiltIn.FRAG_COORD,
            0, "SV_Position", 0, false, false);
    static final StageOutput COLOR = new StageOutput("result", VEC4, ShaderBuiltIn.FRAG_COLOR,
            0, "SV_Target", 0, false, false);

    private JSLToIRLowerer() {
        for (var input : VARYINGS)
            globals.put(input.name(), new StageInputRef(input));
        globals.put("pixcoord", new Swizzle(new StageInputRef(PIXEL), "xy"));
    }

    static StageInput input(String name, ShaderType type, int location) {
        return new StageInput(name, type, null, location, "TEXCOORD", location, false, false);
    }

    public static ShaderModule lower(String name, ProgramUnit program) {
        return new JSLToIRLowerer().module(name, program);
    }

    private ShaderModule module(String name, ProgramUnit program) {
        var builder = ShaderModule.builder(name);
        var fields = new ArrayList<UniformField>();
        for (var decl : program.getDecls()) {
            if (!(decl instanceof VarDecl d))
                continue;
            Variable v = d.getVariable();
            if (v.getQualifier() == Qualifier.CONST) {
                globals.put(v.getName(), expr(d.getInit()));
            } else if (v.getType().getBaseType() == BaseType.SAMPLER) {
                int slot = v.getReg();
                var t = new TextureBinding(v.getName(), 0, 2 + 2 * slot, slot, FLOAT);
                var s = new SamplerBinding(v.getName() + "Sampler", 0, 3 + 2 * slot, slot);
                textures.put(v.getName(), t);
                samplers.put(v.getName(), s);
                builder.texture(t).sampler(s);
            } else {
                fields.add(new UniformField(v.getName(), type(v.getType()), Math.max(v.getArraySize(), 0)));
            }
        }
        if (!fields.isEmpty()) {
            var block = new UniformBlock("FragmentParams", 0, 1, 1, fields);
            builder.uniform(block);
            for (var field : fields)
                globals.put(field.name(), new UniformFieldRef(block, field));
        }
        for (var decl : program.getDecls()) {
            if (decl instanceof FuncDef def)
                builder.function(function(def));
        }
        return builder.build();
    }

    private ShaderFunction function(FuncDef def) {
        var fn = def.getFunction();
        var body = new ArrayList<Stmt>();
        if (fn.getName().equals("main")) {
            body.add(new Stmt.VarDecl("color", VEC4, null));
            append(def.getStmt(), body);
            body.add(new Stmt.StageOutputWrite(COLOR, new VarRef("color", VEC4)));
            var inputs = new ArrayList<>(VARYINGS);
            inputs.add(PIXEL);
            return new ShaderFunction("fragmentMain", ShaderStage.FRAGMENT, List.of(), null,
                    inputs, List.of(COLOR), body);
        }
        var parameters = fn.getParams().stream().map(p -> new Parameter(p.getName(), type(p.getType()))).toList();
        append(def.getStmt(), body);
        return new ShaderFunction("jsl_" + fn.getName(), null, parameters,
                type(fn.getReturnType()), List.of(), List.of(), body);
    }

    private static ShaderType type(Type type) {
        var component = switch (type.getBaseType()) {
            case FLOAT -> FLOAT;
            case INT -> INT;
            case BOOL -> BOOL;
            default -> throw new IllegalArgumentException("Not a value type: " + type);
        };
        return ShaderType.vector(component, type.getNumFields());
    }

    private List<Stmt> branch(com.sun.scenario.effect.compiler.tree.Stmt stmt) {
        var body = new ArrayList<Stmt>();
        if (stmt != null)
            append(stmt, body);
        return body;
    }

    private void append(com.sun.scenario.effect.compiler.tree.Stmt stmt, List<Stmt> out) {
        switch (stmt) {
            case CompoundStmt block -> block.getStmts().forEach(s -> append(s, out));
            case DeclStmt declarations -> {
                for (var d : declarations.getDecls()) {
                    Variable v = d.getVariable();
                    out.add(new Stmt.VarDecl(v.getName(), type(v.getType()),
                            d.getInit() == null ? null : expr(d.getInit())));
                }
            }
            case ExprStmt e -> out.add(assign((BinaryExpr) e.getExpr()));
            case SelectStmt s ->
                out.add(new Stmt.If(expr(s.getIfExpr()), branch(s.getThenStmt()), branch(s.getElseStmt())));
            case ForStmt loop -> {
                // JSL annotates bounded convolution loops with the maximum number of taps.
                var init = (BinaryExpr) ((ExprStmt) loop.getInit()).getExpr();
                String index = ((VariableExpr) init.getLeft()).getVariable().getName();
                if (loop.getUnrollMax() <= 0 || !(init.getRight() instanceof LiteralExpr lit)
                        || !Integer.valueOf(0).equals(lit.getValue())
                        || !(loop.getExpr() instanceof UnaryExpr step) || step.getOp() != UnaryOpType.INC) {
                    throw new IllegalArgumentException("Expected bounded, zero-based JSL loop");
                }
                var body = List.<Stmt>of(new Stmt.Assign(index, null, new VarRef("iteration", INT)),
                        new Stmt.If(expr(loop.getCondition()), branch(loop.getStmt()), List.of()));
                out.add(new Stmt.ForRange("iteration", 0, loop.getUnrollMax(), body));
            }
            case ReturnStmt r -> out.add(new Stmt.Return(r.getExpr() == null ? null : expr(r.getExpr())));
            case DiscardStmt _ -> out.add(new Stmt.Discard());
            default -> throw new IllegalArgumentException("Unsupported JSL statement: " + stmt);
        }
    }

    private Stmt assign(BinaryExpr assignment) {
        var left = assignment.getLeft();
        Expr value = expr(assignment.getRight());
        if (assignment.getOp() != BinaryOpType.EQ) {
            value = new Binary(op(assignment.getOp()), expr(left), value);
        }
        String mask = null;
        if (left instanceof FieldSelectExpr swizzle) {
            mask = swizzle.getFields();
            left = swizzle.getExpr();
        }
        return new Stmt.Assign(((VariableExpr) left).getVariable().getName(), mask, value);
    }

    private static BinaryOp op(BinaryOpType op) {
        return switch (op) {
            case ADD, ADDEQ -> BinaryOp.ADD;
            case SUB, SUBEQ -> BinaryOp.SUB;
            case MUL, MULEQ -> BinaryOp.MUL;
            case DIV, DIVEQ -> BinaryOp.DIV;
            case EQEQ -> BinaryOp.EQ;
            case NEQ, XOR -> BinaryOp.NE;
            case LTEQ -> BinaryOp.LE;
            case GTEQ -> BinaryOp.GE;
            case AND, OR, LT, GT -> BinaryOp.valueOf(op.name());
            default -> throw new IllegalArgumentException("Unsupported operator: " + op);
        };
    }

    private Expr expr(com.sun.scenario.effect.compiler.tree.Expr e) {
        return switch (e) {
            case VariableExpr ref -> {
                Variable v = ref.getVariable();
                Expr global = globals.get(v.getName());
                yield global == null ? new VarRef(v.getName(), type(v.getType())) : global;
            }
            case LiteralExpr literal -> switch (literal.getValue()) {
                case Integer i -> new IntLit(i);
                case Boolean b -> new BoolLit(b);
                case Float f -> new FloatLit(f);
                default -> throw new IllegalArgumentException("Unsupported JSL literal: " + literal.getValue());
            };
            case VectorCtorExpr ctor ->
                new Construct(type(ctor.getType()), ctor.getParams().stream().map(this::expr).toList());
            case ArrayAccessExpr item ->
                new ArrayElement((UniformFieldRef) expr(item.getExpr()), expr(item.getIndex()));
            case FieldSelectExpr select -> new Swizzle(expr(select.getExpr()), select.getFields());
            case ParenExpr p -> expr(p.getExpr());
            case BinaryExpr binary -> new Binary(op(binary.getOp()), expr(binary.getLeft()), expr(binary.getRight()));
            case UnaryExpr unary -> switch (unary.getOp()) {
                case MINUS -> new Unary(UnaryOp.NEG, expr(unary.getExpr()));
                case PLUS -> expr(unary.getExpr());
                case NOT -> new Unary(UnaryOp.NOT, expr(unary.getExpr()));
                default -> throw new IllegalArgumentException("Unexpected side effect: " + unary.getOp());
            };
            case CallExpr call -> call(call);
            default -> throw new IllegalArgumentException("Unsupported JSL expression: " + e);
        };
    }

    private Expr call(CallExpr call) {
        String name = call.getFunction().getName();
        if (name.equals("sample")) {
            String texture = ((VariableExpr) call.getParams().getFirst()).getVariable().getName();
            return new TexSampleLOD(textures.get(texture), samplers.get(texture),
                    expr(call.getParams().get(1)), new FloatLit(0));
        }
        var args = call.getParams().stream().map(this::expr).toList();
        return switch (name) {
            case "abs", "max", "min", "pow", "clamp", "floor", "ceil", "fract", "mix", "dot", "sqrt" ->
                new IntrinsicCall(Intrinsic.valueOf(name.toUpperCase(Locale.ROOT)), args);
            case "normalize" -> new Binary(BinaryOp.DIV, args.getFirst(),
                    new IntrinsicCall(Intrinsic.MAX, List.of(new IntrinsicCall(Intrinsic.LENGTH, args),
                            new FloatLit(1.0e-20f))));
            case "sign" -> {
                Expr x = args.getFirst();
                var zero = new FloatLit(0);
                yield new Select(new Binary(BinaryOp.GT, x, zero), new FloatLit(1),
                        new Select(new Binary(BinaryOp.LT, x, zero), new FloatLit(-1), zero));
            }
            default -> new Call("jsl_" + name, type(call.getResultType()), args);
        };
    }
}
