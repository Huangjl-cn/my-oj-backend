package com.hjl.oj.model.dto.share;

import com.hjl.oj.model.vo.DifficultyCountVO;

import java.util.List;

/**
 * 分享战绩时的数字
 *
 * @param solved       一共通过了几道题（题库里的）
 * @param streak       连续做题天数：今天做了从今天往前数，今天还没做从昨天数（和学习统计页一样）
 * @param weekSolved   最近 7 天第一次通过的题数
 * @param weekSubmits  最近 7 天的提交次数
 * @param weekDays     最近 7 天每天的提交次数，从 6 天前到今天
 * @param byDifficulty 按难度的通过数（all 等于 solved）
 * @param date         分享的那天（yyyy-MM-dd），日历的最后一天
 * @param calendarDays 最近 84 天（12 周）每天的提交次数，从 83 天前到今天
 */
public record ShareStats(int solved, int streak, int weekSolved, int weekSubmits, List<Integer> weekDays,
                         DifficultyCountVO byDifficulty, String date, List<Integer> calendarDays) {
}
