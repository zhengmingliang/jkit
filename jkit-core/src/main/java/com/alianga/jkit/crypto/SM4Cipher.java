package com.alianga.jkit.crypto;

/**
 * SM4 分组密码，对齐 GM/T 0002。密钥 16 字节。
 * {@link #encrypt(byte[], byte[], byte[])} 使用 PKCS7 填充；{@code iv} 为空时走 ECB，否则走 CBC。
 *
 * @author 郑明亮
 */
public final class SM4Cipher {
    private static final int[] SBOX = {
            0xd6, 0x90, 0xe9, 0xfe, 0xcc, 0xe1, 0x3d, 0xb7, 0x16, 0xb6, 0x14, 0xc2, 0x28, 0xfb, 0x2c, 0x05,
            0x2b, 0x67, 0x9a, 0x76, 0x2a, 0xbe, 0x04, 0xc3, 0xaa, 0x44, 0x13, 0x26, 0x49, 0x86, 0x06, 0x99,
            0x9c, 0x42, 0x50, 0xf4, 0x91, 0xef, 0x98, 0x7a, 0x33, 0x54, 0x0b, 0x43, 0xed, 0xcf, 0xac, 0x62,
            0xe4, 0xb3, 0x1c, 0xa9, 0xc9, 0x08, 0xe8, 0x95, 0x80, 0xdf, 0x94, 0xfa, 0x75, 0x8f, 0x3f, 0xa6,
            0x47, 0x07, 0xa7, 0xfc, 0xf3, 0x73, 0x17, 0xba, 0x83, 0x59, 0x3c, 0x19, 0xe6, 0x85, 0x4f, 0xa8,
            0x68, 0x6b, 0x81, 0xb2, 0x71, 0x64, 0xda, 0x8b, 0xf8, 0xeb, 0x0f, 0x4b, 0x70, 0x56, 0x9d, 0x35,
            0x1e, 0x24, 0x0e, 0x5e, 0x63, 0x58, 0xd1, 0xa2, 0x25, 0x22, 0x7c, 0x3b, 0x01, 0x21, 0x78, 0x87,
            0xd4, 0x00, 0x46, 0x57, 0x9f, 0xd3, 0x27, 0x52, 0x4c, 0x36, 0x02, 0xe7, 0xa0, 0xc4, 0xc8, 0x9e,
            0xea, 0xbf, 0x8a, 0xd2, 0x40, 0xc7, 0x38, 0xb5, 0xa3, 0xf7, 0xf2, 0xce, 0xf9, 0x61, 0x15, 0xa1,
            0xe0, 0xae, 0x5d, 0xa4, 0x9b, 0x34, 0x1a, 0x55, 0xad, 0x93, 0x32, 0x30, 0xf5, 0x8c, 0xb1, 0xe3,
            0x1d, 0xf6, 0xe2, 0x2e, 0x82, 0x66, 0xca, 0x60, 0xc0, 0x29, 0x23, 0xab, 0x0d, 0x53, 0x4e, 0x6f,
            0xd5, 0xdb, 0x37, 0x45, 0xde, 0xfd, 0x8e, 0x2f, 0x03, 0xff, 0x6a, 0x72, 0x6d, 0x6c, 0x5b, 0x51,
            0x8d, 0x1b, 0xaf, 0x92, 0xbb, 0xdd, 0xbc, 0x7f, 0x11, 0xd9, 0x5c, 0x41, 0x1f, 0x10, 0x5a, 0xd8,
            0x0a, 0xc1, 0x31, 0x88, 0xa5, 0xcd, 0x7b, 0xbd, 0x2d, 0x74, 0xd0, 0x12, 0xb8, 0xe5, 0xb4, 0xb0,
            0x89, 0x69, 0x97, 0x4a, 0x0c, 0x96, 0x77, 0x7e, 0x65, 0xb9, 0xf1, 0x09, 0xc5, 0x6e, 0xc6, 0x84,
            0x18, 0xf0, 0x7d, 0xec, 0x3a, 0xdc, 0x4d, 0x20, 0x79, 0xee, 0x5f, 0x3e, 0xd7, 0xcb, 0x39, 0x48
    };

