package io.legado.app.help.gsyVideo

import android.graphics.Color
import master.flame.danmaku.danmaku.model.AlphaValue
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.Duration
import master.flame.danmaku.danmaku.model.IDisplayer
import master.flame.danmaku.danmaku.model.android.DanmakuFactory
import master.flame.danmaku.danmaku.model.android.Danmakus
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser
import master.flame.danmaku.danmaku.parser.android.AndroidFileSource
import master.flame.danmaku.danmaku.util.DanmakuUtils
import org.json.JSONArray
import org.json.JSONException
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import org.xml.sax.helpers.XMLReaderFactory
import java.io.IOException
import java.util.Locale

class BiliDanmukuParser : BaseDanmakuParser() {
    companion object {
        private const val TRUE_STRING = "true"
        init {
            System.setProperty("org.xml.sax.driver", "org.xmlpull.v1.sax2.Driver")
        }
    }
    private var mDispScaleX: Float = 0f
    private var mDispScaleY: Float = 0f

    public override fun parse(): Danmakus? {
        if (mDataSource != null) {
            val source = mDataSource as AndroidFileSource
            try {
                val xmlReader = XMLReaderFactory.createXMLReader()
                val contentHandler = XmlContentHandler()
                xmlReader.contentHandler = contentHandler
                xmlReader.parse(InputSource(source.data()))
                return contentHandler.result
            } catch (e: SAXException) {
                e.printStackTrace()
            } catch (e: IOException) {
                e.printStackTrace()
            } finally {
                runCatching { source.release() }
            }
        }

        return null
    }

