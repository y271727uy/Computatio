package com.y271727uy.computatio.algorithm.dispensatio;

import com.y271727uy.computatio.algorithm.amount.PlannerAmount;
import com.y271727uy.computatio.algorithm.implicatio.ForwardReach;
import com.y271727uy.computatio.algorithm.implicatio.RoutePricing;
import com.y271727uy.computatio.algorithm.linear.SimplexSolver;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides how often to execute which process: first by a single cheapest route, then by the shares of a linear
 * program, then by trying the first few executions, and at last by first getting ready for a process that got stuck.
 * These only make proposals. A solution counts once {@link Schedule} has executed it with exact numbers, and
 * impossibility once {@link Weights} holds exactly or nothing is left to try.
 */
public final class AllotmentSolver<N, P> {
    public enum Status { RUNNING, SOLVED, IMPOSSIBLE, UNDECIDED }

    private enum Phase { FIRST, START, ROUTE, LINEAR, ROUND, BRANCH, SUSPECT, SEARCH, PREPARE }

    // From this many executions on, doubles are only the first step.
    private static final double MANY = 1e5;
    private static final int MAX_ROUTES = 16;
    private static final int MAX_CORRECTIONS = 16;
    private static final int MAX_BRANCHED = 300;
    private static final int MAX_RESERVES = 64;
    private static final int MAX_RAISES = 2;
    private static final double MOST_KEPT = 0.8;
    private static final int PIVOTS_PER_STEP = 16;
    private static final long MAX_SUSPECT_EFFORT = 2_000_000;
    private static final double MAX_TRIAL_STOCK = 1e6;
    private static final Double FREE = 0.0;
    private static final int MAX_DEPTH = 2;
    private static final int MAX_PREPARED = 8;
    private static final int MAX_NESTED = 2;
    private static final long MAX_PART_EFFORT = 20_000_000;
    private static final int MAX_EXCLUSIVE_PRIORITY_TIERS = 4;

    final Model<N, P> model;
    private final long maxEffort;
    private final long maxImprovement;

    private Status status = Status.RUNNING;
    private Phase phase = Phase.START;
    private boolean quick;
    private long effort;
    private Model.Indexed indexed;
    private List<Integer> targets;
    // Processes which could matter and can be executed at all.
    private List<Integer> usable;
    private ForwardReach<Integer, Integer> reach;
    private Set<Integer> closure;
    private final Set<Integer> exhausted = new HashSet<>();
    private int routes;
    private RoutePricing<Integer, Integer> pricing;
    // What has to be there at the end: the demand, and what is needed to get going although it is not used up.
    private PlannerAmount[] required;
    private int reserves;
    private final Map<Integer, Integer> raises = new HashMap<>();
    // What each node costs with all the stock for free.
    private double[] firstPrices;

    // The last route that was tried.
    private List<RoutePricing.Step<Integer, Integer>> lastRoute = List.of();

    private SimplexSolver linear;
    private long linearEffort;
    private Balance balance;
    private int corrections;
    private PlannerAmount bound = PlannerAmount.ZERO;

    // Processes that got stuck, and those that were proven to be never executed.
    private final Set<Integer> suspects = new LinkedHashSet<>();
    private final Set<Integer> dead = new HashSet<>();
    private boolean anyDead;
    private Balance trial;
    // Executions that cannot be put into an order, and why.
    private final Map<Object, List<Schedule.Stuck>> failed = new HashMap<>();
    private Search search;
    private Branching branching;
    // Processes that might be executed at least once, with what the first execution needs.
    private final Map<Integer, PlannerAmount[]> startable = new LinkedHashMap<>();
    private final int depth;
    private int prepared;
    private int preparing;
    // First one that gets ready for a process, then one that goes on from there.
    private AllotmentSolver<N, P> part;
    private List<Schedule.Round> preparation;
    private PlannerAmount preparationCost;
    /** What a part starts from and has to reach. */
    private record Goal(List<PlannerAmount> stock, List<PlannerAmount> demand) {}

    // Goals that parts did not reach, with the least depth at which that was tried. Shared by all parts, which often
    // come to the same ones again.
    private Map<Goal, Integer> missed = new HashMap<>();
    private Goal goal;

    private PlannerAmount bestCost;
    private List<Schedule.Round> best;
    private List<Integer> unreachable = List.of();
    private PlannerAmount[] weights;