    private static final int[] FK = {
            0xa3b1bac6, 0x56aa3350, 0x677d9197, 0xb27022dc
    };

    private static final int BLOCK = 16;

    private SM4Cipher() {
    }

    /**
     * 加密一个 16 字节分组，不做填充。
     *
     * @param key   16 字节密钥
     * @param block 16 字节明文
     * @return 16 字节密文
     */
    public static byte[] encryptBlock(byte[] key, byte[] block) {
        return cryptBlock(key, block, true);
    }

    /**
     * 解密一个 16 字节分组，不做填充。
     *
     * @param key   16 字节密钥
     * @param block 16 字节密文
     * @return 16 字节明文
     */
    public static byte[] decryptBlock(byte[] key, byte[] block) {
        return cryptBlock(key, block, false);
    }

    /**
     * PKCS7 加密。{@code iv} 为空走 ECB，否则走 CBC，IV 必须是 16 字节。
     *
     * @param key  16 字节密钥
     * @param iv   CBC 的 IV，ECB 传 {@code null}
     * @param data 明文
     * @return 密文
     */
    public static byte[] encrypt(byte[] key, byte[] iv, byte[] data) {
        byte[] plain = data == null ? new byte[0] : data;
        byte[] padded = pkcs7Pad(plain);
        if (iv == null) {
            return ecb(key, padded, true);
        }
        requireIv(iv);
        byte[] out = new byte[padded.length];
        byte[] prev = iv.clone();
        byte[] block = new byte[BLOCK];
        for (int offset = 0; offset < padded.length; offset += BLOCK) {
            for (int i = 0; i < BLOCK; i++) {
                block[i] = (byte) (padded[offset + i] ^ prev[i]);
            }
            byte[] cipher = encryptBlock(key, block);
            System.arraycopy(cipher, 0, out, offset, BLOCK);
            prev = cipher;
        }
        return out;
    }

    /**
     * PKCS7 解密。{@code iv} 为空走 ECB，否则走 CBC。
     *
     * @param key  16 字节密钥
     * @param iv   CBC 的 IV，ECB 传 {@code null}
     * @param data 密文
     * @return 明文
     */
    public static byte[] decrypt(byte[] key, byte[] iv, byte[] data) {
        if (data == null || data.length == 0 || data.length % BLOCK != 0) {
            throw new IllegalArgumentException("SM4 密文长度必须是 16 的倍数");
        }
        byte[] padded;
        if (iv == null) {
            padded = ecb(key, data, false);
        } else {
            requireIv(iv);
            padded = new byte[data.length];
            byte[] prev = iv;
            byte[] block = new byte[BLOCK];
            for (int offset = 0; offset < data.length; offset += BLOCK) {
                System.arraycopy(data, offset, block, 0, BLOCK);
                byte[] plain = decryptBlock(key, block);
                for (int i = 0; i < BLOCK; i++) {
                    padded[offset + i] = (byte) (plain[i] ^ prev[i]);
                }
                prev = block.clone();
            }
        }
        return pkcs7Unpad(padded);
    }

    private static byte[] ecb(byte[] key, byte[] data, boolean encrypt) {
        byte[] out = new byte[data.length];
        byte[] block = new byte[BLOCK];
        for (int offset = 0; offset < data.length; offset += BLOCK) {
            System.arraycopy(data, offset, block, 0, BLOCK);
            byte[] next = cryptBlock(key, block, encrypt);
            System.arraycopy(next, 0, out, offset, BLOCK);
        }
        return out;
    }

