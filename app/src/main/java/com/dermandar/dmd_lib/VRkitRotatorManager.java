package com.dermandar.dmd_lib;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;

/**
 * Compatibility class required by libcorenew.so for optional Bluetooth rotator commands.
 *
 * <p>This app never enables rotator mode, so the native code never sends a command.  The class
 * and its fields/method signature must still exist because the engine resolves them by name at
 * runtime.</p>
 */
public final class VRkitRotatorManager {
    private static final String TAG = "VRkitRotatorManager";

    static DMD_Capture currentController;
    private static boolean isRotating;
    private static boolean isRotatingNewAPI;

    private BluetoothGatt rotator;
    private BluetoothGattCharacteristic rotatorCommander;

    public VRkitRotatorManager() {
    }

    public native void sendCommand(float angle, boolean direction, int duration);
}
