package com.capsopasme.toolbox

import com.capsopasme.toolbox.ui.Hue
import com.capsopasme.toolbox.ui.Ic

/** 每个分类一支主色：首页色块和进入后的整页强调色都由它决定。 */
enum class ToolGroup(val title: String, val hue: Hue) {
    Measure("测量", Hue.Coral),
    Qr("扫码与 NFC", Hue.Cobalt),
    Sound("声音", Hue.Amber),
    Text("文本", Hue.Violet),
    Utility("实用", Hue.Teal),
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
    Metal("金属探测", "磁场感应", Ic.Magnet, ToolGroup.Measure),
    Light("光照强度", "照度 · 勒克斯", Ic.Sun, ToolGroup.Measure),
    Speed("速度表", "GPS 时速 · 里程", Ic.Gauge, ToolGroup.Measure),
    QrGen("二维码生成", "文本 · Wi‑Fi", Ic.Qr, ToolGroup.Qr),
    Scan("扫码", "识别并跳转浏览器", Ic.Scan, ToolGroup.Qr),
    Nfc("NFC 工具", "标签 · 公交卡余额", Ic.Nfc, ToolGroup.Qr),
    Rain("雨声与噪声", "雨声 · 粉红 · 棕噪", Ic.Rain, ToolGroup.Sound),
    Speaker("扬声器清理", "排水 · 除尘", Ic.Speaker, ToolGroup.Sound),
    Tuner("调音器", "吉他 · 尤克里里", Ic.Fork, ToolGroup.Sound),
    Meter("分贝仪", "环境噪声", Ic.Bars, ToolGroup.Sound),
    Zh("简繁转换", "字词 · 台湾用词", Ic.Convert, ToolGroup.Text),
    Crypto("加解密", "AES‑256‑GCM", Ic.Lock, ToolGroup.Text),
    Password("密码生成", "强随机密码", Ic.Key, ToolGroup.Text),
    Time("时间戳", "时间 ⇄ 时间戳", Ic.Clock, ToolGroup.Text),
    Hash("文件校验", "SHA‑256 · MD5", Ic.FileCheck, ToolGroup.Utility),
    Dice("硬币 · 骰子", "抛一抛", Ic.Dice, ToolGroup.Utility),
    Random("随机数", "整数 · 小数", Ic.Shuffle, ToolGroup.Utility),
    Unit("单位换算", "12 类 · 含市制", Ic.Units, ToolGroup.Utility),
    Circle("单位圆", "三角函数图解", Ic.UnitCircle, ToolGroup.Utility);

    companion object {
        fun fromName(name: String?): Tool? = entries.firstOrNull { it.name == name }
    }
}
