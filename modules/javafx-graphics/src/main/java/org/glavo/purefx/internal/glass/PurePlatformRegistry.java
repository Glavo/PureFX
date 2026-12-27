package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.PlatformFactory;
import com.sun.glass.ui.headless.HeadlessPlatformFactory;

import java.util.ServiceLoader;

public final class PurePlatformRegistry {
    private PurePlatformRegistry() {}

    public static PlatformFactory create(String platform) {
        return switch (platform) {
            case "headless" -> new HeadlessPlatformFactory();
            case "win32", "xdg", "macos" -> findProvider(platform);
            default -> throw new IllegalArgumentException("Unknown glass.platform: " + platform);
        };
    }

    private static PlatformFactory findProvider(String platform) {
        for (PurePlatformProvider provider : ServiceLoader.load(PurePlatformProvider.class)) {
            if (platform.equals(provider.platform())) {
                return provider.createFactory();
            }
        }
        throw new UnsupportedOperationException("No Glass provider for " + platform + ". Use -Dglass.platform=headless.");
    }
}
