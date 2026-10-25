# AutoDroid IMO - PC-Free Android Accessibility Automation APK

This project ports the Python `uiautomator2` automation into an Android native APK using **Android Accessibility Service** and **System Overlay WindowManager**.

## Features
- **No PC or ADB required** once installed on Android.
- **3-2-1 Countdown** before execution.
- **Floating Draggable Stop Button**: Floating over Multi Space and IMO with "Are you sure you want to stop?" confirmation dialog.
- **Hierarchy Drain & Refresh**: Prevents stale views by re-dumping window nodes after media inspection.
- **Stop Command**: Automatically halts when standalone `STOP` message is observed.

## How to Build the APK
### Option 1 (Cloud - No PC Needed):
1. Push this folder to a GitHub repository.
2. The included `.github/workflows/build-apk.yml` will automatically build `app-debug.apk`.
3. Download it directly from GitHub Releases / Actions to your phone!

### Option 2 (Android Studio):
1. Open this directory in Android Studio.
2. Click **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
3. Transfer `app-debug.apk` to your phone.
