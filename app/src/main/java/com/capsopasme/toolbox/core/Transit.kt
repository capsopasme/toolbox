package com.capsopasme.toolbox.core

/** 公交卡里的一笔交易。金额单位是分，充值为正、消费为负。 */
data class TransitTrip(val cents: Int, val time: String)

/** 从公交卡里读到的公开信息。 */
data class TransitCard(
    val name: String,
    val cents: Int,
    val tail: String?,
    val validUntil: String?,
    val trips: List<TransitTrip>,
)

/**
 * 交通联合 / 城市一卡通的余额与交易记录。
 * 只发“选择应用、读余额、读文件”这几条免密的只读指令，不验证密钥，也不写卡。
 * 收发由 [send] 完成，这里不依赖安卓类，便于测试。
 */
object Transit {
    private class App(val name: String, val aid: String, val overdraft: Boolean)

    private val APPS = listOf(
        App("交通联合卡", "A000000632010105", overdraft = true),
        App("城市一卡通", "A00000000386980701", overdraft = false),
    )

    /** 不是这两类卡时返回 null。通信中断的异常原样抛出，由调用方决定怎么提示。 */
    fun read(send: (ByteArray) -> ByteArray): TransitCard? {
        for (app in APPS) {
            val aid = bytes(app.aid)
            if (command(send, bytes("00A40400") + aid.size.toByte() + aid + 0) == null) continue
            val main = balance(send, 0) ?: continue
            val cents = when {
                // 交通联合卡允许透支，透支额记在另一个钱包里
                app.overdraft -> if (main > 0) main else main - (balance(send, 1) ?: 0)
                main and 0x40000000 != 0 -> main - Int.MIN_VALUE           // 31 位有符号数
                else -> main
            }
            if (cents !in -100_00..100_000_00) continue
            val info = command(send, bytes("00B0950000"))                  // 短文件号 0x15：发卡信息
            return TransitCard(
                name = app.name,
                cents = cents,
                tail = info?.takeIf { it.size >= 20 }?.let { hex(it, 10, 20).takeLast(4) }?.takeIf { t -> t.all { it.isDigit() } },
                validUntil = info?.takeIf { it.size >= 28 }?.let { date(hex(it, 24, 28)) },
                trips = trips(send),
            )
        }
        return null
    }

    private fun balance(send: (ByteArray) -> ByteArray, purse: Int): Int? {
        val r = command(send, byteArrayOf(0x80.toByte(), 0x5C, purse.toByte(), 2, 4)) ?: return null
        if (r.size < 4) return null
        return number(r, 0, 4) and Int.MAX_VALUE                           // 最高位没有意义
    }

    private fun trips(send: (ByteArray) -> ByteArray): List<TransitTrip> {
        val out = ArrayList<TransitTrip>()
        for (i in 1..10) {
            // 短文件号 0x18：循环记录文件，第 1 条最新
            val r = command(send, byteArrayOf(0, 0xB2.toByte(), i.toByte(), 0xC4.toByte(), 0)) ?: break
            parseTrip(r)?.let { out += it }
        }
        return out
    }

    /** 序号 2 · 透支限额 3 · 金额 4 · 类型 1 · 终端 6 · 日期 4 · 时间 3。 */
    internal fun parseTrip(r: ByteArray): TransitTrip? {
        if (r.size < 23) return null
        val amount = number(r, 5, 9)
        val day = date(hex(r, 16, 20)) ?: return null
        val t = hex(r, 20, 23)
        if (amount !in 1..100_000_00 || !t.all { it.isDigit() } || t.take(2) > "23" || t.substring(2, 4) > "59") return null
        return TransitTrip(if (r[9].toInt() == 2) amount else -amount, "$day ${t.take(2)}:${t.substring(2, 4)}")
    }

    /** 成功（9000）时返回数据，卡片拒绝时返回 null。 */
    private fun command(send: (ByteArray) -> ByteArray, apdu: ByteArray): ByteArray? {
        var r = send(apdu)
        // 6Cxx：长度要求不对，按卡片说的长度再要一次
        if (r.size == 2 && r[0] == 0x6C.toByte()) r = send(apdu.copyOf().also { it[it.size - 1] = r[1] })
        if (r.size < 2 || r[r.size - 2] != 0x90.toByte() || r[r.size - 1] != 0.toByte()) return null
        return r.copyOf(r.size - 2)
    }

    private fun date(s: String): String? {
        if (s.length != 8 || !s.all { it.isDigit() }) return null
        if (s.substring(0, 2) != "20" || s.substring(4, 6) !in "01".."12" || s.substring(6, 8) !in "01".."31") return null
        return "${s.substring(0, 4)}-${s.substring(4, 6)}-${s.substring(6, 8)}"
    }

    private fun number(b: ByteArray, from: Int, to: Int): Int {
        var v = 0
        for (i in from until to) v = (v shl 8) or (b[i].toInt() and 0xFF)
        return v
    }

    private fun hex(b: ByteArray, from: Int, to: Int): String =
        buildString { for (i in from until to) append("%02X".format(b[i])) }

    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun yuan(cents: Int): String {
        val a = kotlin.math.abs(cents)
        return (if (cents < 0) "−" else "") + "${a / 100}.${(a % 100).toString().padStart(2, '0')}"
    }
}

/** NTAG / Ultralight 系列芯片：型号、扫描计数、密码保护。同样只用公开的读指令。 */
object Type2Chip {
    class Model(val name: String, val userBytes: Int, val configPage: Int?)

    /** GET_VERSION 的 8 字节应答 → 型号。 */
    fun identify(v: ByteArray): Model? {
        if (v.size < 8 || v[1].toInt() != 0x04) return null
        val ntag = v[2].toInt() == 0x04
        return when (v[6].toInt()) {
            0x0B -> if (ntag) Model("NTAG210", 48, 0x10) else Model("Ultralight EV1（48 字节）", 48, 0x10)
            0x0E -> if (ntag) Model("NTAG212", 128, 0x25) else Model("Ultralight EV1（128 字节）", 128, 0x25)
            0x0F -> if (ntag) Model("NTAG213", 144, 0x29) else null
            0x11 -> if (ntag) Model("NTAG215", 504, 0x83) else null
            0x13 -> if (ntag) Model("NTAG216", 888, 0xE3) else null
            else -> null
        }
    }

    /** [send] 失败时应抛异常；读不到的项目不出现在结果里。 */
    fun describe(send: (ByteArray) -> ByteArray): List<Pair<String, String>> {
        val model = identify(send(byteArrayOf(0x60))) ?: return emptyList()
        val out = arrayListOf("芯片" to "${model.name} · ${model.userBytes} 字节")
        val page = model.configPage ?: return out
        val cfg = send(byteArrayOf(0x30, page.toByte()))
        if (cfg.size < 16) return out
        val auth0 = cfg[3].toInt() and 0xFF
        val access = cfg[4].toInt()
        out += "密码保护" to when {
            auth0 > page + 3 -> "未启用"
            access and 0x80 != 0 -> "已启用（读写都要密码）"
            else -> "已启用（写入要密码）"
        }
        // 计数器没打开时发计数指令会被拒绝，标签随之断开，所以先看开关
        if (model.name.startsWith("NTAG21") && access and 0x10 != 0) {
            val c = send(byteArrayOf(0x39, 0x02))
            if (c.size >= 3) out += "被读次数" to "${(c[0].toInt() and 0xFF) or ((c[1].toInt() and 0xFF) shl 8) or ((c[2].toInt() and 0xFF) shl 16)}"
        }
        return out
    }
}
