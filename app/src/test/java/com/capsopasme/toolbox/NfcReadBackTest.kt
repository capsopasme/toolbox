package com.capsopasme.toolbox

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import com.capsopasme.toolbox.data.emptyNdefMessage
import com.capsopasme.toolbox.data.readBackMatches
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 写标签后的读回核对。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NfcReadBackTest {
    private val text = NdefMessage(NdefRecord.createTextRecord("zh", "你好"))

    @Test
    fun erasedTagMayReadBackAsNothing() {
        assertTrue(readBackMatches(emptyNdefMessage(), null))
        assertTrue(readBackMatches(emptyNdefMessage(), emptyNdefMessage()))
        assertFalse(readBackMatches(emptyNdefMessage(), text))
    }

    @Test
    fun writtenContentMustMatch() {
        assertTrue(readBackMatches(text, NdefMessage(text.toByteArray())))
        assertFalse(readBackMatches(text, null))
        assertFalse(readBackMatches(text, emptyNdefMessage()))
    }
}
