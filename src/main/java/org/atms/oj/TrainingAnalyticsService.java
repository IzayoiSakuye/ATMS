package org.atms.oj;

import static java.util.Comparator.comparing;
import static java.util.Comparator.nullsLast;
import static java.util.Comparator.reverseOrder;
import static org.atms.oj.OjData.SHANGHAI;
import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.now;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjAccountRepository.Role;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Coverage;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.Source;
import org.atms.oj.TrainingAnalyticsData.DateRange;
import org.atms.oj.TrainingAnalyticsData.Day;
import org.atms.oj.TrainingAnalyticsData.Member;
import org.atms.oj.TrainingAnalyticsData.MemberTrend;
import org.atms.oj.TrainingAnalyticsData.Overview;
import org.atms.oj.TrainingAnalyticsData.PlatformDay;
import org.atms.oj.TrainingAnalyticsData.RankingItem;
import org.atms.oj.TrainingAnalyticsData.Rankings;
import org.atms.oj.TrainingAnalyticsData.RatingDay;
import org.atms.oj.TrainingAnalyticsData.RatingObservation;
import org.atms.oj.TrainingAnalyticsData.Totals;
import org.atms.oj.TrainingAnalyticsData.Trends;
import org.atms.oj.TrainingWeeklyReport.Activity;
import org.atms.oj.TrainingWeeklyReport.MemberWeek;
import org.atms.oj.TrainingWeeklyReport.ReportCoverage;
import org.atms.oj.TrainingWeeklyReport.TeamDay;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 使用同一数据库快照校验成员和读取训练统计。 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class TrainingAnalyticsService {
    private static final Comparator<Daily> DAILY_PRECEDENCE = comparing((Daily row) -> row.source() != null)
            .thenComparing(row -> row.source() == Source.MANUAL)
            .thenComparing(Daily::updatedAt, Comparator.nullsFirst(Comparator.<Instant>naturalOrder()))
            .thenComparingLong(row -> Long.parseLong(row.accountId()));

    private final TrainingAnalyticsRepository training;
    private final OjReportRepository reports;
    private final OjAccountRepository accounts;

    TrainingAnalyticsService(TrainingAnalyticsRepository training, OjReportRepository reports,
                             OjAccountRepository accounts) {
        this.training = training;
        this.reports = reports;
        this.accounts = accounts;
    }

    Overview overview(Session actor, long userId, String from, String to) {
        requireActive(actor);
        Member member = training.member(userId).orElseThrow(AuthError.USER_NOT_FOUND::failure);
        var at = now();
        LocalDate today = businessDate(at);
        LocalDate tomorrow = today.plusDays(1);
        DateRange range = TrainingAnalyticsInput.range(from, to, tomorrow.minusWeeks(12), tomorrow);

        Map<LocalDate, Day> history = daily(member, null, today);
        var totals = new Totals(sumKnown(history.values(), Day::dailySubmissions),
                sumKnown(history.values(), Day::dailySolved),
                (int) history.values().stream().filter(day -> day.coverage() != Coverage.MISSING).count(),
                (int) history.values().stream().filter(Day::solvedComplete).count());
        var contests = TrainingRecentContests.latest(training.contests(member.id(), today, at));
        return new Overview(member.userId(), member.nickname(), range.startDate(), range.endDate(),
                totals, day(history, today), range.dates().stream().map(date -> day(history, date)).toList(), contests);
    }

    Rankings rankings(Session actor, String from, String to, int page, int pageSize) {
        requireActive(actor);
        LocalDate today = businessDate(now());
        DateRange range = TrainingAnalyticsInput.range(from, to, today, today.plusDays(1));
        List<RankingItem> items = training.members(List.of()).stream()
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

    Trends trends(Session actor, String from, String to, Platform platform, List<Long> memberIds) {
        requireActive(actor);
        LocalDate today = businessDate(now());
        DateRange range = TrainingAnalyticsInput.range(from, to, today.minusDays(7), today);
        List<LocalDate> dates = range.dates();
        List<Member> members = training.members(memberIds);
        var observations = training.ratings(members.stream().map(Member::id).toList(), platform, range).stream()
                .collect(Collectors.groupingBy(RatingObservation::userId));
        List<MemberTrend> trends = members.stream().map(member -> memberTrend(member, range, dates,
                observations.getOrDefault(member.id(), List.of()))).toList();
        return new Trends(range.startDate(), range.endDate(), platform, trends);
    }

    /** 从当前在队成员的有效日报汇总一周，保留每项指标的已知小计。 */
    TrainingWeeklyReport weeklyReport(Session actor, String weekStart) {
        requireAdministrator(actor);
        DateRange range = TrainingAnalyticsInput.completedWeek(weekStart, businessDate(now()));
        LocalDate weekEnd = range.endDate().minusDays(1);
        List<Member> members = training.members(List.of());
        var byDate = new HashMap<LocalDate, List<Day>>();
        var memberWeeks = new ArrayList<MemberWeek>(members.size());
        int membersWithReports = 0;
        for (Member member : members) {
            var memberDays = daily(member, range.startDate(), weekEnd).values();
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
        long complete = days.stream().filter(day -> day.coverage() == Coverage.COMPLETE).count();
        long partial = days.stream().filter(day -> day.coverage() == Coverage.PARTIAL).count();
        long recorded = complete + partial;
        return new Activity(sumKnown(days, Day::dailySubmissions), sumKnown(days, Day::dailySolved),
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

    /** 在周报快照中复核调用方仍在队且具备管理员角色。 */
    private void requireAdministrator(Session actor) {
        if (actor == null) {
            throw AuthError.UNAUTHORIZED.failure();
        }
        var member = accounts.member(actor.userId(), false).filter(OjAccountRepository.Member::active)
                .orElseThrow(AuthError.ACCOUNT_INACTIVE::failure);
        if (member.role() != Role.ADMIN && member.role() != Role.SUPER_ADMIN) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    private RankingItem rankingItem(Member member, DateRange range) {
        var days = daily(member, range.startDate(), range.endDate().minusDays(1)).values();
        int covered = (int) days.stream().filter(Day::solvedComplete).count();
        int expected = range.days();
        return new RankingItem(member.userId(), member.nickname(), sumKnown(days, Day::dailySolved), covered,
                expected, covered == expected, null);
    }

    private MemberTrend memberTrend(Member member, DateRange range, List<LocalDate> dates,
                                    List<RatingObservation> observations) {
        RatingObservation baseline = baseline(observations, range.startDate());
        Map<LocalDate, List<RatingObservation>> byDate = observations.stream()
                .filter(row -> !row.date().isBefore(range.startDate()))
                .filter(row -> baseline == null || row.accountId() == baseline.accountId())
                .collect(Collectors.groupingBy(RatingObservation::date));
        var training = daily(member, range.startDate(), range.endDate().minusDays(1));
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

    private RatingObservation uniqueAccount(List<RatingObservation> sameDay) {
        if (sameDay.isEmpty()) {
            return null;
        }
        RatingObservation latest = sameDay.getFirst();
        return sameDay.stream().allMatch(row -> row.accountId() == latest.accountId()) ? latest : null;
    }

    private Map<LocalDate, Day> daily(Member member, LocalDate from, LocalDate to) {
        // 指定日主动刷新会在发布时处理同账号的旧手填，仍存在的手填优先于普通同步。
        var distinct = new HashMap<DailyIdentity, Daily>();
        for (Daily row : reports.daily(member.id(), null, null, from, to)) {
            String identifier = row.platform() == Platform.CODEFORCES
                    ? OjData.handleKey(row.ojUsername()) : row.ojUsername();
            var key = new DailyIdentity(row.statisticDate(), row.platform(), identifier);
            distinct.merge(key, row, (left, right) -> DAILY_PRECEDENCE.compare(left, right) >= 0 ? left : right);
        }

        var byDate = new HashMap<LocalDate, EnumMap<Platform, List<Daily>>>();
        for (Daily row : distinct.values()) {
            byDate.computeIfAbsent(row.statisticDate(), date -> new EnumMap<>(Platform.class))
                    .computeIfAbsent(row.platform(), platform -> new ArrayList<>()).add(row);
        }
        var days = new HashMap<LocalDate, Day>();
        byDate.forEach((date, platforms) -> days.put(date, summarize(date, platforms)));
        return days;
    }

    private Day summarize(LocalDate date, Map<Platform, List<Daily>> byPlatform) {
        var platforms = new ArrayList<PlatformDay>(byPlatform.size());
        boolean solvedComplete = true;
        for (var entry : byPlatform.entrySet()) {
            List<Daily> rows = entry.getValue();
            Long submissions = sumKnown(rows, row -> asLong(row.dailySubmissions()));
            Long solved = sumKnown(rows, row -> asLong(row.dailySolved()));
            boolean complete = rows.stream().allMatch(row -> row.coverage() == Coverage.COMPLETE);
            platforms.add(new PlatformDay(entry.getKey(), submissions, solved, coverage(submissions, solved, complete)));
            solvedComplete &= rows.stream().allMatch(row -> row.dailySolved() != null);
        }
        Long submissions = sumKnown(platforms, PlatformDay::dailySubmissions);
        Long solved = sumKnown(platforms, PlatformDay::dailySolved);
        boolean complete = platforms.stream().allMatch(platform -> platform.coverage() == Coverage.COMPLETE);
        return new Day(date, submissions, solved, coverage(submissions, solved, complete), solvedComplete, platforms);
    }

    private Day day(Map<LocalDate, Day> days, LocalDate date) {
        Day known = days.get(date);
        return known == null ? new Day(date, null, null, Coverage.MISSING, false, List.of()) : known;
    }

    private Coverage coverage(Long submissions, Long solved, boolean complete) {
        if (submissions == null && solved == null) {
            return Coverage.MISSING;
        }
        return complete ? Coverage.COMPLETE : Coverage.PARTIAL;
    }

    private static Long asLong(Integer value) {
        return value == null ? null : value.longValue();
    }

    private <T> Long sumKnown(Iterable<T> rows, Function<T, Long> metric) {
        Long sum = null;
        for (T row : rows) {
            Long value = metric.apply(row);
            if (value != null) {
                sum = sum == null ? value : sum + value;
            }
        }
        return sum;
    }

    private void requireActive(Session actor) {
        if (actor == null) {
            throw AuthError.UNAUTHORIZED.failure();
        }
        if (training.member(actor.userId()).isEmpty()) {
            throw AuthError.ACCOUNT_INACTIVE.failure();
        }
    }

    private record DailyIdentity(LocalDate date, Platform platform, String identifier) {}
}
