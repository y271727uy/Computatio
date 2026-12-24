package com.y271727uy.computatio.api.dispensatio;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Why a demand cannot be met: a proof in exact numbers, not a list of what is lacking. For that, see
 * {@link Solver#shortage}.
 *
 * <p>Processes that can never be executed, not even once, are left out of account. If both parts are empty, everything
 * that could be done was tried without success.</p>
 *
 * <p>中文：需求无法满足的原因。这是用精确整数给出的证明，<b>不是缺料清单</b>；缺料清单见 {@link Solver#shortage}。一次都无法执行的工序不计入。
 * 如果两部分都为空，说明所有可能的做法都试过，没有一种可行。</p>
 *
 * @param unreachable demanded nodes that cannot be had in any amount（无论如何都得不到的所需节点）
 * @param weights     a weight per node, zero if absent. No process that can ever be executed yields more
 *                    weight than it takes in, yet the demand weighs more than the stock
 *                    （每个节点的权重，缺省为零。凡是能执行的工序，产出的总重都不超过投入，而需求却比库存更重）
 */
public record Impossibility<N>(List<N> unreachable, Map<N, BigInteger> weights) {}
