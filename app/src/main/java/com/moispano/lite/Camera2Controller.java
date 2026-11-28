package com.moispano.lite;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.RggbChannelVector;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.util.SizeF;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

final class Camera2Controller {
    interface Listener {
        void onCameraReady(Camera2Controller controller);
        void onPictureTaken(byte[] jpeg);
        void onCameraError(String message);
    }

    static final class LensInfo {
        final int index;
        final String cameraId;
        final String label;
        final double focalLength35;

        LensInfo(int index, String cameraId, String label, double focalLength35) {
            this.index = index;
            this.cameraId = cameraId;
            this.label = label;
            this.focalLength35 = focalLength35;
        }
    }

    private final Activity activity;
    private final TextureView textureView;
    private final Listener listener;
    private final AtomicBoolean captureInFlight = new AtomicBoolean(false);
    private final int requestedLensIndex;
    private final int requestedLongSide;
    private final double requestedAspect;

    private CameraManager cameraManager;
    private volatile CameraDevice cameraDevice;
    private volatile CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private String cameraId;
    private Size previewSize;
    private Size jpegSize;
    private int sensorOrientation;
    private double focalLength35 = 29.0;
    private volatile boolean closed;
    private boolean fallbackToMain;

    /**
     * Exposure locked for the duration of a panorama, so every frame shares one brightness.
     *
     * <p>A panorama is stitched from frames taken at different yaw. With AE left on, each frame is
     * metered independently: swing past a window and the next frame is darker. The stitcher then
     * has no way to reconcile them and the seam becomes a visible brightness step - this is the
     * "明暗交接" that shows up in every OpenCV pano taken near a light source.
     *
     * <p>The values are captured from the first frame's own AE result ({@code
     * CaptureResult.SENSOR_EXPOSURE_TIME} / {@code SENSOR_SENSITIVITY}) rather than guessed, so
     * locking does not change the look of the first frame - it just stops the drift.
     */
    private volatile boolean exposureLocked;
    private volatile long lockedExposureNs;
    private volatile int lockedSensitivity;
    private volatile long lockedFrameDurationNs;
    private volatile boolean aeLockSupported = true;
    private volatile boolean awbLockSupported = true;
    private volatile android.hardware.camera2.params.RggbChannelVector lockedGains;

    Camera2Controller(Activity activity, TextureView textureView, Listener listener,
                      int lensIndex, int longSide, double aspectRatio) {
        this.activity = activity;
        this.textureView = textureView;
        this.listener = listener;
        this.requestedLensIndex = Math.max(0, lensIndex);
        this.requestedLongSide = Math.max(640, longSide);
        this.requestedAspect = aspectRatio > 0 ? aspectRatio : 16.0 / 9.0;
        this.cameraManager = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
    }

