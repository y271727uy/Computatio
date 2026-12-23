package com.y271727uy.computatio.algorithm.blockcodec;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Lossless blocks of 128 longs. Each block stores either offsets from its minimum or offsets of the successive
 * differences from the least difference, whichever is smaller, in just enough bits for the largest offset. All
 * arithmetic wraps, so every long value is supported.
 */
public final class LongBlockCodec {
    private static final int BLOCK = 128;
    private static final int DELTA = 0x80;
    private static final byte FORMAT = 1;

    private final int size;
    /** Bit width 0..64 of each block, plus {@link #DELTA}. */
    private final byte[] modes;
    private final int[] starts;
    /** Per block: base, then the least difference in delta mode, then the packed offsets. */
    private final long[] words;

    private LongBlockCodec(int size, byte[] modes, int[] starts, long[] words) {
        this.size = size;
        this.modes = modes;
        this.starts = starts;
        this.words = words;
    }

    public static LongBlockCodec pack(long[] values) {
        int blocks = blocks(values.length);
        byte[] modes = new byte[blocks];
        int[] starts = new int[blocks];
        long[] words = new long[Math.max(16, values.length / 4)];
        int end = 0;
        for (int block = 0; block < blocks; block++) {
            int from = block * BLOCK;
            int count = Math.min(BLOCK, values.length - from);
            long min = values[from], max = min;
            long minStep = Long.MAX_VALUE, maxStep = Long.MIN_VALUE;
            for (int i = 1; i < count; i++) {
                long value = values[from + i];
                long step = value - values[from + i - 1];
                min = Math.min(min, value);
                max = Math.max(max, value);
                minStep = Math.min(minStep, step);
                maxStep = Math.max(maxStep, step);
            }
            int width = width(max - min);
            int stepWidth = count == 1 ? 0 : width(maxStep - minStep);
            // Offsets allow direct access, so they win ties.
            boolean delta = count > 1 && length(DELTA | stepWidth, count) < length(width, count);
            int mode = delta ? DELTA | stepWidth : width;
            int next = Math.addExact(end, length(mode, count));
            if (next > words.length) words = Arrays.copyOf(words, (int) Math.min(Integer.MAX_VALUE - 8L, next * 2L));
            modes[block] = (byte) mode;
            starts[block] = end;
            if (delta) {
                words[end] = values[from];
                words[end + 1] = minStep;
                for (int i = 1; i < count; i++) {
                    put(words, end + 2, stepWidth, i - 1, values[from + i] - values[from + i - 1] - minStep);
                }
            } else {
                words[end] = min;
                for (int i = 0; i < count; i++) put(words, end + 1, width, i, values[from + i] - min);
            }
            end = next;
        }
        return new LongBlockCodec(values.length, modes, starts, Arrays.copyOf(words, end));
    }

    public int size() { return size; }

    public long get(int index) {
        int block = index / BLOCK, at = index % BLOCK;
        int width = modes[block] & 0x7F, start = starts[block];
        if ((modes[block] & DELTA) == 0) return words[start] + read(words, start + 1, width, at);
        long value = words[start] + at * words[start + 1];
        for (int i = 0; i < at; i++) value += read(words, start + 2, width, i);
        return value;
    }

    public long[] unpack() {
        long[] values = new long[size];
        for (int block = 0; block < modes.length; block++) {
            int from = block * BLOCK, count = Math.min(BLOCK, size - from);
            int width = modes[block] & 0x7F, start = starts[block];
            if ((modes[block] & DELTA) == 0) {
                for (int i = 0; i < count; i++) values[from + i] = words[start] + read(words, start + 1, width, i);
            } else {
                long value = values[from] = words[start];
                for (int i = 1; i < count; i++) {
                    values[from + i] = value += words[start + 1] + read(words, start + 2, width, i - 1);
                }
            }
        }
        return values;
    }

    /** Length of {@link #toBytes}. */
    public long byteSize() { return 5L + modes.length + 8L * words.length; }

    public byte[] toBytes() {
        ByteBuffer out = ByteBuffer.allocate(Math.toIntExact(byteSize()));
        out.put(FORMAT).putInt(size).put(modes);
        for (long word : words) out.putLong(word);
        return out.array();
    }

    public static LongBlockCodec fromBytes(byte[] bytes) {
        ByteBuffer in = ByteBuffer.wrap(bytes);
        if (bytes.length < 5 || in.get() != FORMAT) throw new IllegalArgumentException("Not packed longs");
        int size = in.getInt();
        if (size < 0 || blocks(size) > in.remaining()) throw new IllegalArgumentException("Damaged packed longs");
        byte[] modes = new byte[blocks(size)];
        in.get(modes);
        int[] starts = new int[modes.length];
        long end = 0;
        for (int block = 0; block < modes.length; block++) {
            if ((modes[block] & 0x7F) > 64) throw new IllegalArgumentException("Damaged packed longs");
            starts[block] = (int) end;
            end += length(modes[block] & 0xFF, Math.min(BLOCK, size - block * BLOCK));
            if (end * 8 > in.remaining()) throw new IllegalArgumentException("Damaged packed longs");
        }
        if (end * 8 != in.remaining()) throw new IllegalArgumentException("Damaged packed longs");
        long[] words = new long[(int) end];
        in.asLongBuffer().get(words);
        return new LongBlockCodec(size, modes, starts, words);
    }

    private static int blocks(int size) { return (int) ((size + BLOCK - 1L) / BLOCK); }

    /** Bits needed for an unsigned range. */
    private static int width(long range) { return Long.SIZE - Long.numberOfLeadingZeros(range); }

    /** Words of one block. */
    private static int length(int mode, int count) {
        boolean delta = (mode & DELTA) != 0;
        int bits = (mode & 0x7F) * (delta ? count - 1 : count);
        return (delta ? 2 : 1) + (bits + 63) / 64;
    }

    private static void put(long[] words, int start, int width, int index, long value) {
        if (width == 0) return;
        int bit = index * width, word = start + (bit >>> 6), shift = bit & 63;
        words[word] |= value << shift;
        if (shift + width > 64) words[word + 1] |= value >>> (64 - shift);
    }

    private static long read(long[] words, int start, int width, int index) {
        if (width == 0) return 0;
        int bit = index * width, word = start + (bit >>> 6), shift = bit & 63;
        long value = words[word] >>> shift;
        if (shift + width > 64) value |= words[word + 1] << (64 - shift);
        return value & (-1L >>> (64 - width));
    }
}
