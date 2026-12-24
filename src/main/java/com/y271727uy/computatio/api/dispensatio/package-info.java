/**
 * Dividing limited stock between processes that turn some things into others: how often to execute which, and in
 * which order. Latin <i>dispensatio</i>, weighing out and managing on someone's behalf.
 *
 * <p>Start with {@link com.y271727uy.computatio.api.dispensatio.Dispensatio}. What can be relied on:</p>
 * <ul>
 *   <li><b>Exact:</b> plans, costs, remaining amounts and proofs of impossibility. Doubles only make proposals, which
 *   are checked with whole numbers of any size before they are handed out. No setting changes that.</li>
 *   <li><b>Not guaranteed:</b> that a plan is the cheapest, that there is an answer at all
 *   ({@link com.y271727uy.computatio.api.dispensatio.Solver.Status#UNDECIDED}), and that a shortage is the least one.</li>
 * </ul>
 *
 * <h2>中文</h2>
 * <p>把有限的库存分配给一组“把某些东西变成另一些东西”的工序：每个工序执行几次、按什么顺序执行。从
 * {@link com.y271727uy.computatio.api.dispensatio.Dispensatio} 开始使用。哪些结果可以依赖：</p>
 * <ul>
 *   <li><b>精确：</b>方案、成本、剩余数量，以及“做不到”的证明。浮点数只用来提出候选，交出结果之前都会用任意大小的整数核对。
 *   任何设置都不会改变这一点。</li>
 *   <li><b>不保证：</b>方案是最便宜的；一定有结论（可能是
 *   {@link com.y271727uy.computatio.api.dispensatio.Solver.Status#UNDECIDED}）；缺料清单是最少的。</li>
 * </ul>
 */
package com.y271727uy.computatio.api.dispensatio;
