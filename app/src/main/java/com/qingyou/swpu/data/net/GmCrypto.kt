package com.qingyou.swpu.data.net

import org.bouncycastle.crypto.engines.SM2Engine
import org.bouncycastle.crypto.engines.SM4Engine
import org.bouncycastle.crypto.params.ECDomainParameters
import org.bouncycastle.crypto.params.ECPublicKeyParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithRandom
import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.crypto.paddings.PKCS7Padding
import org.bouncycastle.crypto.paddings.PaddedBufferedBlockCipher
import java.security.SecureRandom

/**
 * 国密算法（SM2/SM4）辅助：农行缴费中心的接口经过 TJMO 包装，
 * 请求体必须是 { data: SM4_ECB(JSON, 随机16字节key), cipher: SM2(key, 银行公钥) }，
 * 响应 status=encrypt 时同样用该 key 做 SM4 解密。
 *
 * 算法参数（与网页 sm-crypto 实现一致）：
 * - SM4：ECB + PKCS7 padding，key 为 16 字节，输出 hex 大写
 * - SM2：C1C3C2 曲线 sm2p256v1，密文输出 hex（04 开头）
 */
object GmCrypto {

    private const val BANK_PUBLIC_KEY =
        "04B7A135A3E1609B4CF453351CD296BCAD6B7C67AEB06A0AB7AE581822EBD53FC7525" +
            "F6994A5B7DA3AF8B197CE3544AF33A37DEB2FDE01DA9B4D350A4A78FBCCD0"

    // 直接使用 lightweight 引擎，无需注册 JCA Provider。
    // 引用完整 Provider 会让 R8 连带保留大量本模块不用的算法。

    /** 随机生成 16 字节 SM4 key（hex 大写，与网页 SM4GenKey 一致）。 */
    fun newKey(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.toHexUpper()
    }

    /** SM4-ECB 加密（PKCS7），返回 hex 大写。 */
    fun sm4Encrypt(plain: String, keyHex: String): String {
        val cipher = PaddedBufferedBlockCipher(SM4Engine(), PKCS7Padding())
        cipher.init(true, KeyParameter(keyHex.toByteArrayHex()))
        val input = plain.toByteArray(Charsets.UTF_8)
        val out = ByteArray(cipher.getOutputSize(input.size))
        val len = cipher.processBytes(input, 0, input.size, out, 0)
        val total = len + cipher.doFinal(out, len)
        return out.copyOf(total).toHexUpper()
    }

    /** SM4-ECB 解密（PKCS7），输入 hex。 */
    fun sm4Decrypt(cipherHex: String, keyHex: String): String {
        val cipher = PaddedBufferedBlockCipher(SM4Engine(), PKCS7Padding())
        cipher.init(false, KeyParameter(keyHex.toByteArrayHex()))
        val input = cipherHex.toByteArrayHex()
        val out = ByteArray(cipher.getOutputSize(input.size))
        val len = cipher.processBytes(input, 0, input.size, out, 0)
        val total = len + cipher.doFinal(out, len)
        return String(out, 0, total, Charsets.UTF_8)
    }

    /**
     * SM2 加密（C1C3C2）。
     *
     * 注意入参语义：网页 `SM2DoEncrypt(key)` 里 key 是 32 个 hex 字符的**字符串**，
     * 内部先 parseUtf8StringToHex 再 hexToArray，等于加密这 32 个字符的 UTF-8 字节（32 字节，
     * 密文 129 字节 / 258 个 hex）。若按 hex 解析成 16 字节，密文只有 113 字节，服务端会解不开并返回 500。
     */
    fun sm2Encrypt(keyText: String): String {
        val curve = GMNamedCurves.getByName("sm2p256v1")
        val domain = ECDomainParameters(curve.curve, curve.g, curve.n, curve.h)
        val point = curve.curve.decodePoint(BANK_PUBLIC_KEY.toByteArrayHex())
        val publicKey = ECPublicKeyParameters(point, domain)
        val engine = SM2Engine(SM2Engine.Mode.C1C3C2)
        engine.init(true, ParametersWithRandom(publicKey, SecureRandom()))
        val input = keyText.toByteArray(Charsets.UTF_8)
        val out = engine.processBlock(input, 0, input.size)
        return out.toHex()
    }

    private fun String.toByteArrayHex(): ByteArray {
        val s = this.trim()
        require(s.length % 2 == 0) { "hex length must be even" }
        return ByteArray(s.length / 2) { i ->
            ((s[i * 2].digitToInt(16) shl 4) or s[i * 2 + 1].digitToInt(16)).toByte()
        }
    }

    private fun ByteArray.toHexUpper(): String = joinToString("") { "%02X".format(it) }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

}
