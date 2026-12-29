package com.tomato.clock.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.47：AI JSON 抽取 → 轻量修复 → 解析防线单测。 */
class JsonResilienceTest {

    private fun ok(raw: String): JsonResilience.Result.Ok =
        JsonResilience.parseObject(raw) as JsonResilience.Result.Ok

    @Test
    fun stripsMarkdownFenceAndSurroundingProse() {
        val raw = "好的，结果如下：\n```json\n{\"title\":\"测试\",\"steps\":[]}\n```\n请查收。"
        val r = ok(raw)
        assertEquals("测试", r.obj["title"].toString().trim('"'))
        assertFalse(r.repaired)
    }

    @Test
    fun repairsTrailingCommaSingleQuoteNewlineAndPythonLiterals() {
        val raw = "{'title': '第一行\n第二行', 'ok': True, 'missing': None, 'list': [1, 2,],}"
        val r = ok(raw)
        assertTrue("应标记为修复: ${r.repairs}", r.repaired)
        assertTrue(r.repairs.contains(JsonResilience.ErrorKind.SINGLE_QUOTE.label))
        assertTrue(r.repairs.contains(JsonResilience.ErrorKind.TRAILING_COMMA.label))
        assertTrue(r.repairs.contains(JsonResilience.ErrorKind.PYTHON_LITERAL.label))
        assertTrue(r.repairs.contains(JsonResilience.ErrorKind.UNESCAPED_NEWLINE.label))
        assertEquals("\"第一行\\n第二行\"", r.obj["title"].toString())
        assertEquals("true", r.obj["ok"].toString())
        assertEquals("null", r.obj["missing"].toString())
    }

    @Test
    fun repairsTruncatedJsonByClosingStringAndBrackets() {
        val raw = "{\"title\":\"被截断的标题\",\"steps\":[{\"title\":\"第一步\",\"narration\":\"讲到一半"
        val r = ok(raw)
        assertTrue(r.repaired)
        assertTrue(r.repairs.contains(JsonResilience.ErrorKind.TRUNCATED.label))
        assertTrue(r.obj.containsKey("title"))
    }

    @Test
    fun dropsDanglingKeyWhenTruncatedAfterColon() {
        val r = ok("{\"title\":\"ok\",\"answer\":")
        assertEquals("true", r.repaired.toString())
        assertTrue(r.obj.containsKey("title"))
    }

    @Test
    fun reportsErrorKindForGarbage() {
        val r = JsonResilience.parseObject("抱歉，我无法输出 JSON。")
        assertTrue(r is JsonResilience.Result.Failed)
        assertEquals(JsonResilience.ErrorKind.NOT_JSON, (r as JsonResilience.Result.Failed).kind)
        val empty = JsonResilience.parseObject("   ")
        assertEquals(JsonResilience.ErrorKind.EMPTY, (empty as JsonResilience.Result.Failed).kind)
    }

    @Test
    fun acceptsBracesInsideProseAndArrayFallback() {
        val r = ok("结果：{\"a\":{\"b\":1}} 完毕")
        assertEquals("{\"b\":1}", r.obj["a"].toString())
        val arr = ok("[{\"a\":1},{\"a\":2}]")
        assertTrue(arr.obj.containsKey("value"))
    }
}
