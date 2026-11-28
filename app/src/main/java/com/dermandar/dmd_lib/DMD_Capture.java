package com.dermandar.dmd_lib;

/**
 * Minimal compatibility shell for the type referenced by {@link com.nativesystem.Core}.
 * The full original class is not needed for headless stitching.
 */
public final class DMD_Capture {
    private DMD_Capture() {
    }

    public interface CircleDetectionCallback {
        void onCircleDetectionFinished(int value);
    }
}
