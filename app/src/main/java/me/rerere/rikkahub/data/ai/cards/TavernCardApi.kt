package me.rerere.rikkahub.data.ai.cards

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI

/**
 * Sandbox-side contract for HTML front-end cards.
 *
 * Supported 酒馆助手 (JS-Slash-Runner) calls, injected by [TAVERN_CARD_SHIM]:
 * - `getChatMessages(range)` — stored message text. `range` may be omitted,
 *   `"all"`, a number (`-1` is the last message, `0` is the first), `"start-end"`,
 *   or `{start, end}`. Each item is `{message_id, role, message}`; `message_id` is the
 *   floor index, as in 酒馆助手, so it round-trips with the two calls below.
 * - `getCurrentMessageId()` — floor index of the message this card belongs to;
 *   `getLastMessageId()` — floor index of the newest message.
 * - `getVariables({type})` — `chat` (default), `global`, or `message` (this card's message).
 * - `setVariables(vars, {type})`, `replaceVariables`, and `insertOrAssignVariables`
 *   merge keys. They do not wipe the rest of the table.
 * - `triggerSlash(command)` — the same basic slash commands as quick replies.
 * - `Mvu.getMvuData({type})` and `Mvu.replaceMvuData(data, {type})` — `chat` or `message`.
 *   The JSON is stored as the variable `mvu.stat_data`.
 * - `#send_textarea` / `#send_but`: SillyTavern cards write to the host composer through
 *   `window.parent.document.querySelector('#send_textarea')`. The card is the top-level page
 *   here, so the shim adds a hidden textarea whose `value` reads and writes the app's
 *   composer, and a hidden `#send_but` whose click sends it.
 *
 * Chat, global, and the latest message's variables are rendered in the dynamic
 * tail. They are not written into the system prompt or the character card.
 * Anything else (generateRaw, eventEmit, SillyTavern.getContext, iframe messaging)
 * is absent on purpose.
 */
const val TAVERN_CARD_SHIM = """
(function () {
  function call(op, payload) {
    if (!window.PocketTavern || !window.PocketTavern.handle) return null;
    var raw = window.PocketTavern.handle(JSON.stringify({ op: op, payload: payload || {} }));
    var parsed = {};
    try { parsed = JSON.parse(raw || '{}'); } catch (e) { parsed = { error: String(e) }; }
    if (parsed.error) throw new Error(parsed.error);
    return parsed.result;
  }
  window.getChatMessages = function (range) { return call('getChatMessages', { range: range === undefined ? null : range }); };
  window.getVariables = function (options) { return call('getVariables', options || { type: 'chat' }); };
  window.setVariables = function (vars, options) { return call('setVariables', { variables: vars || {}, type: (options && options.type) || 'chat' }); };
  window.replaceVariables = window.setVariables;
  window.insertOrAssignVariables = window.setVariables;
  window.triggerSlash = function (command) { return call('triggerSlash', { command: String(command || '') }); };
  window.getCurrentMessageId = function () { return call('getCurrentMessageId'); };
  window.getLastMessageId = function () { return call('getLastMessageId'); };
  window.Mvu = {
    getMvuData: function (options) { return call('mvuGet', options || { type: 'chat' }); },
    replaceMvuData: function (data, options) { return call('mvuReplace', { data: data, type: (options && options.type) || 'message' }); }
  };
  window.SillyTavern = {
    getContext: function () {
      var ctx = call('getContext') || {};
      ctx.getCurrentChatId = function () { return ctx.chatId; };
      return ctx;
    }
  };
  function installComposer() {
    if (document.getElementById('send_textarea')) return;
    var root = document.body || document.documentElement;
    if (!root) return;
    var area = document.createElement('textarea');
    area.id = 'send_textarea';
    area.setAttribute('aria-hidden', 'true');
    area.style.display = 'none';
    var native = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value');
    Object.defineProperty(area, 'value', {
      configurable: true,
      get: function () {
        try { var v = call('getInput'); return v == null ? '' : String(v); }
        catch (e) { return native.get.call(area); }
      },
      set: function (v) {
        var text = v == null ? '' : String(v);
        native.set.call(area, text);
        try { call('setInput', { text: text }); } catch (e) {}
      }
    });
    var send = document.createElement('div');
    send.id = 'send_but';
    send.setAttribute('aria-hidden', 'true');
    send.style.display = 'none';
    send.addEventListener('click', function () { try { call('sendInput'); } catch (e) {} });
    root.appendChild(area);
    root.appendChild(send);
  }
  installComposer();
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', installComposer, {once:true});
  function contentHeight() {
    var body = document.body;
    var root = document.documentElement;
    var viewport = window.innerHeight || 0;
    var bottom = 0;
    if (body) {
      var kids = body.children;
      for (var i = 0; i < kids.length; i++) {
        var el = kids[i];
        if (!el || el.id === 'send_textarea' || el.id === 'send_but') continue;
        var edge = el.offsetTop + el.offsetHeight;
        if (edge > bottom) bottom = edge;
      }
    }
    var scroll = Math.max(body ? body.scrollHeight : 0, root ? root.scrollHeight : 0);
    if (scroll > viewport + 2 && scroll > bottom) bottom = scroll;
    return Math.ceil(bottom);
  }
  function scrollableRects() {
    var out = [];
    if (!document.body) return out;
    var all = document.body.getElementsByTagName('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      var style = window.getComputedStyle(el);
      var oy = style.overflowY;
      var ox = style.overflowX;
      var bits = 0;
      if ((oy === 'auto' || oy === 'scroll' || oy === 'overlay') && el.scrollHeight > el.clientHeight + 1) bits |= 1;
      if ((ox === 'auto' || ox === 'scroll' || ox === 'overlay') && el.scrollWidth > el.clientWidth + 1) bits |= 2;
      if (bits) {
        var rect = el.getBoundingClientRect();
        out.push(Math.round(rect.left), Math.round(rect.top), Math.round(rect.right), Math.round(rect.bottom), bits);
      }
    }
    return out;
  }
  function report() {
    if (!window.PocketTavern) return;
    if (window.PocketTavern.reportHeight) window.PocketTavern.reportHeight(contentHeight());
    if (window.PocketTavern.reportScrollables) window.PocketTavern.reportScrollables(scrollableRects().join(','));
  }
  function observeBody() {
    if (!document.body) return;
    if (window.ResizeObserver) new ResizeObserver(report).observe(document.body);
    if (window.MutationObserver) {
      new MutationObserver(report).observe(document.body, { subtree: true, childList: true, attributes: true, characterData: true });
    }
    report();
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', observeBody, {once:true});
  else observeBody();
  window.addEventListener('load', report);
})();
"""

