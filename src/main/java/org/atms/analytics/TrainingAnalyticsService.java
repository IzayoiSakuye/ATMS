package org.atms.analytics;

import static org.atms.oj.OjData.SHANGHAI;
import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.now;
import static org.atms.oj.TrainingDailyReports.sumSolved;
import static org.atms.oj.TrainingDailyReports.sumSubmissions;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.atms.analytics.TrainingAnalyticsData.MemberTrend;
import org.atms.analytics.TrainingAnalyticsData.Overview;
import org.atms.analytics.TrainingAnalyticsData.RatingDay;
import org.atms.analytics.TrainingAnalyticsData.RatingObservation;
import org.atms.analytics.TrainingAnalyticsData.Totals;
import org.atms.analytics.TrainingAnalyticsData.Trends;
import org.atms.analytics.TrainingWeeklyReport.Activity;
import org.atms.analytics.TrainingWeeklyReport.MemberWeek;
import org.atms.analytics.TrainingWeeklyReport.ReportCoverage;
import org.atms.analytics.TrainingWeeklyReport.TeamDay;
import org.atms.auth.ActiveMembers;
import org.atms.auth.ActiveMembers.Member;
import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.DailyCoverage;
import org.atms.oj.OjData.Platform;
import org.atms.oj.TrainingDailyReports;
import org.atms.oj.TrainingDailyReports.Day;
import org.atms.oj.TrainingDateRange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 使用同一数据库快照校验成员和读取训练统计。 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class TrainingAnalyticsService {
    private final TrainingAnalyticsRepository training;
    private final TrainingDailyReports reports;
    private final ActiveMembers activeMembers;

    /** 组合已发布的比赛、有效日报和在队成员查询。 */
    TrainingAnalyticsService(TrainingAnalyticsRepository training, TrainingDailyReports reports,
                             ActiveMembers activeMembers) {
        this.training = training;
        this.reports = reports;
        this.activeMembers = activeMembers;
    }

    /** 汇总训练历史及热力图范围，并附上近期比赛。 */
    Overview overview(Session actor, long userId, String from, String to) {
        activeMembers.requireActive(actor);
        Member member = activeMembers.find(userId).orElseThrow(AuthError.USER_NOT_FOUND::failure);
        var at = now();
        LocalDate today = businessDate(at);
        LocalDate tomorrow = today.plusDays(1);
        TrainingDateRange range = TrainingDateRange.parse(from, to, tomorrow.minusWeeks(12), tomorrow);

        Map<LocalDate, Day> history = reports.byDate(member.id(), null, today);
        var totals = new Totals(sumSubmissions(history.values()),
                sumSolved(history.values()),
                (int) history.values().stream().filter(day -> day.coverage() != DailyCoverage.MISSING).count(),
                (int) history.values().stream().filter(Day::solvedComplete).count());
        var contests = TrainingRecentContests.latest(training.contests(member.id(), today, at));
        return new Overview(member.userId(), member.nickname(), range.startDate(), range.endDate(),
                totals, day(history, today), range.dates().stream().map(date -> day(history, date)).toList(), contests);
    }

    /** 查询所选在队成员的训练和 Rating 趋势。 */
    Trends trends(Session actor, String from, String to, Platform platform, List<Long> memberIds) {
        activeMembers.requireActive(actor);
        LocalDate today = businessDate(now());
        TrainingDateRange range = TrainingDateRange.parse(from, to, today.minusDays(7), today);
        List<LocalDate> dates = range.dates();
        List<Member> members = activeMembers.list(memberIds);
        var observations = training.ratings(members.stream().map(Member::id).toList(), platform, range).stream()
                .collect(Collectors.groupingBy(RatingObservation::userId));
        List<MemberTrend> trends = members.stream().map(member -> memberTrend(member, range, dates,
                observations.getOrDefault(member.id(), List.of()))).toList();
        return new Trends(range.startDate(), range.endDate(), platform, trends);
    }

    /** 从当前在队成员的有效日报汇总一周，保留每项指标的已知小计。 */
    TrainingWeeklyReport weeklyReport(Session actor, String weekStart) {
        activeMembers.requireAdministrator(actor);
        TrainingDateRange range = TrainingAnalyticsInput.completedWeek(weekStart, businessDate(now()));
        LocalDate weekEnd = range.endDate().minusDays(1);
        List<Member> members = activeMembers.list(List.of());
        var byDate = new HashMap<LocalDate, List<Day>>();
        var memberWeeks = new ArrayList<MemberWeek>(members.size());
        int membersWithReports = 0;
        for (Member member : members) {
            var memberDays = reports.byDate(member.id(), range.startDate(), weekEnd).values();
            for (Day day : memberDays) {
                byDate.computeIfAbsent(day.statisticDate(), date -> new ArrayList<>()).add(day);
            }
            Activity totals = reportTotals(memberDays, range.days());
            if (totals.coverage().recordedSlots() > 0) {
                membersWithReports++;
            }
            memberWeeks.add(new MemberWeek(member.userId(), member.nickname(), totals));
        }

        List<TeamDay> teamDays = range.dates().stream()
                .map(date -> new TeamDay(date, reportTotals(byDate.getOrDefault(date, List.of()), members.size())))
                .toList();
        List<Day> allDays = byDate.values().stream().flatMap(List::stream).toList();
        Activity totals = reportTotals(allDays, (long) members.size() * range.days());
        return new TrainingWeeklyReport(range.startDate(), weekEnd, SHANGHAI.getId(), members.size(),
                membersWithReports, totals, teamDays, List.copyOf(memberWeeks),
                "提交量与 AC 分别按各 OJ 有效日报相加。同一道题在不同日期通过时分别计入。",
                reportSummary(totals, membersWithReports, members.size()));
    }

    /** 以成员与日期的组合为覆盖单位，部分日报也可贡献已知计数。 */
    private Activity reportTotals(Collection<Day> days, long expectedSlots) {
        long complete = days.stream().filter(day -> day.coverage() == DailyCoverage.COMPLETE).count();
        long partial = days.stream().filter(day -> day.coverage() == DailyCoverage.PARTIAL).count();
        long recorded = complete + partial;
        return new Activity(sumSubmissions(days), sumSolved(days),
                new ReportCoverage(recorded, expectedSlots, complete, partial, expectedSlots - recorded));
    }

    /** 用已知值与覆盖数生成可直接展示的中文摘要。 */
    private String reportSummary(Activity totals, int membersWithReports, int teamSize) {
        String submissions = totals.submissions() == null ? "提交量未知" : "已知提交 " + totals.submissions() + " 次";
        String solved = totals.dailySolved() == null ? "AC 数未知" : "已知逐日 AC 合计 " + totals.dailySolved() + " 题次";
        ReportCoverage coverage = totals.coverage();
        return String.format(Locale.ROOT, "%s，%s。%d/%d 名在队成员有日报数据，覆盖 %d/%d 个成员日。",
                submissions, solved, membersWithReports, teamSize, coverage.recordedSlots(), coverage.expectedSlots());
    }

    /** 将单名成员的有效日报和可确认归属的 Rating 对齐到自然日。 */
    private MemberTrend memberTrend(Member member, TrainingDateRange range, List<LocalDate> dates,
                                    List<RatingObservation> observations) {
        RatingObservation baseline = baseline(observations, range.startDate());
        Map<LocalDate, List<RatingObservation>> byDate = observations.stream()
                .filter(row -> !row.date().isBefore(range.startDate()))
                .filter(row -> baseline == null || row.accountId() == baseline.accountId())
                .collect(Collectors.groupingBy(RatingObservation::date));
        var training = reports.byDate(member.id(), range.startDate(), range.endDate().minusDays(1));
        var daily = dates.stream().map(date -> day(training, date)).toList();
        var ratings = dates.stream().map(date -> {
            RatingObservation observation = uniqueAccount(byDate.getOrDefault(date, List.of()));
            Integer rating = observation == null ? null : observation.rating();
            Long change = rating == null || baseline == null ? null : (long) rating - baseline.rating();
            return new RatingDay(date, rating, change);
        }).toList();
        return new MemberTrend(member.userId(), member.nickname(), baseline == null ? null : baseline.rating(),
                daily, ratings);
    }

    /** 只采用区间前真实观测，且不拼接双方无法确认是同一账号的曲线。 */
    private RatingObservation baseline(List<RatingObservation> observations, LocalDate start) {
        List<RatingObservation> prior = observations.stream()
                .filter(row -> row.baselineEligible() && row.date().isBefore(start)).toList();
        if (prior.isEmpty()) {
            return null;
        }
        LocalDate latestDate = prior.getFirst().date();
        return uniqueAccount(prior.stream().takeWhile(row -> row.date().equals(latestDate)).toList());
    }

    /** 同日观测归属同一账号时，取已按时间排序的最新一条。 */
    private RatingObservation uniqueAccount(List<RatingObservation> sameDay) {
        if (sameDay.isEmpty()) {
            return null;
        }
        RatingObservation latest = sameDay.getFirst();
        return sameDay.stream().allMatch(row -> row.accountId() == latest.accountId()) ? latest : null;
    }

    /** 为区间内没有有效日报的日期保留缺失项。 */
    private Day day(Map<LocalDate, Day> days, LocalDate date) {
        Day known = days.get(date);
        return known == null ? new Day(date, null, null, DailyCoverage.MISSING, false, List.of()) : known;
    }
}