    // Optional priority-tier coordinator (only active at depth 0 when competing priorities exist).
    private Priorities.Analysis priorityAnalysis;
    private int priorityTier;
    private Model<N, P> weightedModel;
    private AllotmentSolver<N, P> tierSolver;

    /** With {@code quick}, the first solution will do, whatever it costs. */
    public AllotmentSolver(Model<N, P> model, long maxEffort, long maxImprovement, boolean quick) {
        this(model, maxEffort, maxImprovement, quick, Set.of(), true);
    }

    private AllotmentSolver(Model<N, P> model, long maxEffort, long maxImprovement, boolean quick, Set<Integer> dead, boolean checkPriorities) {
        this(model, maxEffort, maxImprovement, 0, dead);
        this.quick = quick;
        this.phase = Phase.FIRST;
        if (checkPriorities) {
            var analysis = Priorities.analyze(model);
            if (analysis.maxRelRank() > 0) {
                this.priorityAnalysis = analysis;
                this.priorityTier = 0;
                this.tierSolver = new AllotmentSolver<>(model, maxEffort, maxImprovement, quick, analysis.excludedAboveTier(0), false);
            }
        }
    }

    private AllotmentSolver(Model<N, P> model, long maxEffort, long maxImprovement, int depth, Set<Integer> dead) {
        this.model = model;
        this.depth = depth;
        this.dead.addAll(dead);
        this.maxEffort = maxEffort;
        this.maxImprovement = maxImprovement;
    }

    public Status status() { return status; }

    public long effort() { return effort; }

    /** Whether there is a solution already, even if it may still improve. */
    public boolean solved() { return best != null; }

    public PlannerAmount lowerBound() { return bound; }

    /** Does a small piece of work. False once finished. */
    public boolean step() {
        if (priorityAnalysis != null) return stepPriority();
        if (status != Status.RUNNING) return false;
        if (effort > maxEffort) return finish();
        switch (phase) {
            case FIRST -> first();
            case START -> start();
            case ROUTE -> route();
            case LINEAR -> pivot();
            case ROUND -> round();
            case BRANCH -> branch();
            case SUSPECT -> suspect();
            case SEARCH -> search();
            case PREPARE -> prepare();
        }
        if (quick && best != null && status == Status.RUNNING) finish();
        return status == Status.RUNNING;
    }

    private boolean stepPriority() {
        if (status != Status.RUNNING) return false;
        if (effort > maxEffort) {
            if (best == null && tierSolver != null && tierSolver.best != null) {
                best = tierSolver.best;
                bestCost = priorityTier == 0 ? tierSolver.bestCost : realCost(model, best);
                bound = priorityTier == 0 ? tierSolver.bound : PlannerAmount.ZERO;
            }
            tierSolver = null;
            return finish();
        }
        long before = tierSolver.effort;
        boolean running = tierSolver.step();
        effort += tierSolver.effort - before;
        if (priorityTier == 0 && tierSolver.best != null) {
            best = tierSolver.best;
            bestCost = tierSolver.bestCost;
            bound = tierSolver.bound;
        }
        if (running) {
            if (effort > maxEffort) {
                if (best == null && tierSolver.best != null) {
                    best = tierSolver.best;
                    bestCost = priorityTier == 0 ? tierSolver.bestCost : realCost(model, best);
                    bound = priorityTier == 0 ? tierSolver.bound : PlannerAmount.ZERO;
                }
                tierSolver = null;
                return finish();
            }
            return true;
        }
        if (tierSolver.status == Status.SOLVED) {
            best = tierSolver.best;
            bestCost = priorityTier == 0 ? tierSolver.bestCost : realCost(model, tierSolver.best);
            bound = priorityTier == 0 ? tierSolver.bound : PlannerAmount.ZERO;
            tierSolver = null;
            status = Status.SOLVED;
            return false;
        }
        if (priorityTier >= priorityAnalysis.maxRelRank() || effort > maxEffort) {
            status = priorityTier >= priorityAnalysis.maxRelRank() ? tierSolver.status : Status.UNDECIDED;
            unreachable = tierSolver.unreachable;
            weights = tierSolver.weights;
            tierSolver = null;
            return false;
        }
        int maxExclusive = Math.min(priorityAnalysis.maxRelRank(), MAX_EXCLUSIVE_PRIORITY_TIERS);
        priorityTier = priorityTier + 1 < maxExclusive ? priorityTier + 1 : priorityAnalysis.maxRelRank();
        if (weightedModel == null) weightedModel = priorityAnalysis.weightedModel(model);
        var excluded = priorityTier >= priorityAnalysis.maxRelRank()
            ? Set.<Integer>of()
            : priorityAnalysis.excludedAboveTier(priorityTier);
        tierSolver = new AllotmentSolver<>(weightedModel, Math.max(1L, maxEffort - effort), maxImprovement, quick, excluded, false);
        return true;
    }