private val CARD_TAG = Regex(
    """<(?:html|body|div|style|script|iframe|table|section|canvas)\b""",
    RegexOption.IGNORE_CASE,
)

const val MVU_VARIABLE = "mvu.stat_data"

fun looksLikeCardHtml(text: String): Boolean = CARD_TAG.containsMatchIn(text)

/**
 * Only standalone raw HTML bypasses Markdown. Fenced blocks are handled by the Markdown parser,
 * and messages that mix leading/embedded HTML cards with Markdown prose stay on [splitCardSegments]
 * so prose keeps paragraph breaks and Markdown formatting after streaming completes.
 */
fun isStandaloneCardHtml(text: String): Boolean {
    val trimmed = text.trimStart()
    val startsWithCardTag = CARD_TAG.find(trimmed)?.range?.first == 0 ||
        trimmed.startsWith("<!doctype html", ignoreCase = true)
    if (!startsWithCardTag) return false
    val segments = splitCardSegments(text)
    return segments.isNotEmpty() && segments.all { it is CardSegment.Html }
}

fun shouldRenderCardCode(language: String?, code: String, closed: Boolean): Boolean {
    if (!closed || code.isBlank()) return false
    // Same rule as 酒馆助手: presets often fence a full page as ```text or ```xml.
    if (containsFullHtmlPage(code)) return true
    val lang = language.orEmpty().trim().lowercase()
    return when (lang) {
        "html", "htm" -> code.contains('<')
        "" -> isStandaloneCardHtml(code)
        else -> false
    }
}

private fun containsFullHtmlPage(code: String): Boolean =
    (code.contains("<body", ignoreCase = true) && code.contains("</body>", ignoreCase = true)) ||
        (code.contains("<html", ignoreCase = true) && code.contains("</html>", ignoreCase = true))

private const val HTML_CARD_MIN_CSS_PX = 32

/** One vertical piece of a card. The chat list scrolls from piece to piece; the piece itself does not. */
data class HtmlCardSlice(val offsetCssPx: Int, val heightCssPx: Int)

/**
 * Largest device-pixel height of one painted slice.
 *
 * [android.graphics.Canvas.getMaximumBitmapHeight] and `GL_MAX_TEXTURE_SIZE` are different numbers.
 * On an API 34 emulator they were 32766 and 8192. A slice has to stay under both, or the GPU
 * layer for that slice is blank. Zero for both means the limits are unknown: do not invent one.
 */
