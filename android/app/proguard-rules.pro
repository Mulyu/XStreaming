# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in /usr/local/Cellar/android-sdk/24.3.3/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

-dontwarn dalvik.**
-dontwarn com.tencent.smtt.**

-keep class com.tencent.smtt.** {
 *;
}

-keep class com.tencent.tbs.** {
 *;
}

# GfnWebRtcModule.connect() deserializes the session JSON Gson-reflectively
# into these data classes (field names must match the JSON keys JS sends) --
# nothing else in the app does this today, so there's no pre-existing rule
# covering it.
-keep class com.xstreaming.gfn.GfnSessionInfo { *; }
-keep class com.xstreaming.gfn.GfnIceServerInfo { *; }
-keep class com.xstreaming.gfn.GfnStreamSettingsInfo { *; }

# XcloudWebRtcModule's bridge methods (setGamepadState/queuePointerInput/
# setIceCandidates) deserialize JSON Gson-reflectively into these DTOs, same
# reason as the GFN ones above.
-keep class com.xstreaming.xcloud.GamepadFrameDto { *; }
-keep class com.xstreaming.xcloud.PointerEventDto { *; }
-keep class com.xstreaming.xcloud.IceCandidateDto { *; }

# AppSettings.kt's Settings/DisplayOptions serialize Gson-reflectively to/
# from the exact JSON shape shared/lib/settings.ts's getSettings/saveSettings
# read and write (field names, via @SerializedName, must match those JSON
# keys) -- an unobfuscated field name here isn't optional the way it might
# be for an app-internal-only DTO, since the JS side reads the same stored
# blob by the same hardcoded key strings.
-keep class com.xstreaming.settings.Settings { *; }
-keep class com.xstreaming.settings.DisplayOptions { *; }

# GfnDeviceAuthClient.kt's GfnTokens serializes Gson-reflectively to the
# exact JSON shape src/entities/gfn-account/model/auth.ts's GfnTokens type
# reads back from the same "gfn.tokens" MMKV key -- same reasoning as
# Settings/DisplayOptions above.
-keep class com.xstreaming.settings.GfnTokens { *; }

# ---------------------------------------------------------------------------
# R8 shrinking (S11 build-size, see size.gradle). Added 2026-12.
#
# While React Native is still in the app this is deliberately conservative:
# shrink unused library code, but rename nothing and keep all of our own code,
# because a lot of it is reached by name at run time (Gson, JNI, RN bridge
# modules looked up by string, the JS side reading the same MMKV JSON). A
# missed rule here fails on a user's device, not at build time. Tighten at
# cutover (S12), once RN and the reflective Gson paths are gone.
# ---------------------------------------------------------------------------

# Keep names: readable stack traces without a mapping file, and nothing that
# is looked up by name can break from renaming.
-dontobfuscate

# Generic type information for Gson TypeToken, annotations for
# @SerializedName / @ReactMethod / @DoNotStrip, and line numbers for traces.
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable,Exceptions

# All of our own code, including the per-stream packages other sessions are
# adding. This makes the Gson rules above redundant for now; they stay as
# documentation for when this blanket rule is removed.
-keep class com.xstreaming.** { *; }

# libwebrtc calls back into these Java classes from native code by name
# (react-native-webrtc's own docs ask for this rule), and our copy of
# RTCFsrVideoView lives in the same package.
-keep class org.webrtc.** { *; }
-keep class com.oney.WebRTCModule.** { *; }

# SDL's Java side (HID / controller glue) is called from native code.
-keep class org.libsdl.** { *; }

# MMKV is opened through JNI by react-native-mmkv and by our KeyValueStore.
-keep class com.mrousavy.mmkv.** { *; }
-keep class com.tencent.mmkv.** { *; }

# Gson's TypeToken subclasses must keep their generic signature.
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Compile-only annotations and optional dependencies referenced by Guava,
# OkHttp and friends; they are never loaded at run time.
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
