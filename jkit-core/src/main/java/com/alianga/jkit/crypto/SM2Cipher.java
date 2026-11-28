package com.alianga.jkit.crypto;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * SM2 公钥加密，密文采用 GM/T 0009 的 C1C3C2：C1 为未压缩点 {@code 04||X||Y}。
 * 公钥可以是 64 字节 {@code X||Y}，或 65 字节且以 {@code 04} 开头。私钥是 32 字节。
 *
 * @author 郑明亮
 */
public final class SM2Cipher {
    private static final BigInteger P = new BigInteger(
            "FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFF", 16);
    private static final BigInteger A = new BigInteger(
            "FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF00000000FFFFFFFFFFFFFFFC", 16);
    private static final BigInteger N = new BigInteger(
            "FFFFFFFEFFFFFFFFFFFFFFFFFFFFFFFF7203DF6B21C6052B53BBF40939D54123", 16);
    private static final BigInteger GX = new BigInteger(
            "32C4AE2C1F1981195F9904466A39C9948FE30BBFF2660BE1715A4589334C74C7", 16);
    private static final BigInteger GY = new BigInteger(
            "BC3736A2F4F6779C59BDCEE36B692153D0A9877CC62A474002DF32E52139F0A0", 16);
    private static final Point G = new Point(GX, GY);
    private static final SecureRandom RANDOM = new SecureRandom();

    private SM2Cipher() {
    }

    /**
     * 由私钥推出未压缩公钥（65 字节）。
     *
     * @param privateKey 32 字节私钥
     * @return {@code 04||X||Y}
     */
    public static byte[] derivePublic(byte[] privateKey) {
        BigInteger d = privateScalar(privateKey);
        return encodePoint(multiply(G, d));
    }

    /**
     * @param publicKey 64 或 65 字节公钥
     * @param message   明文
     * @return C1C3C2
     */
    public static byte[] encrypt(byte[] publicKey, byte[] message) {
        byte[] plain = message == null ? new byte[0] : message;
        Point pub = decodePublic(publicKey);
        while (true) {
            BigInteger k = randomK();
            byte[] cipher = encryptWithK(pub, plain, k);
            if (cipher != null) {
                return cipher;
            }
        }
    }

    /**
     * @param privateKey 32 字节私钥
     * @param cipher     C1C3C2
     * @return 明文
     */
    public static byte[] decrypt(byte[] privateKey, byte[] cipher) {
        if (cipher == null || cipher.length < 65 + 32) {
            throw new IllegalArgumentException("SM2 密文太短");
        }
        if (cipher[0] != 0x04) {
            throw new IllegalArgumentException("SM2 密文的 C1 需要以 04 开头");
        }
        Point c1 = decodePoint(cipher, 0);
        int c2Len = cipher.length - 65 - 32;
        byte[] c3 = Arrays.copyOfRange(cipher, 65, 97);
        byte[] c2 = Arrays.copyOfRange(cipher, 97, cipher.length);
        BigInteger d = privateScalar(privateKey);
        Point shared = multiply(c1, d);
        byte[] t = kdf(concat(fixed(shared.x), fixed(shared.y)), c2Len);
        if (allZero(t)) {
            throw new IllegalArgumentException("SM2 解密失败");
        }
        byte[] plain = xor(c2, t);
        byte[] expect = SM3Digest.digest(concat(fixed(shared.x), plain, fixed(shared.y)));
        if (!Arrays.equals(expect, c3)) {
            throw new IllegalArgumentException("SM2 密文校验失败，确认私钥和密文格式是 C1C3C2");
        }
        return plain;
    }

    static byte[] encryptWithK(Point pub, byte[] message, BigInteger k) {
        Point c1 = multiply(G, k);
        Point shared = multiply(pub, k);
        byte[] x2 = fixed(shared.x);
        byte[] y2 = fixed(shared.y);
        byte[] t = kdf(concat(x2, y2), message.length);
        if (allZero(t)) {
            return null;
        }
        byte[] c2 = xor(message, t);
        byte[] c3 = SM3Digest.digest(concat(x2, message, y2));
        return concat(encodePoint(c1), c3, c2);
    }

    private static BigInteger randomK() {
        BigInteger k;
        do {
            k = new BigInteger(N.bitLength(), RANDOM);
        } while (k.signum() <= 0 || k.compareTo(N) >= 0);
        return k;
    }

    private static byte[] kdf(byte[] z, int length) {
        if (length == 0) {
            return new byte[0];
        }
        byte[] out = new byte[length];
        int offset = 0;
        int counter = 1;
        while (offset < length) {
            byte[] block = SM3Digest.digest(concat(z, new byte[] {
                    (byte) (counter >>> 24), (byte) (counter >>> 16),
                    (byte) (counter >>> 8), (byte) counter
            }));
            int n = Math.min(block.length, length - offset);
            System.arraycopy(block, 0, out, offset, n);
            offset += n;
            counter++;
        }
        return out;
    }

