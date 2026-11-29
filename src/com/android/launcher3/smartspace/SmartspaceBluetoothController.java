package com.android.launcher3.smartspace;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import com.android.launcher3.R;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

final class SmartspaceBluetoothController {
    private static final String TAG = "SmartspaceBluetooth";
    private static final long[] IMAGE_RETRY_DELAYS = {1000, 3000, 10000};
    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter mAdapter;
    private final Consumer<List<SmartspaceCard>> mListener;
    private final Map<BluetoothDevice, DeviceState> mDevices = new LinkedHashMap<>();
    private boolean mActive;
    private int mScanGeneration;

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!mActive) return;
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_NAME_CHANGED.equals(action)
                    || BluetoothDevice.ACTION_ALIAS_CHANGED.equals(action)
                    || BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED.equals(action)) {
                DeviceState state = mDevices.get(intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class));
                if (state != null) refreshDetails(state);
            } else {
                refresh();
            }
        }
    };

    private final BluetoothAdapter.OnMetadataChangedListener mMetadataListener =
            (device, key, value) -> {
                if (!mActive) return;
                DeviceState state = mDevices.get(device);
                if (state == null) return;
                switch (key) {
                    case BluetoothDevice.METADATA_MAIN_ICON -> {
                        loadImage(state, decodeMetadata(value), true);
                        updateCard(state);
                    }
                    case BluetoothDevice.METADATA_MAIN_BATTERY,
                            BluetoothDevice.METADATA_MAIN_CHARGING,
                            BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY,
                            BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING,
                            BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY,
                            BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING,
                            BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY,
                            BluetoothDevice.METADATA_UNTETHERED_CASE_CHARGING -> refreshDetails(state);
                }
            };

    SmartspaceBluetoothController(Context context, Consumer<List<SmartspaceCard>> listener) {
        mContext = context;
        mListener = listener;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        mAdapter = manager == null ? null : manager.getAdapter();
    }

    void start() {
        if (mActive || mAdapter == null || mContext.checkSelfPermission(
                Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        mActive = true;
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ALIAS_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED);
        mContext.registerReceiver(mReceiver, filter, Context.RECEIVER_EXPORTED);
        refresh();
    }

    void stop() {
        if (!mActive) return;
        mActive = false;
        mContext.unregisterReceiver(mReceiver);
        for (DeviceState state : mDevices.values()) unwatch(state);
        mDevices.clear();
    }

    private void refresh() {
        if (!mActive) return;
        int generation = ++mScanGeneration;
        UI_HELPER_EXECUTOR.execute(() -> {
            Set<BluetoothDevice> connected = connectedDevices();
            MAIN_EXECUTOR.execute(() -> {
                if (mActive && mScanGeneration == generation) updateDevices(connected);
            });
        });
    }

    private Set<BluetoothDevice> connectedDevices() {
        Set<BluetoothDevice> connected = new HashSet<>();
        try {
            if (mAdapter.isEnabled()) {
                for (BluetoothDevice device : mAdapter.getBondedDevices()) {
                    if (device.isConnected()) connected.add(device);
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot query connected Bluetooth devices", e);
        }
        return connected;
    }

    private void updateDevices(Set<BluetoothDevice> connected) {
        boolean removed = false;
        for (BluetoothDevice device : new ArrayList<>(mDevices.keySet())) {
            if (!connected.contains(device)) {
                unwatch(mDevices.remove(device));
                removed = true;
            }
        }
        List<BluetoothDevice> ordered = new ArrayList<>(connected);
        ordered.sort(Comparator.comparing(BluetoothDevice::getAddress));
        for (BluetoothDevice device : ordered) {
            DeviceState state = mDevices.get(device);
            if (state == null) {
                state = new DeviceState(device);
                mDevices.put(device, state);
            }
            if (!state.watching) {
                try {
                    state.watching = mAdapter.addOnMetadataChangedListener(
                            device, MAIN_EXECUTOR, mMetadataListener);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Cannot observe Fast Pair metadata", e);
                }
                readInitialImage(state);
                refreshDetails(state);
            }
        }
        if (removed) publish();
    }

    private void unwatch(DeviceState state) {
        state.imageGeneration++;
        if (state.imageRetry != null) mHandler.removeCallbacks(state.imageRetry);
        if (!state.watching) return;
        try {
            mAdapter.removeOnMetadataChangedListener(state.device, mMetadataListener);
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot remove Bluetooth metadata listener", e);
        }
    }

    private void publish() {
        if (!mActive) return;
        List<SmartspaceCard> cards = new ArrayList<>();
        for (DeviceState state : mDevices.values()) {
            if (state.card != null) cards.add(state.card);
        }
        mListener.accept(cards);
    }

    private void refreshDetails(DeviceState state) {
        if (state.readingDetails) {
            state.readAgain = true;
            return;
        }
        state.readingDetails = true;
        UI_HELPER_EXECUTOR.execute(() -> {
            DeviceDetails details = readDetails(state.device);
            MAIN_EXECUTOR.execute(() -> {
                if (!mActive || mDevices.get(state.device) != state) return;
                state.readingDetails = false;
                state.details = details;
                updateCard(state);
                if (state.readAgain) {
                    state.readAgain = false;
                    refreshDetails(state);
                }
            });
        });
    }

    private record DeviceDetails(String name, String batteries) {}

    private DeviceDetails readDetails(BluetoothDevice device) {
        try {
            String name = device.getAlias();
            if (TextUtils.isEmpty(name)) name = mContext.getString(
                    R.string.smartspace_bluetooth_device);
            List<String> batteries = new ArrayList<>();
            addBattery(batteries, device, BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY,
                    BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING,
                    R.string.smartspace_bluetooth_left_battery);
            addBattery(batteries, device, BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY,
                    BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING,
                    R.string.smartspace_bluetooth_right_battery);
            addBattery(batteries, device, BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY,
                    BluetoothDevice.METADATA_UNTETHERED_CASE_CHARGING,
                    R.string.smartspace_bluetooth_case_battery);
            if (batteries.isEmpty()) {
                int level = batteryMetadata(device, BluetoothDevice.METADATA_MAIN_BATTERY);
                if (level < 0) level = device.getBatteryLevel();
                if (level >= 0 && level <= 100) {
                    batteries.add(batteryText(level, R.string.smartspace_bluetooth_battery,
                            metadata(device, BluetoothDevice.METADATA_MAIN_CHARGING)));
                }
            }
            return new DeviceDetails(name, TextUtils.join(" · ", batteries));
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot read Bluetooth device", e);
            return null;
        }
    }

    private void updateCard(DeviceState state) {
        DeviceDetails details = state.details;
        SmartspaceCard previous = state.card;
        if (details == null) {
            if (previous == null) return;
            state.card = null;
        } else {
            if (previous != null && previous.icon == state.image
                    && TextUtils.equals(previous.title, details.name())
                    && TextUtils.equals(previous.details, details.batteries())) return;
            state.card = new SmartspaceCard("bluetooth_" + state.device.getAddress(),
                    SmartspaceEvent.BLUETOOTH, details.name(),
                    mContext.getString(R.string.smartspace_bluetooth_connected),
                    details.batteries(), state.image, null,
                    SmartspaceCard.action(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS), null), 0);
        }
        publish();
    }

    private void addBattery(List<String> items, BluetoothDevice device, int batteryKey,
            int chargingKey, int label) {
        int level = batteryMetadata(device, batteryKey);
        if (level >= 0) items.add(batteryText(level, label, metadata(device, chargingKey)));
    }

    private String batteryText(int level, int label, String charging) {
        String text = mContext.getString(label, level);
        return Boolean.parseBoolean(charging)
                ? mContext.getString(R.string.smartspace_bluetooth_charging, text) : text;
    }

    private static int batteryMetadata(BluetoothDevice device, int key) {
        return parseBattery(metadata(device, key));
    }

    static int parseBattery(String value) {
        if (TextUtils.isEmpty(value)) return -1;
        try {
            int level = Integer.parseInt(value);
            return level >= 0 && level <= 100 ? level : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String metadata(BluetoothDevice device, int key) {
        try {
            return decodeMetadata(device.getMetadata(key));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String decodeMetadata(byte[] value) {
        return value == null ? null : new String(value, StandardCharsets.UTF_8).trim();
    }

    private void readInitialImage(DeviceState state) {
        int generation = state.imageGeneration;
        UI_HELPER_EXECUTOR.execute(() -> {
            String uri = metadata(state.device, BluetoothDevice.METADATA_MAIN_ICON);
            MAIN_EXECUTOR.execute(() -> {
                if (!mActive || mDevices.get(state.device) != state
                        || state.imageGeneration != generation) return;
                loadImage(state, uri, false);
                updateCard(state);
            });
        });
    }

    private void loadImage(DeviceState state, String value, boolean force) {
        Uri uri = TextUtils.isEmpty(value) ? null : Uri.parse(value);
        if (uri != null && !"content".equals(uri.getScheme())
                && !"android.resource".equals(uri.getScheme())) uri = null;
        boolean sameUri = Objects.equals(uri, state.imageUri);
        if (!force && sameUri && (state.imageLoading
                || (state.image != null && state.imageAttempts == 0))) return;
        if (state.imageRetry != null) {
            mHandler.removeCallbacks(state.imageRetry);
            state.imageRetry = null;
        }
        if (!sameUri || force) state.imageAttempts = 0;
        if (!sameUri) state.image = null;
        state.imageUri = uri;
        int generation = ++state.imageGeneration;
        state.imageLoading = uri != null;
        if (uri == null) {
            state.image = null;
            return;
        }
        state.imageAttempts++;
        Uri imageUri = uri;
        UI_HELPER_EXECUTOR.execute(() -> {
            Icon image = null;
            try {
                try {
                    image = decodeImage(imageUri);
                } catch (SecurityException denied) {
                    Uri systemUiUri = new Uri.Builder().scheme("content")
                            .authority("com.android.systemui.smartspace.bluetooth")
                            .appendPath("device").appendPath(state.device.getAddress()).build();
                    try {
                        image = decodeImage(systemUiUri);
                    } catch (Exception unavailable) {
                        unavailable.addSuppressed(denied);
                        throw unavailable;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Cannot load Fast Pair artwork", e);
            }
            Icon result = image;
            MAIN_EXECUTOR.execute(() -> {
                if (!mActive || mDevices.get(state.device) != state
                        || state.imageGeneration != generation) return;
                state.imageLoading = false;
                if (result != null) {
                    state.image = result;
                    state.imageAttempts = 0;
                }
                if (result == null && state.imageAttempts <= IMAGE_RETRY_DELAYS.length) {
                    state.imageRetry = () -> {
                        state.imageRetry = null;
                        if (mActive && mDevices.get(state.device) == state) {
                            loadImage(state, imageUri.toString(), false);
                        }
                    };
                    mHandler.postDelayed(state.imageRetry,
                            IMAGE_RETRY_DELAYS[state.imageAttempts - 1]);
                }
                updateCard(state);
            });
        });
    }

    private Icon decodeImage(Uri uri) throws java.io.IOException {
        if ("content".equals(uri.getScheme())
                && !"com.android.systemui.smartspace.bluetooth".equals(uri.getAuthority())) {
            try {
                mContext.getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) { }
        }
        Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(
                mContext.getContentResolver(), uri), (decoder, info, source) -> {
                    int largest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    if (largest > 256) {
                        float scale = 256f / largest;
                        decoder.setTargetSize(Math.max(1,
                                Math.round(info.getSize().getWidth() * scale)), Math.max(1,
                                Math.round(info.getSize().getHeight() * scale)));
                    }
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
        return Icon.createWithBitmap(bitmap);
    }

    private static final class DeviceState {
        final BluetoothDevice device;
        DeviceDetails details;
        SmartspaceCard card;
        boolean readingDetails;
        boolean readAgain;
        boolean watching;
        Uri imageUri;
        Icon image;
        int imageGeneration;
        boolean imageLoading;
        int imageAttempts;
        Runnable imageRetry;

        DeviceState(BluetoothDevice device) {
            this.device = device;
        }
    }
}
