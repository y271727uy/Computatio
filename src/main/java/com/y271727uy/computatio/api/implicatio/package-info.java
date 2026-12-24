/**
 * Directed hypergraphs: edges which need several things at once. Latin <i>implicatio</i> is both an interweaving and
 * an implication. Answers what can be had, by which route, and what a target may depend on.
 *
 * <p>Quantities are ignored. If they matter, use {@link com.y271727uy.computatio.api.dispensatio}. Start with
 * {@link com.y271727uy.computatio.api.implicatio.Implicatio}, or with
 * {@link com.y271727uy.computatio.api.implicatio.Exploration} if reading the whole graph would take too long.</p>
 *
 * <h2>中文</h2>
 * <p>有向超图：一条边同时需要好几样东西。回答能得到什么、走哪条路线，以及目标可能依赖什么。<b>不计数量</b>；数量重要时请用
 * {@link com.y271727uy.computatio.api.dispensatio}。从 {@link com.y271727uy.computatio.api.implicatio.Implicatio}
 * 开始；如果读入整张图太慢，用 {@link com.y271727uy.computatio.api.implicatio.Exploration}。</p>
 */
package com.y271727uy.computatio.api.implicatio;
