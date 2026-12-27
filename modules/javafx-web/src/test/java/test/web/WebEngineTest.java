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

package test.web;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.concurrent.Worker.State;
import javafx.scene.web.*;
import netscape.javascript.JSException;
import org.glavo.purefx.internal.web.system.WebViewSystemMetadata;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class WebEngineTest {
    @BeforeAll static void start() { Platform.startup(() -> Platform.setImplicitExit(false)); }
    @AfterAll static void stop() { Platform.exit(); }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    @Test void foreignMetadataMatchesRegisteredSignatures() throws Exception {
        String path = "/META-INF/native-image/org.glavo.purefx/javafx-web/reachability-metadata.json";
        try (var stream = WebEngine.class.getResourceAsStream(path)) {
            assertNotNull(stream);
            assertEquals(WebViewSystemMetadata.metadata(), new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Test void navigationAndCancellation() throws Exception {
        var engine = fx(() -> new WebEngine("mock:first"));
        var worker = engine.getLoadWorker();
        var history = engine.getHistory();
        fx(() -> {
            assertEquals(State.SUCCEEDED, worker.getState());
            assertEquals(1, worker.getProgress());
            assertEquals("Loaded", engine.getTitle());
            engine.load("mock:cancel");
            assertTrue(worker.cancel());
            return null;
        });
        fx(() -> {
            assertEquals(State.CANCELLED, worker.getState());
            engine.load("mock:second");
            return null;
        });
        fx(() -> {
            assertEquals(2, history.getEntries().size());
            history.go(-1);
            return null;
        });
        fx(() -> {
            assertEquals(0, history.getCurrentIndex());
            assertEquals("mock:first", engine.getLocation());
            engine.load("mock:third");
            return null;
        });
        fx(() -> {
            assertEquals("mock:third", history.getEntries().get(1).getUrl());
            history.setMaxSize(1);
            assertEquals(0, history.getCurrentIndex());
            assertThrows(IllegalArgumentException.class, () -> history.setMaxSize(-1));
            engine.load("mock:fail");
            return null;
        });
        assertEquals(State.FAILED, fx(worker::getState));
    }

    @Test void scriptAndTimeout() throws Exception {
        fx(() -> {
            var engine = new WebEngine();
            assertEquals(42, engine.executeScript("6 * 7"));
            System.setProperty("purefx.web.scriptTimeoutMillis", "50");
            try { assertThrows(JSException.class, () -> engine.executeScript("neverResolve()")); }
            finally { System.clearProperty("purefx.web.scriptTimeoutMillis"); }
            assertNull(engine.getDocument());
            return null;
        });
    }

    @Test void contentAndSnapshot() throws Exception {
        var view = fx(() -> {
            WebView node = new WebView();
            node.resize(20, 30);
            node.getEngine().loadContent("test");
            return node;
        });
        assertEquals(0xffff0000, (int) fx(() -> view.snapshot(null, null).getPixelReader().getArgb(10, 10)));
        var editor = fx(() -> {
            var control = new HTMLEditor();
            control.setHtmlText("<b>test</b>");
            return control;
        });
        assertEquals("<b>test</b>", fx(editor::getHtmlText));
    }

    @Test void unavailable() throws Exception {
        fx(() -> {
            System.setProperty("purefx.web.backend", "unavailable");
            try { assertThrows(UnsupportedOperationException.class, WebView::new); }
            finally { System.setProperty("purefx.web.backend", "mock"); }
            return null;
        });
    }
}
