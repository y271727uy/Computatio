package com.y271727uy.computatio.algorithm.blockcodec;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Lossy blocks of 128 doubles that share one power-of-two scale. A block keeps the distance of each value from the
 * middle of the block's range as a signed base-16 number and stores it one digit layer at a time, most significant
 * first; each layer takes 64 bytes and divides the error by 16.
 *
 * <p>One outlier would spoil the shared scale, so a block may first be rotated by a Walsh-Hadamard transform, which
 * spreads the outlier over all 128 values. The encoder uses the fewest layers that meet the tolerance, rotated only
 * when that saves a layer. It decodes every attempt with the real decoder, so rounding is covered by the check, and
 * a block that never meets the tolerance (or holds NaN or an infinity) is stored as it is.</p>
 */
public final class DoubleBlockCodec {
    private static final int BLOCK = 128;
    /** 12 digits keep the scaled integers below 2^53, where doubles are exact. */
    private static final int MAX_LAYERS = 12;
    private static final int LAYER_BYTES = BLOCK / 2;
    private static final int ROTATED = 0x10;
    private static final int RAW = 0x20;
    /** Mode, scale exponent, middle. */
    private static final int HEADER = 1 + 2 + 4;
    private static final byte FORMAT = 2;
    private static final int PREFIX = 1 + 4;

    private final int size;
    private final int[] starts;
    /** The serialized form; blocks are decoded straight from it. */
    private final byte[] bytes;

    private DoubleBlockCodec(int size, int[] starts, byte[] bytes) {
        this.size = size;
        this.starts = starts;
        this.bytes = bytes;
    }

