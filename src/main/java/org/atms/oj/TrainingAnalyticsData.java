package org.atms.oj;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Coverage;

/** 训练统计的只读投影。账号归属等内部字段仅用于查询结果计算。 */
final class TrainingAnalyticsData {
    private TrainingAnalyticsData() {}

    record DateRange(LocalDate startDate, LocalDate endDate) {
        int days() {
            return Math.toIntExact(ChronoUnit.DAYS.between(startDate, endDate));
        }

        List<LocalDate> dates() {
            return startDate.datesUntil(endDate).toList();
        }
    }

    record Member(long id, String nickname) {
        String userId() {
            return Long.toString(id);
        }
    }

    record PlatformDay(Platform platform, Long dailySubmissions, Long dailySolved, Coverage coverage) {}

    record Day(LocalDate statisticDate, Long dailySubmissions, Long dailySolved, Coverage coverage,
               boolean solvedComplete, List<PlatformDay> platforms) {}

    record Totals(Long totalSubmissions, Long totalDailySolved, int recordedDays, int coveredDays) {}

    record Overview(String userId, String nickname, LocalDate startDate, LocalDate endDate,
                    Totals totals, Day today, List<Day> daily, List<RecentContest> recentContests) {}

    record RankingItem(String userId, String nickname, Long dailySolved, int coveredDays, int expectedDays,
                       boolean dataComplete, Integer rank) {}

    record Rankings(LocalDate startDate, LocalDate endDate, List<RankingItem> items, int page, int pageSize,
                    int total, int totalPages) {}

    record RatingObservation(long userId, long accountId, LocalDate date, int rating, boolean baselineEligible) {}

    record RatingDay(LocalDate statisticDate, Integer rating, Long ratingChange) {}

    record MemberTrend(String userId, String nickname, Integer ratingBefore, List<Day> daily,
                       List<RatingDay> ratingTrend) {}

    record Trends(LocalDate startDate, LocalDate endDate, Platform platform, List<MemberTrend> members) {}

    record ContestRow(long accountId, Platform platform, String externalId, String name, LocalDate date, LocalDateTime startsAt,
                      ParticipantType participantType, String url, Integer solved, Integer total, Integer upsolved, Integer rank,
                      Integer oldRating, Integer newRating, Instant coveredUntil, boolean automatic) {}

    record RecentContest(Platform platform, String contestName, LocalDate contestDate, String contestUrl,
                         Integer solvedCount, Integer totalProblems, Integer upsolvedCount, Integer pendingCount,
                         Integer contestRank, Long ratingChange, Instant upsolvedCoveredUntil) {}
}
