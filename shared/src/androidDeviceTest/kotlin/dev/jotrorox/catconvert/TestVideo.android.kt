package dev.jotrorox.catconvert

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID

private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

internal actual fun testDevice(): Device = AndroidDevice(context)

internal actual fun testFolder(): String =
    File(context.cacheDir, "test-${UUID.randomUUID()}").also { check(it.mkdirs()) }.path
