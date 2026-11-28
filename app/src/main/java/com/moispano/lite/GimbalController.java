package com.moispano.lite;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.UUID;

/**
 * BLE transport for the TL-6A gimbal. Commands are written to fff1 and state is read from
 * fff4 notifications, matching the original Dermandar VRkitRotatorManager.
 */
final class GimbalController {
    interface Listener {
        void onScanStarted();
        void onDeviceFound(String name, int rssi);

        void onStateChanged(int state, String label);

        void onReady(int battery);

        void onBattery(int percent);

        void onRssi(int rssi);

        void onMoveStarted(double degrees, int direction, int speed);

        void onStatus(GimbalProtocol.Status status);

        void onMoveFinished(GimbalProtocol.Status status);

        void onError(String message);
    }

    static final int STATE_IDLE = 0;
    static final int STATE_SCANNING = 1;
    static final int STATE_CONNECTING = 2;
    static final int STATE_DISCOVERING = 3;
    static final int STATE_READY = 4;
    static final int STATE_MOVING = 5;
    static final int STATE_ERROR = 6;

    private static final long SCAN_TIMEOUT_MS = 14_000L;
    private static final long SETTLE_TIMEOUT_MARGIN_MS = 3_000L;

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final UUID serviceUuid = UUID.fromString(GimbalProtocol.SERVICE_UUID);
    private final UUID commandUuid = UUID.fromString(GimbalProtocol.COMMAND_UUID);
    private final UUID statusUuid = UUID.fromString(GimbalProtocol.STATUS_UUID);
    private final UUID cccdUuid = UUID.fromString(GimbalProtocol.CCCD_UUID);
    private final UUID batteryUuid = UUID.fromString(GimbalProtocol.BATTERY_UUID);

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic commandCharacteristic;
    private BluetoothGattCharacteristic statusCharacteristic;
    private BluetoothGattCharacteristic batteryCharacteristic;

    private volatile int state = STATE_IDLE;
    private volatile boolean ready;
    private volatile boolean moving;
    private volatile int battery = -1;
    private volatile int rssi = 0;
    private volatile String deviceName = "";
    private volatile String deviceAddress = "";
    private volatile byte[] lastCommand;
    private volatile GimbalProtocol.Status lastStatus;
    private volatile double pendingDegrees;
    private volatile int pendingDirection;
    private volatile int pendingSpeed;
    private volatile long moveStartedAt;
    private volatile long moveTimeoutMs;
    private boolean notificationReady;

    private final Runnable scanTimeout;
    private final Runnable moveTimeout;

    GimbalController(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.scanTimeout = () -> {
            if (state == STATE_SCANNING) {
                stopScan();
                setState(STATE_IDLE, "未找到云台");
                listener.onError("未找到 TL-6A 云台，请确认云台已开机");
            }
        };
        this.moveTimeout = () -> {
            if (!moving) {
                return;
            }
            moving = false;
            setState(STATE_READY, "转动超时");
            DebugLog.append("BLE", "move timeout after " + (System.currentTimeMillis() - moveStartedAt)
                    + " ms, expected " + moveTimeoutMs + " ms");
            listener.onError("云台转动超时，没有收到到位状态");
        };
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
        scanner = adapter == null ? null : adapter.getBluetoothLeScanner();
        DebugLog.append("BLE", "controller created, adapter="
                + (adapter == null ? "none" : adapter.isEnabled() ? "on" : "off"));
    }

    boolean isReady() {
        return ready;
    }

    boolean isMoving() {
        return moving;
    }

    int getState() {
        return state;
    }

    int getBattery() {
        return battery;
    }

    int getRssi() {
        return rssi;
    }

    String getDeviceName() {
        return deviceName;
    }

    String getStateLabel() {
        switch (state) {
            case STATE_SCANNING:
                return "正在扫描云台";
            case STATE_CONNECTING:
                return "正在连接云台";
            case STATE_DISCOVERING:
                return "正在读取云台服务";
            case STATE_READY:
                return "云台已连接 · 空闲";
            case STATE_MOVING:
                return "云台转动中";
            case STATE_ERROR:
                return "云台异常";
            default:
                return "云台未连接";
        }
    }

    byte[] getLastCommand() {
        return lastCommand;
    }

    GimbalProtocol.Status getLastStatus() {
        return lastStatus;
    }

    boolean hasBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    void startScan() {
        DebugLog.append("BLE", "startScan requested, state=" + getStateLabel());
        if (adapter == null || scanner == null) {
            setState(STATE_ERROR, "本机不支持 BLE");
            listener.onError("本机不支持低功耗蓝牙");
            return;
        }
        if (!hasBluetoothPermission()) {
            setState(STATE_ERROR, "缺少蓝牙权限");
            listener.onError("缺少蓝牙扫描/连接权限");
            return;
        }
        if (!adapter.isEnabled()) {
            setState(STATE_ERROR, "蓝牙未开启");
            listener.onError("请先打开系统蓝牙");
            return;
        }
        closeGatt();
        stopScan();
        ready = false;
        moving = false;
        notificationReady = false;
        setState(STATE_SCANNING, "正在扫描云台");
        listener.onScanStarted();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                handleScanResult(result);
            }

