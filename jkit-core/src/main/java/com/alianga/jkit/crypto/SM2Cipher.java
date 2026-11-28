package com.alianga.jkit.crypto;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * SM2 公钥加密，密文采用 GM/T 0009 的 C1C3C2：C1 为未压缩点 {@code 04||X||Y}。
 * 公钥可以是 64 字节 {@code X||Y}，或 65 字节且以 {@code 04} 开头。私钥是 32 字节。
 *
 * <p>点乘采用 Jacobian 射影坐标 + wNAF 窗口 + sm2p256v1 素数 Barrett 约减，
 * 避免逐次仿射求逆。同一密钥对反复加解密时用 {@link #SM2Cipher(byte[], byte[])}
 * 构造实例：公钥的 wNAF 奇倍数表只在构造时建一次，加密路径全部走混合坐标加法。
 * 静态入口签名保持不变，行为与旧版逐字节一致。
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

    /** sm2p256v1 素数 P = 2^256 − 2^224 + 2^192 + 2^96 − 1，Barrett 约减用 μ = 2^512 / P。 */
    private static final BigInteger BARRETT_MU = BigInteger.ONE.shiftLeft(512).divide(P);

    /** 固定基点 G 的 wNAF 窗口宽度与奇倍数表（懒加载，进程内只建一次）。 */
    private static final int FIXED_W = 5;
    private static final int FIXED_ENTRIES = 1 << (FIXED_W - 2);

    /** 运行时动态建表的窗口宽度（表构建含求逆，窗口取小以平衡开销）。 */
    private static final int DYNAMIC_W = 4;

    /** 实例预计算表可以承受一次性建表成本，窗口取大减少主循环加法次数。 */
    private static final int INSTANCE_W = 5;

    /** 实例持有的私钥（仅公钥构造时为 null）与公钥 wNAF 奇倍数表，只读，线程安全。 */
    private final BigInteger d;
    private final BigInteger[] tableX;
    private final BigInteger[] tableY;
    private final int tableW;

    /**
     * 新增：以私钥 + 公钥构造实例。公钥 wNAF 预计算表在构造时完成一次，
     * 之后 {@link #encrypt(byte[])} 每次调用都走固定基点乘法，适合高频加密场景。
     *
     * @param privateKey 32 字节私钥
     * @param publicKey  64 或 65 字节公钥
     */
    public SM2Cipher(byte[] privateKey, byte[] publicKey) {
        this(privateScalar(privateKey), decodePublic(publicKey));
    }

    /**
     * 新增：仅以公钥构造实例（只加密不解密）。
     *
     * @param publicKey 64 或 65 字节公钥
     */
    public SM2Cipher(byte[] publicKey) {
        this(null, decodePublic(publicKey));
    }

    private SM2Cipher(BigInteger d, Point pub) {
        BigInteger[][] table = buildTable(pub, INSTANCE_W);
        this.d = d;
        this.tableX = table[0];
        this.tableY = table[1];
        this.tableW = INSTANCE_W;
    }

    /**
     * 实例加密：走预计算表，性能优于每次建表的静态入口。
     *
     * @param message 明文
     * @return C1C3C2
     */
    public byte[] encrypt(byte[] message) {
        return encryptWithTable(tableX, tableY, tableW, message);
    }

    /**
     * 实例解密。
     *
     * @param cipher C1C3C2
     * @return 明文
     */
    public byte[] decrypt(byte[] cipher) {
        if (d == null) {
            throw new IllegalArgumentException("仅公钥构造的实例不能解密");
        }
        return decrypt(d, cipher);
    }

    /**
     * 由私钥推出未压缩公钥（65 字节）。
     *
     * @param privateKey 32 字节私钥
     * @return {@code 04||X||Y}
     */
    public static byte[] derivePublic(byte[] privateKey) {
        BigInteger d = privateScalar(privateKey);
        return encodePoint(fixedBase(d));
    }

    /**
     * @param publicKey 64 或 65 字节公钥
     * @param message   明文
     * @return C1C3C2
     */
    public static byte[] encrypt(byte[] publicKey, byte[] message) {
        Point pub = decodePublic(publicKey);
        BigInteger[][] table = buildTable(pub, DYNAMIC_W);
        return encryptWithTable(table[0], table[1], DYNAMIC_W, message);
    }

    /**
     * @param privateKey 32 字节私钥
     * @param cipher     C1C3C2
     * @return 明文
     */
    public static byte[] decrypt(byte[] privateKey, byte[] cipher) {
        return decrypt(privateScalar(privateKey), cipher);
    }

    static byte[] encryptWithK(Point pub, byte[] message, BigInteger k) {
        BigInteger[][] table = buildTable(pub, DYNAMIC_W);
        return encryptWithK(table[0], table[1], DYNAMIC_W, message, k);
    }

    private static byte[] encryptWithTable(BigInteger[] xs, BigInteger[] ys, int w, byte[] message) {
        byte[] plain = message == null ? new byte[0] : message;
        while (true) {
            BigInteger k = randomK();
            byte[] cipher = encryptWithK(xs, ys, w, plain, k);
            if (cipher != null) {
                return cipher;
            }
        }
    }

    private static byte[] encryptWithK(BigInteger[] xs, BigInteger[] ys, int w,
                                       byte[] message, BigInteger k) {
        Point c1 = fixedBase(k);
        Point shared = tableMultiply(xs, ys, w, k);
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

    private static byte[] decrypt(BigInteger d, byte[] cipher) {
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
        Point shared = dynamicMultiply(c1, d);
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

    /** 固定基点 G 的乘法，走进程级共享的 wNAF 预计算表。 */
    private static Point fixedBase(BigInteger k) {
        BigInteger scalar = k.mod(N);
        if (scalar.signum() == 0) {
            throw new IllegalArgumentException("SM2 点乘结果是无穷远点");
        }
        return normalize(multiplyTable(FixedTable.XS, FixedTable.YS, FIXED_W, scalar));
    }

    /** 运行时点（公钥、C1）的乘法：按窗口宽度临时建表再乘。 */
    private static Point dynamicMultiply(Point point, BigInteger k) {
        BigInteger scalar = k.mod(N);
        if (scalar.signum() == 0) {
            throw new IllegalArgumentException("SM2 点乘结果是无穷远点");
        }
        BigInteger[][] table = buildTable(point, DYNAMIC_W);
        return normalize(multiplyTable(table[0], table[1], DYNAMIC_W, scalar));
    }

    /** 用已建好的奇倍数表（entries[i] = (2i+1)·基点）执行 wNAF 标量乘。 */
    private static Point tableMultiply(BigInteger[] xs, BigInteger[] ys, int w, BigInteger k) {
        BigInteger scalar = k.mod(N);
        if (scalar.signum() == 0) {
            throw new IllegalArgumentException("SM2 点乘结果是无穷远点");
        }
        return normalize(multiplyTable(xs, ys, w, scalar));
    }

    private static Jac multiplyTable(BigInteger[] xs, BigInteger[] ys, int w, BigInteger scalar) {
        int[] digits = wnaf(scalar, w);
        Jac r = null;
        for (int i = digits.length - 1; i >= 0; i--) {
            // 每个位先倍乘一次再叠加数字（首个非零位之前 r 为空，跳过倍乘）
            if (r != null) {
                r = dbl(r);
            }
            int digit = digits[i];
            if (digit != 0) {
                int idx = (Math.abs(digit) - 1) >> 1;
                BigInteger tx = xs[idx];
                BigInteger ty = digit > 0 ? ys[idx] : reduce(ys[idx].negate());
                r = r == null ? new Jac(tx, ty, BigInteger.ONE) : mixedAdd(r, tx, ty);
            }
        }
        return r;
    }

    /** wNAF 数字：每比特一位，取值 {0, ±1, ±3, …, ±(2^(w-1)−1)} 的奇数。 */
    private static int[] wnaf(BigInteger k, int w) {
        int[] digits = new int[k.bitLength() + 1];
        int width = 1 << w;
        int half = width >> 1;
        BigInteger value = k;
        int i = 0;
        while (value.signum() > 0) {
            if (value.testBit(0)) {
                int digit = value.intValue() & (width - 1);
                if (digit >= half) {
                    digit -= width;
                }
                digits[i] = digit;
                value = value.subtract(BigInteger.valueOf(digit));
            }
            value = value.shiftRight(1);
            i++;
        }
        return digits;
    }

    /** 建奇倍数表：entries[i] = (2i+1)·p，仿射坐标输出。 */
    private static BigInteger[][] buildTable(Point p, int w) {
        int entries = 1 << (w - 2);
        BigInteger[] xs = new BigInteger[entries];
        BigInteger[] ys = new BigInteger[entries];
        Point two = normalize(dbl(new Jac(p.x, p.y, BigInteger.ONE)));
        Jac acc = new Jac(p.x, p.y, BigInteger.ONE);
        xs[0] = p.x;
        ys[0] = p.y;
        for (int i = 1; i < entries; i++) {
            acc = mixedAdd(acc, two.x, two.y);
            Point e = normalize(acc);
            xs[i] = e.x;
            ys[i] = e.y;
        }
        return new BigInteger[][]{xs, ys};
    }

    /** 固定基点 G 的 wNAF 奇倍数表，类初始化时构建一次。 */
    private static final class FixedTable {
        static final BigInteger[] XS;
        static final BigInteger[] YS;

        static {
            BigInteger[][] table = buildTable(G, FIXED_W);
            XS = table[0];
            YS = table[1];
        }
    }

    /**
     * Barrett 约减到 [0, P)。输入约束：非负部分 < 2^512（两个已约减值的乘积），
     * 负数只来自已约减值的减法。比 BigInteger.mod 的除法快约一倍。
     */
    private static BigInteger reduce(BigInteger value) {
        BigInteger x = value;
        while (x.signum() < 0) {
            x = x.add(P);
        }
        if (x.bitLength() <= 256) {
            if (x.compareTo(P) >= 0) {
                x = x.subtract(P);
            }
            return x;
        }
        BigInteger q = x.shiftRight(256).multiply(BARRETT_MU).shiftRight(256);
        BigInteger r = x.subtract(q.multiply(P));
        while (r.signum() < 0) {
            r = r.add(P);
        }
        while (r.compareTo(P) >= 0) {
            r = r.subtract(P);
        }
        return r;
    }

    /**
     * Jacobian 倍点（a = −3 曲线）：M = 3(X−Z²)(X+Z²)，
     * X3 = M² − 2S，Y3 = M(S − X3) − 8Y⁴，Z3 = 2YZ。
     */
    private static Jac dbl(Jac p) {
        if (p.z.signum() == 0) {
            return p;
        }
        BigInteger z2 = reduce(p.z.multiply(p.z));
        BigInteger m = reduce(BigInteger.valueOf(3).multiply(
                reduce(reduce(p.x.subtract(z2)).multiply(reduce(p.x.add(z2))))));
        BigInteger y2 = reduce(p.y.multiply(p.y));
        BigInteger s = reduce(reduce(p.x.multiply(y2)).shiftLeft(2));
        BigInteger x3 = reduce(m.multiply(m).subtract(s.shiftLeft(1)));
        BigInteger y4 = reduce(y2.multiply(y2));
        BigInteger y3 = reduce(m.multiply(reduce(s.subtract(x3))).subtract(y4.shiftLeft(3)));
        BigInteger z3 = reduce(p.y.shiftLeft(1).multiply(p.z));
        return new Jac(x3, y3, z3);
    }

    /**
     * Jacobian + 仿射混合加法（Z2 = 1）：U2 = X2·Z1²，S2 = Y2·Z1³，
     * H = U2 − X1，R = S2 − Y1，X3 = R² − H³ − 2X1·H²，
     * Y3 = R(X1·H² − X3) − Y1·H³，Z3 = Z1·H。
     * 自加退化为倍点，互逆点得到无穷远点。
     */
    private static Jac mixedAdd(Jac p, BigInteger x2, BigInteger y2) {
        if (p.z.signum() == 0) {
            return new Jac(x2, y2, BigInteger.ONE);
        }
        BigInteger z2 = reduce(p.z.multiply(p.z));
        BigInteger u2 = reduce(x2.multiply(z2));
        // 三个因子连乘可达 2^768，超出 Barrett μ 的 2^512 校准域，必须逐级约减
        BigInteger s2 = reduce(reduce(y2.multiply(z2)).multiply(p.z));
        if (p.x.equals(u2)) {
            if (p.y.equals(s2)) {
                return dbl(p);
            }
            return new Jac(BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);
        }
        BigInteger h = reduce(u2.subtract(p.x));
        BigInteger r = reduce(s2.subtract(p.y));
        BigInteger hh = reduce(h.multiply(h));
        BigInteger hhh = reduce(hh.multiply(h));
        BigInteger v = reduce(p.x.multiply(hh));
        BigInteger x3 = reduce(r.multiply(r).subtract(hhh).subtract(v.shiftLeft(1)));
        BigInteger y3 = reduce(reduce(r.multiply(reduce(v.subtract(x3))))
                .subtract(reduce(p.y.multiply(hhh))));
        BigInteger z3 = reduce(p.z.multiply(h));
        return new Jac(x3, y3, z3);
    }

    /** Jacobian 转仿射，一次求逆。无穷远点抛异常，对齐旧版行为。 */
    private static Point normalize(Jac p) {
        if (p.z.signum() == 0) {
            throw new IllegalArgumentException("SM2 点乘结果是无穷远点");
        }
        BigInteger zInv = p.z.modInverse(P);
        BigInteger zInv2 = reduce(zInv.multiply(zInv));
        BigInteger x = reduce(p.x.multiply(zInv2));
        BigInteger y = reduce(reduce(p.y.multiply(zInv2)).multiply(zInv));
        return new Point(x, y);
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

    /** Jacobian 射影坐标点，仿射坐标为 (x/z², y/z³)，z 为 0 表示无穷远点。 */
    private static final class Jac {
        final BigInteger x;
        final BigInteger y;
        final BigInteger z;

        Jac(BigInteger x, BigInteger y, BigInteger z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
