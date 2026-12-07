package com.xstreaming.platform

import com.xstreaming.platform.update.UpdateRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateReleaseTest {
    private fun release(name: String, assets: List<String>, tag: String = "latest") =
        """{"tag_name":"$tag","name":"$name","html_url":"https://example.test/r",""" +
            """"body":"## What's new\r\n- one\r\n- two [link](https://x)\r\n---\r\nend",""" +
            """"assets":[${assets.joinToString(",") { """{"name":"$it","browser_download_url":"https://dl/$it"}""" }}]}"""

    private fun assets(vararg names: String) = names.map { UpdateRelease.Asset(it, it) }

    @Test fun offersNewerBuildWithUniversalApk() {
        val info = UpdateRelease.parse("[" + release("Latest APK (build 120)", listOf("xstreaming-latest.apk")) + "]", 100, listOf("arm64-v8a"))!!
        assertEquals(120, info.remoteBuild)
        assertEquals("xstreaming-latest.apk", info.apkName)
        assertEquals("https://dl/xstreaming-latest.apk", info.apkUrl)
        assertEquals("What's new\n• one\n• two link\nend", info.notes)
    }

    @Test fun nothingWhenNotNewerOrUnreadable() {
        assertNull(UpdateRelease.parse("[" + release("Latest APK (build 100)", listOf("a.apk")) + "]", 100, emptyList()))
        assertNull(UpdateRelease.parse("[" + release("no number", listOf("a.apk")) + "]", 0, emptyList()))
        assertNull(UpdateRelease.parse("[" + release("Latest APK (build 5)", listOf("notes.txt")) + "]", 0, emptyList()))
        assertNull(UpdateRelease.parse("not json", 0, emptyList()))
        assertNull(UpdateRelease.parse("[]", 0, emptyList()))
    }

    @Test fun evaluateKeepsNothingNewerApartFromCouldNotTell() {
        val newer = UpdateRelease.evaluate("[" + release("Latest APK (build 120)", listOf("a.apk")) + "]", 100, emptyList())
        assertEquals(120, (newer as UpdateRelease.Result.Newer).info.remoteBuild)
        assertEquals(UpdateRelease.Result.UpToDate, UpdateRelease.evaluate("[" + release("Latest APK (build 100)", listOf("a.apk")) + "]", 100, emptyList()))
        assertEquals(UpdateRelease.Result.UpToDate, UpdateRelease.evaluate("[]", 100, emptyList()))
        // A newer build whose APK isn't uploaded (or isn't for this ABI) is "can't tell", never "up to date".
        assertEquals(UpdateRelease.Result.Unreadable, UpdateRelease.evaluate("[" + release("Latest APK (build 120)", listOf("notes.txt")) + "]", 100, emptyList()))
        assertEquals(UpdateRelease.Result.Unreadable, UpdateRelease.evaluate("[" + release("Latest APK (build 120)", listOf("xs-x86.apk")) + "]", 100, listOf("arm64-v8a")))
        assertEquals(UpdateRelease.Result.Unreadable, UpdateRelease.evaluate("[" + release("no number", listOf("a.apk")) + "]", 0, emptyList()))
        assertEquals(UpdateRelease.Result.Unreadable, UpdateRelease.evaluate("not json", 0, emptyList()))
        assertEquals(UpdateRelease.Result.Unreadable, UpdateRelease.evaluate("{}", 0, emptyList()))
    }

    @Test fun prefersTheRollingLatestRelease() {
        val json = "[" + release("Other (build 999)", listOf("o.apk"), tag = "v1") + "," +
            release("Latest APK (build 5)", listOf("l.apk")) + "]"
        assertEquals(5, UpdateRelease.parse(json, 0, emptyList())!!.remoteBuild)
    }

    @Test fun picksTheApkForThisDevicesAbi() {
        val all = assets("xs-arm64-v8a.apk", "xs-armeabi-v7a.apk", "xs-x86_64.apk", "xs-x86.apk", "xs-universal-release.apk", "notes.txt")
        assertEquals("xs-arm64-v8a.apk", UpdateRelease.pickApk(all, listOf("arm64-v8a", "armeabi-v7a"))!!.name)
        assertEquals("xs-x86.apk", UpdateRelease.pickApk(all, listOf("x86"))!!.name)
        assertEquals("xs-x86_64.apk", UpdateRelease.pickApk(all, listOf("x86_64", "x86"))!!.name)
        assertEquals("xs-universal-release.apk", UpdateRelease.pickApk(all, listOf("mips"))!!.name)
        assertNull(UpdateRelease.pickApk(all.filter { UpdateRelease.abiOf(it.name) != null }, listOf("mips")))
    }

    @Test fun universalPrefersProdLikeTheRnUpdater() {
        assertEquals("xs-prod.apk", UpdateRelease.pickApk(assets("xs-dev.apk", "xs-prod.apk"), listOf("arm64-v8a"))!!.name)
    }

    @Test fun abiFromFileName() {
        assertNull(UpdateRelease.abiOf("xstreaming-latest.apk"))
        assertEquals("x86_64", UpdateRelease.abiOf("app_x86_64-prod.apk"))
        assertEquals("x86", UpdateRelease.abiOf("app-x86-prod.apk"))
        assertEquals("arm64-v8a", UpdateRelease.abiOf("APP-ARM64-V8A.apk"))
        assertEquals("armeabi-v7a", UpdateRelease.abiOf("xstreaming-latest.armeabi-v7a.apk"))
        assertEquals("x86", UpdateRelease.abiOf("xstreaming-latest.x86.apk"))
    }
}