    void start() {
        closed = false;
        cameraThread = new HandlerThread("MoiSpanoCamera");
        cameraThread.start();
        cameraHandler = new Handler(cameraThread.getLooper());
        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                // The listener can still fire after close(): close() nulls the handler while the
                // TextureView keeps this listener installed, and any later redraw re-enters here.
                // Posting on a null handler kills the process, so re-read the field each time.
                Handler handler = cameraHandler;
                if (handler != null && !closed) {
                    handler.post(() -> openCamera());
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            }
        });
        if (textureView.isAvailable()) {
            cameraHandler.post(this::openCamera);
        }
    }

    private void openCamera() {
        if (closed || cameraDevice != null) {
            return;
        }
        try {
            selectCamera();
            if (cameraId == null) {
                listener.onCameraError("未找到可用后置相机");
                return;
            }
            if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                listener.onCameraError("没有相机权限");
                return;
            }
            cameraManager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    cameraDevice = camera;
                    createPreviewSession();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    cameraDevice = null;
                    listener.onCameraError("相机连接已断开");
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    camera.close();
                    cameraDevice = null;
                    listener.onCameraError("相机打开失败，错误码 " + error);
                }
            }, cameraHandler);
        } catch (IllegalArgumentException error) {
            if (!fallbackToMain) {
                Log.w("MoisPano", "camera " + cameraId + " rejected, retry main", error);
                fallbackToMain = true;
                cameraId = null;
                if (imageReader != null) {
                    imageReader.close();
                    imageReader = null;
                }
                openCamera();
                return;
            }
            listener.onCameraError("无法打开相机：" + error.getMessage());
        } catch (CameraAccessException | SecurityException error) {
            listener.onCameraError("无法打开相机：" + error.getMessage());
        }
    }

    private void selectCamera() throws CameraAccessException {
        List<LensInfo> lenses = listBackLenses(activity);
        if (lenses.isEmpty()) {
            cameraId = null;
            return;
        }
        LensInfo lens = null;
        if (fallbackToMain) {
            for (LensInfo candidate : lenses) {
                if (isDirectlyOpenable(candidate.cameraId)) {
                    lens = candidate;
                    break;
                }
            }
        }
        if (lens == null) {
            lens = lenses.get(Math.min(requestedLensIndex, lenses.size() - 1));
        }
        CameraCharacteristics characteristics = cameraManager.getCameraCharacteristics(lens.cameraId);
        StreamConfigurationMap map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] jpegSizes = map == null ? null : map.getOutputSizes(ImageFormat.JPEG);
        Size[] previewSizes = map == null ? null : map.getOutputSizes(SurfaceTexture.class);
        if (jpegSizes == null || jpegSizes.length == 0 || previewSizes == null || previewSizes.length == 0) {
            cameraId = null;
            return;
        }
        cameraId = lens.cameraId;
        jpegSize = chooseStillSize(jpegSizes, requestedAspect, requestedLongSide);
        previewSize = choosePreviewSize(previewSizes, jpegSize);
        Integer orientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
        sensorOrientation = orientation == null ? 0 : orientation;
        focalLength35 = lens.focalLength35;
        // Not every device exposes full manual control. AE_MODE_OFF is required to pin exposure;
        // if it is missing, locking would throw CameraAccessException on every shot, so fall back
        // to per-frame metering and let the stitcher deal with the seams.
        int[] aeModes = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES);
        aeLockSupported = containsMode(aeModes, CaptureRequest.CONTROL_AE_MODE_OFF);
        int[] awbModes = characteristics.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES);
        awbLockSupported = containsMode(awbModes, CaptureRequest.CONTROL_AWB_MODE_OFF);
        DebugLog.append("CAM", "aeLock=" + aeLockSupported + " awbLock=" + awbLockSupported);
        imageReader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 3);
        imageReader.setOnImageAvailableListener(this::onImageAvailable, cameraHandler);
        Log.i("MoisPano", "camera selected " + lens.label + " id=" + cameraId
                + " jpeg=" + jpegSize + " preview=" + previewSize
                + " focal35=" + String.format(Locale.US, "%.1f", focalLength35));
    }

    private boolean isDirectlyOpenable(String id) {
        try {
            for (String candidate : cameraManager.getCameraIdList()) {
                if (candidate.equals(id)) {
                    return true;
                }
            }
        } catch (CameraAccessException | SecurityException ignored) {
        }
        return false;
    }

    /**
     * Back cameras exposed by Camera2, ordered main → ultra-wide → tele. Some devices only
     * expose the logical main camera, in which case a single row is returned.
     */
    static List<LensInfo> listBackLenses(Context context) {
        List<LensInfo> result = new ArrayList<>();
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return result;
        }
        try {
            Set<String> known = new HashSet<>(Arrays.asList(manager.getCameraIdList()));
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
                Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                    continue;
                }
                StreamConfigurationMap map =
                        characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] jpegSizes = map == null ? null : map.getOutputSizes(ImageFormat.JPEG);
                if (jpegSizes == null || jpegSizes.length == 0) {
                    continue;
                }
                double focal = calculateFocalLength(characteristics);
                result.add(new LensInfo(result.size(), id, lensLabel(focal), focal));
            }
            // Some vendors expose only the logical back camera in getCameraIdList() but still
            // allow hidden physical ids to be queried/opened. Probe the low ids as a fallback.
            for (int i = 0; i <= 5; i++) {
                String candidateId = String.valueOf(i);
                if (known.contains(candidateId)) {
                    continue;
                }
                try {
                    CameraCharacteristics physical = manager.getCameraCharacteristics(candidateId);
                    Integer physicalFacing = physical.get(CameraCharacteristics.LENS_FACING);
                    StreamConfigurationMap map =
                            physical.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    Size[] jpegSizes = map == null ? null
                            : map.getOutputSizes(ImageFormat.JPEG);
                    if (physicalFacing == null
                            || physicalFacing != CameraCharacteristics.LENS_FACING_BACK
                            || jpegSizes == null || jpegSizes.length == 0) {
                        continue;
                    }
                    double focal = calculateFocalLength(physical);
                    result.add(new LensInfo(result.size(), candidateId,
                            lensLabel(focal), focal));
                    known.add(candidateId);
                    Log.i("MoisPano", "hidden back lens " + candidateId
                            + " focal35=" + String.format(Locale.US, "%.1f", focal));
                } catch (Exception ignored) {
                }
            }
            if (Build.VERSION.SDK_INT >= 28) {
                for (String id : new ArrayList<>(known)) {
                    CameraCharacteristics characteristics = manager.getCameraCharacteristics(id);
                    Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
                    if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) {
                        continue;
                    }
                    Set<String> physicalIds = characteristics.getPhysicalCameraIds();
                    for (String physicalId : physicalIds) {
                        if (known.contains(physicalId)) {
                            continue;
                        }
                        try {
                            CameraCharacteristics physical =
                                    manager.getCameraCharacteristics(physicalId);
                            Integer physicalFacing =
                                    physical.get(CameraCharacteristics.LENS_FACING);
                            StreamConfigurationMap map =
                                    physical.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                            Size[] jpegSizes = map == null ? null
                                    : map.getOutputSizes(ImageFormat.JPEG);
                            if (physicalFacing == null
                                    || physicalFacing != CameraCharacteristics.LENS_FACING_BACK
                                    || jpegSizes == null || jpegSizes.length == 0) {
                                continue;
                            }
                            double focal = calculateFocalLength(physical);
                            result.add(new LensInfo(result.size(), physicalId,
                                    lensLabel(focal), focal));
                            known.add(physicalId);
                            Log.i("MoisPano", "physical back lens " + physicalId
                                    + " focal35=" + String.format(Locale.US, "%.1f", focal));
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } catch (CameraAccessException | SecurityException ignored) {
        }
        List<LensInfo> deduped = new ArrayList<>();
        for (LensInfo item : result) {
            boolean duplicate = false;
            for (LensInfo existing : deduped) {
                if (Math.abs(existing.focalLength35 - item.focalLength35) < 1.5) {
                    duplicate = true;
                    Log.i("MoisPano", "skip duplicate lens " + item.cameraId
                            + " (" + item.label + ")");
                    break;
                }
            }
            if (!duplicate) {
                deduped.add(item);
            }
        }
        result.clear();
        result.addAll(deduped);
        Collections.sort(result, (left, right) -> {
            int categoryLeft = lensCategory(left.focalLength35);
            int categoryRight = lensCategory(right.focalLength35);
            if (categoryLeft != categoryRight) {
                return categoryLeft - categoryRight;
            }
            return Double.compare(Math.abs(left.focalLength35 - 26.0),
                    Math.abs(right.focalLength35 - 26.0));
        });
        List<LensInfo> ordered = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) {
            LensInfo item = result.get(i);
            ordered.add(new LensInfo(i, item.cameraId, item.label, item.focalLength35));
        }
        return ordered;
    }

    private static int lensCategory(double focal35) {
        if (focal35 < 20.0) {
            return 1; // ultra-wide after main
        }
        if (focal35 <= 35.0) {
            return 0; // main
        }
        return 2; // tele
    }

    private static String lensLabel(double focal35) {
        if (focal35 < 20.0) {
            return "超广角";
        }
        if (focal35 <= 35.0) {
            return "主摄";
        }
        return focal35 >= 45.0 ? "长焦" : "副摄";
    }

    private void createPreviewSession() {
        try {
            SurfaceTexture surfaceTexture = textureView.getSurfaceTexture();
            if (surfaceTexture == null || cameraDevice == null) {
                return;
            }
            surfaceTexture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            Surface previewSurface = new Surface(surfaceTexture);
            cameraDevice.createCaptureSession(Arrays.asList(previewSurface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            if (closed) {
                                session.close();
                                return;
                            }
                            captureSession = session;
                            try {
                                CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                builder.addTarget(previewSurface);
                                applyAutomaticModes(builder, false);
                                session.setRepeatingRequest(builder.build(), null, cameraHandler);
                                listener.onCameraReady(Camera2Controller.this);
                            } catch (CameraAccessException error) {
                                listener.onCameraError("预览启动失败：" + error.getMessage());
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession session) {
                            listener.onCameraError("相机预览配置失败");
                        }
                    }, cameraHandler);
        } catch (CameraAccessException error) {
            listener.onCameraError("预览创建失败：" + error.getMessage());
        }
    }

    boolean takePicture() {
        if (cameraHandler == null || !isReady() || captureInFlight.get()) {
            return false;
        }
        cameraHandler.post(() -> {
            if (closed || cameraDevice == null || captureSession == null || !captureInFlight.compareAndSet(false, true)) {
                return;
            }
            try {
                CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                builder.addTarget(imageReader.getSurface());
                applyAutomaticModes(builder, true);
                int rotation = activity.getWindowManager().getDefaultDisplay().getRotation();
                int degrees = rotationDegrees(rotation);
                builder.set(CaptureRequest.JPEG_ORIENTATION, (sensorOrientation - degrees + 360) % 360);
                // A capture callback is needed to see the metering result that the first frame of a
                // panorama locks onto. Without it there is nothing to read SENSOR_* from and the
                // frames keep metering independently.
                captureSession.capture(builder.build(), exposureResultCallback, cameraHandler);
            } catch (CameraAccessException error) {
                captureInFlight.set(false);
                listener.onCameraError("拍摄失败：" + error.getMessage());
            }
        });
        return true;
    }

    boolean isReady() {
        return !closed && cameraDevice != null && captureSession != null;
    }

    /**
     * Watches still-capture results so the first frame of a panorama can pin its exposure.
     *
     * <p>Only {@code TOTAL_CAPTURE_RESULT} - the final result of the frame - carries settled
     * {@code SENSOR_*} values. Reading them at {@code CAPTURE_STARTED} would pick up the values
     * from before the frame ran, which are the ones that vary between shots.
     */
    private final CameraCaptureSession.CaptureCallback exposureResultCallback =
            new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                                               TotalCaptureResult result) {
                    if (!exposureLocked) {
                        adoptExposureFrom(result);
                    }
                }
            };

    private void onImageAvailable(ImageReader reader) {
        Image image = reader.acquireNextImage();
        if (image == null) {
            return;
        }
        byte[] jpeg = null;
        try {
            if (!captureInFlight.get()) {
                return;
            }
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            jpeg = new byte[buffer.remaining()];
            buffer.get(jpeg);
        } finally {
            captureInFlight.set(false);
            image.close();
        }
        if (jpeg != null) {
            listener.onPictureTaken(jpeg);
        }
    }

    boolean isBusy() {
        return captureInFlight.get();
    }

    int getAspectType() {
        return jpegSize != null && nearly(jpegSize.getWidth() / (double) jpegSize.getHeight(), 4.0 / 3.0) ? 1 : 0;
    }

    double getFocalLength35() {
        return focalLength35;
    }

    /**
     * Horizontal field of view of the JPEG actually written by Camera2.
     *
     * <p>The sensor is read out landscape (e.g. 1920×1080), then EXIF orientation 6 rotates it
     * upright.  In portrait the short sensor side becomes the horizontal axis, so the effective
     * 35mm-equivalent width is 36mm × short/long.</p>
     */
    double getHorizontalFovDegrees() {
        boolean portrait = activity.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_PORTRAIT;
        double equivalentWidth = 36.0;
        if (portrait && jpegSize != null && jpegSize.getWidth() > 0 && jpegSize.getHeight() > 0) {
            int shortSide = Math.min(jpegSize.getWidth(), jpegSize.getHeight());
            int longSide = Math.max(jpegSize.getWidth(), jpegSize.getHeight());
            equivalentWidth *= shortSide / (double) longSide;
        }
        return Math.toDegrees(2.0 * Math.atan(equivalentWidth / (2.0 * focalLength35)));
    }

    /**
     * Horizontal field of view of one captured frame, in radians.
     *
     * <p>Preferred over recomputing it elsewhere because the sensor values are known in exactly
     * one place: {@code SENSOR_INFO_PHYSICAL_SIZE} when the camera reports it, otherwise the
     * 35mm-equivalent focal length.  The panorama engine needs this to know how much of the
     * sphere a frame covers - without it, frames are placed by image features alone and the
     * overlap turns into ghosting.
     */
    double getHorizontalFovRadians() {
        double degrees = getHorizontalFovDegrees();
        if (!(degrees > 1.0) || degrees > 170.0) {
            return 0.0;
        }
        return Math.toRadians(degrees);
    }

    String getResolutionLabel() {
        return jpegSize == null ? "" : jpegSize.getWidth() + "×" + jpegSize.getHeight();
    }

    /**
     * Starts a panorama: remembers that the next still's metering result becomes the panorama's
     * exposure.
     *
     * <p>Clearing first is deliberate. Within one panorama the camera re-enters capture mode for
     * every shot, so the very first frame after this call is the one allowed to meter; everything
     * after it is forced onto the same values. Without the reset, a second panorama would inherit
     * the first one's exposure and come out wrong whenever the light changed in between.
     */
    void beginExposureLock() {
        exposureLocked = false;
        lockedExposureNs = 0;
        lockedSensitivity = 0;
        lockedFrameDurationNs = 0;
        lockedGains = null;
        DebugLog.append("CAM", "exposure lock armed for next capture");
    }

    /** Releases the lock so preview and the next panorama meter normally again. */
    void endExposureLock() {
        exposureLocked = false;
        DebugLog.append("CAM", "exposure lock released");
    }

    boolean isExposureLocked() {
        return exposureLocked;
    }

    /**
     * Adopts this frame's own metering result as the panorama's fixed exposure.
     *
     * <p>Called with the result of a still capture. The first frame after {@link
     * #beginExposureLock()} is what locks - it is the frame the user aimed at, so keeping its
     * exposure means the panorama starts at the brightness the preview showed, and the remaining
     * frames simply stay there instead of re-metering.
     */
    private void adoptExposureFrom(CaptureResult result) {
        if (exposureLocked || result == null || !aeLockSupported) {
            return;
        }
        Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer sensitivity = result.get(CaptureResult.SENSOR_SENSITIVITY);
        Long frameDuration = result.get(CaptureResult.SENSOR_FRAME_DURATION);
        if (exposure == null || sensitivity == null || exposure <= 0 || sensitivity <= 0) {
            // No usable result (some devices omit SENSOR_* from a JPEG-only request); leave AE on
            // rather than locking everything to zero and producing black frames.
            aeLockSupported = false;
            DebugLog.append("CAM", "AE result unavailable, staying automatic");
            return;
        }
        lockedExposureNs = exposure;
        lockedSensitivity = sensitivity;
        lockedFrameDurationNs = frameDuration == null ? 0 : frameDuration;
        android.hardware.camera2.params.RggbChannelVector gains =
                result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        if (gains != null) {
            lockedGains = gains;
        } else {
            awbLockSupported = false;
        }
        exposureLocked = true;
        DebugLog.append("CAM", String.format(Locale.US,
                "exposure locked exposure=%dns iso=%d gains=%s",
                lockedExposureNs, lockedSensitivity,
                lockedGains == null ? "n/a" : lockedGains.toString()));
    }

    /**
     * Applies exposure/focus policy to a request.
     *
     * <p>Preview always meters: locking it would freeze the picture the user is aiming with, and
     * after a cancelled panorama the preview would stay dark. Still captures use the locked values
     * when {@link #exposureLocked} is set.
     */
    private void applyAutomaticModes(CaptureRequest.Builder builder, boolean allowLock) {
        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        if (allowLock && exposureLocked && aeLockSupported) {
            // Freeze metering at the first frame's own result. AE_MODE_OFF is what actually holds
            // the value; the explicit SENSOR_* pair is required because the camera then stops
            // computing them.
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, lockedExposureNs);
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, lockedSensitivity);
            if (lockedFrameDurationNs > 0) {
                builder.set(CaptureRequest.SENSOR_FRAME_DURATION, lockedFrameDurationNs);
            }
            if (awbLockSupported) {
                // White balance drifts the same way exposure does and produces a colour step at the
                // seam instead of a brightness step. AWB_MODE_OFF with the measured gains holds it.
                builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF);
                builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, lockedGains);
            }
        } else {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        }
    }

    private static boolean containsMode(int[] modes, int wanted) {
        if (modes == null) {
            return false;
        }
        for (int mode : modes) {
            if (mode == wanted) {
                return true;
            }
        }
        return false;
    }

    private static Size chooseStillSize(Size[] sizes, double targetAspect, int targetLongSide) {
        List<Size> candidates = new ArrayList<>();
        for (Size size : sizes) {
            if (size.getWidth() >= 640 && size.getHeight() >= 480) {
                candidates.add(size);
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(Arrays.asList(sizes));
        }
        List<Size> ratioMatched = new ArrayList<>();
        for (Size size : candidates) {
            double ratio = size.getWidth() / (double) size.getHeight();
            if (nearly(ratio, targetAspect)) {
                ratioMatched.add(size);
            }
        }
        List<Size> pool = ratioMatched.isEmpty() ? candidates : ratioMatched;
        List<Size> bounded = new ArrayList<>();
        for (Size size : pool) {
            if (Math.max(size.getWidth(), size.getHeight()) <= targetLongSide) {
                bounded.add(size);
            }
        }
        if (!bounded.isEmpty()) {
            return Collections.max(bounded, (left, right) -> Long.compare(
                    (long) left.getWidth() * left.getHeight(), (long) right.getWidth() * right.getHeight()));
        }
        return Collections.min(pool, (left, right) -> Long.compare(
                (long) left.getWidth() * left.getHeight(), (long) right.getWidth() * right.getHeight()));
    }

    private static Size choosePreviewSize(Size[] sizes, Size still) {
        double targetRatio = still.getWidth() / (double) still.getHeight();
        Size best = sizes[0];
        double bestScore = Double.MAX_VALUE;
        for (Size size : sizes) {
            if (Math.max(size.getWidth(), size.getHeight()) > 1920) {
                continue;
            }
            double ratio = size.getWidth() / (double) size.getHeight();
            double score = Math.abs(ratio - targetRatio) * 10000
                    + Math.abs(size.getWidth() - 1280) + Math.abs(size.getHeight() - 720);
            if (score < bestScore) {
                best = size;
                bestScore = score;
            }
        }
        return best;
    }

    private static double calculateFocalLength(CameraCharacteristics characteristics) {
        try {
            SizeF sensor = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float[] lengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (sensor != null && lengths != null && lengths.length > 0 && sensor.getWidth() > 0) {
                double value = 36.0 * lengths[0] / sensor.getWidth();
                if (value >= 10.0 && value <= 50.0) {
                    return value;
                }
            }
        } catch (Exception ignored) {
        }
        return 29.0;
    }

    private static int rotationDegrees(int rotation) {
        switch (rotation) {
            case Surface.ROTATION_90:
                return 90;
            case Surface.ROTATION_180:
                return 180;
            case Surface.ROTATION_270:
                return 270;
            default:
                return 0;
        }
    }

    private static boolean nearly(double value, double expected) {
        return Math.abs(value - expected) < 0.035;
    }

    void close() {
        closed = true;
        captureInFlight.set(false);
        try {
            if (captureSession != null) {
                captureSession.close();
                captureSession = null;
            }
            if (cameraDevice != null) {
                cameraDevice.close();
                cameraDevice = null;
            }
            if (imageReader != null) {
                imageReader.close();
                imageReader = null;
            }
        } catch (Exception ignored) {
        }
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
            // The handler is deliberately kept: posts to a quit looper are dropped silently,
            // whereas a null field turns every late callback (shutter tap, TextureView redraw,
            // ImageReader listener) into an NPE on the main thread. Every entry point already
            // early-returns on `closed`.
        }
    }
}
