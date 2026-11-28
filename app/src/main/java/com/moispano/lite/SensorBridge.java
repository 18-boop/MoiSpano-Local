package com.moispano.lite;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

/** Collects rotation-vector and compass data for the native DMD pose and stability hints. */
final class SensorBridge implements SensorEventListener {
    interface Listener {
        void onGyro(double[] gyro, double[] rotationMatrix, double[] quaternion, double continuousYaw);
        void onCompass(double[] acceleration, double[] magnetic);
        /** Raw motion signal used only for stability hints; never to trigger a photo. */
        void onMotion(double gyroMagnitude, double accelerationDeviation,
                      double yaw, double pitch, double roll);
    }

    private static final int CALIBRATION_SIZE = 30;

    /**
     * The native engine runs a gyro-integration + matrix-correction filter, so the gyro
     * wants the fastest rate the device offers.  The rotation vector only needs to arrive
     * often enough to bound drift; GAME (50 Hz) is sufficient.
     */
    private static final int GYRO_RATE = SensorManager.SENSOR_DELAY_FASTEST;
    private static final int VECTOR_RATE = SensorManager.SENSOR_DELAY_GAME;
    private static final int ACCEL_RATE = SensorManager.SENSOR_DELAY_GAME;

    private final SensorManager sensorManager;
    private final Listener listener;
    private final Sensor gyroscope;
    private final Sensor rotationVector;
    private final Sensor accelerometer;
    private final Sensor magneticField;
    private final double[] gyroData = new double[3];
    private final float[] rotationData = new float[5];
    private final float[] accelerationData = new float[3];
    private final float[] magneticData = new float[3];
    private final float[][] accelerationWindow = new float[3][CALIBRATION_SIZE];

    // Reused frame buffers: emitGyro can run at gyro rate (hundreds of Hz).
    private final float[] rotationVectorBuffer = new float[4];
    private final float[] rotationMatrix = new float[9];
    private final float[] quaternion = new float[4];
    private final float[] orientation = new float[3];
    private final double[] matrix64 = new double[9];
    private final double[] quaternion64 = new double[4];

    private HandlerThread sensorThread;
    private Handler sensorHandler;
    private boolean gyroReady;
    private boolean rotationReady;
    private boolean accelerationReady;
    private boolean magneticReady;
    private boolean rotationDirty = true;
    private boolean firstAcceleration = true;
    private int calibrationIndex;
    private int rotationDataLength;
    private double accelerationDeviation;
    private double lastRawYaw;
    private double continuousYaw;
    private boolean hasRawYaw;
    private double lastHeading;
    private double continuousHeading;
    private boolean hasHeading;
    private long yawLogCount;

    SensorBridge(Context context, Listener listener) {
        this.listener = listener;
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        Sensor vector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (vector == null) {
            vector = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        }
        rotationVector = vector;
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magneticField = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
    }

    boolean hasGyroscopePipeline() {
        return gyroscope != null && rotationVector != null && accelerometer != null;
    }

    void start() {
        sensorThread = new HandlerThread("MoiSpanoSensors");
        sensorThread.start();
        sensorHandler = new Handler(sensorThread.getLooper());
        try {
            registerSensors(GYRO_RATE, VECTOR_RATE, ACCEL_RATE);
        } catch (SecurityException error) {
            // Some Android 12+ builds refuse SENSOR_DELAY_FASTEST when the normal
            // HIGH_SAMPLING_RATE_SENSORS permission is missing or restricted.
            DebugLog.append("SENSOR", "fast sensor rate denied, fallback to GAME: "
                    + error.getMessage());
            sensorManager.unregisterListener(this);
            registerSensors(SensorManager.SENSOR_DELAY_GAME,
                    SensorManager.SENSOR_DELAY_GAME,
                    SensorManager.SENSOR_DELAY_GAME);
        }
    }

    private void registerSensors(int gyroRate, int vectorRate, int accelRate) {
        if (hasGyroscopePipeline()) {
            sensorManager.registerListener(this, gyroscope, gyroRate, sensorHandler);
            sensorManager.registerListener(this, rotationVector, vectorRate, sensorHandler);
            sensorManager.registerListener(this, accelerometer, accelRate, sensorHandler);
        } else if (accelerometer != null && magneticField != null) {
            sensorManager.registerListener(this, accelerometer, accelRate, sensorHandler);
            sensorManager.registerListener(this, magneticField, vectorRate, sensorHandler);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_GYROSCOPE) {
            for (int i = 0; i < 3; i++) {
                gyroData[i] = event.values[i];
            }
            gyroReady = true;
        } else if (type == Sensor.TYPE_ROTATION_VECTOR || type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            int count = Math.min(event.values.length, rotationData.length);
            System.arraycopy(event.values, 0, rotationData, 0, count);
            rotationDataLength = count;
            rotationDirty = true;
            rotationReady = true;
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            if (!firstAcceleration) {
                accelerationDeviation = accelerationDeviation(event.values);
            }
            updateAcceleration(event.values);
            accelerationReady = true;
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD) {
            System.arraycopy(event.values, 0, magneticData, 0, 3);
            magneticReady = true;
        }

        if (hasGyroscopePipeline()) {
            if (gyroReady && rotationReady && accelerationReady) {
                emitGyro();
            }
        } else if (accelerationReady && magneticReady) {
            emitCompass();
        }
    }

    private double accelerationDeviation(float[] values) {
        double sum = 0.0;
        for (int axis = 0; axis < 3; axis++) {
            double difference = values[axis] - accelerationData[axis];
            sum += difference * difference;
        }
        return Math.sqrt(sum);
    }