    private static PlannerAmount realCost(Model<?, ?> original, List<Schedule.Round> rounds) {
        var total = PlannerAmount.ZERO;
        for (var round : rounds) {
            var lap = PlannerAmount.ZERO;
            for (var step : round.steps()) {
                lap = lap.add(step.times().multiply(original.processes.get(step.process()).cost()));
            }
            total = total.add(lap.multiply(round.times()));
        }
        return total;
    }

    private boolean finish() {
        status = best == null ? Status.UNDECIDED : Status.SOLVED;
        linear = null;
        indexed = null;
        pricing = null;
        part = null;
        branching = null;
        failed.clear();
        return false;
    }

    /**
     * Tries to get a solution before anything else is done with the problem. If that does not work out soon,
     * everything starts over in the usual way.
     */
    private void first() {
        targets = new ArrayList<>();
        for (int n = 0; n < model.nodes.size(); n++) if (model.demand[n].compareTo(model.stock[n]) > 0) targets.add(n);
        if (!targets.isEmpty()) {
            var routes = quick ? new FirstRoute(model, dead) : null;
            if (!quick) indexed = model.kept(dead);
            effort += model.processes.size();
            required = Arrays.copyOf(model.demand, model.nodes.size());
            firstPrices = new double[model.nodes.size()];
            exhausted.addAll(targets);
            for (int i = 0; i < MAX_ROUTES; i++) {
                var shares = quick ? routes.find(wanted(), exhausted) : cheapest();
                if (shares == null) break;
                if (i == 0 && !quick) for (int n = 0; n < firstPrices.length; n++) firstPrices[n] = pricing.known(n);
                var allotment = new Allotment(model, required, shares, false, Allotment.Preference.SHARE, null);
                var stuck = new ArrayList<Schedule.Stuck>();
                if (propose(allotment, stuck)) break;
                if (!reserve(stuck) && !exhausted.addAll(allotment.missing.keySet())) break;
            }
        }
        if (quick && best != null) return;
        suspects.clear();
        restart();
    }

    /** The cheapest route as shares of single executions, or null. */
    private List<Allotment.Share> cheapest() {
        var wanted = wanted();
        if (pricing == null) {
            var starts = new HashMap<Integer, Double>();
            for (int n = 0; n < model.nodes.size(); n++) if (model.stock[n].signum() > 0 && !exhausted.contains(n)) starts.put(n, FREE);
            pricing = RoutePricing.of(indexed.graph(), wanted, starts, indexed.rates());
        } else {
            // What is wanted by now is an input of something that was considered before, so it has been priced as well.
            pricing.withoutStarts(exhausted);
        }
        var steps = pricing.route(wanted);
        if (steps.isEmpty()) return null;
        lastRoute = steps.get();
        var shares = new ArrayList<Allotment.Share>();
        for (var step : lastRoute) {
            int[][] options = model.processes.get(step.edge()).options();
            var parts = new double[options.length][];
            for (int s = 0; s < parts.length; s++) {
                parts[s] = new double[options[s].length];
                for (int k = 0; k < parts[s].length; k++) if (options[s][k] == step.inputs().get(s)) parts[s][k] = 1;
            }
            shares.add(new Allotment.Share(step.edge(), 1, parts));
        }
        return shares;
    }

    private List<Integer> wanted() {
        var wanted = new ArrayList<Integer>();
        for (int n = 0; n < required.length; n++) if (required[n].compareTo(model.stock[n]) > 0) wanted.add(n);
        return wanted;
    }

