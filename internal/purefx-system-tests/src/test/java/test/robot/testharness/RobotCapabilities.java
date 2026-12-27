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

package test.robot.testharness;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import test.util.Util;

import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Requirements for global Robot operations on a compositor-managed desktop. */
public final class RobotCapabilities {
    private RobotCapabilities() {}

    @Inherited
    @Retention(RetentionPolicy.RUNTIME)
    @Target({TYPE, METHOD})
    @ExtendWith(CheckInput.class)
    public @interface Input {}

    @Inherited
    @Retention(RetentionPolicy.RUNTIME)
    @Target({TYPE, METHOD})
    @ExtendWith(CheckCapture.class)
    public @interface Capture {}

    public static final class CheckInput implements BeforeEachCallback {
        @Override public void beforeEach(ExtensionContext context) {
            assumeTrue(Util.supportsSyntheticInput(), "Wayland does not provide global synthetic input");
        }
    }

    public static final class CheckCapture implements BeforeEachCallback {
        @Override public void beforeEach(ExtensionContext context) {
            assumeTrue(Util.supportsScreenCapture(), "Wayland requires consent for screen capture");
        }
    }
}
