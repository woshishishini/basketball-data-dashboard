package com.example.cbalive.data

import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** CBA 官网响应解密：AES-128-ECB / PKCS7，密钥前端硬编码 */
object Crypto {
    private const val KEY = "uVayqL4ONKjFbVzQ"

    fun decrypt(encrypted: String): String {
        return try {
            // 官网返回的是带引号的 base64 字符串
            val clean = encrypted.trim().trim('"')
            val raw = Base64.decode(clean, Base64.DEFAULT)
            val key = SecretKeySpec(KEY.toByteArray(Charsets.UTF_8), "AES")
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key)
            String(cipher.doFinal(raw), Charsets.UTF_8)
        } catch (e: Exception) {
            encrypted // 错误响应是明文 JSON，原样返回
        }
    }
}
