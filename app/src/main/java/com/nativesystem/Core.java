package com.nativesystem;

import android.content.Context;

import com.dermandar.dmd_lib.DMD_Capture;

/**
 * JNI bridge for the original Dermandar engine bundled in libcorenew.so.
 *
 * <p>The library uses static JNI name lookup, so the package and class name must stay
 * {@code com.nativesystem.Core}.  It also reads the static {@code mContext} field.</p>
 */
public final class Core {
    public static Context mContext;
    public static DMD_Capture.CircleDetectionCallback circleCallback;

    private Core() {
    }

    static {
        System.loadLibrary("corenew");
    }

    /** Native callback; the signature must remain {@code (I)V}. */
    public static void circleDetectionCallback(int value) {
        DMD_Capture.CircleDetectionCallback callback = circleCallback;
        if (callback != null) {
            callback.onCircleDetectionFinished(value);
        }
    }

    public static native void init2(int nccLevel, String engineFolder, boolean allow8k, int aspectType);

    public static native void initMak(String value, boolean flag);

    public static native void set();

    public static native void clear();

    public static native void setSavePath(String path);

    public static native void setLogPath(String path);

    public static native void setLens(int lens, int aspectType);

    public static native void setNCC(int level);

    public static native void setF35(double focalLength35);

    public static native boolean setReducedShots(int first, int second);

    public static native void setRotatorMode(boolean enabled);

    public static native void setIsLandscapeShot(boolean landscape);

    public static native void setSafeZoneBounds(double first, double second);

    public static native boolean setIndicatorsLimit(double first, double second, double third);

    public static native void resetSafeZones();

    public static native void startShooting();

    public static native void takingPhoto();

    public static native void photoReady(boolean frontCamera);

    public static native void photoReady1(boolean frontCamera, double exposureSeconds);

    public static native void forceShoot();

    public static native boolean canTakePhoto();

    public static native boolean isPreparingToShoot();

    public static native boolean cancelPreparingToShoot();

    public static native boolean canUseSavePath();

    public static native void beginStitching(int panoramaHeight, int maxFovX);

    public static native void finishStitching();

    public static native boolean isComplete();

    public static native double getPercentage();

    public static native void genEqui(String path, int height, int width, int maxWidth,
                                      boolean logoZenith, boolean logoNadir, boolean spherical);

    public static native void genEqui1(String path, int height, int width, int maxWidth,
                                       float center, boolean logoZenith, boolean logoNadir,
                                       boolean spherical);

    /** Both EquiRect entry points are unconditional no-ops in the bundled white-label build. */
    public static native void genEquiRect(String path, int height);

    public static native void genEquiRectNonHDR(String path, int height);

    public static native void updateGyro(double[] gyroscope, double[] rotationMatrix,
                                         double[] quaternion);

    public static native void updateCompass(double[] acceleration, double[] magnetic, double direction);

    public static native double getPitch();

    public static native double getRoll();

    public static native double getHeading(float direction);

    public static native int getDirection();

    public static native boolean deviceVertical();

    public static native boolean deviceHorizontal();

    public static native boolean CompassInterference();

    public static native void decodeYUV420SP(int[] output, byte[] yuv, int width, int height,
                                             boolean frontCamera, boolean rotate);

    public static native void loadImage(byte[] data, int width, int height,
                                        double roll, double pitch, double yaw1, double yaw2);

    public static native void readExposure(byte[] jpeg);

    public static native int getFx();

    public static native int getMaxFovX(int lens);

    public static native boolean getMaxFxReached();

    public static native int getNBShots();

    public static native int getPanoHeight(boolean lensSelected);

    public static native double getPosition();

    public static native double getangle();

    public static native double getp();

    public static native double getr();

    public static native double gety1();

    public static native double gety2();

    public static native int getpicnbr();

    public static native double shootingTime();

    public static native float[] getCircleData(float first, float second, int third, int fourth,
                                               double fifth);

    public static native int bullsEyeDC();

    public static native double bullsEyeDX();

    public static native double bullsEyeDY();

    public static native double getLeftObjRot();

    public static native double getLeftObjScl();

    public static native double getRightObjRot();

    public static native double getRightObjScl();

    public static native boolean controlAnimate();

    public static native void controlAutoPlay();

    public static native void controlDraw();

    public static native void controlEnd();

    public static native void controlMove(float x, float y);

    public static native void controlSetDim(int width, int height);

    public static native void controlStart(float x, float y);

    public static native void controlZoom(float first, float second);

    public static native void controlZoom1(float value);

    public static native void disableReset();

    public static native void speedUpGauge();

    public static native void printSDKLog();

    public static native boolean isWhiteLabeled();

    public static native boolean isFisheyeLens();

    public static native int setLogo(byte[] image, float first, float second, float third,
                                     float fourth);

    public static native boolean exportNonHDR();
}