    /** Those of the given processes that are among some others, in ascending order. */
    private static List<Integer> ascending(List<Integer> processes, BitSet among) {
        var chosen = new BitSet(among.length());
        for (int p : processes) if (among.get(p)) chosen.set(p);
        var result = new ArrayList<Integer>(chosen.cardinality());
        for (int p = chosen.nextSetBit(0); p >= 0; p = chosen.nextSetBit(p + 1)) result.add(p);
        return Collections.unmodifiableList(result);
    }

    private void start() {
        // A part gets a graph that has been reduced already.
        boolean whole = indexed == null;
        if (whole) indexed = model.kept(dead);
        var graph = indexed.graph();
        effort += model.processes.size() + model.nodes.size();
        targets = new ArrayList<>();
        var stocked = new ArrayList<Integer>();
        for (int n = 0; n < model.nodes.size(); n++) {
            if (model.demand[n].compareTo(model.stock[n]) > 0) targets.add(n);
            if (model.stock[n].signum() > 0) stocked.add(n);
        }
        if (targets.isEmpty()) {
            best = List.of();
            bestCost = PlannerAmount.ZERO;
            finish();
            return;
        }
        reach = graph.reach(stocked);
        unreachable = targets.stream().filter(target -> !reach.contains(target)).toList();
        if (!unreachable.isEmpty()) {
            status = Status.IMPOSSIBLE;
            return;
        }
        var executable = new BitSet(model.processes.size());
        for (int p : reach.edges()) executable.set(p);
        var relevant = graph.closure(targets);
        usable = ascending(relevant.edges(), executable);
        var worthwhile = whole ? Redundant.without(model, usable) : usable;
        // Everything from here on goes through the graph several times, so a much smaller one pays off.
        if (worthwhile.size() < MOST_KEPT * relevant.edges().size()) {
            // Without some processes, others may lead nowhere.
            indexed = model.kept(worthwhile);
            relevant = indexed.graph().closure(targets);
            usable = ascending(relevant.edges(), executable);
        }
        closure = relevant.nodes();
        exhausted.addAll(targets);
        required = Arrays.copyOf(model.demand, model.nodes.size());
        phase = Phase.ROUTE;
    }

    private void route() {
        effort += 4L * usable.size();
        if (++routes > MAX_ROUTES) {
            phase = Phase.LINEAR;
            return;
        }
        var shares = cheapest();
        // With all the stock for free, what the targets cost is less than any solution does.
        if (routes == 1) {
            double[] prices = new double[model.nodes.size()];
            for (int n = 0; n < prices.length; n++) if (closure.contains(n) && reach.contains(n)) prices[n] = pricing.known(n);
            firstPrices = prices;
        }
        if (shares == null) {
            phase = Phase.LINEAR;
            return;
        }
        var allotment = new Allotment(model, required, shares, false, Allotment.Preference.SHARE, null);
        var stuck = new ArrayList<Schedule.Stuck>();
        if (propose(allotment, stuck)) phase = Phase.LINEAR;
        else if (reserve(stuck)) routes = Math.max(1, routes - 1);
        else if (allotment.missing.isEmpty() || !exhausted.addAll(allotment.missing.keySet())) phase = Phase.LINEAR;
    }

    /** True if the allotment works. It is kept if it is the best one so far. */
    private boolean propose(Allotment allotment, List<Schedule.Stuck> stuck) {
        effort += 4L * allotment.order.size();
        if (!allotment.complete()) return false;
        var cost = allotment.cost();
        if (best != null && cost.compareTo(bestCost) >= 0) return true;
        // Different ways of rounding often end up with the same.
        var identity = allotment.identity();
        var known = failed.get(identity);
        if (known != null) for (var group : known) stuck.add(group.copy());
        var rounds = known != null ? null : Schedule.of(model, allotment, stuck);
        if (rounds == null) {
            if (known == null) failed.put(identity, stuck.stream().map(Schedule.Stuck::copy).toList());
            for (var group : stuck) suspects.addAll(group.processes);
            return false;
        }
        best = rounds;
        bestCost = cost;
        return true;
    }