    private static byte[] cryptBlock(byte[] key, byte[] block, boolean encrypt) {
        if (key == null || key.length != BLOCK) {
            throw new IllegalArgumentException("SM4 密钥必须是 16 字节");
        }
        if (block == null || block.length != BLOCK) {
            throw new IllegalArgumentException("SM4 分组必须是 16 字节");
        }
        int[] rk = roundKeys(key);
        int[] x = new int[36];
        for (int i = 0; i < 4; i++) {
            x[i] = word(block, i * 4);
        }
        for (int i = 0; i < 32; i++) {
            int k = encrypt ? rk[i] : rk[31 - i];
            x[i + 4] = x[i] ^ t(x[i + 1] ^ x[i + 2] ^ x[i + 3] ^ k);
        }
        byte[] out = new byte[BLOCK];
        put(out, 0, x[35]);
        put(out, 4, x[34]);
        put(out, 8, x[33]);
        put(out, 12, x[32]);
        return out;
    }

    private static int[] roundKeys(byte[] key) {
        int[] k = new int[36];
        int[] rk = new int[32];
        for (int i = 0; i < 4; i++) {
            k[i] = word(key, i * 4) ^ FK[i];
        }
        for (int i = 0; i < 32; i++) {
            k[i + 4] = k[i] ^ tp(k[i + 1] ^ k[i + 2] ^ k[i + 3] ^ ck(i));
            rk[i] = k[i + 4];
        }
        return rk;
    }

    private static int ck(int i) {
        int c0 = (4 * i * 7) & 0xff;
        int c1 = ((4 * i + 1) * 7) & 0xff;
        int c2 = ((4 * i + 2) * 7) & 0xff;
        int c3 = ((4 * i + 3) * 7) & 0xff;
        return (c0 << 24) | (c1 << 16) | (c2 << 8) | c3;
    }

    private static int t(int value) {
        return l(tau(value));
    }

    private static int tp(int value) {
        int b = tau(value);
        return b ^ rotl(b, 13) ^ rotl(b, 23);
    }

    private static int l(int b) {
        return b ^ rotl(b, 2) ^ rotl(b, 10) ^ rotl(b, 18) ^ rotl(b, 24);
    }

    private static int tau(int value) {
        return (s((value >>> 24) & 0xff) << 24)
                | (s((value >>> 16) & 0xff) << 16)
                | (s((value >>> 8) & 0xff) << 8)
                | s(value & 0xff);
    }

    private static int s(int b) {
        return SBOX[b];
    }

    private static int rotl(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    private static int word(byte[] src, int offset) {
        return ((src[offset] & 0xff) << 24)
                | ((src[offset + 1] & 0xff) << 16)
                | ((src[offset + 2] & 0xff) << 8)
                | (src[offset + 3] & 0xff);
    }

    private static void put(byte[] dest, int offset, int value) {
        dest[offset] = (byte) (value >>> 24);
        dest[offset + 1] = (byte) (value >>> 16);
        dest[offset + 2] = (byte) (value >>> 8);
        dest[offset + 3] = (byte) value;
    }

    private static byte[] pkcs7Pad(byte[] data) {
        int pad = BLOCK - (data.length % BLOCK);
        byte[] out = new byte[data.length + pad];
        System.arraycopy(data, 0, out, 0, data.length);
        for (int i = data.length; i < out.length; i++) {
            out[i] = (byte) pad;
        }
        return out;
    }

    private static byte[] pkcs7Unpad(byte[] data) {
        if (data.length == 0) {
            throw new IllegalArgumentException("SM4 明文填充不合法");
        }
        int pad = data[data.length - 1] & 0xff;
        if (pad < 1 || pad > BLOCK || pad > data.length) {
            throw new IllegalArgumentException("SM4 明文填充不合法");
        }
        for (int i = data.length - pad; i < data.length; i++) {
            if ((data[i] & 0xff) != pad) {
                throw new IllegalArgumentException("SM4 明文填充不合法");
            }
        }
        byte[] out = new byte[data.length - pad];
        System.arraycopy(data, 0, out, 0, out.length);
        return out;
    }

    private static void requireIv(byte[] iv) {
        if (iv.length != BLOCK) {
            throw new IllegalArgumentException("SM4 的 IV 必须是 16 字节");
        }
    }
}
