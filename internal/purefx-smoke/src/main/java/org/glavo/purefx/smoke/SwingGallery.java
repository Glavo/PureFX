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
import javafx.embed.swing.JFXPanel;
import javafx.embed.swing.SwingNode;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/// Exercises both directions of Swing embedding in one JVM.
public final class SwingGallery {
    public static void main(String[] args) throws Exception {
        boolean verify = args.length > 0 && args[0].equals("--verify");
        var done = new CompletableFuture<Void>();
        Thread.setDefaultUncaughtExceptionHandler((_, failure) -> {
            failure.printStackTrace();
            done.completeExceptionally(failure);
        });
        SwingUtilities.invokeLater(() -> {
            var frame = new JFrame("PureFX in Swing");
            var panel = new JFXPanel();
            var swingButton = new JButton("Swing button");
            var clicks = new AtomicInteger();
            swingButton.addActionListener(_ -> clicks.incrementAndGet());
            frame.setContentPane(panel);
            frame.setSize(360, 200);
            frame.setLocationByPlatform(true);
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    done.complete(null);
                }
            });
            frame.setVisible(true);
            Platform.runLater(() -> {
                Platform.setImplicitExit(false);
                var fxButton = new Button("JavaFX button");
                fxButton.setOnAction(_ -> clicks.incrementAndGet());
                panel.setScene(new Scene(new StackPane(fxButton)));
                var node = new SwingNode();
                node.setContent(swingButton);
                var stage = new Stage();
                stage.setTitle("Swing in PureFX");
                stage.setScene(new Scene(new StackPane(node), 360, 200));
                stage.setOnHidden(_ -> SwingUtilities.invokeLater(frame::dispose));
                stage.show();
                if (verify) {
                    var delay = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1));
                    delay.setOnFinished(_ -> {
                        if (fxButton.getWidth() <= 0 || node.getBoundsInLocal().isEmpty())
                            throw new AssertionError("Embedded components did not receive layout");
                        fxButton.fire();
                        SwingUtilities.invokeLater(() -> {
                            swingButton.doClick();
                            if (clicks.get() != 2 || !swingButton.isShowing())
                                throw new AssertionError("Swing content was not attached");
                            Platform.runLater(stage::hide);
                        });
                    });
                    delay.play();
                }
            });
        });
        try {
            if (verify)
                done.get(30, TimeUnit.SECONDS);
            else
                done.get();
        } finally {
            Platform.exit();
            SwingUtilities.invokeLater(() -> {
                for (var window : JFrame.getWindows())
                    window.dispose();
            });
        }
    }
}