    /**
     * Amounts balance even if something that is used and returned was never there. So if the executions got stuck, ask
     * for what was lacking to be left at the end, which makes it available before. False if there is nothing to ask for.
     */
    private boolean reserve(List<Schedule.Stuck> stuck) {
        if (stuck.isEmpty() || ++reserves > MAX_RESERVES) return false;
        var chosen = new HashMap<Integer, PlannerAmount>();
        for (var group : stuck) {
            var lacking = group.lacking;
            // If as much was left already, one more may do. Beyond some point it is not the amount that matters.
            lacking.keySet().removeIf(node -> raises.getOrDefault(node, 0) >= MAX_RAISES);
            lacking.replaceAll((node, need) -> required[node].compareTo(need) < 0 ? need : required[node].add(need));
            var looped = new HashSet<Integer>();
            for (int p : group.processes) for (int output : model.processes.get(p).outputs()) {
                if (lacking.containsKey(output) && Allotment.net(model.processes.get(p), output).signum() > 0) looped.add(output);
            }
            // The group cannot make the others itself. On a loop, having any one of them is usually enough.
            int best = -1;
            for (int node : lacking.keySet()) {
                if (!looped.contains(node)) chosen.merge(node, lacking.get(node), PlannerAmount::max);
                else if (best < 0 || firstPrices[node] < firstPrices[best] || firstPrices[node] == firstPrices[best] && node < best) best = node;
            }
            if (best >= 0 && looped.size() == lacking.size()) chosen.merge(best, lacking.get(best), PlannerAmount::max);
        }
        chosen.forEach((node, amount) -> {
            required[node] = amount;
            raises.merge(node, 1, Integer::sum);
            exhausted.add(node);
        });
        return !chosen.isEmpty();
    }

    /** Whether all that could be saved is what comes from executing processes in whole numbers. */
    private boolean good() {
        if (best == null) return false;
        var margin = PlannerAmount.ZERO;
        for (int p : executions().keySet()) margin = margin.add(model.processes.get(p).cost());
        // Never let that excuse more than a small part of the cost.
        return bestCost.compareTo(bound.add(margin.min(bestCost.divide(PlannerAmount.of(50))))) <= 0;
    }

    private void pivot() {
        if (linear == null) {
            // Only needed from here on, so it does not hold up the first solution.
            bound = bound.max(Weights.bound(model, usable, firstPrices));
            // An improvement takes many pivots, so do not begin what cannot be completed anyway.
            if (good() || best != null && 200L * (usable.size() + closure.size()) > maxImprovement) {
                finish();
                return;
            }
            double unit = 1;
            for (int target : targets) unit = Math.max(unit, Model.about(model.demand[target].subtract(model.stock[target])));
            balance = new Balance(model, reach, usable, required, targets, unit, true);
            linear = balance.linear;
            suggest();
            linearEffort = 0;
        }
        for (int i = 0; i < PIVOTS_PER_STEP; i++) if (!linear.step()) break;
        effort += linear.effort() - linearEffort;
        linearEffort = linear.effort();
        if (linear.status() == SimplexSolver.Status.RUNNING) {
            if (best != null && linearEffort > maxImprovement) finish();
            return;
        }
        if (linear.status() == SimplexSolver.Status.OPTIMAL) {
            if (genuine()) bound = bound.max(Weights.bound(model, usable, balance.prices()));
            if (good()) finish();
            else phase = Phase.ROUND;
            return;
        }
        infeasible();
    }

    private void infeasible() {
        // Later on, limits are tighter than the real ones, so nothing follows from them.
        if (linear.status() == SimplexSolver.Status.INFEASIBLE && genuine() && best == null) {
            weights = Weights.impossible(model, usable, balance);
            if (weights != null) {
                status = Status.IMPOSSIBLE;
                return;
            }
        }
        searchOrFinish();
    }

    /** The linear program need not begin from nothing when there is a route already. */
    private void suggest() {
        var needed = new HashSet<Integer>();
        for (int n = 0; n < model.nodes.size(); n++) if (required[n].compareTo(model.stock[n]) > 0) needed.add(n);
        for (var step : lastRoute) needed.addAll(step.inputs());
        int[] made = new int[usable.size()];
        Arrays.fill(made, -1);
        int[][] taken = new int[made.length][];
        for (var step : lastRoute) {
            int j = Collections.binarySearch(usable, step.edge());
            var process = model.processes.get(step.edge());
            for (int output : process.outputs()) {
                // Each node is made in one way only.
                if (made[j] < 0 && Allotment.net(process, output).signum() > 0 && needed.remove(output)) made[j] = output;
            }
            taken[j] = new int[process.options().length];
            for (int s = 0; s < taken[j].length; s++) {
                // Options that cannot be had are left out of the linear program.
                for (int option : process.options()[s]) {
                    if (option == step.inputs().get(s)) break;
                    if (reach.contains(option)) taken[j][s]++;
                }
            }
        }
        balance.suggest(made, taken);
    }

