package com.vezir.docstudio.engine;

import org.opencv.android.OpenCVLoader;

/**
 * OpenCV yerel kutuphanesini tek seferde guvenle baslatir.
 */
public final class OpenCvBootstrap {

    private static volatile boolean initialized = false;

    private OpenCvBootstrap() {
    }

    public static boolean ensureInitialized() {
        if (initialized) return true;
        synchronized (OpenCvBootstrap.class) {
            if (!initialized) {
                initialized = OpenCVLoader.initLocal();
            }
            return initialized;
        }
    }
}
