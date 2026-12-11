package com.qingyou.swpu.data.net

import org.bouncycastle.asn1.gm.GMNamedCurves
import org.bouncycastle.util.encoders.Hex
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.security.Provider
import java.security.Security

/** Offline wire-format regressions against the production Kotlin API, with no Android/network use. */
class GmCryptoTest {
    @Test
    fun sm4Encrypt_matchesKnownUtf8EcbPkcs7Vector() {
        // Plaintext is 16 ASCII/UTF-8 bytes, NOT the decoded bytes of STANDARD_KEY.
        // A full 0x10 padding block is mandatory even when the input is block-aligned.
        assertEquals(ASCII_CIPHER, GmCrypto.sm4Encrypt(ASCII_BLOCK, STANDARD_KEY))
        assertEquals(ASCII_BLOCK, GmCrypto.sm4Decrypt(ASCII_CIPHER, STANDARD_KEY))
    }

    @Test
    fun sm4Encrypt_repeatedBlocksMatchEcbVector() {
        val expected = "E6887B77DBABB572FFA07FED7548B192E6887B77DBABB572FFA07FED7548B192002A8A4EFA863CCAD024AC0300BB40D2"
        val encrypted = GmCrypto.sm4Encrypt(ASCII_BLOCK.repeat(2), STANDARD_KEY)
        assertEquals(expected, encrypted)
        assertEquals(encrypted.substring(0, 32), encrypted.substring(32, 64))
        assertEquals(ASCII_BLOCK.repeat(2), GmCrypto.sm4Decrypt(expected, STANDARD_KEY))
    }

    @Test
    fun sm4Encrypt_emptyStringStillEncryptsOnePaddingBlock() {
        val expected = "002A8A4EFA863CCAD024AC0300BB40D2"
        assertEquals(expected, GmCrypto.sm4Encrypt("", STANDARD_KEY))
        assertEquals("", GmCrypto.sm4Decrypt(expected, STANDARD_KEY))
    }

    @Test
    fun sm4_matchesRecordedWebClientChineseJsonVector() {
        // Fixed offline fixture from tools/test_{key,payload,expected} (not read at test time).
        val key = "5416D4EF0953EC2475E64A97EF30B98B"
        val plain = """{"codEpay":"JF-EPAY2024061913483","userInput":{"input1":"南充宿舍1栋","input2":"0101"}}"""
        val expected = "AEC97B3F54EDA777D811C025DEACD71E357C6AF0689A952A334F9C7442BCAF7977CC3CAD5C0442CC0E0D94BEBD07F3A5364899AB23A3DE85FEFC6CFA32B1A666942CC473EB91E86846D3A253DB09325544E30969867B6481D0A6D3EF9B4F01DF"
        assertEquals(expected, GmCrypto.sm4Encrypt(plain, key))
        assertEquals(plain, GmCrypto.sm4Decrypt(expected.lowercase(), key.lowercase()))
    }

    @Test
    fun sm4_roundTripsUtf8AndBlockBoundaries() {
        val plaintexts = listOf(
            "",
            "青柚电费",
            "青柚🌱：宿舍电费 ¥12.34",
            "a".repeat(15),
            "a".repeat(16),
            "a".repeat(17),
            "a".repeat(31),
            "a".repeat(32),
            "a".repeat(33),
            "界".repeat(11), // 33 UTF-8 bytes: the third block is required.
            "a".repeat(15) + "中" + "b".repeat(17),
            "前缀" + "跨块数据".repeat(40)
        )
        for (plain in plaintexts) {
            val utf8Size = plain.toByteArray(Charsets.UTF_8).size
            val encrypted = GmCrypto.sm4Encrypt(plain, STANDARD_KEY)
            assertTrue("SM4 must emit uppercase hex", encrypted.matches(Regex("[0-9A-F]+")))
            assertEquals("PKCS7 length for $utf8Size UTF-8 bytes",
                (utf8Size / 16 + 1) * 16 * 2, encrypted.length)
            assertEquals("UTF-8 round trip for $utf8Size bytes",
                plain, GmCrypto.sm4Decrypt(encrypted, STANDARD_KEY))
        }
    }

    @Test
    fun newKey_is16BytesEncodedAs32UppercaseHexCharacters() {
        val key = GmCrypto.newKey()
        assertTrue(key.matches(Regex("[0-9A-F]{32}")))
        assertEquals(16, Hex.decode(key).size)
    }

    @Test
    fun sm2_randomCipherHas129BytesAndAValidUncompressedC1() {
        val encrypted = GmCrypto.sm2Encrypt(STANDARD_KEY)
        assertTrue(encrypted.matches(Regex("[0-9a-fA-F]{258}")))
        val bytes = Hex.decode(encrypted)
        // 65-byte C1 + 32-byte C3 + 32-byte UTF-8 key text. Decoding keyText
        // as 16 hex bytes would produce 113 bytes, the historical HTTP 500 regression.
        assertEquals(129, bytes.size)
        assertEquals(4, bytes[0].toInt() and 0xff)
        val curve = GMNamedCurves.getByName("sm2p256v1")
        val c1 = curve.curve.decodePoint(bytes.copyOfRange(0, 65))
        assertTrue("C1 must lie on sm2p256v1", c1.isValid)
        assertFalse("C1 must not be the point at infinity", c1.isInfinity)
    }

    @Test
    fun sm2_reencryptingTheSameKeyUsesAFreshEphemeralPoint() {
        val first = GmCrypto.sm2Encrypt(STANDARD_KEY)
        val second = GmCrypto.sm2Encrypt(STANDARD_KEY)
        assertNotEquals("SM2 encryption must be randomized", first, second)
        assertNotEquals("C1 must use a fresh ephemeral scalar",
            first.substring(0, 130), second.substring(0, 130))
    }

    companion object {
        private const val STANDARD_KEY = "0123456789ABCDEFFEDCBA9876543210"
        private const val ASCII_BLOCK = "0123456789abcdef"
        private const val ASCII_CIPHER = "E6887B77DBABB572FFA07FED7548B192002A8A4EFA863CCAD024AC0300BB40D2"
        private var bcProviderBefore: Provider? = null

        // SM4 constants were generated offline using tools/icon.js modules bdNh -> AniO,
        // SSM_ExtSM4Enc_ECB_Pad_Array (empty input: encrypt sixteen 0x10 padding bytes
        // with SSM_ExtSM4Enc_ECB_Array). That reference passed the standard raw-block
        // 681edf34d206965e86b3e94f536e4246 KAT and reproduced the recorded Chinese fixture.
        // Tests use these constants only; no copied encryption implementation is used.
        @BeforeClass
        @JvmStatic
        fun recordBcProviderBeforeProductionCalls() {
            bcProviderBefore = Security.getProvider("BC")
        }

        @AfterClass
        @JvmStatic
        fun lightweightCryptoDoesNotRegisterOrReplaceBcProvider() {
            assertSame("GmCrypto must not register/replace a BC JCA provider",
                bcProviderBefore, Security.getProvider("BC"))
        }
    }
}