    private static Point decodePublic(byte[] raw) {
        if (raw == null) {
            throw new IllegalArgumentException("SM2 公钥不能为空");
        }
        if (raw.length == 65 && raw[0] == 0x04) {
            return decodePoint(raw, 0);
        }
        if (raw.length == 64) {
            byte[] wrapped = new byte[65];
            wrapped[0] = 0x04;
            System.arraycopy(raw, 0, wrapped, 1, 64);
            return decodePoint(wrapped, 0);
        }
        throw new IllegalArgumentException("SM2 公钥应为 64 字节 X||Y，或 65 字节且以 04 开头");
    }

    private static Point decodePoint(byte[] raw, int offset) {
        if (raw[offset] != 0x04) {
            throw new IllegalArgumentException("SM2 点需要未压缩格式");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(raw, offset + 1, offset + 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(raw, offset + 33, offset + 65));
        if (!onCurve(x, y)) {
            throw new IllegalArgumentException("SM2 公钥不在曲线上");
        }
        return new Point(x, y);
    }

    private static boolean onCurve(BigInteger x, BigInteger y) {
        BigInteger left = y.modPow(BigInteger.valueOf(2), P);
        BigInteger right = x.modPow(BigInteger.valueOf(3), P).add(A.multiply(x)).add(b()).mod(P);
        return left.equals(right);
    }

    private static BigInteger b() {
        return new BigInteger("28E9FA9E9D9F5E344D5A9E4BCF6509A7F39789F515AB8F92DDBCBD414D940E93", 16);
    }

    private static BigInteger privateScalar(byte[] privateKey) {
        if (privateKey == null || privateKey.length != 32) {
            throw new IllegalArgumentException("SM2 私钥必须是 32 字节");
        }
        BigInteger d = new BigInteger(1, privateKey);
        if (d.signum() <= 0 || d.compareTo(N) >= 0) {
            throw new IllegalArgumentException("SM2 私钥不在曲线阶以内");
        }
        return d;
    }

    private static byte[] encodePoint(Point point) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        System.arraycopy(fixed(point.x), 0, out, 1, 32);
        System.arraycopy(fixed(point.y), 0, out, 33, 32);
        return out;
    }

    private static byte[] fixed(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[32];
        int src = Math.max(0, raw.length - 32);
        System.arraycopy(raw, src, out, 32 - (raw.length - src), raw.length - src);
        return out;
    }

    private static Point multiply(Point point, BigInteger scalar) {
        Point result = null;
        for (int i = scalar.bitLength() - 1; i >= 0; i--) {
            if (result != null) {
                result = twice(result);
            }
            if (scalar.testBit(i)) {
                result = result == null ? point : add(result, point);
            }
        }
        if (result == null) {
            throw new IllegalArgumentException("SM2 点乘结果是无穷远点");
        }
        return result;
    }

    private static Point twice(Point p) {
        BigInteger lambda = p.x.pow(2).multiply(BigInteger.valueOf(3)).add(A)
                .multiply(p.y.shiftLeft(1).modInverse(P)).mod(P);
        BigInteger x = lambda.pow(2).subtract(p.x.shiftLeft(1)).mod(P);
        BigInteger y = lambda.multiply(p.x.subtract(x)).subtract(p.y).mod(P);
        return new Point(x, y);
    }

    private static Point add(Point p, Point q) {
        if (p.x.equals(q.x)) {
            if (!p.y.equals(q.y)) {
                throw new IllegalArgumentException("SM2 点加得到无穷远点");
            }
            return twice(p);
        }
        BigInteger lambda = q.y.subtract(p.y)
                .multiply(q.x.subtract(p.x).modInverse(P)).mod(P);
        BigInteger x = lambda.pow(2).subtract(p.x).subtract(q.x).mod(P);
        BigInteger y = lambda.multiply(p.x.subtract(x)).subtract(p.y).mod(P);
        return new Point(x, y);
    }

    private static byte[] xor(byte[] left, byte[] right) {
        byte[] out = new byte[left.length];
        for (int i = 0; i < left.length; i++) {
            out[i] = (byte) (left[i] ^ right[i]);
        }
        return out;
    }

    private static boolean allZero(byte[] data) {
        if (data.length == 0) {
            return false;
        }
        for (byte b : data) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] out = new byte[size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static final class Point {
        final BigInteger x;
        final BigInteger y;

        Point(BigInteger x, BigInteger y) {
            this.x = x;
            this.y = y;
        }
    }
}
