package com.capsopasme.toolbox.data

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import com.capsopasme.toolbox.core.Ndef
import com.capsopasme.toolbox.core.NdefData
import com.capsopasme.toolbox.core.NfcContent
import com.capsopasme.toolbox.core.TagNames
import com.capsopasme.toolbox.core.Transit
import com.capsopasme.toolbox.core.TransitCard
import com.capsopasme.toolbox.core.Type2Chip
import java.io.IOException
import android.nfc.tech.Ndef as NdefTech

/** 读到的一张标签。 */
data class TagInfo(
    val uid: String,
    val type: String,
    val records: List<NfcContent>,
    /** 标签已是 NDEF 格式。 */
    val hasNdef: Boolean,
    /** 空白标签，可以格式化后写入。 */
    val formatable: Boolean,
    val capacity: Int?,
    val used: Int?,
    val writable: Boolean?,
    val techs: List<String>,
    val details: List<Pair<String, String>>,
    /** 原始内容，用来写到另一张标签上。 */
    val message: NdefMessage? = null,
    val transit: TransitCard? = null,
)

fun NdefData.toRecord() = NdefRecord(tnf.toShort(), type, ByteArray(0), payload)

private fun NdefRecord.toData() = NdefData(tnf.toInt(), type, payload)

/** 清空标签用：只含一条空记录。 */
fun emptyNdefMessage() = NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))

/** 写后读回核对。清空时有的标签读回来是“没有消息”而不是那条空记录，也算清空成功。 */
internal fun readBackMatches(written: NdefMessage, back: NdefMessage?): Boolean {
    fun blank(m: NdefMessage) = m.records.all { it.tnf == NdefRecord.TNF_EMPTY }
    if (back == null) return blank(written)
    return back.toByteArray().contentEquals(written.toByteArray()) || (blank(written) && blank(back))
}

/** 标签读写。所有方法都会阻塞，只能在读卡回调线程里调用。不读 MIFARE Classic 扇区、不试密钥、不做卡片模拟，也不向银行卡取任何数据。 */
object TagIo {
    fun read(tag: Tag): TagInfo {
        val ndef = optional { NdefTech.get(tag) }
        val message = optional { ndef?.cachedNdefMessage }
        val details = ArrayList<Pair<String, String>>()
        optional { NfcA.get(tag) }?.let { a ->
            optional {
                details += "ATQA" to TagNames.hex(a.atqa.reversedArray(), " ")
                details += "SAK" to "%02X".format(a.sak.toInt() and 0xFF)
            }
        }
        optional { NfcB.get(tag)?.applicationData }?.let { details += "应用数据" to TagNames.hex(it, " ") }
        optional { NfcF.get(tag)?.systemCode }?.let { details += "系统码" to TagNames.hex(it, " ") }
        optional { NfcV.get(tag) }?.let { v -> optional { details += "DSFID" to "%02X".format(v.dsfId.toInt() and 0xFF) } }
        optional { IsoDep.get(tag)?.historicalBytes }?.takeIf { it.isNotEmpty() }?.let { details += "历史字节" to TagNames.hex(it, " ") }
        val classic = optional { MifareClassic.get(tag) }
        classic?.let { c -> optional { details += "存储" to "${c.size} 字节 · ${c.sectorCount} 扇区" } }
        val ultralight = optional { MifareUltralight.get(tag) }

        // 下面两步要单独和标签通信，失败了只是少几行信息
        val transit = if (ndef == null) optional { transit(tag) } else null
        if (ultralight != null) optional { details.addAll(0, chip(tag)) }

        val type = transit?.name ?: TagNames.ndefType(ndef?.type) ?: when {
            classic != null -> "MIFARE Classic"
            ultralight != null -> "MIFARE Ultralight / NTAG"
            tag.techList.any { it.endsWith(".IsoDep") } -> "智能卡（ISO 14443-4）"
            tag.techList.any { it.endsWith(".NfcV") } -> "ISO 15693 标签"
            tag.techList.any { it.endsWith(".NfcF") } -> "FeliCa"
            else -> "未知类型"
        }
        return TagInfo(
            uid = TagNames.hex(tag.id ?: ByteArray(0)),
            type = type,
            records = message?.records?.flatMap { expand(it) } ?: emptyList(),
            hasNdef = ndef != null,
            formatable = ndef == null && classic == null && optional { NdefFormatable.get(tag) } != null,
            capacity = optional { ndef?.maxSize },
            used = message?.byteArrayLength,
            writable = optional { ndef?.isWritable },
            techs = tag.techList.map { TagNames.tech(it) },
            details = details,
            message = message?.takeIf { m -> m.records.any { it.tnf != NdefRecord.TNF_EMPTY } },
            transit = transit,
        )
    }

