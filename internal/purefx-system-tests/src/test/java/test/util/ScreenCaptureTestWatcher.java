/*
 * Copyright (c) 2024, 2025, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
package test.util;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestWatcher;
import org.opentest4j.TestAbortedException;

/**
 * This TestWatcher writes a base-64 encoded PNG screenshot of the desktop to {@code stderr}
 * when a test fails.  The function is disabled by default and must be enabled using the system property
 * by adding
 * {@code -Dtest.screenshot=true} command line argument.
 * <p>
 * Using Safari or Firefox, the screenshot {@code data:} URL can be pasted into the address bar
 * to view the image (other browsers like Chrome might not accept a long URL).
 * <p>
 * Alternatively, the base-64 encoded string can be copied to a text file and decoded with `base64 -d INPUT OUTPUT.png`
 * command or its equivalent.
 * <p>
 * To use, simply add the following annotation to your class:
 * <pre>{@code
 * @ExtendWith(ScreenCaptureTestWatcher.class)
 * }</pre>
 * <p>
 * WARNING: using this utility may significantly increase the size of your logs!
 * Make sure there is plenty of free disk space.
 */
public class ScreenCaptureTestWatcher implements TestWatcher, TestExecutionExceptionHandler {

    private static final String PROPERTY = "test.screenshot";

    @Override
    public void handleTestExecutionException(ExtensionContext extensionContext, Throwable err) throws Throwable {
        if (!(err instanceof TestAbortedException) && Boolean.getBoolean("purefx.system.screenshots")
                && Util.supportsScreenCapture()) {
            try {
                byte[] png = ScreenshotCapture.takeScreenshot();
                var directory = java.nio.file.Files.createDirectories(java.nio.file.Path.of("screenshots"));
                String name = extensionContext.getRequiredTestClass().getSimpleName() + "-"
                        + extensionContext.getRequiredTestMethod().getName();
                var file = java.nio.file.Files.createTempFile(directory, name + "-", ".png");
                java.nio.file.Files.write(file, png);
            } catch (Exception | AssertionError failure) {
                err.addSuppressed(failure);
            }
        }
        throw err;
    }

    @Override
    public void testFailed(ExtensionContext extensionContext, Throwable err) {
        if (Boolean.getBoolean(PROPERTY)) {
            ScreenshotCapture.writeScreenshot();
        }
    }
}
