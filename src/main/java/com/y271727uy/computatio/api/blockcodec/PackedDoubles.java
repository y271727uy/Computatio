package com.y271727uy.computatio.api.blockcodec;

import com.y271727uy.computatio.algorithm.blockcodec.DoubleBlockCodec;

import java.util.Objects;

/**
 * Immutable compressed {@code double[]} that restores every value within a chosen absolute error. Never use it for
 * amounts that must be exact.
 *
 * <p>Blocks of 128 values use as many 4-bit layers as the error needs; every layer divides the error by about 16.
 * Blocks that cannot meet it, including those with NaN or infinities, are stored unchanged.</p>
 */
public final class PackedDoubles {
    private final DoubleBlockCodec codec;

    private PackedDoubles(DoubleBlockCodec codec) {
        this.codec = codec;
    }

    /**
     * @param tolerance largest allowed absolute difference of any restored value, finite and not negative. With zero
     *                  every value is restored equal by {@code ==}, though the sign of a zero may be lost
     */
    public static PackedDoubles pack(double[] values, double tolerance) {
        Objects.requireNonNull(values, "values");
        if (!(tolerance >= 0) || Double.isInfinite(tolerance)) {
            throw new IllegalArgumentException("tolerance must be finite and not negative");
        }
        return new PackedDoubles(DoubleBlockCodec.pack(values, tolerance));
    }

    /** Restores {@link #toBytes}; throws {@link IllegalArgumentException} when the length or structure is wrong. */
    public static PackedDoubles fromBytes(byte[] bytes) {
        return new PackedDoubles(DoubleBlockCodec.fromBytes(Objects.requireNonNull(bytes, "bytes")));
    }

    public int size() {
        return codec.size();
    }

    /** One value; decodes its whole block. Use {@link #unpack()} to read many. */
    public double get(int index) {
        return codec.get(Objects.checkIndex(index, codec.size()));
    }

    public double[] unpack() {
        return codec.unpack();
    }

    /**
     * A rougher preview from the first {@code layers} layers of every block, without the tolerance guarantee. Zero
     * layers give the middle of each block's range; unchanged blocks are always exact.
     */
    public double[] unpackPreview(int layers) {
        if (layers < 0) throw new IllegalArgumentException("layers must not be negative");
        return codec.unpack(layers);
    }

    /** Length of {@link #toBytes}. */
    public int byteSize() {
        return codec.byteSize();
    }

    public byte[] toBytes() {
        return codec.toBytes();
    }
}