    /** What is worth trying when shares led nowhere. */
    private void searchOrFinish() {
        if (best != null) {
            finish();
            return;
        }
        suspects.removeAll(dead);
        phase = Phase.SUSPECT;
        trial = null;
        anyDead = false;
    }

    /** Neither shares nor trying everything led anywhere, so try whole numbers near the shares. */
    private void startBranching() {
        phase = Phase.PREPARE;
        if (depth > 0 || usable.size() > MAX_BRANCHED) return;
        double unit = 1;
        for (int target : targets) unit = Math.max(unit, Model.about(model.demand[target].subtract(model.stock[target])));
        branching = new Branching(model, reach, usable, targets, unit);
        phase = Phase.BRANCH;
    }

    private void branch() {
        long before = branching.effort();
        var exact = branching.step();
        effort += branching.effort() - before;
        if (exact != null) {
            var allotment = new Allotment(model, model.demand, shares(branching.balance, null, exact), true, Allotment.Preference.SHARE, null);
            if (propose(allotment, new ArrayList<>())) {
                if (good()) {
                    finish();
                    return;
                }
                branching.improve(Model.about(bestCost));
            } else branching.reject();
        }
        if (!branching.done()) return;
        boolean proven = branching.exhausted();
        branching = null;
        if (proven && best == null) status = Status.IMPOSSIBLE;
        else if (best != null) finish();
        else phase = Phase.PREPARE;
    }

    /**
     * Looks at one process that got stuck: before its first execution, all it needs has to come from the stock and
     * the others. If that is impossible, it is never executed, and the problem is a smaller one.
     */
    private void suspect() {
        if (suspects.isEmpty()) {
            trial = null;
            if (anyDead) {
                restart();
                return;
            }
            search = Search.of(model, usable);
            if (search == null) startBranching();
            else phase = Phase.SEARCH;
            return;
        }
        int p = suspects.iterator().next();
        suspects.remove(p);
        int column = usable.indexOf(p);
        if (column < 0) return;
        var process = model.processes.get(p);
        // As long as the stock, which may have room for more nodes.
        var needs = new PlannerAmount[model.stock.length];
        Arrays.fill(needs, PlannerAmount.ZERO);
        // Leaving out inputs with a choice only makes it look easier than it is.
        for (int s = 0; s < process.needs().length; s++) {
            if (process.options()[s].length == 1) needs[process.options()[s][0]] = needs[process.options()[s][0]].add(process.needs()[s]);
        }
        if (trial == null) {
            var nothing = new PlannerAmount[needs.length];
            Arrays.fill(nothing, PlannerAmount.ZERO);
            // Huge stock next to a single container is hard on the numbers. The proof below uses the real stock.
            var some = model.stock.clone();
            for (int n = 0; n < some.length; n++) some[n] = some[n].min(PlannerAmount.of((long) MAX_TRIAL_STOCK));
            trial = new Balance(model.with(some, nothing), reach, usable, nothing, targets, 1, false);
        }
        var solver = trial.linear;
        long before = solver.effort();
        solver.ban(column, true);
        for (int n = 0; n < needs.length; n++) if (needs[n].signum() > 0) trial.require(n, needs[n]);
        long most = Math.min(MAX_SUSPECT_EFFORT, maxEffort - effort);
        while (solver.step() && solver.effort() - before <= most) { }
        boolean proven = false;
        if (solver.status() == SimplexSolver.Status.INFEASIBLE) {
            var others = new ArrayList<>(usable);
            others.remove(column);
            if (Weights.impossible(model.with(model.stock, needs), others, trial) != null) {
                dead.add(p);
                anyDead = true;
                proven = true;
            }
        }
        if (!proven) startable.put(p, needs);
        effort += solver.effort() - before;
        if (solver.status() == SimplexSolver.Status.RUNNING) {
            trial = null;
            return;
        }
        solver.ban(column, false);
        for (int n = 0; n < needs.length; n++) if (needs[n].signum() > 0) trial.require(n, needs[n].negate());
    }

