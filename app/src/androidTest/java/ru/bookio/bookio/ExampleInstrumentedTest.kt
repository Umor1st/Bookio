package ru.bookio.bookio

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*






@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {

        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val expectedPackage = if (BuildConfig.BUILD_TYPE == "staging") "ru.bookio.bookio.staging" else "ru.bookio.bookio"
        assertEquals(expectedPackage, appContext.packageName)
    }
}