    inner class XmlContentHandler : DefaultHandler() {
        var result: Danmakus = Danmakus()

        var item: BaseDanmaku? = null

        var completed: Boolean = false

        var index: Int = 0

        @Throws(SAXException::class)
        override fun startDocument() {
        }

        @Throws(SAXException::class)
        override fun endDocument() {
            completed = true
        }

        @Throws(SAXException::class)
        override fun startElement(
            uri: String?,
            localName: String,
            qName: String?,
            attributes: Attributes
        ) {
            val rawTagName = localName.ifEmpty { qName } ?: return
            val tagName = rawTagName.lowercase(Locale.getDefault()).trim { it <= ' ' }
            if (tagName == "d") {
                // <d p="23.826000213623,1,25,16777215,1422201084,0,057075e9,757076900">我从未见过如此厚颜无耻之猴</d>
                val pValue = attributes.getValue("p") ?: return
                val values = pValue.split(',').dropLastWhile { it.isEmpty() }
                if (values.size >= 4) {
                    val timeSec = values[0].toFloatOrNull() ?: return
                    val type = values[1].toIntOrNull() ?: return
                    val textSize = values[2].toFloatOrNull() ?: return
                    val colorLong = values[3].toLongOrNull() ?: return
                    val time = (timeSec * 1000).toLong()
                    val color = ((0x00000000ff000000L or colorLong) and 0x00000000ffffffffL).toInt()
                    val danmaku = mContext?.mDanmakuFactory?.createDanmaku(type, mContext)
                    item = danmaku
                    if (danmaku != null) {
                        danmaku.setTime(time)
                        danmaku.textSize = textSize * (mDispDensity - 0.6f)
                        danmaku.textColor = color
                        danmaku.textShadowColor =
                            if (color <= Color.BLACK) Color.WHITE else Color.BLACK
                    }
                }
            }
        }

        @Throws(SAXException::class)
        override fun endElement(uri: String?, localName: String, qName: String?) {
            val currentItem = item ?: return
            if (currentItem.text != null) {
                if (currentItem.duration != null) {
                    val tagName = localName.ifEmpty { qName }
                    if (tagName.equals("d", ignoreCase = true)) {
                        currentItem.setTimer(mTimer)
                        currentItem.flags = mContext.mGlobalFlagValues
                        val lock = result.obtainSynchronizer()
                        synchronized(lock) {
                            result.addItem(currentItem)
                        }
                    }
                }
                item = null
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            val currentItem = item ?: return
            DanmakuUtils.fillText(currentItem, decodeXmlString(String(ch, start, length)))
            currentItem.index = index++

            // initial special danmaku data
            val text = currentItem.text?.toString()?.trim { it <= ' ' } ?: return
            if (currentItem.getType() == BaseDanmaku.TYPE_SPECIAL && text.startsWith("[")
                && text.endsWith("]")
            ) {
                val textArr = try {
                    val jsonArray = JSONArray(text)
                    Array(jsonArray.length()) { i -> jsonArray.optString(i, "") }
                } catch (e: JSONException) {
                    e.printStackTrace()
                    null
                }

                if (textArr == null || textArr.size < 5 || textArr[4].isEmpty()) {
                    item = null
                    return
                }
                currentItem.text = textArr[4]
                var beginX = textArr[0].toFloatOrNull() ?: return
                var beginY = textArr[1].toFloatOrNull() ?: return
                var endX = beginX
                var endY = beginY
                val alphaArr = textArr[2].split('-').dropLastWhile { it.isEmpty() }
                val beginAlphaFloat = alphaArr.getOrNull(0)?.toFloatOrNull() ?: return
                val beginAlpha = (AlphaValue.MAX * beginAlphaFloat).toInt()
                var endAlpha = beginAlpha
                if (alphaArr.size > 1) {
                    alphaArr[1].toFloatOrNull()?.let { endAlpha = (AlphaValue.MAX * it).toInt() }
                }
                val alphaDurationSec = textArr[3].toFloatOrNull() ?: return
                val alphaDuraion = (alphaDurationSec * 1000).toLong()
                var translationDuration = alphaDuraion
                var translationStartDelay = 0L
                var rotateY = 0f
                var rotateZ = 0f
                if (textArr.size >= 7) {
                    rotateZ = textArr[5].toFloatOrNull() ?: 0f
                    rotateY = textArr[6].toFloatOrNull() ?: 0f
                }
                if (textArr.size >= 11) {
                    endX = textArr[7].toFloatOrNull() ?: endX
                    endY = textArr[8].toFloatOrNull() ?: endY
                    if (textArr[9].isNotEmpty()) {
                        translationDuration = textArr[9].toIntOrNull()?.toLong() ?: translationDuration
                    }
                    if (textArr[10].isNotEmpty()) {
                        translationStartDelay = textArr[10].toFloatOrNull()?.toLong() ?: translationStartDelay
                    }
                }
                if (isPercentageNumber(beginX)) {
                    beginX *= DanmakuFactory.BILI_PLAYER_WIDTH
                }
                if (isPercentageNumber(beginY)) {
                    beginY *= DanmakuFactory.BILI_PLAYER_HEIGHT
                }
                if (isPercentageNumber(endX)) {
                    endX *= DanmakuFactory.BILI_PLAYER_WIDTH
                }
                if (isPercentageNumber(endY)) {
                    endY *= DanmakuFactory.BILI_PLAYER_HEIGHT
                }
                currentItem.duration = Duration(alphaDuraion)
                currentItem.rotationZ = rotateZ
                currentItem.rotationY = rotateY
                mContext.mDanmakuFactory.fillTranslationData(
                    currentItem,
                    beginX,
                    beginY,
                    endX,
                    endY,
                    translationDuration,
                    translationStartDelay,
                    mDispScaleX,
                    mDispScaleY
                )
                mContext.mDanmakuFactory.fillAlphaData(currentItem, beginAlpha, endAlpha, alphaDuraion)

                if (textArr.size >= 12) {
                    if (textArr[11].isNotEmpty() && TRUE_STRING == textArr[11]) {
                        currentItem.textShadowColor = Color.TRANSPARENT
                    }
                }
                if (textArr.size >= 15 && textArr[14].length > 1) {
                    val motionPathString = textArr[14].substring(1)
                    val pointStrArray = motionPathString.split('L').dropLastWhile { it.isEmpty() }
                    if (pointStrArray.isNotEmpty()) {
                        val parsedPoints = ArrayList<FloatArray>(pointStrArray.size)
                        for (pt in pointStrArray) {
                            val coords = pt.split(',').dropLastWhile { it.isEmpty() }
                            val x = coords.getOrNull(0)?.toFloatOrNull() ?: continue
                            val y = coords.getOrNull(1)?.toFloatOrNull() ?: continue
                            parsedPoints.add(floatArrayOf(x, y))
                        }
                        if (parsedPoints.isNotEmpty()) {
                            DanmakuFactory.fillLinePathData(
                                currentItem,
                                parsedPoints.toTypedArray(),
                                mDispScaleX,
                                mDispScaleY
                            )
                        }
                    }
                }
            }
        }

        private fun decodeXmlString(title: String): String {
            var title = title
            if (title.contains("&amp;")) {
                title = title.replace("&amp;", "&")
            }
            if (title.contains("&quot;")) {
                title = title.replace("&quot;", "\"")
            }
            if (title.contains("&gt;")) {
                title = title.replace("&gt;", ">")
            }
            if (title.contains("&lt;")) {
                title = title.replace("&lt;", "<")
            }
            return title
        }


    }

    private fun isPercentageNumber(number: Float): Boolean {
        return number >= 0f && number <= 1f
    }

    override fun setDisplayer(disp: IDisplayer?): BaseDanmakuParser {
        super.setDisplayer(disp)
        mDispScaleX = mDispWidth / DanmakuFactory.BILI_PLAYER_WIDTH
        mDispScaleY = mDispHeight / DanmakuFactory.BILI_PLAYER_HEIGHT
        return this
    }
}
