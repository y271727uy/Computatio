package com.y271727uy.computatio.algorithm.stalinsort;

import java.util.ArrayList;
import java.util.List;
/**
 * “不忠诚的同志，枪毙！”
 * 斯大林同志正在审查一个数列。他的原则是：从左到右看，如果当前数字比上一个留下的数字小，就立即枪毙（删除）。
 * 但斯大林同志比较仁慈，他允许你选择一个起点开始审查，而不是必须从第一个数开始。他想知道，通过这种方式，最多能留下多少个数？
 * 1,2,3,4,6,7,5,10
 * 6,7,5?
 * 枪毙5！
 **/
public final class StalinSort {

    private StalinSort() {
    }

    public static <T extends Comparable<? super T>> List<T> sort(List<T> list) {
        List<T> result = new ArrayList<>();
        if (list == null || list.isEmpty()) {
            return result;
        }

        T lastKept = null;
        for (T current : list) {
            if (current == null) {
                continue; //来个npe炸不死你
            }
            if (lastKept == null || current.compareTo(lastKept) >= 0) {
                result.add(current);
                lastKept = current;
            }
        }
        return result;
    }
}
