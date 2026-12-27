package org.glavo.purefx.arch;

import java.lang.classfile.Attributes;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

final class BytecodeChecks {
    private static final String INTERNAL = "org/glavo/purefx/internal/";
    private static final Pattern RESTRICTED = Pattern.compile(
            "L(java/lang/foreign/(?:Linker(?:\\$[^;<]+)?|SymbolLookup|FunctionDescriptor|AddressLayout)"
                    + "|com/sun/glass/utils/NativeLibLoader)[;<]");

    private final Set<String> violations = new TreeSet<>();
    private final boolean internal;
    private final boolean backend;

    private BytecodeChecks(String name) {
        internal = name.startsWith(INTERNAL);
        backend = name.startsWith(INTERNAL + "ffi/") || name.startsWith(INTERNAL + "glass/")
                || name.startsWith(INTERNAL + "prism/hal/");
    }

    static Set<String> violations(ClassModel model) {
        var checks = new BytecodeChecks(model.thisClass().asInternalName());
        checks.scan(model);
        return checks.violations;
    }

    private void scan(ClassModel model) {
        model.findAttribute(Attributes.module()).ifPresent(module -> {
            var name = module.moduleName().name().stringValue();
            if ((name.equals("javafx.base") || name.equals("javafx.graphics"))
                    && module.requires().stream().noneMatch(req -> req.requires().name().equalsString("java.desktop")
                    && (req.requiresFlagsMask() & ClassFile.ACC_STATIC_PHASE) != 0)) {
                violations.add(name + " must require java.desktop statically");
            }
        });

        checkSignature(model);
        for (var field : model.fields()) {
            checkType(field.fieldType().stringValue());
            checkSignature(field);
        }
        for (var method : model.methods()) {
            if (method.flags().has(AccessFlag.NATIVE)) {
                violations.add("native method " + method.methodName() + method.methodType());
            }
            checkType(method.methodType().stringValue());
            checkSignature(method);
            if (internal) {
                method.code().ifPresent(code -> checkServiceCalls(method.methodName().stringValue(), code));
            }
        }

        // Symbolic references also cover method handles and lambda bootstrap arguments.
        for (var entry : model.constantPool()) {
            switch (entry) {
                case ClassEntry type -> checkType(type.asSymbol().descriptorString());
                case NameAndTypeEntry member -> checkType(member.type().stringValue());
                case MethodTypeEntry type -> checkType(type.descriptor().stringValue());
                case MemberRefEntry ref -> checkMember(ref);
                case MethodHandleEntry handle when internal && serviceLoad(handle.reference()) ->
                        violations.add("ServiceLoader.load method reference");
                default -> {}
            }
        }
    }

    private void checkSignature(AttributedElement element) {
        element.findAttribute(Attributes.signature()).ifPresent(attr -> checkType(attr.signature().stringValue()));
    }

    private void checkType(String descriptor) {
        var matcher = RESTRICTED.matcher(descriptor);
        while (matcher.find()) {
            var type = matcher.group(1);
            if (!backend || type.equals("com/sun/glass/utils/NativeLibLoader")) {
                violations.add(type);
            }
        }
    }

    private void checkMember(MemberRefEntry ref) {
        var owner = ref.owner().asInternalName();
        var name = ref.name().stringValue();
        boolean forbidden = switch (owner) {
            case "java/lang/System", "java/lang/Runtime" -> name.equals("load") || name.equals("loadLibrary");
            case "java/lang/foreign/MemorySegment" -> !backend && name.equals("reinterpret");
            case "java/lang/invoke/MethodHandle" -> backend && name.equals("invokeWithArguments");
            case "java/lang/Class" -> internal && name.equals("forName");
            default -> false;
        };
        if (forbidden) {
            violations.add(owner + "." + name);
        }
    }

    private static boolean serviceLoad(MemberRefEntry ref) {
        return ref.owner().name().equalsString("java/util/ServiceLoader") && ref.name().equalsString("load");
    }

    private void checkServiceCalls(String method, CodeModel code) {
        // A literal from just one branch cannot prove the class is constant at a merge.
        var targets = new HashSet<Label>();
        code.findAttribute(Attributes.stackMapTable()).ifPresent(table ->
                table.entries().forEach(frame -> targets.add(frame.target())));
        var instructions = new ArrayList<Instruction>();
        for (var element : code) {
            if (element instanceof LabelTarget target && targets.contains(target.label())) {
                instructions.clear();
            }
            if (element instanceof InvokeInstruction call && serviceLoad(call.method())) {
                // In load(Class, ClassLoader) the loader follows the class literal.
                int index = instructions.size() - 1;
                if (call.type().stringValue().startsWith("(Ljava/lang/Class;Ljava/lang/ClassLoader;")) {
                    index = beforeOperand(instructions, index);
                }
                if (index < 0 || !(instructions.get(index) instanceof ConstantInstruction literal)
                        || !(literal.constantValue() instanceof ClassDesc)) {
                    violations.add("ServiceLoader.load requires a class literal in " + method);
                }
            }
            if (element instanceof Instruction op) {
                instructions.add(op);
            }
        }
    }

    // Reject ambiguous control flow instead of guessing where the service type came from.
    private static int beforeOperand(List<Instruction> instructions, int index) {
        int pending = 1;
        while (pending > 0 && index >= 0) {
            var op = instructions.get(index--);
            if (op instanceof LoadInstruction || op instanceof ConstantInstruction || op.opcode() == Opcode.GETSTATIC) {
                pending--;
            } else if (op instanceof InvokeInstruction call) {
                pending += call.typeSymbol().parameterCount();
                if (op.opcode() == Opcode.INVOKESTATIC) {
                    pending--;
                }
            } else if (op.opcode() != Opcode.GETFIELD && op.opcode() != Opcode.CHECKCAST) {
                return -1;
            }
        }
        return index;
    }
}