    private void updateAcceleration(float[] values) {
        if (firstAcceleration) {
            firstAcceleration = false;
            for (int column = 0; column < CALIBRATION_SIZE; column++) {
                for (int axis = 0; axis < 3; axis++) {
                    accelerationWindow[axis][column] = values[axis];
                }
            }
            System.arraycopy(values, 0, accelerationData, 0, 3);
            return;
        }
        for (int axis = 0; axis < 3; axis++) {
            accelerationData[axis] += (values[axis] - accelerationWindow[axis][calibrationIndex])
                    / (float) CALIBRATION_SIZE;
            accelerationWindow[axis][calibrationIndex] = values[axis];
        }
        calibrationIndex = (calibrationIndex + 1) % CALIBRATION_SIZE;
    }

    /**
     * Builds the sensor frame once per rotation-vector sample, then reuses it for the
     * high-rate gyro callbacks.
     *
     * <p>No {@code remapCoordinateSystem} is applied here.  Dermandar's native heading uses
     * the camera (device +Z) axis, and the original app feeds the raw device frame too.
     * Remapping the matrix alone would rotate the world frame without rotating the gyro
     * vector, which desynchronises the fusion filter.</p>
     */
    private void rebuildRotationFrame() {
        int vectorLength = Math.min(4, Math.max(3, rotationDataLength));
        System.arraycopy(rotationData, 0, rotationVectorBuffer, 0, vectorLength);
        if (vectorLength < 4) {
            rotationVectorBuffer[3] = 0f;
        }
        SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVectorBuffer);
        if (vectorLength >= 4) {
            SensorManager.getQuaternionFromVector(quaternion, rotationVectorBuffer);
        } else {
            quaternion[0] = 1f;
            quaternion[1] = 0f;
            quaternion[2] = 0f;
            quaternion[3] = 0f;
        }
        SensorManager.getOrientation(rotationMatrix, orientation);
        double rawYaw = orientation[0];
        if (!hasRawYaw) {
            continuousYaw = rawYaw;
            hasRawYaw = true;
        } else {
            double delta = rawYaw - lastRawYaw;
            while (delta > Math.PI) {
                delta -= Math.PI * 2.0;
            }
            while (delta < -Math.PI) {
                delta += Math.PI * 2.0;
            }
            continuousYaw += delta;
        }
        lastRawYaw = rawYaw;
        // Heading of the camera's optical axis projected on the ground plane.  The
        // phone is portrait-mounted, so Euler yaw sits at a gimbal-lock singularity;
        // the rotation matrix's Z column still follows the gimbal pan one-to-one.
        double rawHeading = Math.atan2(rotationMatrix[5], rotationMatrix[2]);
        if (!hasHeading) {
            continuousHeading = rawHeading;
            hasHeading = true;
        } else {
            double delta = rawHeading - lastHeading;
            while (delta > Math.PI) {
                delta -= Math.PI * 2.0;
            }
            while (delta < -Math.PI) {
                delta += Math.PI * 2.0;
            }
            continuousHeading += delta;
        }
        lastHeading = rawHeading;
        for (int i = 0; i < 9; i++) {
            matrix64[i] = rotationMatrix[i];
        }
        for (int i = 0; i < 4; i++) {
            quaternion64[i] = quaternion[i];
        }
        // The JNI wrapper feeds the matrix to C++ as column-major; Android returns row-major.
        transpose3x3(matrix64);
    }

    private void emitGyro() {
        if (rotationDirty) {
            rebuildRotationFrame();
            rotationDirty = false;
        }
        double gyroMagnitude = Math.sqrt(gyroData[0] * gyroData[0]
                + gyroData[1] * gyroData[1] + gyroData[2] * gyroData[2]);
        // orientation's yaw is the phone +Y heading (only meaningful for stability hints);
        // DMD's own pose comes exclusively from onGyro below.
        if ((++yawLogCount % 50L) == 0L) {
            DebugLog.append("SENSOR", String.format(java.util.Locale.US,
                    "yaw raw=%.3f cont=%.3f heading=%.3f/%.3f gyro=(%.4f,%.4f,%.4f) rpy=(%.3f,%.3f,%.3f)",
                    orientation[0], continuousYaw, lastHeading, continuousHeading,
                    gyroData[0], gyroData[1], gyroData[2],
                    orientation[2], orientation[1], orientation[0]));
        }
        listener.onMotion(gyroMagnitude, accelerationDeviation,
                orientation[0], orientation[1], orientation[2]);
        listener.onGyro(gyroData, matrix64, quaternion64, continuousHeading);
    }

    private void emitCompass() {
        double norm = 0.0;
        for (float value : accelerationData) {
            norm += value * value;
        }
        if (norm < 0.0001) {
            return;
        }
        double inverse = 1.0 / Math.sqrt(norm);
        double[] acceleration = new double[3];
        double[] magnetic = new double[3];
        for (int i = 0; i < 3; i++) {
            acceleration[i] = -inverse * accelerationData[i];
            magnetic[i] = magneticData[i];
        }
        listener.onCompass(acceleration, magnetic);
    }

    private static void transpose3x3(double[] matrix) {
        swap(matrix, 1, 3);
        swap(matrix, 2, 6);
        swap(matrix, 5, 7);
    }

    private static void swap(double[] values, int left, int right) {
        double value = values[left];
        values[left] = values[right];
        values[right] = value;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    void close() {
        sensorManager.unregisterListener(this);
        if (sensorThread != null) {
            sensorThread.quitSafely();
            sensorThread = null;
            sensorHandler = null;
        }
    }
}
