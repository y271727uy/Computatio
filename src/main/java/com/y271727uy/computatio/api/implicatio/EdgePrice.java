package com.y271727uy.computatio.api.implicatio;

/**
 * What an output costs when an edge yields it, for example {@code 1 + sum} or {@code 1 + max} of the input prices.
 *
 * <p>Must never fall when an input price rises, and must always give the same result for the same arguments. Neither is
 * checked; otherwise prices and routes mean nothing. The result is at least 0; positive infinity rules the edge out.</p>
 *
 * <p>中文：一条边产出某个产物时，该产物的价格，例如输入价格的 {@code 1 + 总和} 或 {@code 1 + 最大值}。输入涨价时结果不能下降，
 * 相同参数必须得到相同结果；这两点<b>不会检查</b>，违反时价格和路线都没有意义。结果不小于 0；正无穷表示不使用这条边。</p>
 */
@FunctionalInterface
public interface EdgePrice<N, E> {
    /**
     * The price of {@code output}. May be called several times for the same edge.
     *
     * <p>中文：{@code output} 的价格。同一条边可能调用多次。</p>
     *
     * @param inputs the price of the cheapest option of each input, in the order of the inputs
     *               （每项输入中最便宜选项的价格，按输入顺序排列）
     */
    double of(E edge, double[] inputs, N output);
}
