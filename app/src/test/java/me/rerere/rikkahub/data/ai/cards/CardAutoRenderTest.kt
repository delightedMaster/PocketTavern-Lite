package me.rerere.rikkahub.data.ai.cards

import org.junit.Assert.*
import org.junit.Test

class CardAutoRenderTest {
    @Test
    fun `closed HTML fences render automatically including simple fragments`() {
        assertTrue(shouldRenderCardCode("html", "<button>选择</button>", true))
        assertTrue(shouldRenderCardCode("HTML", "<html><body>ok</body></html>", true))
        assertTrue(shouldRenderCardCode(null, "<div>状态栏</div>", true))
    }

    @Test
    fun `full pages render whatever the fence language like 酒馆助手`() {
        assertTrue(shouldRenderCardCode("text", "<!DOCTYPE html>\n<html><body><div>状态栏</div></body></html>", true))
        assertTrue(shouldRenderCardCode("xml", "<head><style>p{}</style></head>\n<BODY>ok</BODY>", true))
        assertTrue(shouldRenderCardCode(null, "前端界面：\n<body><script>init()</script></body>", true))
        assertFalse(shouldRenderCardCode("text", "<body>未闭合", true))
        assertFalse(shouldRenderCardCode("text", "<html><body>ok</body></html>", false))
    }

    @Test
    fun `unfinished fences and HTML strings in other languages stay as source code`() {
        assertFalse(shouldRenderCardCode("html", "<html><script>", false))
        assertFalse(shouldRenderCardCode("python", "print('<div>hi</div>')", true))
        assertFalse(shouldRenderCardCode(null, "plain text", true))
    }

    @Test
    fun `fenced documents and mixed prose stay in Markdown for per block rendering`() {
        assertFalse(isStandaloneCardHtml("```html\n<div>ok</div>\n```"))
        assertFalse(isStandaloneCardHtml("正文\n```html\n<div>ok</div>\n```\n后文"))
        assertFalse(
            isStandaloneCardHtml(
                "<style>.think{color:pink}</style>\n<div class=\"think\">思考</div>\n<script>1</script>\n\n第一段正文。\n\n第二段正文。"
            )
        )
        assertFalse(isStandaloneCardHtml("<div>a</div>\n中间\n<table><tr><td>b</td></tr></table>"))
        assertTrue(isStandaloneCardHtml("  <!DOCTYPE html><html><body>ok</body></html>"))
        assertTrue(isStandaloneCardHtml("<div>ok</div>"))
        assertTrue(isStandaloneCardHtml("<style>.a{color:red}</style>\n<div class=\"a\">ok</div><p>note</p>"))
        assertTrue(isStandaloneCardHtml("<style>.kz{}</style><details class=\"kz\"><summary>事件</summary><div>内容</div></details>"))
    }
}
