# Galaxy Buds2 Pro Battery Bridge

This repository contains an Android companion app intended to read the Samsung Galaxy Buds2 Pro SPP status stream and serve the readings to an iPad browser on the same local network.

## Build
GitHub Actions builds a debug APK on each push affecting the Android project. Open Actions → Build Android APK → latest successful run → Artifacts to download buds-battery-bridge-debug.

## Use
1. Pair the Buds2 Pro with the Android phone in Android Bluetooth settings.
2. Close Galaxy Wearable before connecting. Samsung's SPP channel may be occupied by the official manager.
3. Install and open the APK; grant Nearby devices / Bluetooth permission.
4. Tap refresh, select the paired Buds2 Pro, and tap connect.
5. Keep the phone and iPad on the same Wi-Fi network.
6. Open the local address shown in the Android app on the iPad.

The phone hosts the dashboard at port 8765. The dashboard polls the phone once per second.

## Important status
This is an initial implementation based on the public GalaxyBudsClient SPP protocol and its Buds2 Pro status decoder/test fixture. The packet framing and field mapping are implemented, but a real Buds2 Pro connection and APK installation have not yet been verified on the user's hardware. The app displays -- until actual status packets arrive; it does not generate placeholder battery percentages.
