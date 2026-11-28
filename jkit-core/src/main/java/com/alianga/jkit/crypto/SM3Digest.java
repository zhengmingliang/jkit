package com.alianga.jkit.crypto;

/**
 * SM3 杂凑，对齐 GM/T 0004。结果是 32 字节，{@link #hex(byte[])} 给出小写十六进制。
 *
 * @author 郑明亮
 */
public final class SM3Digest {
    private static final int[] IV = {
            0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600,
            0xa96f30bc, 0x163138aa, 0xe38dee4d, 0xb0fb0e4e
    };
    /** Tj 已经按 j mod 32 左循环，压缩时直接相加。j=0 时不能写 {@code >>> 32}。 */
    private static final int[] T = roundConstants();

    private SM3Digest() {
    }

    /**
     * @param message 原文，可空
     * @return 32 字节摘要
     */
    public static byte[] digest(byte[] message) {
        byte[] data = message == null ? new byte[0] : message;
        byte[] padded = pad(data);
        int[] v = IV.clone();
        for (int offset = 0; offset < padded.length; offset += 64) {
            v = compress(v, padded, offset);
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 8; i++) {
            int word = v[i];
            out[i * 4] = (byte) (word >>> 24);
            out[i * 4 + 1] = (byte) (word >>> 16);
            out[i * 4 + 2] = (byte) (word >>> 8);
            out[i * 4 + 3] = (byte) word;
        }
        return out;
    }

    /**
     * @param message 原文，可空
     * @return 64 位小写十六进制
     */
    public static String hex(byte[] message) {
        byte[] raw = digest(message);
        char[] chars = new char[raw.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < raw.length; i++) {
            int value = raw[i] & 0xff;
            chars[i * 2] = digits[value >>> 4];
            chars[i * 2 + 1] = digits[value & 0x0f];
        }
        return new String(chars);
    }

    private static byte[] pad(byte[] data) {
        long bitLength = (long) data.length * 8L;
        int rest = data.length % 64;
        int padLen = rest < 56 ? 56 - rest : 120 - rest;
        byte[] out = new byte[data.length + padLen + 8];
        System.arraycopy(data, 0, out, 0, data.length);
        out[data.length] = (byte) 0x80;
        for (int i = 0; i < 8; i++) {
            out[out.length - 1 - i] = (byte) (bitLength >>> (8 * i));
        }
        return out;
    }

    private static int[] compress(int[] v, byte[] block, int offset) {
        int[] w = new int[68];
        for (int i = 0; i < 16; i++) {
            int base = offset + i * 4;
            w[i] = ((block[base] & 0xff) << 24)
                    | ((block[base + 1] & 0xff) << 16)
                    | ((block[base + 2] & 0xff) << 8)
                    | (block[base + 3] & 0xff);
        }
        for (int j = 16; j < 68; j++) {
            w[j] = p1(w[j - 16] ^ w[j - 9] ^ rotl(w[j - 3], 15))
                    ^ rotl(w[j - 13], 7) ^ w[j - 6];
        }
        int a = v[0];
        int b = v[1];
        int c = v[2];
        int d = v[3];
        int e = v[4];
        int f = v[5];
        int g = v[6];
        int h = v[7];
        for (int j = 0; j < 64; j++) {
            int a12 = rotl(a, 12);
            int ss1 = rotl(a12 + e + T[j], 7);
            int ss2 = ss1 ^ a12;
            int wj = w[j];
            int w1 = wj ^ w[j + 4];
            int tt1 = ff(j, a, b, c) + d + ss2 + w1;
            int tt2 = gg(j, e, f, g) + h + ss1 + wj;
            d = c;
            c = rotl(b, 9);
            b = a;
            a = tt1;
            h = g;
            g = rotl(f, 19);
            f = e;
            e = p0(tt2);
        }
        return new int[] {
                a ^ v[0], b ^ v[1], c ^ v[2], d ^ v[3],
                e ^ v[4], f ^ v[5], g ^ v[6], h ^ v[7]
        };
    }

    private static int[] roundConstants() {
        int[] table = new int[64];
        for (int i = 0; i < 16; i++) {
            table[i] = rotl(0x79cc4519, i);
        }
        for (int i = 16; i < 64; i++) {
            table[i] = rotl(0x7a879d8a, i % 32);
        }
        return table;
    }

    private static int ff(int j, int x, int y, int z) {
        if (j <= 15) {
            return x ^ y ^ z;
        }
        return (x & y) | (x & z) | (y & z);
    }

    private static int gg(int j, int x, int y, int z) {
        if (j <= 15) {
            return x ^ y ^ z;
        }
        return (x & y) | (~x & z);
    }

    private static int p0(int x) {
        return x ^ rotl(x, 9) ^ rotl(x, 17);
    }

    private static int p1(int x) {
        return x ^ rotl(x, 15) ^ rotl(x, 23);
    }

    private static int rotl(int x, int n) {
        int shift = n & 31;
        if (shift == 0) {
            return x;
        }
        return (x << shift) | (x >>> (32 - shift));
    }
}
