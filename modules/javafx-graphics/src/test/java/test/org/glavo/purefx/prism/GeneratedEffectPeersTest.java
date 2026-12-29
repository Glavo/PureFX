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

package test.org.glavo.purefx.prism;

import org.glavo.purefx.internal.prism.GeneratedEffectPeers;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.StackMapFrameInfo;
import java.lang.classfile.constantpool.ClassEntry;

import static org.junit.jupiter.api.Assertions.*;

class GeneratedEffectPeersTest {
    private static ClassModel loadClassModel(String resource) throws IOException {
        try (var stream = GeneratedEffectPeers.class.getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            return ClassFile.of().parse(stream.readAllBytes());
        }
    }

    @Test
    void unknownPeersReturnNullAndOuterFactoryDoesNotReferencePeerClasses() throws IOException {
        assertNull(GeneratedEffectPeers.software(null, null, "Unknown"));
        assertNull(GeneratedEffectPeers.shader(null, null, "Unknown", "Unknown"));

        var outer = loadClassModel("GeneratedEffectPeers.class");
        for (var entry : outer.constantPool()) {
            if (entry instanceof ClassEntry cls) {
                String name = cls.asInternalName();
                assertFalse(name.endsWith("Peer") && !name.endsWith("/EffectPeer"),
                        () -> "Outer factory must not reference concrete peer " + name);
            }
        }
    }

    @Test
    void nestedFactoriesReturnObjectWithoutPeerStackMapMerges() throws IOException {
        for (String suffix : new String[] { "$Software.class", "$Shader.class" }) {
            var model = loadClassModel("GeneratedEffectPeers" + suffix);
            var create = model.methods().stream()
                    .filter(method -> method.methodName().equalsString("create"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(create.methodType().stringValue().endsWith(")Ljava/lang/Object;"),
                    () -> suffix + " create descriptor: " + create.methodType().stringValue());
            var code = create.code().orElseThrow();
            code.findAttribute(Attributes.stackMapTable()).ifPresent(table -> {
                for (var frame : table.entries()) {
                    for (var info : frame.locals()) {
                        assertNotPeerVerificationType(suffix, info);
                    }
                    for (var info : frame.stack()) {
                        assertNotPeerVerificationType(suffix, info);
                    }
                }
            });
        }
    }

    private static void assertNotPeerVerificationType(String suffix,
            StackMapFrameInfo.VerificationTypeInfo info) {
        if (info instanceof StackMapFrameInfo.ObjectVerificationTypeInfo obj) {
            String name = obj.className().asInternalName();
            assertFalse(name.endsWith("Peer"), () -> suffix + " StackMapTable references " + name);
        }
    }
}
