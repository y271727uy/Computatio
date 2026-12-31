package com.y271727uy.computatio.api.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.dispensatio.AllotmentSolver;
import com.y271727uy.computatio.algorithm.dispensatio.Model;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A problem: processes turn some nodes into others, the stock is limited, and certain amounts have to be there at the
 * end. Immutable, and may be solved by several threads at once with a {@link Solver} each.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * var builder = Dispensatio.<String, String>problem()
 *     .stock("log", 3).stock("saw", 1).demand("plank", 10);
 * builder.process("sawing", 1)
 *     .input(1, "log")
 *     .input(1, "saw").output("saw", 1)      // needed, but not used up
 *     .output("plank", 4).add();
 * var solver = builder.build().solver();
 * switch (solver.solve()) {
 *     case SOLVED -> run(solver.plan());
 *     case IMPOSSIBLE -> report(solver.shortage());
 *     default -> giveUp();                   // no plan found, which proves nothing
 * }
 * }</pre>
 * <p>If only amounts change, keep the {@link Builder}: building again then shares everything about the processes.</p>
 *
 * <h2>What it can do</h2>
 * <ul>
 *   <li>Inputs with interchangeable options, in any mixture; several outputs; loops; things that are needed but come
 *   back. Something needed to get started has to be there, however little of it is used up.</li>
 *   <li>Whole amounts of any size, and whole numbers of executions.</li>
 * </ul>
 *
 * <h2>Limits</h2>
 * <ul>
 *   <li>Finding the cheapest plan is NP-hard. The plan is usually good but only certain to be the cheapest if its cost
 *   equals {@link Solver#lowerBound}.</li>
 *   <li>There is no time, parallelism, probability, or wear (tools that last for a number of uses). Costs are whole
 *   numbers per execution and simply add up.</li>
 *   <li>Outputs always appear in full. There is no way to forbid leftovers.</li>
 * </ul>
 *
 * <h2>Risks</h2>
 * <ul>
 *   <li>Something that is needed but not used up is easily modelled wrong: as a mere input it is consumed by every
 *   execution, so a thousand executions ask for a thousand of it. List it as an output, too.</li>
 *   <li>Amounts near or beyond the range of doubles (about 1.8e308) are handled, but proposals get poor and calculating
 *   gets slow, so expect {@link Solver.Status#UNDECIDED} more often. See {@link Limits} about time.</li>
 *   <li>Nodes need stable {@code equals}/{@code hashCode}. Process values are only handed back.</li>
 * </ul>
 *
 * <h2>中文</h2>
 * <p>一道题：工序把一些节点变成另一些节点，库存有限，结束时必须有指定的数量。对象不可变，可以由多个线程同时求解，每个线程各用一个
 * {@link Solver}。用法见上面的示例；如果只改数量，请保留 {@link Builder}，再次构建时会共用全部工序数据。</p>
 * <p><b>能力：</b></p>
 * <ul>
 *   <li>支持可互换的输入（可任意混用）、多个产物、循环，以及“需要但会返还”的东西。启动所需的那一份必须真的存在，哪怕几乎不消耗。</li>
 *   <li>数量可以是任意大的整数，执行次数也是整数。</li>
 * </ul>
 * <p><b>限制：</b></p>
 * <ul>
 *   <li>求最便宜的方案是 NP 难问题。方案通常不错，但只有成本等于 {@link Solver#lowerBound} 时，才能确定它是最便宜的。</li>
 *   <li>不考虑时间、并行、概率和耐久（能用若干次的工具）。成本是每次执行的整数，直接相加。</li>
 *   <li>产物总是全部产出，无法禁止剩余。</li>
 * </ul>
 * <p><b>风险：</b></p>
 * <ul>
 *   <li>“需要但不消耗”的东西很容易建错模：只写成输入，就会每次执行都消耗一份，执行一千次便要一千份。请同时把它写成产物。</li>
 *   <li>数量接近或超出 double 的范围（约 1.8e308）时仍能处理，但候选方案质量变差、计算变慢，更容易得到
 *   {@link Solver.Status#UNDECIDED}。耗时问题见 {@link Limits}。</li>
 *   <li>节点需要稳定的 {@code equals}/{@code hashCode}。工序的值只会原样交还。</li>
 * </ul>
 */
public final class Dispensatio<N, P> {
    private final Model<N, P> model;

    private Dispensatio(Model<N, P> model) {
        this.model = model;
    }

    /**
     * Starts describing a problem.
     *
     * <p>中文：开始描述一道题。</p>
     */
    public static <N, P> Builder<N, P> problem() { return new Builder<>(); }

    /**
     * A solver with {@link Strategy#CHEAP} and {@link Limits#DEFAULT}, the right choice unless measurements say otherwise.
     *
     * <p>中文：使用 {@link Strategy#CHEAP} 和 {@link Limits#DEFAULT} 的求解器。没有实测理由时就用它。</p>
     */
    public Solver<N, P> solver() { return solver(Limits.DEFAULT); }

    /**
     * A solver with {@link Strategy#CHEAP} that gives up earlier or later.
     *
     * <p>中文：使用 {@link Strategy#CHEAP}，但自定计算量上限的求解器。</p>
     */
    public Solver<N, P> solver(Limits limits) { return solver(Strategy.CHEAP, limits); }

    /**
     * A solver with {@link Limits#DEFAULT}. Read about the cost of {@link Strategy#QUICK} before using it.
     *
     * <p>中文：使用 {@link Limits#DEFAULT} 的求解器。选用 {@link Strategy#QUICK} 之前，请先看它的代价说明。</p>
     */
    public Solver<N, P> solver(Strategy strategy) { return solver(strategy, Limits.DEFAULT); }

    /**
     * A new solver, independent of all others for this problem.
     *
     * <p>中文：新建一个求解器，与同一道题的其他求解器互不影响。</p>
     */
    public Solver<N, P> solver(Strategy strategy, Limits limits) {
        return new Solver<>(model, new AllotmentSolver<>(model, limits.maxEffort(), limits.maxImprovement(), strategy == Strategy.QUICK), limits);
    }

    private static PlannerAmount amount(BigInteger amount, int least) {
        if (amount.signum() < least) throw new IllegalArgumentException("Amount too small: " + amount);
        return PlannerAmount.of(amount);
    }

    private static PlannerAmount amount(long amount) {
        if (amount < 1) throw new IllegalArgumentException("Amount too small: " + amount);
        return PlannerAmount.of(amount);
    }

    /**
     * Describes a problem. Not thread-safe.
     *
     * <p>May be reused after {@link #build}, and problems that have been built never change. If since then only amounts of
     * nodes that occurred before have changed, building again takes very little time and memory. A new node or process
     * means that the next problem gets its own copy of everything.</p>
     *
     * <p>中文：用来描述一道题，非线程安全。{@link #build} 之后可以继续使用，已构建的题不会随之改变。如果之后只改了已出现过的节点的数量，
     * 再次构建几乎不花时间和内存；一旦加入新节点或新工序，下一道题就会复制一份完整数据。</p>
     */
    public static final class Builder<N, P> {
        private Model<N, P> model = new Model<>();
        // Whether problems that have been built use the amounts or the processes, which must not change any more then.
        private boolean amountsShared, processesShared;
        private Parts<N> spare;

        private Builder() {
        }

        private Model<N, P> model() {
            if (processesShared) model = model.copy();
            amountsShared = processesShared = false;
            return model;
        }

        private Model<N, P> amounts(N node) {
            if (processesShared && !model.knows(Objects.requireNonNull(node, "node"))) return model();
            if (amountsShared) model = model.withOwnAmounts();
            amountsShared = false;
            return model;
        }

        /**
         * Sets how much of a node there is, replacing an earlier amount. Without this there is none.
         *
         * <p>中文：设置某个节点的库存，覆盖之前的数量。不设置就是没有。</p>
         *
         * @throws IllegalArgumentException if the amount is negative（数量为负）
         */
        public Builder<N, P> stock(N node, BigInteger amount) {
            amounts(node).stock(node, amount(amount, 0));
            return this;
        }

        /**
         * Like {@link #stock(Object, BigInteger)}.
         *
         * <p>中文：同 {@link #stock(Object, BigInteger)}。</p>
         */
        public Builder<N, P> stock(N node, long amount) { return stock(node, BigInteger.valueOf(amount)); }

        /**
         * Sets how much of a node has to be there at the end, replacing an earlier amount. What is in stock counts: to get ten
         * more than there are, demand the stock plus ten.
         *
         * <p>中文：设置结束时必须有多少某个节点，覆盖之前的数量。<b>库存也算在内</b>：想在现有基础上再多做十个，应要求“库存 + 10”。</p>
         *
         * @throws IllegalArgumentException if the amount is negative（数量为负）
         */
        public Builder<N, P> demand(N node, BigInteger amount) {
            amounts(node).demand(node, amount(amount, 0));
            return this;
        }

        /**
         * Like {@link #demand(Object, BigInteger)}.
         *
         * <p>中文：同 {@link #demand(Object, BigInteger)}。</p>
         */
        public Builder<N, P> demand(N node, long amount) { return demand(node, BigInteger.valueOf(amount)); }

        /**
         * Starts a process, whose every execution costs {@code cost}. It does not count until {@link Process#add} is called.
         *
         * <p>With {@link Strategy#QUICK}, processes that are added first are preferred. The order hardly matters otherwise.</p>
         *
         * <p>中文：开始描述一个工序，每次执行的成本为 {@code cost}。调用 {@link Process#add} 之后才会生效。使用
         * {@link Strategy#QUICK} 时先加入的工序优先；其他情况下顺序基本无关。</p>
         *
         * @param value the caller's name for the process, only handed back（调用方对工序的称呼，只会原样交还）
         * @param cost  at least 0; use 1 everywhere to keep the number of executions low（不小于 0；全部填 1 就是让执行次数尽量少）
         */
        public Process<N, P> process(P value, long cost) {
            if (cost < 0) throw new IllegalArgumentException("Cost cannot be negative");
            Objects.requireNonNull(value, "value");
            // Several processes may be under construction at once.
            var parts = spare != null ? spare : new Parts<N>();
            spare = null;
            return new Process<>(this, value, cost, parts);
        }

        /**
         * The problem as described so far.
         *
         * <p>中文：按目前的描述生成题目。</p>
         */
        public Dispensatio<N, P> build() {
            amountsShared = processesShared = true;
            return new Dispensatio<>(model.prepare());
        }
    }

    /** What a process consists of until it is added. Reused, as there may be very many processes. */
    private static final class Parts<N> {
        final List<PlannerAmount> needs = new ArrayList<>(), yields = new ArrayList<>();
        final List<Collection<? extends N>> inputs = new ArrayList<>();
        final List<N> outputs = new ArrayList<>();
        // Where to find an output, once there are many.
        Map<N, Integer> places;

        void output(N node, PlannerAmount amount) {
            int place = place(node);
            if (place >= 0) {
                yields.set(place, yields.get(place).add(amount));
                return;
            }
            if (places != null) places.put(node, outputs.size());
            outputs.add(node);
            yields.add(amount);
        }

        private int place(N node) {
            if (places == null && outputs.size() < 16) return outputs.indexOf(node);
            if (places == null) {
                places = new HashMap<>();
                for (int o = 0; o < outputs.size(); o++) places.put(outputs.get(o), o);
            }
            return places.getOrDefault(node, -1);
        }

        void clear() {
            needs.clear();
            yields.clear();
            inputs.clear();
            outputs.clear();
            places = null;
        }
    }

    /**
     * A process under construction. Several may be under construction at once.
     *
     * <p>Once {@link #add} was called, every method throws {@link IllegalStateException}. If it is never called, the
     * process is silently missing from the problem.</p>
     *
     * <p>中文：正在描述的工序，可以同时描述多个。调用 {@link #add} 之后，再调用任何方法都会抛出
     * {@link IllegalStateException}。如果忘了调用 {@link #add}，题目里会没有这个工序，而且不会报错。</p>
     */
    public static final class Process<N, P> {
        private final Builder<N, P> owner;
        private final P value;
        private final long cost;
        private int priority;
        // Null once added.
        private Parts<N> parts;

        private Process(Builder<N, P> owner, P value, long cost, Parts<N> parts) {
            this.owner = owner;
            this.value = value;
            this.cost = cost;
            this.parts = parts;
        }

        private Parts<N> parts() {
            if (parts == null) throw new IllegalStateException("The process has been added already");
            return parts;
        }

        /**
         * An input which takes {@code amount} per execution from the options, in any mixture. All options count the same: if
         * one of them is worth more than another, use a process for each instead.
         *
         * <p>中文：一项输入，每次执行从各选项中合计取走 {@code amount}，可以任意混用。所有选项等量代换；如果不同选项的用量不同，请改为各写一个工序。</p>
         *
         * @throws IllegalArgumentException if there are no options or the amount is less than 1（没有选项，或数量小于 1）
         */
        public Process<N, P> input(BigInteger amount, Collection<? extends N> options) {
            return input(amount(amount, 1), options);
        }

        private Process<N, P> input(PlannerAmount amount, Collection<? extends N> options) {
            if (options.isEmpty()) throw new IllegalArgumentException("An input needs at least one option");
            var copy = List.copyOf(options);
            parts().needs.add(amount);
            parts.inputs.add(copy);
            return this;
        }

        /**
         * Like {@link #input(BigInteger, Collection)}.
         *
         * <p>中文：同 {@link #input(BigInteger, Collection)}。</p>
         */
        public Process<N, P> input(long amount, Collection<? extends N> options) {
            return input(amount(amount), options);
        }

        /**
         * Like {@link #input(BigInteger, Collection)}. Several nodes here are alternatives. For things that are all needed,
         * call this once for each.
         *
         * <p>中文：同 {@link #input(BigInteger, Collection)}。这里列出多个节点表示“任选”；如果全都需要，请分别调用。</p>
         */
        @SafeVarargs
        public final Process<N, P> input(long amount, N... options) { return input(amount, Arrays.asList(options)); }

        /**
         * An output per execution. Amounts for the same node are summed up. To have an input come back, list it here as well.
         *
         * <p>It only becomes available after the execution, so it cannot serve as an input of the same one.</p>
         *
         * <p>中文：每次执行的产物，同一节点的数量会累加。如果某项输入会返还，请在这里也写上。产物在执行结束后才可用，不能充当同一次执行的输入。</p>
         *
         * @throws IllegalArgumentException if the amount is less than 1（数量小于 1）
         */
        public Process<N, P> output(N node, BigInteger amount) { return output(node, amount(amount, 1)); }

        /**
         * Like {@link #output(Object, BigInteger)}.
         *
         * <p>中文：同 {@link #output(Object, BigInteger)}。</p>
         */
        public Process<N, P> output(N node, long amount) { return output(node, amount(amount)); }

        private Process<N, P> output(N node, PlannerAmount amount) {
            parts().output(Objects.requireNonNull(node, "node"), amount);
            return this;
        }

        /**
         * Sets the priority used when competing processes yield the same demanded output. Higher values are preferred
         * even if they take more steps or higher cost; equal priorities are compared by {@code cost}. Sole producers of
         * a node and unrequested byproducts are unaffected. Defaults to 0.
         *
         * <p>中文：设置竞争同一需求产物时的优先级。数值越大越优先，哪怕需要更多步骤或更高成本；同优先级再按 {@code cost} 比较。
         * 某产物的唯一配方或未被需求的副产物不受影响。默认为 0。</p>
         */
        public Process<N, P> priority(int priority) {
            parts();
            this.priority = priority;
            return this;
        }

        /**
         * Finishes the process and adds it to the problem.
         *
         * <p>中文：完成描述并把工序加入题目。</p>
         */
        public Builder<N, P> add() {
            var parts = parts();
            owner.model().process(value, cost, priority, parts.needs, parts.inputs, parts.outputs, parts.yields);
            this.parts = null;
            parts.clear();
            owner.spare = parts;
            return owner;
        }
    }
}
