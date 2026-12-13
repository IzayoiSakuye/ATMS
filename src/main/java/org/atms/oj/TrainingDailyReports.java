package org.atms.oj;

import static java.util.Comparator.comparing;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.atms.oj.OjData.Platform;
import org.atms.oj.OjReportData.Daily;
import org.atms.oj.OjReportData.Source;
import org.springframework.stereotype.Component;

/** 为训练分析和队内排行提供同一份有效日报汇总。 */
@Component
public class TrainingDailyReports {
    private static final Comparator<Daily> DAILY_PRECEDENCE = comparing((Daily row) -> row.source() != null)
            .thenComparing(row -> row.source() == Source.MANUAL)
            .thenComparing(Daily::updatedAt, Comparator.nullsFirst(Comparator.<Instant>naturalOrder()))
            .thenComparingLong(row -> Long.parseLong(row.accountId()));

    private final OjReportRepository reports;

    /** 复用已发布日报和旧快照的读取规则，参与调用方事务。 */
    TrainingDailyReports(OjReportRepository reports) {
        this.reports = reports;
    }

    /** 按成员归属读取生效日报。日期上下界均包含当天，空值表示无此边界。 */
    public Map<LocalDate, Day> byDate(long userId, LocalDate from, LocalDate to) {
        // 指定日主动刷新会在发布时处理同账号的旧手填，仍存在的手填优先于普通同步。
        var distinct = new HashMap<DailyIdentity, Daily>();
        for (Daily row : reports.daily(userId, null, null, from, to)) {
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
        return Collections.unmodifiableMap(days);
    }

    /** 合并同日各 OJ 的已知计数，并保留 AC 数的单独覆盖状态。 */
    private Day summarize(LocalDate date, Map<Platform, List<Daily>> byPlatform) {
        var platforms = new ArrayList<PlatformDay>(byPlatform.size());
        boolean solvedComplete = true;
        for (var entry : byPlatform.entrySet()) {
            List<Daily> rows = entry.getValue();
            Long submissions = sumKnown(rows, row -> asLong(row.dailySubmissions()));
            Long solved = sumKnown(rows, row -> asLong(row.dailySolved()));
            boolean complete = rows.stream().allMatch(row -> row.coverage() == DailyCoverage.COMPLETE);
            platforms.add(new PlatformDay(entry.getKey(), submissions, solved, coverage(submissions, solved, complete)));
            solvedComplete &= rows.stream().allMatch(row -> row.dailySolved() != null);
        }
        Long submissions = sumKnown(platforms, PlatformDay::dailySubmissions);
        Long solved = sumKnown(platforms, PlatformDay::dailySolved);
        boolean complete = platforms.stream().allMatch(platform -> platform.coverage() == DailyCoverage.COMPLETE);
        return new Day(date, submissions, solved, coverage(submissions, solved, complete),
                solvedComplete, List.copyOf(platforms));
    }

    /** 累加各日报的已知提交量。 */
    public static Long sumSubmissions(Iterable<Day> days) {
        return sumKnown(days, Day::dailySubmissions);
    }

    /** 累加各日报的已知逐日 AC。 */
    public static Long sumSolved(Iterable<Day> days) {
        return sumKnown(days, Day::dailySolved);
    }

    /** 根据计数可用性和覆盖情况确定日报汇总状态。 */
    private DailyCoverage coverage(Long submissions, Long solved, boolean complete) {
        if (submissions == null && solved == null) {
            return DailyCoverage.MISSING;
        }
        return complete ? DailyCoverage.COMPLETE : DailyCoverage.PARTIAL;
    }

    /** 保留未观测的计数。 */
    private static Long asLong(Integer value) {
        return value == null ? null : value.longValue();
    }

    /** 累加已知计数，无已知值时返回空。 */
    private static <T> Long sumKnown(Iterable<T> rows, Function<T, Long> metric) {
        Long sum = null;
        for (T row : rows) {
            Long value = metric.apply(row);
            if (value != null) {
                sum = sum == null ? value : sum + value;
            }
        }
        return sum;
    }

    /** 单日某 OJ 的已知计数和覆盖状态。 */
    public record PlatformDay(Platform platform, Long dailySubmissions, Long dailySolved, DailyCoverage coverage) {}

    /** 汇总同一成员同一自然日的各平台日报。 */
    public record Day(LocalDate statisticDate, Long dailySubmissions, Long dailySolved, DailyCoverage coverage,
                      boolean solvedComplete, List<PlatformDay> platforms) {}

    /** 在同一成员范围内标识应参加去重的日报。 */
    private record DailyIdentity(LocalDate date, Platform platform, String identifier) {}
}