    private fun transit(tag: Tag): TransitCard? = IsoDep.get(tag)?.use { dep ->
        dep.connect()
        dep.timeout = 800
        Transit.read(dep::transceive)
    }

    private fun chip(tag: Tag): List<Pair<String, String>> = NfcA.get(tag)?.use { a ->
        a.connect()
        Type2Chip.describe(a::transceive)
    } ?: emptyList()

    /** 永久锁定为只读。成功返回 null。 */
    fun lock(tag: Tag): String? = guarded {
        val ndef = NdefTech.get(tag) ?: return@guarded "这张标签不是 NDEF 格式，无法锁定"
        if (tag.techList.any { it.endsWith(".MifareClassic") }) return@guarded "不对 MIFARE Classic 做锁定，以免改坏卡片"
        ndef.use {
            it.connect()
            when {
                !it.isWritable -> "这张标签已经是只读的"
                !it.canMakeReadOnly() -> "这张标签不支持锁定"
                it.makeReadOnly() -> null
                else -> "锁定失败，请重试"
            }
        }
    }

    /** 智能海报是记录套记录，拆开显示。 */
    private fun expand(record: NdefRecord): List<NfcContent> {
        if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_SMART_POSTER)) {
            val inner = optional { NdefMessage(record.payload) }
            if (inner != null) {
                return inner.records.map { Ndef.parse(it.toData()) }.filter { it is NfcContent.Link || it is NfcContent.Text }
            }
        }
        return listOf(Ndef.parse(record.toData()))
    }

    /** 写入并读回核对。成功返回 null，失败返回给用户看的原因。 */
    fun write(tag: Tag, message: NdefMessage): String? {
        val bytes = message.byteArrayLength
        return guarded {
            val ndef = NdefTech.get(tag)
            if (ndef != null) {
                ndef.use {
                    it.connect()
                    when {
                        !it.isWritable -> "这张标签是只读的，无法写入"
                        bytes > it.maxSize -> "内容 $bytes 字节，超过标签容量 ${it.maxSize} 字节"
                        else -> {
                            it.writeNdefMessage(message)
                            val back = it.ndefMessage
                            if (readBackMatches(message, back)) {
                                null
                            } else {
                                "写入后读回不一致，请重试"
                            }
                        }
                    }
                }
            } else if (tag.techList.any { it.endsWith(".MifareClassic") }) {
                // 格式化会改扇区密钥，门禁卡、饭卡可能因此作废，所以不做
                "这是未格式化的 MIFARE Classic（常见于门禁卡、饭卡），为避免改坏卡片，不做写入"
            } else {
                val blank = NdefFormatable.get(tag) ?: return@guarded "这张标签不支持 NDEF 写入"
                blank.use {
                    it.connect()
                    it.format(message)
                }
                null
            }
        }
    }

    private inline fun guarded(block: () -> String?): String? = try {
        block()
    } catch (e: TagLostException) {
        "标签移开得太早，请贴稳后重试"
    } catch (e: IOException) {
        "读写出错，请贴稳标签后重试"
    } catch (e: FormatException) {
        "标签拒绝了这段数据"
    } catch (e: RuntimeException) {
        "标签连接已失效，请拿开后重新靠近"
    }

    private inline fun <R> optional(block: () -> R): R? = try {
        block()
    } catch (e: Exception) {
        null
    }
}
