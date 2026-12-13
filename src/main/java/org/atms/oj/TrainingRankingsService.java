package org.atms.oj;

import static java.util.Comparator.comparing;
import static java.util.Comparator.nullsLast;
import static java.util.Comparator.reverseOrder;
import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.now;
import static org.atms.oj.TrainingDailyReports.sumSolved;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.atms.auth.ActiveMembers;
import org.atms.auth.ActiveMembers.Member;
import org.atms.auth.AuthService.Session;
import org.atms.oj.TrainingDailyReports.Day;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 在同一只读快照中复核成员并计算队内训练排行。 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class TrainingRankingsService {
    private final ActiveMembers activeMembers;
    private final TrainingDailyReports reports;

    /** 复用在队成员范围和训练有效日报。 */
    TrainingRankingsService(ActiveMembers activeMembers, TrainingDailyReports reports) {
        this.activeMembers = activeMembers;
        this.reports = reports;
    }

    /** 按完整性和已知逐日 AC 排序，保留并列名次后分页。 */
    Rankings rankings(Session actor, String from, String to, int page, int pageSize) {
        activeMembers.requireActive(actor);
        LocalDate today = businessDate(now());
        TrainingDateRange range = TrainingDateRange.parse(from, to, today, today.plusDays(1));
        List<RankingItem> items = activeMembers.list(List.of()).stream()
                .map(member -> rankingItem(member, range))
                .sorted(comparing(RankingItem::dataComplete).reversed()
                        .thenComparing(RankingItem::dailySolved, nullsLast(reverseOrder()))
                        .thenComparingLong(item -> Long.parseLong(item.userId())))
                .toList();

        var ranked = new ArrayList<RankingItem>(items.size());
        Long previous = null;
        int rank = 0;
        for (RankingItem item : items) {
            Integer itemRank = null;
            if (item.dataComplete()) {
                if (!Objects.equals(previous, item.dailySolved())) {
                    rank = ranked.size() + 1;
                    previous = item.dailySolved();
                }
                itemRank = rank;
            }
            ranked.add(new RankingItem(item.userId(), item.nickname(), item.dailySolved(), item.coveredDays(),
                    item.expectedDays(), item.dataComplete(), itemRank));
        }
        int total = ranked.size();
        int offset = (int) Math.min(total, ((long) page - 1) * pageSize);
        int end = (int) Math.min(total, (long) offset + pageSize);
        return new Rankings(range.startDate(), range.endDate(), ranked.subList(offset, end), page, pageSize,
                total, Math.ceilDiv(total, pageSize));
    }

    /** 以每日 AC 可确认的天数衡量成员的区间覆盖。 */
    private RankingItem rankingItem(Member member, TrainingDateRange range) {
        var days = reports.byDate(member.id(), range.startDate(), range.endDate().minusDays(1)).values();
        int covered = (int) days.stream().filter(Day::solvedComplete).count();
        int expected = range.days();
        return new RankingItem(member.userId(), member.nickname(), sumSolved(days), covered,
                expected, covered == expected, null);
    }

    /** 单名成员的训练排行项。 */
    record RankingItem(String userId, String nickname, Long dailySolved, int coveredDays, int expectedDays,
                       boolean dataComplete, Integer rank) {}

    /** 训练排行的区间和分页响应。 */
    record Rankings(LocalDate startDate, LocalDate endDate, List<RankingItem> items, int page, int pageSize,
                    int total, int totalPages) {}
}
