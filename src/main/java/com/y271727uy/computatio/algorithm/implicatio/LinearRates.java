package com.y271727uy.computatio.algorithm.implicatio;

/**
 * Prices that are linear in those of the inputs, as plain numbers: an execution of edge e costs {@code base[e]} plus
 * the price of each input times its rate, and that is divided by how much of the output it yields.
 *
 * <p>All but {@code base} are laid out edge by edge, in the order of inputs and outputs. If the only option of an input
 * is an output as well, its rate is what remains after taking off that yield, or minus the whole amount if nothing
 * remains. So it costs nothing where it comes back, but still counts in full for the price of that output, as nothing
 * can pay for itself. Takes ownership of the arrays.</p>
 */
public record LinearRates(double[] base, double[] rates, int[] firstOutput, double[] yields) {}
