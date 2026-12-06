package com.xstreaming.e2e

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the e2e tier's "nothing reaches the real network" promise from
 * silently shrinking: every file that builds an OkHttpClient must install
 * HttpStubHook, and the few places that talk to the network some other way
 * are listed here on purpose, so a new one is noticed in review.
 */
class HttpStubCoverageTest {
    private val sources: List<File> by lazy {
        // Gradle runs unit tests in the module directory (android/app).
        val root = File("src/main/java")
        assertTrue("run from the app module: ${File(".").absoluteFile}", root.isDirectory)
        root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.toList()
    }

    @Test
    fun everyOkHttpClientBuilderInstallsTheStubHook() {
        val missing = sources
            .filter { f ->
                val text = f.readText()
                (text.contains("OkHttpClient.Builder()") || text.contains("OkHttpClient()")) &&
                    !text.contains("HttpStubHook")
            }
            .map { it.name }
        assertTrue(
            "These files build an OkHttpClient without HttpStubHook.interceptor, so e2e tests could reach the real network: $missing",
            missing.isEmpty(),
        )
    }

    @Test
    fun theOnlyNonOkHttpNetworkAccessIsTheKnownOne() {
        val raw = sources
            .filter { f ->
                val text = f.readText()
                text.contains("HttpURLConnection") || text.contains(".openConnection(") || text.contains(".openStream(")
            }
            .map { it.name }
            .sorted()
        // The home-screen widget fetches icons itself; the e2e tier does not render it.
        assertEquals(listOf("RecentTitlesWidget.java"), raw)
    }
}
