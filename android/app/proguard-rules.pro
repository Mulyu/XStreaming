# R8 rules for release builds (switched on in size.gradle; kill switch
# -Pxstreaming.minify=false).
#
# Deliberately conservative: shrink unused library code, but rename nothing
# and keep all of our own code, because some of it is reached by name at run
# time (Gson reflection over the MMKV JSON blobs, JNI). A missed rule fails on
# a user's device, not at build time.

-dontwarn dalvik.**

# Keep names: readable stack traces without a mapping file, and nothing that
# is looked up by name can break from renaming.
-dontobfuscate

# Generic type information for Gson TypeToken, annotations for
# @SerializedName, and line numbers for traces.
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable,Exceptions

# All of our own code. This covers the Gson-serialized classes (Settings,
# DisplayOptions, GfnTokens, the GFN session DTOs, ...), whose field names
# must match JSON already stored on users' devices.
-keep class com.xstreaming.** { *; }

# libwebrtc calls back into its Java classes from native code by name.
-keep class org.webrtc.** { *; }

# libwebrtc 155 (org.jitsi:webrtc) moved its JNI glue into org.jni_zero, which the
# native library looks up by name at PeerConnectionFactory.initialize. Without this
# rule R8 removes it and the process aborts ("JNI DETECTED ERROR: java_class == null
# in call to GetStaticMethodID").
-keep class org.jni_zero.** { *; }

# J.N holds the generated native-method stubs (the .so exports Java_J_N_*).
-keep class J.** { *; }

# MMKV's Java side is called from its native library.
-keep class com.tencent.mmkv.** { *; }

# Gson's TypeToken subclasses must keep their generic signature.
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Compile-only annotations and optional dependencies referenced by OkHttp and
# friends; they are never loaded at run time.
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# libwebrtc ships the AV1 (dav1d) JNI wrapper without its generated Natives interface.
-dontwarn org.webrtc.Dav1dDecoder$Natives
# The generated *Jni helper classes of jni_zero are not shipped in the AAR; the native
# library never loads them through Java.
-dontwarn org.jni_zero.**