    /** From the beginning, without the dead processes. */
    private void restart() {
        phase = Phase.START;
        indexed = null;
        pricing = null;
        linear = null;
        balance = null;
        exhausted.clear();
        raises.clear();
        routes = 0;
        reserves = 0;
        corrections = 0;
        lastRoute = List.of();
        startable.clear();
        part = null;
        preparation = null;
    }

    private void search() {
        effort += 16L * usable.size() * model.nodes.size();
        if (search.step()) return;
        if (search.exhausted()) status = Status.IMPOSSIBLE;
        else {
            if (search.found() != null && Schedule.finalStock(model, search.found()) != null) {
                best = search.found();
                bestCost = search.cost();
                finish();
            } else startBranching();
        }
        search = null;
    }

    /**
     * Asking for something to be left at the end is more than necessary: the last execution may use it up. So solve
     * for what the first execution of a stuck process needs, and then the problem itself from there.
     */
    private void prepare() {
        if (part == null) {
            var next = startable.entrySet().iterator();
            if (depth >= MAX_DEPTH || prepared >= (depth == 0 ? MAX_PREPARED : MAX_NESTED) || !next.hasNext()) {
                finish();
                return;
            }
            var each = next.next();
            next.remove();
            boolean ready = true;
            for (int n = 0; n < model.stock.length; n++) ready &= each.getValue()[n].compareTo(model.stock[n]) <= 0;
            if (ready) return;
            prepared++;
            preparing = each.getKey();
            preparation = null;
            part = part(model.with(model.stock, each.getValue()), 0);
            return;
        }
        long before = part.effort;
        boolean running = part.step();
        effort += part.effort - before;
        if (running) return;
        var done = part;
        part = null;
        if (done.status == Status.UNDECIDED) missed.merge(done.goal, done.depth, Math::min);
        if (preparation == null) {
            if (done.status == Status.IMPOSSIBLE) {
                // It can never be executed, so this is a smaller problem.
                dead.add(preparing);
                restart();
            } else if (done.status == Status.SOLVED) {
                preparation = done.best;
                preparationCost = done.bestCost;
                part = part(model.with(Schedule.finalStock(done.model, done.best), model.demand), maxImprovement);
            }
            return;
        }
        if (done.status != Status.SOLVED) return;
        var rounds = new ArrayList<>(preparation);
        rounds.addAll(done.best);
        if (Schedule.finalStock(model, rounds) == null) return;
        best = rounds;
        bestCost = preparationCost.add(done.bestCost);
        finish();
    }

    private AllotmentSolver<N, P> part(Model<N, P> other, long improvement) {
        var result = new AllotmentSolver<>(other, Math.min(MAX_PART_EFFORT, maxEffort - effort), improvement, depth + 1, dead);
        result.indexed = indexed;
        result.missed = missed;
        result.goal = new Goal(List.of(other.stock), List.of(other.demand));
        // Deeper parts try less, so they would not get there either.
        if (missed.getOrDefault(result.goal, Integer.MAX_VALUE) <= result.depth) result.finish();
        return result;
    }

    /** Whether the limits are those of the problem itself. */
    private boolean genuine() { return corrections == 0 && reserves == 0; }

    private void round() {
        double[] values = linear.values();
        double most = 0;
        for (int j = 0; j < usable.size(); j++) most = Math.max(most, values[j] * balance.unit);
        var exact = most < MANY ? null : balance.exactly();
        if (linear.status() != SimplexSolver.Status.OPTIMAL) {
            infeasible();
            return;
        }
        var shares = shares(balance, values, exact);
        Map<Integer, PlannerAmount> least = null;
        boolean found = false;
        var stuck = new ArrayList<Schedule.Stuck>();
        for (var preference : Allotment.Preference.values()) {
            var allotment = new Allotment(model, required, shares, true, preference, balance.prices());
            found |= propose(allotment, stuck.isEmpty() ? stuck : new ArrayList<>());
            if (!allotment.missing.isEmpty() && (least == null || allotment.missing.size() < least.size())) least = allotment.missing;
        }
        if (!found && !stuck.isEmpty()) {
            var before = required.clone();
            if (reserve(stuck)) {
                for (int n = 0; n < required.length; n++) if (!required[n].equals(before[n])) balance.require(n, required[n].subtract(before[n]));
                phase = Phase.LINEAR;
                return;
            }
        }
        if (found || least == null || ++corrections > MAX_CORRECTIONS) {
            searchOrFinish();
            return;
        }
        // Whole numbers need a little more than the shares said, so plan with that much less.
        least.forEach(balance::require);
        phase = Phase.LINEAR;
    }

