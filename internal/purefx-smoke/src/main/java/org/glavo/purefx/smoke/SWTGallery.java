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

package org.glavo.purefx.smoke;

import javafx.application.Platform;
import javafx.embed.swt.FXCanvas;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/// Runs on the SWT display thread, which also owns the embedded Glass event loop.
public final class SWTGallery {
    public static void main(String[] args) {
        var display = new Display();
        try {
            var shell = new Shell(display);
            shell.setText("PureFX in SWT");
            shell.setLayout(new FillLayout());
            var canvas = new FXCanvas(shell, SWT.NONE);
            var button = new Button("JavaFX button");
            button.setOnAction(_ -> button.setText("Clicked"));
            canvas.setScene(new Scene(new StackPane(button)));
            shell.setSize(400, 240);
            shell.open();
            if (args.length > 0 && args[0].equals("--verify")) {
                display.timerExec(1000, () -> {
                    if (!Platform.isFxApplicationThread() || button.getWidth() <= 0 || canvas.getScene() == null)
                        throw new AssertionError("Embedded Scene did not receive layout on the display thread");
                    button.fire();
                    if (!"Clicked".equals(button.getText()))
                        throw new AssertionError("Button action was lost");
                    shell.close();
                });
            }
            while (!shell.isDisposed()) {
                if (!display.readAndDispatch())
                    display.sleep();
            }
        } finally {
            Platform.exit();
            display.dispose();
        }
    }
}
