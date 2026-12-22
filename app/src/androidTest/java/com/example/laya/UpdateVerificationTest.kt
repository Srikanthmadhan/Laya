package com.example.laya

import androidx.test.platform.app.InstrumentationRegistry
import com.example.laya.update.AvailableUpdate
import com.example.laya.update.UpdateRepository
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVerificationTest {
    @Test fun corruptedAndSameVersionApksRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = UpdateRepository(context)
        val version = installedAppVersion(context)
        val installed = File(context.applicationInfo.sourceDir)
        val digest = MessageDigest.getInstance("SHA-256")
        installed.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
        val update = AvailableUpdate(version.name, version.code, filename = installed.name,
            url = "https://github.com/Srikanthmadhan/Laya/releases/download/test/test.apk", size = installed.length(), sha256 = sha)
        assertTrue(runCatching { repository.verify(installed, update.copy(sha256 = "0".repeat(64))) }.exceptionOrNull()?.message?.contains("SHA-256") == true)
        assertTrue(runCatching { repository.verify(installed, update) }.exceptionOrNull()?.message?.contains("version") == true)
    }
}
