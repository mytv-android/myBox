package com.github.mytv.box.ui.vod

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** 生成二维码的点阵（只用 ZXing core 的编码部分）。失败（内容过长）返回 null。 */
fun qrMatrix(text: String): BitMatrix? = runCatching {
    QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8"),
    )
}.getOrNull()

/** 二维码（设计稿 S02 电视：编码本机管理页地址）。白底黑点，深色主题下也保证能扫。 */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier, dark: Color = Color.Black, light: Color = Color.White) {
    val matrix = remember(text) { qrMatrix(text) }
    Canvas(modifier.aspectRatio(1f)) {
        drawRect(light)
        val m = matrix ?: return@Canvas
        val cell = size.minDimension / m.width
        for (y in 0 until m.height) {
            var x = 0
            while (x < m.width) {
                if (m.get(x, y)) {
                    // 同一行连续的黑点合成一个矩形，少画几百个矩形
                    var end = x
                    while (end + 1 < m.width && m.get(end + 1, y)) end++
                    drawRect(dark, Offset(x * cell, y * cell), Size((end - x + 1) * cell + 0.5f, cell + 0.5f))
                    x = end + 1
                } else {
                    x++
                }
            }
        }
    }
}
