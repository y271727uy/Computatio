package com.y271727uy.computatio.api.blockcodec;

import com.y271727uy.computatio.algorithm.blockcodec.LongBlockCodec;

import java.util.Objects;

/**
 * Immutable, exactly restorable compressed {@code long[]}. It works on blocks of 128 values and pays off when the
 * values of a block, or the steps between them, lie close together: small amounts, sorted ids, timestamps. Random
 * 64-bit values take slightly more space than the plain array.
 */
public final class PackedLongs {
    private final LongBlockCodec codec;

    private PackedLongs(LongBlockCodec codec) {
        this.codec = codec;
    }

    public static PackedLongs pack(long[] values) {
        return new PackedLongs(LongBlockCodec.pack(Objects.requireNonNull(values, "values")));
    }

    /** Restores {@link #toBytes}; throws {@link IllegalArgumentException} when the length or structure is wrong. */
    public static PackedLongs fromBytes(byte[] bytes) {
        return new PackedLongs(LongBlockCodec.fromBytes(Objects.requireNonNull(bytes, "bytes")));
    }

    public int size() {
        return codec.size();
    }

    /** One value; reads up to 128 packed values. Use {@link #unpack} to read many. */
    public long get(int index) {
        return codec.get(Objects.checkIndex(index, codec.size()));
    }

    public long[] unpack() {
        return codec.unpack();
    }

    /** Length of {@link #toBytes}. */
    public long byteSize() {
        return codec.byteSize();
    }

    public byte[] toBytes() {
        return codec.toBytes();
    }
}
