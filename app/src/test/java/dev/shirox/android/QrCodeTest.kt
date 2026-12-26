package dev.shirox.android

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodeTest {
    /** Drawn as the screen draws it, the code reads back as the link. */
    @Test
    fun aPhoneReadsTheLinkBack() {
        val link = "http://192.168.100.200:54321"
        val cells = qrCells(link)
        val scale = 6
        val side = cells.width * scale
        val pixels = IntArray(side * side) { if (cells[it % side / scale, it / side / scale]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        assertEquals(link, QRCodeReader().decode(image).text)
    }
}