fun htmlCardDeviceSliceLimit(maxBitmapPx: Int, glMaxTexturePx: Int): Int {
    val caps = intArrayOf(maxBitmapPx, glMaxTexturePx).filter { it > 1 }
    if (caps.isEmpty()) return Int.MAX_VALUE
    return (caps.min() - 1).coerceAtLeast(1)
}

/** CSS-pixel height of one slice. A bad density means "do not split". */
fun htmlCardMaxSliceCssPx(maxBitmapPx: Int, glMaxTexturePx: Int, density: Float): Int {
    val device = htmlCardDeviceSliceLimit(maxBitmapPx, glMaxTexturePx)
    if (device == Int.MAX_VALUE || !density.isFinite() || density <= 0f) return Int.MAX_VALUE
    return (device / density).toInt().coerceAtLeast(1)
}

/**
 * Ignore a height report that only echoes the viewport. Resizing the WebView to `scrollHeight`
 * on a `min-height: 100vh` page grew by one CSS pixel per report on the API 34 emulator.
 */
fun shouldApplyCardHeight(appliedCssPx: Int, reportedCssPx: Int): Boolean {
    if (reportedCssPx <= 0) return false
    return reportedCssPx > appliedCssPx + 2 || reportedCssPx + 8 < appliedCssPx
}

/** CSS pixel boxes (`left, top, right, bottom` repeating) reported by the card document. */
fun parseScrollableRects(csv: String): IntArray {
    if (csv.isBlank()) return IntArray(0)
    return csv.split(',').mapNotNull { it.trim().toIntOrNull() }.toIntArray()
}

const val CARD_SCROLL_VERTICAL = 1
const val CARD_SCROLL_HORIZONTAL = 2

/**
 * CSS boxes reported by the card, five numbers each: left, top, right, bottom, axis bits.
 * [CARD_SCROLL_VERTICAL] and [CARD_SCROLL_HORIZONTAL] can both be set.
 */
fun scrollAxesAt(deviceX: Float, deviceY: Float, packed: IntArray, scale: Float): Int {
    if (scale <= 0f || packed.size < 5) return 0
    val x = deviceX / scale
    val y = deviceY / scale
    var index = 0
    var axes = 0
    while (index + 4 < packed.size) {
        val left = packed[index]
        val top = packed[index + 1]
        val right = packed[index + 2]
        val bottom = packed[index + 3]
        val flags = packed[index + 4]
        if (x >= left && x < right && y >= top && y < bottom) axes = axes or flags
        index += 5
    }
    return axes
}

/**
 * Splits [contentCssPx] into contiguous pieces no taller than [maxSliceCssPx].
 * Heights add up to the whole document, so nothing is left for an inner scrollbar.
 */
fun htmlCardSlices(contentCssPx: Int, maxSliceCssPx: Int): List<HtmlCardSlice> {
    val content = contentCssPx.coerceAtLeast(HTML_CARD_MIN_CSS_PX)
    if (maxSliceCssPx <= 0 || content <= maxSliceCssPx) {
        return listOf(HtmlCardSlice(offsetCssPx = 0, heightCssPx = content))
    }
    val slices = mutableListOf<HtmlCardSlice>()
    var offset = 0
    while (offset < content) {
        val height = minOf(maxSliceCssPx, content - offset)
        slices += HtmlCardSlice(offsetCssPx = offset, heightCssPx = height)
        offset += height
    }
    return slices
}

/**
 * Full document with the shim in the head. The card cannot see app storage or keys.
 *
 * [textColor] is the theme default for text that the card does not color itself (`#RRGGBB`).
 * It is inserted before the card's own styles, so an explicit regex / HTML color still wins.
 * [dark] sets `color-scheme`, which makes `prefers-color-scheme` follow the app theme.
 */
fun cardDocument(source: String, textColor: String = "", dark: Boolean = false): String {
    val shim = "<script>$TAVERN_CARD_SHIM</script>"
    val themeStyle = cardThemeStyle(textColor, dark)
    val headInjection = "$themeStyle$shim"
    val trimmed = source.trim()
    val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    val html = Regex("<html[^>]*>", RegexOption.IGNORE_CASE)
    val htmlMatch = html.find(trimmed)
    if (htmlMatch != null) {
        val headMatch = head.find(trimmed)
        return if (headMatch != null) {
            trimmed.replaceRange(headMatch.range, headMatch.value + headInjection)
        } else {
            trimmed.replaceRange(htmlMatch.range, htmlMatch.value + "<head>$headInjection</head>")
        }
    }
    return """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">$headInjection</head><body>$trimmed</body></html>"""
}

