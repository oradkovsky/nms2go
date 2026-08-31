package com.ror.nms2go

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        // Debug build adds ".debug" suffix via applicationIdSuffix in app/build.gradle.kts:63
        assertTrue(
            "packageName should start with com.ror.nms2go but was ${appContext.packageName}",
            appContext.packageName.startsWith("com.ror.nms2go")
        )
    }
}