package org.marareih.haolei.quicklookup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.PersistableBundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.testing.TestData
import org.robolectric.annotation.Config

/**
 * The clipboard reader across the Android versions whose clipboard rules differ: 10 (background reads blocked), 12 (the
 * "pasted from your clipboard" notice), 13 (sensitive-content flag, privacy preview), 14 and 15. Robolectric does not
 * emulate the focus rule itself - that is checked on a real device - but it does run this code on each API level.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29, 31, 33, 34, 35])
class ClipReaderTest {
    private lateinit var context: Context
    private lateinit var manager: ClipboardManager
    private lateinit var reader: ClipboardReader

    @Before fun setUp() {
        context = TestData.context()
        manager = context.getSystemService(ClipboardManager::class.java)
        reader = ClipboardReader(context)
        manager.clearPrimaryClip()
    }

    private fun copy(text: String, label: String = "copied", sensitive: Boolean = false) {
        val clip = ClipData.newPlainText(label, text)
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(ClipboardReader.EXTRA_IS_SENSITIVE, true) }
        manager.setPrimaryClip(clip)
    }

    @Test fun `copied text is read`() {
        copy("hello")
        assertEquals(ClipRead.Text("hello"), reader.read())
    }

    @Test fun `an empty clipboard is empty and not an error`() {
        assertEquals(ClipRead.Empty, reader.read())
        assertNull(reader.describe())
    }

    @Test fun `whitespace only text is empty`() {
        copy("  \n ")
        assertEquals(ClipRead.Empty, reader.read())
    }

    @Test fun `text a password manager marked sensitive is never read`() {
        copy("correct horse battery", sensitive = true)
        assertEquals(ClipRead.Sensitive, reader.read())
        assertTrue(reader.describe()!!.isSensitive)
    }

    @Test fun `haolei's own copy is recognised and ignored`() {
        assertTrue(ClipboardReader.copy(context, "hello — samaw"))
        assertEquals(ClipRead.OwnCopy, reader.read())
        assertTrue(reader.describe()!!.isOwn)
    }

    @Test fun `a copied link target or file is not text`() {
        manager.setPrimaryClip(ClipData.newRawUri("a file", Uri.parse("content://org.example/file/1")))
        assertEquals(ClipRead.NotText, reader.read())
    }

    @Test fun `styled text is read as its plain text`() {
        manager.setPrimaryClip(ClipData.newHtmlText("page", "hello", "<b>hello</b>"))
        assertEquals(ClipRead.Text("hello"), reader.read())
    }

    @Test fun `reading never throws even if the clipboard service does`() {
        val broken = ClipboardReader(object : android.content.ContextWrapper(context) {
            override fun getSystemService(name: String): Any? = throw SecurityException("no clipboard for you")
        })
        assertEquals(ClipRead.Unavailable, broken.read())
        assertNull(broken.describe())
    }

    @Test fun `problems map to the shared vocabulary`() {
        assertNull(ClipRead.Text("x").problem())
        assertEquals(LookupProblem.EMPTY, ClipRead.Empty.problem())
        assertEquals(LookupProblem.NOT_TEXT, ClipRead.NotText.problem())
        assertEquals(LookupProblem.SENSITIVE, ClipRead.Sensitive.problem())
        assertEquals(LookupProblem.OWN_COPY, ClipRead.OwnCopy.problem())
        assertEquals(LookupProblem.UNAVAILABLE, ClipRead.Unavailable.problem())
    }

    @Test fun `copy reports failure instead of throwing`() {
        val broken = object : android.content.ContextWrapper(context) {
            override fun getSystemService(name: String): Any? = throw SecurityException("denied")
        }
        assertFalse(ClipboardReader.copy(broken, "x"))
    }
}
