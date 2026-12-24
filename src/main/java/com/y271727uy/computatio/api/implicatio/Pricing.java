package com.y271727uy.computatio.api.implicatio;

import com.y271727uy.computatio.algorithm.implicatio.RoutePricing;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The cheapest way found to have each node. Immutable if the edge price is a pure function.
 *
 * <h2>How good this is</h2>
 * <ul>
 *   <li>If no edge costs less than any of its inputs, prices are the lowest possible, apart from rounding: they are
 *   doubles, which hold about 15 digits.</li>
 *   <li>Otherwise, for instance when an edge splits one input into many outputs, they usually are, but this is not
 *   guaranteed. To bound the work, a node's price stops changing routes after it has dropped a few times. The route is
 *   valid and costs no more than its price either way.</li>
 *   <li>Each input is paid for separately. Something used in two places is therefore paid for twice, although a route
 *   lists the edge that makes it once. Finding the cheapest route with sharing is NP-hard.</li>
 * </ul>
 * <p><b>Risk:</b> amounts, stock and whole numbers of executions are ignored, so a price is good for comparing and ranking
 * but is no bill of materials. Use {@link com.y271727uy.computatio.api.dispensatio} for exact numbers.</p>
 *
 * <h2>中文</h2>
 * <p>找到的、得到每个节点最便宜的方式。只要价格函数是纯函数，对象就不可变。</p>
 * <ul>
 *   <li>如果没有哪条边比它的任何一项输入更便宜，那么除舍入误差外，价格就是最低的。价格是 double，约有 15 位有效数字。</li>
 *   <li>否则（例如一条边把一份输入拆成很多产物），价格通常也是最低的，<b>但不保证</b>。为了限制计算量，某个节点降价几次之后就不再改变路线。
 *   无论如何，路线都有效，且花费不超过标出的价格。</li>
 *   <li>每项输入分别付费。同一样东西用在两处就付两次，尽管路线里产出它的边只列一次。考虑共用时求最便宜路线是 NP 难问题。</li>
 * </ul>
 * <p><b>风险：</b>不考虑数量、库存和执行次数取整，所以价格适合比较和排序，<b>不能当作材料清单</b>。需要精确数字请用
 * {@link com.y271727uy.computatio.api.dispensatio}。</p>
 */
public final class Pricing<N, E> {
    private final RoutePricing<N, E> pricing;

    Pricing(RoutePricing<N, E> pricing) {
        this.pricing = pricing;
    }

    /**
     * An edge of a route, with the option chosen for each input.
     *
     * <p>中文：路线中的一条边，以及每项输入选中的选项。</p>
     */
    public record Step<N, E>(E edge, List<N> inputs) {}

    /**
     * Empty if the node cannot be had.
     *
     * <p>中文：节点的价格；得不到时为空。</p>
     *
     * @throws IllegalArgumentException if only certain targets were priced and this is not among what they depend on
     *                                  （只对部分目标算过价，而该节点不在其依赖范围内）
     */
    public OptionalDouble price(N node) { return pricing.price(node); }

    /**
     * The edges behind the prices of {@code targets}, each once and in executable order. Empty if one cannot be had. Does not
     * say how often to execute them.
     *
     * <p>中文：{@code targets} 的价格所对应的边，每条只列一次，按可执行的顺序排列。只要有一个目标得不到就为空。不说明每条边要执行几次。</p>
     */
    public Optional<List<Step<N, E>>> route(Collection<? extends N> targets) {
        return pricing.route(targets).map(steps -> steps.stream().map(step -> new Step<>(step.edge(), step.inputs())).toList());
    }
}
