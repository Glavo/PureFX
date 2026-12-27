import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.print.Printer;

public final class HeadlessSmoke {
    public static void main(String[] args) throws Exception {
        if (ModuleLayer.boot().findModule("java.desktop").isPresent()) {
            throw new AssertionError("Unexpected java.desktop module");
        }
        var source = new SimpleIntegerProperty(1);
        var target = new SimpleIntegerProperty();
        target.bind(source.add(1));
        source.set(41);
        if (target.get() != 42) {
            throw new AssertionError("Property binding failed");
        }

        var ready = new CompletableFuture<Boolean>();
        Platform.startup(() -> Platform.runLater(() -> ready.complete(Platform.isFxApplicationThread())));
        try {
            if (!ready.get(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Wrong event thread");
            }
            try {
                Printer.getAllPrinters();
                throw new AssertionError("Expected printing to require java.desktop");
            } catch (UnsupportedOperationException expected) {
                if (!expected.getMessage().contains("java.desktop")) {
                    throw expected;
                }
            }
        } finally {
            Platform.exit();
        }
    }
}
