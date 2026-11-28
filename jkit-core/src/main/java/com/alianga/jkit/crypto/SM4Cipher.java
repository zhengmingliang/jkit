package com.alianga.jkit.crypto;

/**
 * SM4 分组密码，对齐 GM/T 0002。密钥 16 字节。
 * 静态入口保持原签名：{@link #encrypt(byte[], byte[], byte[])} 使用 PKCS7 填充，
 * {@code iv} 为空时走 ECB，否则走 CBC。
 * 重复加解密推荐实例化 {@link #SM4Cipher(byte[])}：构造时完成一次 32 轮密钥扩展，
 * 之后每个分组不再重复扩展，吞吐与 BouncyCastle 的有状态用法持平。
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

    /** 实例持有 32 轮轮密钥，只读，线程安全。 */
    private final int[] rk;

    /**
     * 新增：有状态用法。构造即完成密钥扩展，适合同一密钥重复加解密的场景。
     *
     * @param key 16 字节密钥
     */
    public SM4Cipher(byte[] key) {
        if (key == null || key.length != BLOCK) {
            throw new IllegalArgumentException("SM4 密钥必须是 16 字节");
        }
        this.rk = roundKeys(key);
    }

    /**
     * 加密一个 16 字节分组，不做填充。
     *
     * @param block 16 字节明文
     * @return 16 字节密文
     */
    public byte[] encryptBlock(byte[] block) {
        return blockCrypt(requireBlock(block), rk, true);
    }

    /**
     * 解密一个 16 字节分组，不做填充。
     *
     * @param block 16 字节密文
     * @return 16 字节明文
     */
    public byte[] decryptBlock(byte[] block) {
        return blockCrypt(requireBlock(block), rk, false);
    }

    /**
     * PKCS7 + ECB 批量加密，等价于静态 {@link #encrypt(byte[], byte[], byte[])} 传空 IV。
     *
     * @param data 明文
     * @return 密文
     */
    public byte[] encryptEcb(byte[] data) {
        return pkcs7Crypt(data, null, rk, true);
    }

    /**
     * PKCS7 + ECB 批量解密。
     *
     * @param data 密文
     * @return 明文
     */
    public byte[] decryptEcb(byte[] data) {
        return pkcs7Crypt(data, null, rk, false);
    }

    /**
     * PKCS7 + CBC 批量加密。
     *
     * @param iv   16 字节 IV
     * @param data 明文
     * @return 密文
     */
    public byte[] encryptCbc(byte[] iv, byte[] data) {
        return pkcs7Crypt(data, requireIv(iv), rk, true);
    }

    /**
     * PKCS7 + CBC 批量解密。
     *
     * @param iv   16 字节 IV
     * @param data 密文
     * @return 明文
     */
    public byte[] decryptCbc(byte[] iv, byte[] data) {
        return pkcs7Crypt(data, requireIv(iv), rk, false);
    }

    /**
     * 加密一个 16 字节分组，不做填充。
     *
     * @param key   16 字节密钥
     * @param block 16 字节明文
     * @return 16 字节密文
     */
    public static byte[] encryptBlock(byte[] key, byte[] block) {
        requireKey(key);
        return blockCrypt(requireBlock(block), roundKeys(key), true);
    }

    /**
     * 解密一个 16 字节分组，不做填充。
     *
     * @param key   16 字节密钥
     * @param block 16 字节密文
     * @return 16 字节明文
     */
    public static byte[] decryptBlock(byte[] key, byte[] block) {
        requireKey(key);
        return blockCrypt(requireBlock(block), roundKeys(key), false);
    }

    /**
     * PKCS7 加密。{@code iv} 为空走 ECB，否则走 CBC，IV 必须是 16 字节。
     * 密钥扩展只做一次，与分块数量无关。
     *
     * @param key  16 字节密钥
     * @param iv   CBC 的 IV，ECB 传 {@code null}
     * @param data 明文
     * @return 密文
     */
    public static byte[] encrypt(byte[] key, byte[] iv, byte[] data) {
        requireKey(key);
        return pkcs7Crypt(data, iv == null ? null : requireIv(iv), roundKeys(key), true);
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
        requireKey(key);
        return pkcs7Crypt(data, iv == null ? null : requireIv(iv), roundKeys(key), false);
    }

    private static byte[] pkcs7Crypt(byte[] data, byte[] iv, int[] rk, boolean encrypt) {
        if (encrypt) {
            byte[] plain = data == null ? new byte[0] : data;
            byte[] padded = pkcs7Pad(plain);
            byte[] out = new byte[padded.length];
            if (iv == null) {
                ecbLoop(padded, out, rk, true);
            } else {
                cbcEncrypt(padded, out, iv, rk);
            }
            return out;
        }
        if (data == null || data.length == 0 || data.length % BLOCK != 0) {
            throw new IllegalArgumentException("SM4 密文长度必须是 16 的倍数");
        }
        byte[] out = new byte[data.length];
        if (iv == null) {
            ecbLoop(data, out, rk, false);
        } else {
            cbcDecrypt(data, out, iv, rk);
        }
        return pkcs7Unpad(out);
    }

    /** ECB 循环：密钥扩展已完成，逐分组就地变换。 */
    private static void ecbLoop(byte[] in, byte[] out, int[] rk, boolean encrypt) {
        int[] x = new int[36];
        for (int offset = 0; offset < in.length; offset += BLOCK) {
            x[0] = word(in, offset);
            x[1] = word(in, offset + 4);
            x[2] = word(in, offset + 8);
            x[3] = word(in, offset + 12);
            rounds(x, rk, encrypt);
            put(out, offset, x[35]);
            put(out, offset + 4, x[34]);
            put(out, offset + 8, x[33]);
            put(out, offset + 12, x[32]);
        }
    }

    private static void cbcEncrypt(byte[] in, byte[] out, byte[] iv, int[] rk) {
        int[] x = new int[36];
        int c0 = word(iv, 0);
        int c1 = word(iv, 4);
        int c2 = word(iv, 8);
        int c3 = word(iv, 12);
        for (int offset = 0; offset < in.length; offset += BLOCK) {
            x[0] = word(in, offset) ^ c0;
            x[1] = word(in, offset + 4) ^ c1;
            x[2] = word(in, offset + 8) ^ c2;
            x[3] = word(in, offset + 12) ^ c3;
            rounds(x, rk, true);
            c0 = x[35];
            c1 = x[34];
            c2 = x[33];
            c3 = x[32];
            put(out, offset, c0);
            put(out, offset + 4, c1);
            put(out, offset + 8, c2);
            put(out, offset + 12, c3);
        }
    }

    private static void cbcDecrypt(byte[] in, byte[] out, byte[] iv, int[] rk) {
        int[] x = new int[36];
        int p0 = word(iv, 0);
        int p1 = word(iv, 4);
        int p2 = word(iv, 8);
        int p3 = word(iv, 12);
        for (int offset = 0; offset < in.length; offset += BLOCK) {
            int c0 = word(in, offset);
            int c1 = word(in, offset + 4);
            int c2 = word(in, offset + 8);
            int c3 = word(in, offset + 12);
            x[0] = c0;
            x[1] = c1;
            x[2] = c2;
            x[3] = c3;
            rounds(x, rk, false);
            put(out, offset, x[35] ^ p0);
            put(out, offset + 4, x[34] ^ p1);
            put(out, offset + 8, x[33] ^ p2);
            put(out, offset + 12, x[32] ^ p3);
            p0 = c0;
            p1 = c1;
            p2 = c2;
            p3 = c3;
        }
    }

    /** 32 轮迭代，加密用 rk 正序，解密用 rk 逆序。 */
    private static void rounds(int[] x, int[] rk, boolean encrypt) {
        for (int i = 0; i < 32; i++) {
            int k = encrypt ? rk[i] : rk[31 - i];
            x[i + 4] = x[i] ^ t(x[i + 1] ^ x[i + 2] ^ x[i + 3] ^ k);
        }
    }

    private static byte[] blockCrypt(byte[] block, int[] rk, boolean encrypt) {
        int[] x = new int[36];
        for (int i = 0; i < 4; i++) {
            x[i] = word(block, i * 4);
        }
        rounds(x, rk, encrypt);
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

    private static void requireKey(byte[] key) {
        if (key == null || key.length != BLOCK) {
            throw new IllegalArgumentException("SM4 密钥必须是 16 字节");
        }
    }

    private static byte[] requireBlock(byte[] block) {
        if (block == null || block.length != BLOCK) {
            throw new IllegalArgumentException("SM4 分组必须是 16 字节");
        }
        return block;
    }

    private static byte[] requireIv(byte[] iv) {
        if (iv == null || iv.length != BLOCK) {
            throw new IllegalArgumentException("SM4 的 IV 必须是 16 字节");
        }
        return iv;
    }
}
