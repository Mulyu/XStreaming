package com.xstreaming.e2e

import android.app.Application

/**
 * Replaces MainApplication under Robolectric (resources/robolectric.properties):
 * the real one opens MMKV through JNI and installs the on-disk image cache,
 * neither of which belongs in the JVM tier. [E2eRule] routes storage to memory.
 */
class TestApplication : Application()
