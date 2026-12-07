package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlTextTest {
    @Test fun plainTextPassesThrough() {
        assertEquals("Just text.", HtmlText.plain("  Just   text. "))
    }

    @Test fun breaksAndParagraphsBecomeLines() {
        assertEquals("a\nb\n\nc", HtmlText.plain("a<br>b<br/><br />c"))
        assertEquals("one\ntwo", HtmlText.plain("<p>one</p><p>two</p>"))
    }

    @Test fun listsBecomeDashedLines() {
        assertEquals("- a\n- b", HtmlText.plain("<ul><li>a</li><li>b</li></ul>"))
    }

    @Test fun entitiesAreDecoded() {
        assertEquals("Tom & Jerry <3 \"fun\" ' é 😀", HtmlText.plain("Tom &amp; Jerry &lt;3 &quot;fun&quot; &apos; &#233; &#x1F600;"))
    }

    @Test fun mediaAndScriptsAreDroppedWithTheirContent() {
        assertEquals("before after", HtmlText.plain("before <video autoplay><source src=\"a.webm\"></video> after"))
        assertEquals("x", HtmlText.plain("<script>alert(1)</script>x<style>p{}</style>"))
    }

    @Test fun blankIsNull() {
        assertNull(HtmlText.plain(null))
        assertNull(HtmlText.plain("   "))
        assertNull(HtmlText.plain("<br><br>"))
    }

    @Test fun aLessThanSignInPlainTextIsNotATag() {
        assertEquals("Press < to go back and > to confirm", HtmlText.plain("Press < to go back and > to confirm"))
        assertEquals("a<b and c>d", HtmlText.plain("a&lt;b and c&gt;d"))
        assertEquals("1 < 2", HtmlText.plain("<p>1 &lt; 2</p>"))
    }

    @Test fun anEscapedEntityIsNotDecodedTwice() {
        assertEquals("&#39; and &lt;", HtmlText.plain("&amp;#39; and &amp;lt;"))
    }

    @Test fun anUnknownNamedEntityIsLeftAsWritten() {
        assertEquals("&zzz; 2025", HtmlText.plain("&zzz; 2025"))
    }

    @Test fun anUnknownNumericEntityIsLeftAsWritten() {
        assertEquals("&#99999999999;", HtmlText.plain("&#99999999999;"))
    }
}
