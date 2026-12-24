package com.y271727uy.computatio.api.dispensatio;

/**
 * How much a solver may calculate, in rough units. On test problems there were about 5 to 40 million per second.
 *
 * <p>These are no time limits: the units do not count how many digits numbers have. With amounts of some 300 digits,
 * a single problem took 18 seconds despite a limit of 3 million. To keep to a time, call {@link Solver#step} and watch
 * the clock. The limits are only checked between steps, so they may be exceeded a little.</p>
 *
 * <p>Lower limits never make a plan or a proof wrong. They lead to {@link Solver.Status#UNDECIDED} more often, or to
 * plans that cost more.</p>
 *
 * <p>中文：求解器最多能计算多少，单位很粗略；测试题上每秒约 500 万到 4000 万。<b>这不是时间限制</b>：单位不计数字的位数。数量有三百位左右时，
 * 上限设为 300 万仍有一题花了 18 秒。要控制时间，请调用 {@link Solver#step} 并自己看时钟。上限只在两步之间检查，可能略微超出。
 * 调低上限不会让方案或证明出错，只会更常得到 {@link Solver.Status#UNDECIDED}，或得到更贵的方案。</p>
 *
 * @param maxEffort      for everything together; {@link Solver#shortage} may use as much again（总上限；{@link Solver#shortage}
 *                       还会另外用掉这么多，甚至两倍）
 * @param maxImprovement for looking for something cheaper once there is a plan; 0 does without most of that
 *                       （有方案之后用于寻找更便宜方案的上限；0 表示基本不找）
 */
public record Limits(long maxEffort, long maxImprovement) {
    /**
     * Meant for single problems with some thousand processes. In the worst case it allows for a minute or more.
     *
     * <p>中文：适合几千个工序的单道题。最坏情况下允许计算一分钟以上。</p>
     */
    public static final Limits DEFAULT = new Limits(400_000_000L, 5_000_000L);

    public Limits {
        if (maxEffort < 0 || maxImprovement < 0) throw new IllegalArgumentException("Limits cannot be negative");
    }
}
