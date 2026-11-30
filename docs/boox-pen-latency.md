---
layout: page
title: Why pen input lags or stops working in third-party BOOX apps, and how to fix it
description: ONYX Pen SDK raw drawing is slow or silent on Android 11+ BOOX tablets because of the hidden-API restriction. Symptoms, logcat lines, cause, and the fix with code.
---

If your Android app uses the ONYX Pen SDK (`onyxsdk-pen`, `TouchHelper`) and handwriting is slow, a step behind the stylus, or `RawInputCallback` never fires on a recent BOOX tablet, the cause is probably Android's hidden-API restriction. This page describes the symptoms, the cause and the fix used in [BOOX Review](https://github.com/hanm8/boox-review).

Verified on a BOOX Go 10.3 Lumi running Android 15 with firmware 4.2. Other models and firmware versions are reports from other developers, linked below.

## Symptoms

- Ink in your app trails the pen, while the same page inks instantly in BOOX Notes or Gallery.
- `TouchHelper.create(...)`, `openRawDrawing()` and `setRawDrawingEnabled(true)` all return without an exception, but no raw-drawing callbacks arrive.
- `EpdController.getPenState()` stays at `0` instead of `EpdPenManager.PEN_DRAWING`.
- Logcat shows the SDK's reflection being refused, then a missing class, then an empty region:

```text
Accessing hidden method Ldalvik/system/VMRuntime;->setHiddenApiExemptions([Ljava/lang/String;)V (blocked,core-platform-api, reflection, denied)
Accessing hidden method Landroid/onyx/ViewUpdateHelper;->setScreenHandWritingPenState(I)V (blocked, reflection, denied)
E ReflectUtil: java.lang.ClassNotFoundException: android.onyx.handwriting.PenConfig
E RawInputReader: Empty region detected when mapping!!!!!
```

## Cause

On BOOX the instant ink is not drawn by your app. The firmware draws each stroke straight to the e-ink panel, and an app only switches that mode on for one of its views. The Pen SDK does this by reflecting into ONYX's hidden framework classes under `android.onyx.*`.

Since Android 11 the runtime refuses that reflection for ordinary apps. The SDK first tries to exempt itself with the old `VMRuntime.setHiddenApiExemptions` trick, and that call is refused too. Every later `android.onyx.*` call fails quietly, the SDK's own flags still report success, and your app is left drawing ink through the normal, slower display path.

## Fix

Lift the hidden-API check yourself, before any SDK class loads, with [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass). ONYX's own demo app does the same.

`build.gradle`:

```gradle
dependencies {
    implementation 'org.lsposed.hiddenapibypass:hiddenapibypass:6.2'
    implementation 'com.onyx.android.sdk:onyxsdk-pen:1.5.4.4'
}
```

An `Application` class, registered with `android:name` in the manifest:

```java
public final class ReviewApp extends Application {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        HiddenApiBypass.addHiddenApiExemptions("");
    }
}
```

No adb command is needed on the tablet. With the global `hidden_api_policy` setting deleted, the app above still gets native ink on the Go 10.3.

## Check that it worked

Do not trust `isRawDrawingInputEnabled()` alone, because the SDK reports the request, not the result. Ask the panel:

```java
helper.setRawDrawingEnabled(true);
boolean granted = EpdController.getPenState() == EpdPenManager.PEN_DRAWING;
```

If `granted` is false, fall back to your own ink rendering. BOOX Review falls back to Android's front-buffer `LowLatencyCanvasView`. The full sequence is in [PenPreview.java](https://github.com/hanm8/boox-review/blob/main/android/src/local/boox/review/PenPreview.java).

## Two things that bite afterwards

**The firmware's ink sits above your view.** Redrawing your view does not remove strokes the firmware drew. To undo a stroke or change page, call `setRawDrawingEnabled(false)`, draw, then call `setRawDrawingEnabled(true)` after the frame. That is much cheaper than `closeRawDrawing()` followed by a new `TouchHelper`.

**Side-edge swipes belong to the system.** BOOX's back gesture claims finger swipes that start in the outer strip of either side, and it ignores `setSystemGestureExclusionRects`. Your view receives `ACTION_DOWN` and then `ACTION_CANCEL`, followed by a Back event whose reported edge is not reliable (a right-edge swipe reported the left edge in our test). To use edge swipes for page turns, remember which side the cancelled touch started on and treat the Back that follows within a second as a page turn. See `takeEdgeSwipe()` in [Paper.java](https://github.com/hanm8/boox-review/blob/main/android/src/local/boox/review/Paper.java).

## Limits

- **Firmware 4.3 (Android 16):** another developer reports that the SDK route is closed to third-party apps there even with the bypass, and that only direct SurfaceFlinger transactions still work. Not tested here.
- **Google Play:** Play rejects apps that include AndroidHiddenApiBypass, so an app using this fix has to be sideloaded.
- **adb alternative:** `adb shell settings put global hidden_api_policy 1` is reported to work on a Tab 10C, but it needs a computer and relaxes the check for every app on the tablet.

## References

- [ONYX Pen SDK guide](https://github.com/onyx-intl/OnyxAndroidDemo/blob/master/doc/Onyx-Pen-SDK.md)
- [Notable: hidden API bypass for the Note Air 3](https://github.com/olup/notable/pull/36)
- [Saber: the same fix in onyxsdk_pen](https://github.com/saber-notes/saber/pull/1378), and [the Play Store rejection](https://github.com/saber-notes/saber/issues/1514)
- [boox-riddle-diary: root cause from logcat on a Tab 10C](https://github.com/LeaiFish/boox-riddle-diary)
- [BooxUltimatum: how the firmware's instant ink works](https://huuunleashed.github.io/BooxUltimatum/docs.html)
- [Stack Overflow: Go 10.3 raw drawing not working](https://stackoverflow.com/questions/79488985/e-ink-onyx-boox-go-10-3-sdk-rawdrawing-not-working)