    /** For amounts in doubles, or for exact ones if there are any. */
    private List<Allotment.Share> shares(Balance balance, double[] values, BigInteger[] exact) {
        double unit = balance.unit;
        int[][] splits = balance.splits;
        var shares = new ArrayList<Allotment.Share>();
        for (int j = 0; j < usable.size(); j++) {
            if (exact == null ? values[j] * unit <= 1e-9 : exact[j].bitLength() <= Balance.BITS - 30) continue;
            int[][] options = model.processes.get(usable.get(j)).options();
            var parts = new double[options.length][];
            var taken = exact == null ? null : new PlannerAmount[options.length][];
            for (int s = 0; s < parts.length; s++) {
                parts[s] = new double[options[s].length];
                if (exact != null) {
                    taken[s] = new PlannerAmount[parts[s].length];
                    Arrays.fill(taken[s], PlannerAmount.ZERO);
                }
                double sum = 0;
                int next = splits[j][s];
                for (int k = 0; k < parts[s].length; k++) if (next < 0 || reach.contains(options[s][k])) {
                    if (next < 0) parts[s][k] = 1;
                    else if (exact == null) parts[s][k] = values[next++];
                    else {
                        parts[s][k] = number(exact[next]);
                        taken[s][k] = whole(exact[next++]);
                    }
                    sum += parts[s][k];
                }
                if (sum > 0) for (int k = 0; k < parts[s].length; k++) parts[s][k] /= sum;
                else {
                    // Rounding errors can leave an execution without a source. Any that can be had will do.
                    int k = 0;
                    while (!reach.contains(options[s][k])) k++;
                    parts[s][k] = 1;
                }
            }
            shares.add(exact == null ? new Allotment.Share(usable.get(j), values[j] * unit, parts)
                : new Allotment.Share(usable.get(j), number(exact[j]), parts, whole(exact[j]), taken));
        }
        return shares;
    }

    private static double number(BigInteger exact) { return Math.scalb(exact.shiftRight(Balance.BITS - 64).doubleValue(), -64); }

    // A hair below a whole number counts as that number.
    private static PlannerAmount whole(BigInteger exact) {
        return PlannerAmount.of(exact.add(BigInteger.ONE.shiftLeft(Balance.BITS - 24)).shiftRight(Balance.BITS));
    }

    /** A part of a solution in terms of the caller; {@code used} holds what each input takes from which node. */
    public record Step<N, P>(P process, PlannerAmount times, List<Map<N, PlannerAmount>> used) {}

    public record Round<N, P>(List<Step<N, P>> steps, PlannerAmount times) {}

    public PlannerAmount cost() { return bestCost; }

    public List<Round<N, P>> rounds() {
        var result = new ArrayList<Round<N, P>>();
        for (var round : best) {
            var steps = new ArrayList<Step<N, P>>();
            for (var step : round.steps()) {
                var used = new ArrayList<Map<N, PlannerAmount>>();
                int[][] options = model.processes.get(step.process()).options();
                for (int s = 0; s < options.length; s++) {
                    var each = new HashMap<N, PlannerAmount>();
                    for (int k = 0; k < options[s].length; k++) if (step.used()[s][k].signum() > 0) each.put(model.nodes.get(options[s][k]), step.used()[s][k]);
                    used.add(each);
                }
                steps.add(new Step<>(model.values.get(step.process()), step.times(), used));
            }
            result.add(new Round<>(steps, round.times()));
        }
        return result;
    }

    public Map<N, PlannerAmount> remaining() { return model.named(Schedule.finalStock(model, best)); }

    /** Demanded nodes that nothing leads to. */
    public List<N> unreachable() { return unreachable.stream().map(model.nodes::get).toList(); }

    /** Empty if something is unreachable, or if everything possible has been tried. */
    public Map<N, PlannerAmount> weights() { return weights == null ? Map.of() : model.named(weights); }

    /** Total executions of each process, by index. */
    Map<Integer, PlannerAmount> executions() {
        var result = new HashMap<Integer, PlannerAmount>();
        for (var round : best) for (var step : round.steps()) result.merge(step.process(), step.times().multiply(round.times()), PlannerAmount::add);
        return result;
    }
}
