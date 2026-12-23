package com.y271727uy.computatio.api.blockcodec;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntToLongFunction;
import org.junit.jupiter.api.Test;

class BlockCodecTest {
    private static final int[] SIZES = {0, 1, 2, 127, 128, 129, 1000};

    @Test
    void longsAreRestoredExactly() {
        Random random = new Random(5);
        for (int bits = 0; bits <= 64; bits++) {
            int shift = 64 - bits;
            IntToLongFunction signed = i -> bitsOf(random.nextLong(), shift) - (random.nextBoolean() ? 5 : 0);
            long step = signed.applyAsLong(0);
            IntToLongFunction ascending = i -> i * step + random.nextInt(3);
            for (int size : SIZES) {
                checkLongs(longs(size, signed));
                checkLongs(longs(size, ascending));
            }
        }
        checkLongs(longs(300, i -> i % 2 == 0 ? Long.MIN_VALUE : Long.MAX_VALUE));
        checkLongs(longs(300, i -> i % 3 == 0 ? Long.MIN_VALUE : i));
        checkLongs(new long[300]);
    }

    @Test
    void closeLongsShrink() {
        assertTrue(PackedLongs.pack(longs(12_800, i -> 1_000_000_000_000L + 7L * i)).byteSize() * 50 < 12_800 * 8);
        Random random = new Random(1);
        assertTrue(PackedLongs.pack(longs(12_800, i -> random.nextInt(64))).byteSize() * 9 < 12_800 * 8);
        assertTrue(PackedLongs.pack(longs(12_800, i -> random.nextLong())).byteSize() < 12_800 * 8 * 1.02);
    }

    @Test
    void doublesStayWithinTheTolerance() {
        Random random = new Random(6);
        IntToDoubleFunction[] shapes = {
            i -> random.nextGaussian(),
            i -> i % 100 == 0 ? 1e6 : random.nextGaussian(),
            i -> 64 + 20 * Math.sin(i / 300.0),
            i -> random.nextInt(64),
            i -> 1e15 + i,
            i -> (random.nextDouble() - 0.5) * Double.MAX_VALUE * 2,
            i -> Double.MIN_VALUE * random.nextInt(1000),
            i -> Double.longBitsToDouble(random.nextLong()),
            i -> i == 60 ? Double.NaN : i == 61 ? Double.NEGATIVE_INFINITY : i,
            i -> 0,
        };
        for (IntToDoubleFunction shape : shapes) {
            for (int size : SIZES) {
                double[] values = new double[size];
                Arrays.setAll(values, shape);
                for (double tolerance : new double[] {0, 1e-300, 1e-9, 1e-3, 0.5, 100, 1e300}) {
                    PackedDoubles packed = PackedDoubles.pack(values, tolerance);
                    double[] restored = packed.unpack();
                    assertEquals(size, restored.length);
                    for (int i = 0; i < size; i++) {
                        if (Double.isFinite(values[i])) {
                            assertTrue(Math.abs(values[i] - restored[i]) <= tolerance, values[i] + " " + restored[i]);
                        } else {
                            assertEquals(values[i], restored[i]);
                        }
                        assertEquals(restored[i], packed.get(i));
                    }
                    byte[] bytes = packed.toBytes();
                    assertEquals(bytes.length, packed.byteSize());
                    assertArrayEquals(restored, PackedDoubles.fromBytes(bytes).unpack());
                }
            }
        }
    }

    @Test
    void previewsSharpenByLayerAndRotationAbsorbsOutliers() {
        Random random = new Random(7);
        double[] values = new double[12_800];
        Arrays.setAll(values, i -> random.nextGaussian());
        PackedDoubles packed = PackedDoubles.pack(values, 1e-6);
        double previous = Double.MAX_VALUE;
        for (int layers = 0; layers < 5; layers++) {
            double[] preview = packed.unpackPreview(layers);
            double error = 0;
            for (int i = 0; i < values.length; i++) error = Math.max(error, Math.abs(values[i] - preview[i]));
            assertTrue(error < previous / (layers == 0 ? 1 : 4), "layer " + layers + ": " + error);
            previous = error;
        }

        int plain = PackedDoubles.pack(values, 0.05).byteSize();
        for (int i = 0; i < values.length; i += 128) values[i] *= 100;
        assertTrue(PackedDoubles.pack(values, 0.5).byteSize() <= plain, "outliers must not cost a layer here");
    }

    @Test
    void rejectsDamagedBytesAndBadArguments() {
        byte[] longs = PackedLongs.pack(longs(300, i -> i * i)).toBytes();
        double[] values = new double[300];
        Arrays.setAll(values, Math::sqrt);
        byte[] doubles = PackedDoubles.pack(values, 0.01).toBytes();
        for (int length = 0; length < longs.length; length++) {
            byte[] cut = Arrays.copyOf(longs, length);
            assertThrows(IllegalArgumentException.class, () -> PackedLongs.fromBytes(cut));
        }
        for (int length = 0; length < doubles.length; length++) {
            byte[] cut = Arrays.copyOf(doubles, length);
            assertThrows(IllegalArgumentException.class, () -> PackedDoubles.fromBytes(cut));
        }
        assertThrows(IllegalArgumentException.class, () -> PackedLongs.fromBytes(doubles));
        assertThrows(IllegalArgumentException.class, () -> PackedDoubles.pack(values, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> PackedDoubles.pack(values, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> PackedLongs.fromBytes(longs).get(300));
    }

    private static void checkLongs(long[] values) {
        PackedLongs packed = PackedLongs.pack(values);
        assertArrayEquals(values, packed.unpack());
        for (int i = 0; i < values.length; i++) assertEquals(values[i], packed.get(i));
        byte[] bytes = packed.toBytes();
        assertEquals(bytes.length, packed.byteSize());
        assertArrayEquals(values, PackedLongs.fromBytes(bytes).unpack());
    }

    private static long bitsOf(long value, int shift) {
        return shift == 64 ? 0 : value >>> shift;
    }

    private static long[] longs(int size, IntToLongFunction value) {
        long[] values = new long[size];
        Arrays.setAll(values, value);
        return values;
    }
}
