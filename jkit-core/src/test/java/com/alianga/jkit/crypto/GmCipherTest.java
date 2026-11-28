package com.alianga.jkit.crypto;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 国密标准向量：SM3 的 "abc"，SM4 单分组，以及 SM2 示例私钥推出的公钥。
 *
 * @author 郑明亮
 */
public class GmCipherTest {

    @Test
    public void sm3AbcMatchesGmt0004() {
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
                SM3Digest.hex("abc".getBytes()));
        String repeated = "abcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcd";
        assertEquals("debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732",
                SM3Digest.hex(repeated.getBytes()));
    }

    @Test
    public void sm4BlockMatchesGmt0002() {
        byte[] key = hex("0123456789abcdeffedcba9876543210");
        byte[] plain = hex("0123456789abcdeffedcba9876543210");
        byte[] cipher = SM4Cipher.encryptBlock(key, plain);
        assertEquals("681edf34d206965e86b3e94f536e4246", hex(cipher));
        assertTrue(Arrays.equals(plain, SM4Cipher.decryptBlock(key, cipher)));
    }

    @Test
    public void sm4Pkcs7RoundTrip() {
        byte[] key = "1234567890abcdef".getBytes();
        byte[] iv = "abcdef1234567890".getBytes();
        byte[] plain = "你好 SM4".getBytes();
        byte[] cipher = SM4Cipher.encrypt(key, iv, plain);
        assertTrue(Arrays.equals(plain, SM4Cipher.decrypt(key, iv, cipher)));
        byte[] ecb = SM4Cipher.encrypt(key, null, plain);
        assertTrue(Arrays.equals(plain, SM4Cipher.decrypt(key, null, ecb)));
    }

    @Test
    public void sm2ExamplePrivateKeyDerivesPublishedPublicKey() {
        byte[] d = hex("128B2FA8BD433C6C068C8D803DFF79792A519A55171B1B650C23661D15897263");
        byte[] pub = SM2Cipher.derivePublic(d);
        assertEquals("04"
                        + "D5548C7825CBB56150A3506CD57464AF8A1AE0519DFAF3C58221DC810CAF28DD"
                        + "921073768FE3D59CE54E79A49445CF73FED23086537027264D168946D479533E",
                hex(pub).toUpperCase());
    }

    @Test
    public void sm2RoundTrip() {
        byte[] d = hex("128B2FA8BD433C6C068C8D803DFF79792A519A55171B1B650C23661D15897263");
        byte[] pub = SM2Cipher.derivePublic(d);
        byte[] plain = "国密加密".getBytes();
        byte[] cipher = SM2Cipher.encrypt(pub, plain);
        assertFalse(cipher.length < 97);
        assertTrue(Arrays.equals(plain, SM2Cipher.decrypt(d, cipher)));
        byte[] raw = new byte[64];
        System.arraycopy(pub, 1, raw, 0, 64);
        assertTrue(Arrays.equals(plain, SM2Cipher.decrypt(d, SM2Cipher.encrypt(raw, plain))));
    }

    private static byte[] hex(String text) {
        int len = text.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String hex(byte[] raw) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[raw.length * 2];
        for (int i = 0; i < raw.length; i++) {
            int v = raw[i] & 0xff;
            out[i * 2] = digits[v >>> 4];
            out[i * 2 + 1] = digits[v & 0x0f];
        }
        return new String(out);
    }
}
