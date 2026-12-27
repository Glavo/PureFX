package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.PlatformFactory;

/** Supplies a Glass host for a single platform identifier. */
public interface PurePlatformProvider {
    String platform();

    PlatformFactory createFactory();
}
