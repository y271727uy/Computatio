package com.y271727uy.computatio.api.amount;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Immutable non-negative magnitude in little-endian, unsigned 64-bit limbs. {@link HugeAmount} uses this beyond its
 * {@link U128} tier. Supports addition, subtraction and comparison only; the range matches BigInteger's.
 *
 * <p>Public view of {@link com.y271727uy.computatio.algorithm.amount.UnsignedLongArray}, which is adapted from
 * Bigger AE2 (MIT, see licenses/LICENSE-bigger-ae2.txt).</p>
 */
public final class UnsignedLongArray implements Comparable<UnsignedLongArray> {
    public static final UnsignedLongArray ZERO =
        new UnsignedLongArray(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.ZERO);

    private final com.y271727uy.computatio.algorithm.amount.UnsignedLongArray value;

    private UnsignedLongArray(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray value) {
        this.value = value;
    }

    static UnsignedLongArray wrap(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray value) {
        return value == com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.ZERO ? ZERO
            : new UnsignedLongArray(value);
    }

    com.y271727uy.computatio.algorithm.amount.UnsignedLongArray internal() {
        return value;
    }

    private UnsignedLongArray result(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray computed,
            UnsignedLongArray other) {
        if (computed == value) return this;
        if (other != null && computed == other.value) return other;
        return wrap(computed);
    }

    public static UnsignedLongArray fromLong(long value) {
        return wrap(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.fromLong(value));
    }

    /** Both arguments are unsigned word bit patterns, including negative Java long values. */
    public static UnsignedLongArray fromParts(long high, long low) {
        return wrap(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.fromParts(high, low));
    }

    public static UnsignedLongArray fromLimbs(long[] limbs) {
        return wrap(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.fromLimbs(limbs));
    }

    public static UnsignedLongArray fromBigInteger(BigInteger value) {
        return wrap(com.y271727uy.computatio.algorithm.amount.UnsignedLongArray.fromBigInteger(value));
    }

    public BigInteger toBigInteger() { return value.toBigInteger(); }

    public long[] toLongArray() { return value.toLongArray(); }

    /** Zero-extends the magnitude when reading an absent high limb. */
    public long limb(int index) { return value.limb(index); }

    public int bitLength() { return value.bitLength(); }

    public boolean isZero() { return value.isZero(); }

    public UnsignedLongArray add(long other) { return result(value.add(other), null); }

    public UnsignedLongArray add(UnsignedLongArray other) {
        Objects.requireNonNull(other, "other");
        return result(value.add(other.value), other);
    }

    public UnsignedLongArray subtract(long other) { return result(value.subtract(other), null); }

    public UnsignedLongArray subtract(UnsignedLongArray other) {
        Objects.requireNonNull(other, "other");
        return result(value.subtract(other.value), other);
    }

    public long toLongSaturated() { return value.toLongSaturated(); }

    @Override
    public int compareTo(UnsignedLongArray other) { return value.compareTo(other.value); }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof UnsignedLongArray magnitude && value.equals(magnitude.value);
    }

    /** Same magnitude hash as BigInteger. */
    @Override
    public int hashCode() { return value.hashCode(); }

    @Override
    public String toString() { return value.toString(); }
}