private fun cardThemeStyle(textColor: String, dark: Boolean): String {
    val scheme = if (dark) "dark" else "light"
    val color = textColor.trim().takeIf { it.startsWith("#") && it.length in 4..9 }?.let { "color:$it;" }.orEmpty()
    return """<style id="pockettavern-theme">html{color-scheme:$scheme;}html,body{margin:0;padding:0;background:transparent;$color}</style>"""
}

/**
 * Hosts allowed out of the box: script/style CDNs, web fonts and the image hosts cards link most.
 * A host also covers its subdomains, so `jsdelivr.net` includes cdn/fastly/testingcf.
 */
val DEFAULT_HTML_CARD_ALLOWLIST = listOf(
    "jsdelivr.net",
    "unpkg.com",
    "cdnjs.cloudflare.com",
    "code.jquery.com",
    "cdn.tailwindcss.com",
    "fonts.googleapis.com",
    "fonts.gstatic.com",
    "fonts.loli.net",
    "gstatic.loli.net",
    "files.catbox.moe",
    "i.imgur.com",
)

/** data/about are local. http(s) only when the host is on the allowlist. file and javascript are blocked. */
fun cardRequestAllowed(url: String, allowlist: List<String>): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme == "javascript" || scheme == "file" || scheme == "content") return false
    if (scheme == "data" || scheme == "about") return true
    if (scheme != "https" && scheme != "http") return false
    val host = uri.host?.lowercase() ?: return false
    return allowlist.any { pattern ->
        val allowed = pattern.trim().lowercase()
        allowed.isNotEmpty() && (host == allowed || host.endsWith(".$allowed"))
    }
}

data class CardMessage(
    val id: String,
    val role: String,
    val text: String,
)

data class CardWorld(
    val messages: List<CardMessage>,
    val chatVariables: Map<String, String> = emptyMap(),
    val globalVariables: Map<String, String> = emptyMap(),
    val messageVariables: Map<String, Map<String, String>> = emptyMap(),
    val currentMessageId: String,
    /** Current composer text, read by the card's `#send_textarea`. */
    val input: String = "",
    /** Chat/character identifiers exposed via `SillyTavern.getContext()`. */
    val chatId: String = "",
    val characterId: String = "",
    val groupId: String = "",
)

data class CardEffect(
    val responseJson: String,
    val chatVariables: Map<String, String>? = null,
    val globalVariables: Map<String, String>? = null,
    val messageVariables: Map<String, Map<String, String>>? = null,
    val slash: String? = null,
    /** New composer text written by the card's `#send_textarea`. */
    val fillInput: String? = null,
    /** The card clicked `#send_but`: send the composer. */
    val sendInput: Boolean = false,
)

