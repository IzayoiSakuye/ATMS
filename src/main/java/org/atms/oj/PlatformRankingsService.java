package org.atms.oj;

import static java.util.Comparator.comparing;
import static java.util.Comparator.nullsLast;
import static java.util.Comparator.reverseOrder;
import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.now;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.atms.auth.AuthError;
import org.atms.auth.AuthService.Session;
import org.atms.oj.OjAccountRepository.Member;
import org.atms.oj.OjAccountRepository.Role;
import org.atms.oj.OjData.Platform;
import org.atms.oj.PlatformRankingsRepository.Binding;
import org.atms.oj.PlatformRankingsRepository.SolvedCount;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 在同一只读快照中验证管理员和计算完整榜单。 */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PlatformRankingsService {
    private final OjAccountRepository accounts;
    private final TrainingAnalyticsRepository training;
    private final PlatformRankingsRepository rankings;

    PlatformRankingsService(OjAccountRepository accounts, TrainingAnalyticsRepository training,
                            PlatformRankingsRepository rankings) {
        this.accounts = accounts;
        this.training = training;
        this.rankings = rankings;
    }

    Rankings rankings(Session actor, String platformValue, String from, String to, String metricValue,
                      String pageValue, String pageSizeValue) {
        requireAdministrator(actor);
        Platform platform = OjInput.platform(platformValue, false);
        LocalDate today = businessDate(now());
        var range = TrainingAnalyticsInput.range(from, to, today.minusDays(7), today);
        Metric metric = Metric.parse(metricValue);
        int page = TrainingAnalyticsInput.positive(pageValue, 1, Integer.MAX_VALUE);
        int pageSize = TrainingAnalyticsInput.positive(pageSizeValue, 20, 100);
        LocalDateTime start = dayStart(range.startDate());
        LocalDateTime end = dayStart(range.endDate());

        var members = training.members(List.of());
        var bindings = rankings.bindings(platform).stream().collect(Collectors.groupingBy(Binding::userId));
        var endBindings = new HashMap<Long, Binding>();
        var submissionCovered = new HashSet<Long>();
        bindings.forEach((userId, history) -> {
            var endCandidates = history.stream().filter(binding -> binding.coversRatingBefore(end)).toList();
            if (endCandidates.size() == 1) {
                endBindings.put(userId, endCandidates.getFirst());
            }
            if (coversSubmissions(history, start, end)) {
                submissionCovered.add(userId);
            }
        });

        var endRatings = rankings.ratingsBefore(endBindings.values().stream().map(Binding::id).toList(), end);
        var startRatings = rankings.ratingsBefore(endBindings.values().stream()
                .filter(binding -> binding.coversRatingBefore(start) && endRatings.containsKey(binding.id()))
                .map(Binding::id).toList(), start);
        var solvedCounts = rankings.solved(platform, submissionCovered, start, end);
        var items = members.stream().map(member -> {
            long userId = member.id();
            String accountId = bindings.getOrDefault(userId, List.of()).stream()
                    .filter(binding -> binding.unboundAt() == null)
                    .map(binding -> Long.toString(binding.id())).findFirst().orElse(null);
            Binding endBinding = endBindings.get(userId);
            Integer rating = endBinding == null ? null : endRatings.get(endBinding.id());
            Integer before = endBinding == null ? null : startRatings.get(endBinding.id());
            Long change = rating == null || before == null ? null : (long) rating - before;
            SolvedCount count = solvedCounts.getOrDefault(userId, SolvedCount.EMPTY);
            // 沿用周期统计的提交完整性口径，Rating 按各自的历史边界判断。
            boolean complete = submissionCovered.contains(userId) && !count.uncertain();
            Long solved = complete ? count.count() : null;
            return new RankingItem(member.userId(), member.nickname(), accountId, rating, change, solved, null, complete);
        }).toList();
        return page(items, metric, page, pageSize);
    }

    /** 按提交覆盖而非绑定创建时间切分区间，以保留首次同步已核验的回填。 */
    private boolean coversSubmissions(List<Binding> history, LocalDateTime start, LocalDateTime end) {
        var bindings = history.stream()
                .filter(binding -> binding.submissionFrom() != null && binding.submissionUntil() != null)
                .sorted(comparing(Binding::submissionFrom)).toList();
        LocalDateTime cursor = start;
        for (Binding binding : bindings) {
            LocalDateTime from = binding.submissionFrom().isBefore(start) ? start : binding.submissionFrom();
            LocalDateTime until = binding.submissionUntil().isBefore(end) ? binding.submissionUntil() : end;
            if (binding.unboundAt() != null && binding.unboundAt().isBefore(until)) {
                until = binding.unboundAt();
            }
            if (!from.isBefore(until)) {
                continue;
            }
            if (!from.equals(cursor)) {
                return false;
            }
            cursor = until;
        }
        return cursor.equals(end);
    }

    private Rankings page(List<RankingItem> items, Metric metric, int page, int pageSize) {
        var ordered = items.stream().sorted(comparing(metric::value, nullsLast(reverseOrder()))
                .thenComparingLong(item -> Long.parseLong(item.userId()))).toList();
        int total = ordered.size();
        int offset = (int) Math.min(total, ((long) page - 1) * pageSize);
        int end = (int) Math.min(total, (long) offset + pageSize);
        var result = new ArrayList<RankingItem>(end - offset);
        Long previous = null;
        int rank = 0;
        for (int index = 0; index < end; index++) {
            RankingItem item = ordered.get(index);
            Long value = metric.value(item);
            if (!Objects.equals(previous, value)) {
                rank = index + 1;
                previous = value;
            }
            if (index >= offset) {
                result.add(new RankingItem(item.userId(), item.nickname(), item.accountId(), item.rating(),
                        item.ratingChange(), item.solvedChange(), value == null ? null : rank, item.dataComplete()));
            }
        }
        return new Rankings(result, page, pageSize, total, Math.ceilDiv(total, pageSize));
    }

    private void requireAdministrator(Session actor) {
        if (actor == null) {
            throw AuthError.UNAUTHORIZED.failure();
        }
        Member member = accounts.member(actor.userId(), false).filter(Member::active)
                .orElseThrow(AuthError.ACCOUNT_INACTIVE::failure);
        if (member.role() != Role.ADMIN && member.role() != Role.SUPER_ADMIN) {
            throw AuthError.FORBIDDEN.failure();
        }
    }

    private enum Metric {
        RATING, RATING_CHANGE, SOLVED_CHANGE;

        static Metric parse(String value) {
            return switch (value) {
                case null -> RATING;
                case "RATING" -> RATING;
                case "RATING_CHANGE" -> RATING_CHANGE;
                case "SOLVED_CHANGE" -> SOLVED_CHANGE;
                default -> throw AuthError.INVALID_REQUEST.failure();
            };
        }

        Long value(RankingItem item) {
            return switch (this) {
                case RATING -> item.rating() == null ? null : item.rating().longValue();
                case RATING_CHANGE -> item.ratingChange();
                case SOLVED_CHANGE -> item.solvedChange();
            };
        }
    }

    record RankingItem(String userId, String nickname, String accountId, Integer rating, Long ratingChange,
                       Long solvedChange, Integer rank, boolean dataComplete) {}

    record Rankings(List<RankingItem> items, int page, int pageSize, int total, int totalPages) {}
}
