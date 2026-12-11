package com.qingyou.swpu.data.model

/**
 * 宿舍电费（中国农业银行缴费中心 enjoy.abchina.com）用到的数据模型。
 *
 * 两个校区的缴费项目编码不同：
 * - 成都校区：JF-EPAY2018071139429（楼栋列表含银杏雅苑/弘毅居/致远居等）
 * - 南充校区：JF-EPAY2024061913483（楼栋列表为南充宿舍 N 栋）
 *
 * 接口返回的 vluInput1 形如 "||南充宿舍1栋||南充宿舍2栋" 或
 * "请下拉选择：||银杏雅苑1栋（原1栋）"，首项为占位符，解析时要丢掉。
 */
enum class ElectricityCampus(
    val label: String,
    val codEpay: String,
) {
    Chengdu("成都校区", "JF-EPAY2018071139429"),
    Nanchong("南充校区", "JF-EPAY2024061913483"),
    ;

    val officialQueryUrl: String
        get() = "https://enjoy.abchina.com/jf-open/payment/queryInput/$codEpay"
}

/** 楼栋下拉项：label 就是提交给接口的 input1 值。 */
data class ElectricityBuilding(
    val label: String,
)

data class ElectricityCampusInfo(
    val buildings: List<ElectricityBuilding>,
    val notice: String,
)

/** 查询页仅展示房间及剩余度数；充值交由官方二维码页面处理。 */
data class ElectricityBill(
    val buildingLabel: String,
    val room: String,
    val remaining: String? = null,
    val remark: String = "",
)

/**
 * 滑块验证码：piece 是与背景等高、可水平拖动的图像。
 */
data class ElectricityCaptcha(
    val bg: android.graphics.Bitmap,
    val piece: android.graphics.Bitmap,
)

/** 电费接口异常：needVerify 表示服务端要求人机校验（网页会弹滑块）。 */
class ElectricityException(
    message: String,
    val needVerify: Boolean = false,
) : Exception(message)