fun handleCardRequest(world: CardWorld, requestJson: String): CardEffect {
    val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(requestJson).jsonObject }.getOrNull()
        ?: return CardEffect(errorJson("bad request"))
    val op = root["op"]?.jsonPrimitive?.contentOrNull ?: return CardEffect(errorJson("missing op"))
    val payload = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
    return when (op) {
        "getChatMessages" -> CardEffect(okJson(messagesJson(world.messages, selectMessages(world.messages, payload["range"]))))
        "getCurrentMessageId" -> CardEffect(
            okJson(world.messages.indexOfFirst { it.id == world.currentMessageId }.takeIf { it >= 0 }
                ?.let(::JsonPrimitive) ?: JsonNull),
        )
        "getLastMessageId" -> CardEffect(okJson(JsonPrimitive(world.messages.lastIndex)))
        "getContext" -> CardEffect(
            okJson(
                buildJsonObject {
                    put("chatId", world.chatId)
                    put("characterId", world.characterId)
                    put("groupId", world.groupId)
                    put("onlineStatus", "connected")
                }
            )
        )
        "getVariables" -> CardEffect(okJson(variablesJson(variablesOf(world, scopeOf(payload)))))
        "setVariables", "replaceVariables" -> assignVariables(world, payload)
        "triggerSlash" -> CardEffect(
            responseJson = okJson(JsonPrimitive(true)),
            slash = payload["command"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        "getInput" -> CardEffect(okJson(JsonPrimitive(world.input)))
        "setInput" -> CardEffect(
            responseJson = okJson(JsonPrimitive(true)),
            fillInput = payload["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        "sendInput" -> CardEffect(responseJson = okJson(JsonPrimitive(true)), sendInput = true)
        "mvuGet" -> {
            val raw = variablesOf(world, mvuScope(payload))[MVU_VARIABLE]
            val parsed = raw?.let { runCatching { kotlinx.serialization.json.Json.parseToJsonElement(it) }.getOrNull() }
                ?: JsonObject(emptyMap())
            CardEffect(okJson(parsed))
        }
        "mvuReplace" -> {
            val data = payload["data"] ?: JsonObject(emptyMap())
            assignFlat(world, mvuScope(payload), mapOf(MVU_VARIABLE to data.toString()))
        }
        else -> CardEffect(errorJson("unsupported: $op"))
    }
}

private fun assignVariables(world: CardWorld, payload: JsonObject): CardEffect {
    val incoming = payload["variables"] as? JsonObject ?: JsonObject(emptyMap())
    val flat = incoming.mapNotNull { (key, value) ->
        val text = when (value) {
            is JsonNull -> return@mapNotNull null
            is JsonPrimitive -> value.contentOrNull ?: value.toString()
            else -> value.toString()
        }
        key to text
    }.toMap()
    return assignFlat(world, scopeOf(payload), flat)
}

private fun assignFlat(world: CardWorld, scope: String, updates: Map<String, String>): CardEffect {
    val merged = variablesOf(world, scope) + updates
    val response = okJson(variablesJson(merged))
    return when (scope) {
        "global" -> CardEffect(response, globalVariables = merged)
        "message" -> {
            val all = world.messageVariables.toMutableMap()
            all[world.currentMessageId] = merged
            CardEffect(response, messageVariables = all)
        }
        else -> CardEffect(response, chatVariables = merged)
    }
}

private fun variablesOf(world: CardWorld, scope: String): Map<String, String> = when (scope) {
    "global" -> world.globalVariables
    "message" -> world.messageVariables[world.currentMessageId].orEmpty()
    else -> world.chatVariables
}

private fun scopeOf(payload: JsonObject): String =
    payload["type"]?.jsonPrimitive?.contentOrNull ?: "chat"

private fun mvuScope(payload: JsonObject): String {
    val type = payload["type"]?.jsonPrimitive?.contentOrNull ?: "chat"
    return if (type == "message") "message" else "chat"
}

fun selectMessages(messages: List<CardMessage>, range: JsonElement?): List<CardMessage> {
    if (range == null || range is JsonNull) return messages
    if (range is JsonPrimitive && range.isString) {
        val text = range.content
        if (text.isBlank() || text == "all") return messages
        val parts = text.split('-', limit = 2)
        if (parts.size == 2 && parts[0].toIntOrNull() != null && parts[1].toIntOrNull() != null) {
            return slice(messages, parts[0].toInt(), parts[1].toInt())
        }
    }
    if (range is JsonPrimitive) {
        val index = range.intOrNull ?: return messages
        return if (index < 0) {
            messages.takeLast((-index).coerceAtMost(messages.size))
        } else {
            listOfNotNull(messages.getOrNull(index))
        }
    }
    if (range is JsonObject) {
        val start = range["start"]?.jsonPrimitive?.intOrNull ?: 0
        val end = range["end"]?.jsonPrimitive?.intOrNull ?: messages.lastIndex
        return slice(messages, start, end)
    }
    return messages
}

private fun slice(messages: List<CardMessage>, start: Int, end: Int): List<CardMessage> {
    if (messages.isEmpty() || start > messages.lastIndex || end < 0 || end < start) return emptyList()
    val from = start.coerceIn(0, messages.lastIndex)
    val to = (end + 1).coerceIn(from, messages.size)
    return messages.subList(from, to)
}

private fun messagesJson(all: List<CardMessage>, messages: List<CardMessage>): JsonArray = buildJsonArray {
    messages.forEach { message ->
        add(buildJsonObject {
            // 酒馆助手的 message_id 是楼层号（从 0 开始），卡片会拿 getCurrentMessageId() 的结果去查
            put("message_id", all.indexOf(message))
            put("role", message.role)
            put("message", message.text)
        })
    }
}

private fun variablesJson(variables: Map<String, String>): JsonObject = buildJsonObject {
    variables.toSortedMap().forEach { (key, value) -> put(key, value) }
}

private fun okJson(result: JsonElement): String = buildJsonObject { put("result", result) }.toString()

private fun errorJson(message: String): String = buildJsonObject { put("error", message) }.toString()
