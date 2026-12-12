package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.dayStart;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import org.atms.oj.OjData.Verdict;
import org.atms.oj.OjTrainingRepository.DailyTotals;
import org.atms.oj.OjTrainingRepository.RatingPoint;
import org.atms.oj.OjTrainingRepository.Sample;
import org.springframework.stereotype.Component;

/** 在同步发布事务中按上海自然日计算绑定的累计快照。 */
@Component
class OjSnapshots {
    private static final Comparator<RatingPoint> BY_CONTEST = Comparator.comparing(RatingPoint::start)
            .thenComparing(RatingPoint::settled).thenComparing(RatingPoint::id);
    private final OjTrainingRepository training;

    /** 使用同一事务中可见的已去重明细。 */
    OjSnapshots(OjTrainingRepository training) {
        this.training = training;
    }

    /** 基于覆盖下界重算累计量，补判或历史数据修正可更新后续所有日终快照。 */
    DailyTotals publish(long accountId, LocalDateTime from, LocalDateTime end, LocalDateTime now,
                        boolean ratingComplete, LocalDate refreshDate) {
        var totals = new SubmissionTotals();
        training.forEachSubmission(accountId, from, end, totals::add);
        totals.finishDay();
        var ratings = training.ratingPoints(accountId, from, end).stream()
                .sorted(Comparator.comparing(RatingPoint::availableAt)).toList();
        LocalDate last = businessDate(end);
        var snapshots = new ArrayList<DailyTotals>();
        RatingPoint latest = null;
        DailyTotals refreshTotals = null;
        int nextRating = 0;
        for (LocalDate date = businessDate(from); date.isBefore(last); date = date.plusDays(1)) {
            LocalDateTime cutoff = dayStart(date.plusDays(1));
            while (nextRating < ratings.size() && ratings.get(nextRating).availableAt().isBefore(cutoff)) {
                RatingPoint candidate = ratings.get(nextRating++);
                if (latest == null || BY_CONTEST.compare(candidate, latest) > 0) {
                    latest = candidate;
                }
            }
            DateTotals value = totals.through(date);
            boolean fullDay = !from.isAfter(dayStart(date));
            DayCounts counts = totals.on(date);
            Integer rating = latest == null ? null : latest.rating();
            var snapshot = new DailyTotals(date, value.solved(), value.submissions(), rating, value.difficulty(),
                    fullDay ? counts.solved() : null, fullDay ? counts.submissions() : null,
                    fullDay && ratingComplete ? rating : null);
            snapshots.add(snapshot);
            if (date.equals(refreshDate)) {
                refreshTotals = snapshot;
            }
        }
        training.upsertSnapshots(accountId, snapshots, now);
        return refreshTotals;
    }

    /** 处理已按时间排序的提交，在第一次 AC 所属日期计入累计过题。 */
    private static final class SubmissionTotals {
        private final HashSet<String> solvedIds = new HashSet<>();
        private final HashSet<String> dailySolvedIds = new HashSet<>();
        private final Map<LocalDate, DayCounts> dailyCounts = new HashMap<>();
        private final Map<LocalDate, DateTotals> byDate = new HashMap<>();
        private final Map<String, Integer> difficulties = new HashMap<>();
        private DateTotals latest = new DateTotals(0, 0, Map.of());
        private int submissions;
        private boolean unknownSolution;
        private int dailySubmissions;
        private boolean unknownDailySolution;
        private LocalDate accumulatedDate;

        /** 读入一条已按外部提交 ID 持久化去重的记录。 */
        void add(Sample item) {
            LocalDate date = businessDate(item.time());
            if (!date.equals(accumulatedDate)) {
                finishDay();
                accumulatedDate = date;
                dailySolvedIds.clear();
                dailySubmissions = 0;
                unknownDailySolution = false;
            }
            submissions++;
            dailySubmissions++;
            if (item.verdict() == Verdict.ACCEPTED) {
                if (item.problemId() == null) {
                    unknownSolution = true;
                    unknownDailySolution = true;
                } else {
                    dailySolvedIds.add(item.problemId());
                    if (solvedIds.add(item.problemId())) {
                        difficulties.merge(item.difficulty() == null ? "unknown" : item.difficulty(), 1, Integer::sum);
                    }
                }
            }
        }

        /** 仅在自然日切换时复制累计难度分布。 */
        void finishDay() {
            if (accumulatedDate != null) {
                byDate.put(accumulatedDate, new DateTotals(unknownSolution ? null : solvedIds.size(),
                        submissions, unknownSolution ? null : Map.copyOf(difficulties)));
                dailyCounts.put(accumulatedDate, new DayCounts(unknownDailySolution ? null : dailySolvedIds.size(),
                        dailySubmissions));
            }
        }

        /** 在没有新增提交的日期沿用上一个已确认累计量。 */
        DateTotals through(LocalDate date) {
            latest = byDate.getOrDefault(date, latest);
            return latest;
        }

        /** 完整覆盖且没有提交的自然日记为零。 */
        DayCounts on(LocalDate date) {
            return dailyCounts.getOrDefault(date, DayCounts.EMPTY);
        }
    }

    /** 自然日内提交数与当日去重过题数。 */
    private record DayCounts(Integer solved, int submissions) {
        private static final DayCounts EMPTY = new DayCounts(0, 0);
    }

    /** 当日聚合后的提交数和过题数，无法确定时保留空值。 */
    private record DateTotals(Integer solved, int submissions, Map<String, Integer> difficulty) {}
}