    public static DoubleBlockCodec pack(double[] values, double tolerance) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(PREFIX + values.length);
        out.writeBytes(ByteBuffer.allocate(PREFIX).put(FORMAT).putInt(values.length).array());
        int[] starts = new int[blocks(values.length)];
        for (int block = 0; block < starts.length; block++) {
            starts[block] = out.size();
            int from = block * BLOCK;
            out.writeBytes(encode(Arrays.copyOfRange(values, from, Math.min(from + BLOCK, values.length)), tolerance));
        }
        return new DoubleBlockCodec(values.length, starts, out.toByteArray());
    }

    public int size() { return size; }

    public double get(int index) {
        double[] block = new double[BLOCK];
        decode(bytes, starts[index / BLOCK], count(index / BLOCK), MAX_LAYERS, block);
        return block[index % BLOCK];
    }

    /** Decodes at most {@code layers} digit layers of every block. */
    public double[] unpack(int layers) {
        double[] values = new double[size];
        double[] block = new double[BLOCK];
        for (int i = 0; i < starts.length; i++) {
            decode(bytes, starts[i], count(i), layers, block);
            System.arraycopy(block, 0, values, i * BLOCK, count(i));
        }
        return values;
    }

    public double[] unpack() { return unpack(MAX_LAYERS); }

    public int byteSize() { return bytes.length; }

    public byte[] toBytes() { return bytes.clone(); }

    public static DoubleBlockCodec fromBytes(byte[] source) {
        if (source.length < PREFIX || source[0] != FORMAT) throw new IllegalArgumentException("Not packed doubles");
        byte[] bytes = source.clone();
        int size = ByteBuffer.wrap(bytes).getInt(1);
        if (size < 0 || blocks(size) > bytes.length) throw new IllegalArgumentException("Damaged packed doubles");
        int[] starts = new int[blocks(size)];
        long at = PREFIX;
        for (int block = 0; block < starts.length; block++) {
            if (at >= bytes.length) throw new IllegalArgumentException("Damaged packed doubles");
            starts[block] = (int) at;
            int mode = bytes[(int) at];
            boolean valid = mode == RAW || (mode & ~(ROTATED | 0x0F)) == 0 && (mode & 0x0F) <= MAX_LAYERS;
            if (!valid) throw new IllegalArgumentException("Damaged packed doubles");
            at += mode == RAW ? 1 + 8L * Math.min(BLOCK, size - block * BLOCK)
                    : HEADER + (long) LAYER_BYTES * (mode & 0x0F);
        }
        if (at != bytes.length) throw new IllegalArgumentException("Damaged packed doubles");
        return new DoubleBlockCodec(size, starts, bytes);
    }

    private static int blocks(int size) { return (int) ((size + BLOCK - 1L) / BLOCK); }

    private int count(int block) { return Math.min(BLOCK, size - block * BLOCK); }

    private static byte[] encode(double[] values, double tolerance) {
        double min = values[0], max = min;
        boolean finite = true;
        for (double value : values) {
            finite &= Double.isFinite(value);
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        if (finite) {
            float middle = (float) (min / 2 + max / 2);
            if (Float.isInfinite(middle)) middle = 0;
            double[] plain = new double[BLOCK];
            for (int i = 0; i < values.length; i++) plain[i] = values[i] - middle;
            double[] rotated = plain.clone();
            rotate(rotated);
            int plainExponent = exponent(plain), rotatedExponent = exponent(rotated);
            double[] decoded = new double[BLOCK];
            for (int layers = 0; layers <= MAX_LAYERS; layers++) {
                byte[] block = layers(plain, plainExponent, middle, layers, 0);
                if (fits(block, values, tolerance, decoded)) return block;
                if (layers == 0 || rotatedExponent == Integer.MAX_VALUE) continue;
                block = layers(rotated, rotatedExponent, middle, layers, ROTATED);
                if (fits(block, values, tolerance, decoded)) return block;
            }
        }
        ByteBuffer raw = ByteBuffer.allocate(1 + 8 * values.length).put((byte) RAW);
        for (double value : values) raw.putDouble(value);
        return raw.array();
    }

    private static boolean fits(byte[] block, double[] values, double tolerance, double[] decoded) {
        decode(block, 0, values.length, MAX_LAYERS, decoded);
        for (int i = 0; i < values.length; i++) if (!(Math.abs(values[i] - decoded[i]) <= tolerance)) return false;
        return true;
    }

    /** The least e with |v| <= 7 * 2^e for all values, or MAX_VALUE when the transform overflowed. */
    private static int exponent(double[] values) {
        double max = 0;
        for (double value : values) {
            if (!Double.isFinite(value)) return Integer.MAX_VALUE;
            max = Math.max(max, Math.abs(value));
        }
        if (max == 0) return 0;
        int exponent = Math.getExponent(max) - 2;
        return max > Math.scalb(7.0, exponent) ? exponent + 1 : exponent;
    }

    private static byte[] layers(double[] values, int exponent, float middle, int layers, int flags) {
        byte[] block = new byte[HEADER + LAYER_BYTES * layers];
        ByteBuffer.wrap(block).put((byte) (layers | flags)).putShort((short) exponent).putFloat(middle);
        for (int i = 0; i < BLOCK; i++) {
            long rest = layers == 0 ? 0 : Math.round(Math.scalb(values[i], 4 * (layers - 1) - exponent));
            for (int layer = layers - 1; layer >= 0; layer--) {
                // The balanced digit in -8..7; what remains is divisible by 16.
                long digit = ((rest + 8) & 15) - 8;
                rest = (rest - digit) >> 4;
                block[HEADER + LAYER_BYTES * layer + (i >> 1)] |= (byte) ((digit & 15) << ((i & 1) << 2));
            }
        }
        return block;
    }

    private static void decode(byte[] bytes, int start, int count, int maxLayers, double[] out) {
        ByteBuffer in = ByteBuffer.wrap(bytes).position(start);
        int mode = in.get();
        if (mode == RAW) {
            for (int i = 0; i < count; i++) out[i] = in.getDouble();
            return;
        }
        int layers = Math.min(maxLayers, mode & 0x0F);
        int unit = in.getShort() - 4 * (layers - 1);
        float middle = in.getFloat();
        for (int i = 0; i < BLOCK; i++) {
            long scaled = 0;
            for (int layer = 0; layer < layers; layer++) {
                int digit = bytes[start + HEADER + LAYER_BYTES * layer + (i >> 1)] >> ((i & 1) << 2) & 15;
                scaled = (scaled << 4) + (digit << 28 >> 28);
            }
            out[i] = Math.scalb((double) scaled, unit);
        }
        if ((mode & ROTATED) != 0) {
            rotate(out);
            for (int i = 0; i < BLOCK; i++) out[i] /= BLOCK;
        }
        for (int i = 0; i < BLOCK; i++) out[i] += middle;
    }

    /** Unnormalized Walsh-Hadamard transform; applying it twice multiplies by {@link #BLOCK}. */
    private static void rotate(double[] values) {
        for (int half = 1; half < BLOCK; half <<= 1) {
            for (int from = 0; from < BLOCK; from += half << 1) {
                for (int i = from; i < from + half; i++) {
                    double a = values[i], b = values[i + half];
                    values[i] = a + b;
                    values[i + half] = a - b;
                }
            }
        }
    }
}
