package com.familyguard.app.pairing

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject

/** Payload QR: {"familyId":"...","code":"..."} */
data class QrPayload(val familyId: String, val code: String) {

    fun toJson(): String =
        JSONObject().put("familyId", familyId).put("code", code).toString()

    companion object {
        private val codeRegex = Regex("^[A-Z0-9]{6,8}$")

        fun parse(raw: String): QrPayload? = runCatching {
            val obj = JSONObject(raw)
            val fid = obj.getString("familyId")
            val code = obj.getString("code")
            if (fid.isBlank() || !codeRegex.matches(code)) null else QrPayload(fid, code)
        }.getOrNull()
    }
}

object QrCodeUtils {
    fun encode(content: String, size: Int = 720): Bitmap {
        val matrix = QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.MARGIN to 1)
        )
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                pixels[y * size + x] =
                    if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