            @Override
            public void onBatchScanResults(List<ScanResult> results) {
                for (ScanResult result : results) {
                    handleScanResult(result);
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                DebugLog.append("BLE", "scan failed, error=" + errorCode);
                stopScan();
                setState(STATE_ERROR, "扫描失败");
                listener.onError("蓝牙扫描失败，错误码 " + errorCode);
            }
        };
        try {
            scanner.startScan(null, settings, scanCallback);
            main.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
        } catch (SecurityException error) {
            setState(STATE_ERROR, "蓝牙权限被拒绝");
            listener.onError("蓝牙扫描权限被拒绝");
        }
    }

    private void handleScanResult(ScanResult result) {
        if (result == null || result.getDevice() == null) {
            return;
        }
        BluetoothDevice device = result.getDevice();
        String name;
        try {
            name = device.getName();
        } catch (SecurityException error) {
            return;
        }
        if (name == null || !name.toUpperCase(java.util.Locale.ROOT).contains("TL-6")) {
            return;
        }
        if (state != STATE_SCANNING) {
            return;
        }
        deviceName = name;
        deviceAddress = device.getAddress();
        rssi = result.getRssi();
        DebugLog.append("BLE", "found " + name + " " + deviceAddress + " rssi=" + rssi);
        main.post(() -> listener.onDeviceFound(name, rssi));
        stopScan();
        connect(device);
    }

    private void stopScan() {
        main.removeCallbacks(scanTimeout);
        if (scanner != null && scanCallback != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException ignored) {
            }
        }
        scanCallback = null;
    }

    private void connect(BluetoothDevice device) {
        setState(STATE_CONNECTING, "正在连接 " + deviceName);
        try {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) {
                setState(STATE_ERROR, "连接失败");
                listener.onError("无法创建蓝牙连接");
            }
        } catch (SecurityException error) {
            setState(STATE_ERROR, "蓝牙连接权限被拒绝");
            listener.onError("蓝牙连接权限被拒绝");
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            DebugLog.append("BLE", "connection state=" + newState + " status=" + status);
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                setState(STATE_DISCOVERING, "正在读取云台服务");
                try {
                    gatt.discoverServices();
                } catch (SecurityException error) {
                    fail("无法发现云台服务");
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ready = false;
                moving = false;
                notificationReady = false;
                if (state != STATE_SCANNING) {
                    setState(STATE_IDLE, "云台已断开");
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("读取云台服务失败，状态 " + status);
                return;
            }
            BluetoothGattService service = gatt.getService(serviceUuid);
            if (service == null) {
                fail("云台服务不存在");
                return;
            }
            commandCharacteristic = service.getCharacteristic(commandUuid);
            statusCharacteristic = service.getCharacteristic(statusUuid);
            batteryCharacteristic = gatt.getService(UUID.fromString(
                    "0000180f-0000-1000-8000-00805f9b34fb")) == null
                    ? null
                    : gatt.getService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"))
                    .getCharacteristic(batteryUuid);
            if (commandCharacteristic == null || statusCharacteristic == null) {
                fail("云台特征缺失");
                return;
            }
            DebugLog.append("BLE", "services found, command=" + commandCharacteristic.getUuid()
                    + " status=" + statusCharacteristic.getUuid());
            try {
                gatt.setCharacteristicNotification(statusCharacteristic, true);
            } catch (SecurityException error) {
                fail("无法开启云台通知");
                return;
            }
            BluetoothGattDescriptor descriptor = statusCharacteristic.getDescriptor(cccdUuid);
            if (descriptor == null) {
                notificationReady = true;
                markReady();
                return;
            }
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                } else {
                    descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    gatt.writeDescriptor(descriptor);
                }
            } catch (SecurityException error) {
                fail("开启云台状态通知失败");
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            if (descriptor.getUuid().equals(cccdUuid)) {
                DebugLog.append("BLE", "CCCD write status=" + status);
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("开启云台状态通知失败");
                    return;
                }
                notificationReady = true;
                markReady();
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            if (characteristic.getUuid().equals(commandUuid)) {
                DebugLog.append("BLE", "command write status=" + status
                        + " frame=" + GimbalProtocol.hex(lastCommand));
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    moving = false;
                    setState(STATE_READY, "命令写入失败");
                    listener.onError("云台命令写入失败，状态 " + status);
                }
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
            handleBatteryRead(characteristic, status, characteristic.getValue());
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic,
                                         byte[] value, int status) {
            handleBatteryRead(characteristic, status, value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            handleNotification(characteristic.getValue());
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, byte[] value) {
            handleNotification(value);
        }

        @Override
        public void onReadRemoteRssi(BluetoothGatt gatt, int value, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                rssi = value;
                main.post(() -> listener.onRssi(rssi));
            }
        }
    };

    private void handleBatteryRead(BluetoothGattCharacteristic characteristic, int status, byte[] value) {
        if (characteristic == null || !characteristic.getUuid().equals(batteryUuid)) {
            return;
        }
        if (status != BluetoothGatt.GATT_SUCCESS || value == null || value.length == 0) {
            DebugLog.append("BLE", "battery read failed, status=" + status);
            return;
        }
        battery = value[0] & 0xFF;
        DebugLog.append("BLE", "battery=" + battery + "%");
        main.post(() -> listener.onBattery(battery));
    }

    private void handleNotification(byte[] value) {
        DebugLog.append("BLE", "notify len=" + (value == null ? 0 : value.length)
                + " raw=" + GimbalProtocol.hex(value));
        GimbalProtocol.Status status = GimbalProtocol.parseStatus(value);
        if (status == null) {
            DebugLog.append("BLE", "status parse failed");
            return;
        }
        lastStatus = status;
        main.post(() -> listener.onStatus(status));
        if (moving && status.isIdle()) {
            moving = false;
            main.removeCallbacks(moveTimeout);
            setState(STATE_READY, "云台到位");
            DebugLog.append("BLE", "move finished in " + (System.currentTimeMillis() - moveStartedAt)
                    + " ms, status=" + status.describe());
            main.post(() -> listener.onMoveFinished(status));
        } else if (status.isMoving() && !moving) {
            setState(STATE_MOVING, "云台转动中");
        }
        if (ready) {
            readBattery();
        }
    }

    private void markReady() {
        ready = true;
        setState(STATE_READY, "云台已连接 · 空闲");
        DebugLog.append("BLE", "ready, device=" + deviceName + " " + deviceAddress);
        main.post(() -> listener.onReady(battery));
        readBattery();
        readRssi();
    }

    private void readBattery() {
        if (gatt == null || batteryCharacteristic == null) {
            return;
        }
        try {
            gatt.readCharacteristic(batteryCharacteristic);
        } catch (SecurityException ignored) {
        }
    }

    private void readRssi() {
        if (gatt == null) {
            return;
        }
        try {
            gatt.readRemoteRssi();
        } catch (SecurityException ignored) {
        }
    }

    boolean move(double degrees, int direction, int speed) {
        if (!ready || moving || gatt == null || commandCharacteristic == null) {
            DebugLog.append("BLE", "move rejected: ready=" + ready + " moving=" + moving);
            return false;
        }
        byte[] frame = GimbalProtocol.command(degrees, direction, speed);
        lastCommand = frame;
        pendingDegrees = degrees;
        pendingDirection = direction;
        pendingSpeed = speed;
        boolean written;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                int result = gatt.writeCharacteristic(commandCharacteristic, frame,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                written = result == 0;
            } else {
                commandCharacteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                commandCharacteristic.setValue(frame);
                written = gatt.writeCharacteristic(commandCharacteristic);
            }
        } catch (SecurityException error) {
            written = false;
        }
        if (!written) {
            setState(STATE_READY, "命令发送失败");
            listener.onError("云台命令发送失败");
            return false;
        }
        moving = true;
        moveStartedAt = System.currentTimeMillis();
        moveTimeoutMs = estimateDurationMs(degrees, speed) + SETTLE_TIMEOUT_MARGIN_MS;
        setState(STATE_MOVING, "云台转动中");
        DebugLog.append("BLE", "move " + degrees + "° dir=" + direction + " speed=" + speed
                + " tick=" + GimbalProtocol.angleTick(degrees) + " expected=" + moveTimeoutMs + " ms");
        main.post(() -> listener.onMoveStarted(degrees, direction, speed));
        main.postDelayed(moveTimeout, moveTimeoutMs);
        return true;
    }

    private static long estimateDurationMs(double degrees, int speed) {
        int secondsPerTurn;
        switch (speed) {
            case GimbalProtocol.SPEED_10S:
                secondsPerTurn = 10;
                break;
            case GimbalProtocol.SPEED_40S:
                secondsPerTurn = 40;
                break;
            case GimbalProtocol.SPEED_60S:
                secondsPerTurn = 60;
                break;
            default:
                secondsPerTurn = 20;
                break;
        }
        return Math.max(250L, Math.round(degrees / 360.0 * secondsPerTurn * 1000.0));
    }

    private void setState(int newState, String label) {
        state = newState;
        main.post(() -> listener.onStateChanged(newState, label));
    }

    private void fail(String message) {
        ready = false;
        moving = false;
        setState(STATE_ERROR, message);
        DebugLog.append("BLE", "error: " + message);
        main.post(() -> listener.onError(message));
    }

    void disconnect() {
        DebugLog.append("BLE", "disconnect requested");
        stopScan();
        closeGatt();
        ready = false;
        moving = false;
        notificationReady = false;
        setState(STATE_IDLE, "云台未连接");
    }

    private void closeGatt() {
        main.removeCallbacks(moveTimeout);
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (SecurityException ignored) {
            }
            gatt = null;
        }
        commandCharacteristic = null;
        statusCharacteristic = null;
        batteryCharacteristic = null;
    }
}
