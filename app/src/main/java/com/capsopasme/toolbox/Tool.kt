package com.capsopasme.toolbox

import com.capsopasme.toolbox.ui.Ic

enum class ToolGroup(val title: String) {
    Measure("测量"),
    Qr("二维码"),
    Text("文本"),
    Utility("实用"),
}

enum class Tool(
    val title: String,
    val subtitle: String,
    val icon: Ic,
    val group: ToolGroup,
) {
    Ruler("直尺", "厘米 · 英寸，可校准", Ic.Ruler, ToolGroup.Measure),
    Protractor("量角器", "双臂测角", Ic.Protractor, ToolGroup.Measure),
    Level("水平仪", "气泡 · 倾角", Ic.Level, ToolGroup.Measure),
    Compass("指南针", "磁北 · 实时", Ic.Compass, ToolGroup.Measure),
    QrGen("二维码生成", "文本 · Wi‑Fi", Ic.Qr, ToolGroup.Qr),
    Scan("扫码", "识别并跳转浏览器", Ic.Scan, ToolGroup.Qr),
    Zh("简繁转换", "字词 · 台湾用词", Ic.Convert, ToolGroup.Text),
    Crypto("加解密", "AES‑256‑GCM", Ic.Lock, ToolGroup.Text),
    Hash("文件校验", "SHA‑256 · MD5", Ic.FileCheck, ToolGroup.Utility),
    Dice("硬币 · 骰子", "抛一抛", Ic.Dice, ToolGroup.Utility),
    Random("随机数", "整数 · 小数", Ic.Shuffle, ToolGroup.Utility),
    Unit("单位换算", "12 类 · 含市制", Ic.Units, ToolGroup.Utility);

    companion object {
        fun fromName(name: String?): Tool? = entries.firstOrNull { it.name == name }
    }
}
