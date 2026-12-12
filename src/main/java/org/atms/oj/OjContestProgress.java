package org.atms.oj;

import static java.util.Comparator.comparing;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.atms.oj.OjData.RatedContest;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** 在同步中计算最近公开比赛的赛中及赛后 AC。 */
@Component
class OjContestProgress {
    private final CodeforcesAdapter codeforces;
    private final NamedParameterJdbcTemplate jdbc;

    OjContestProgress(CodeforcesAdapter codeforces, NamedParameterJdbcTemplate jdbc) {
        this.codeforces = codeforces;
        this.jdbc = jdbc;
    }

    /** 在数据库事务外加载可验证的公开题目清单。 */
    List<ContestProblems> collect(List<RatedContest> ratings, LocalDateTime from, LocalDateTime until) {
        return ratings.stream()
                .filter(contest -> contest.start() != null && contest.end() != null
                        && !contest.start().isBefore(from) && contest.start().isBefore(contest.end())
                        && !contest.end().isAfter(until))
                .sorted(comparing(RatedContest::start).reversed().thenComparing(RatedContest::id))
                .limit(3)
                .map(contest -> new ContestProblems(contest, codeforces.contestProblems(contest.id())))
                .filter(contest -> !contest.problemIds().isEmpty())
                .toList();
    }

    /** 与提交覆盖终点在同一事务发布，旧的补题数不能冒充最新覆盖。 */
    void publish(long accountId, List<ContestProblems> contests, LocalDateTime until) {
        jdbc.getJdbcTemplate().update("""
                UPDATE oj_contests SET solved_count = NULL, total_problems = NULL, upsolved_count = NULL
                WHERE oj_account_id = ? AND source = 'AUTO' AND participant_type = 'OFFICIAL'
                    AND (solved_count IS NOT NULL OR total_problems IS NOT NULL OR upsolved_count IS NOT NULL)
                """, accountId);

        for (ContestProblems entry : contests) {
            RatedContest contest = entry.contest();
            var params = new MapSqlParameterSource("account", accountId).addValue("contest", contest.id())
                    .addValue("start", contest.start()).addValue("end", contest.end()).addValue("until", until)
                    .addValue("problems", entry.problemIds());
            var during = new Attempts();
            var after = new Attempts();
            jdbc.query("""
                    SELECT problem_id, verdict, submitted_at, contest_id
                    FROM oj_submission
                    WHERE oj_account_id = :account AND submitted_at >= :start AND submitted_at < :until
                        AND verdict IN ('ACCEPTED', 'PENDING', 'UNKNOWN')
                        AND (problem_id IN (:problems) OR problem_id IS NULL OR contest_id = :contest)
                        AND (submitted_at >= :end OR (participant_type = 'OFFICIAL'
                            AND (contest_id = :contest OR contest_id IS NULL)))
                    """, params, (RowCallbackHandler) row -> {
                String key = row.getString("problem_id");
                boolean identified = key != null && entry.problemIds().contains(key);
                boolean accepted = "ACCEPTED".equals(row.getString("verdict"));
                boolean inContest = row.getObject("submitted_at", LocalDateTime.class).isBefore(contest.end());
                if (inContest) {
                    during.add(identified ? key : null, accepted && row.getString("contest_id") != null);
                } else {
                    after.add(identified ? key : null, accepted);
                }
            });

            Integer solved = during.complete() ? during.accepted.size() : null;
            // 同一稳定题目 ID 在赛中和赛后只消耗一个题目名额。
            after.accepted.removeAll(during.accepted);
            after.unresolved.removeAll(during.accepted);
            Integer upsolved = solved != null && after.complete() ? after.accepted.size() : null;

            jdbc.update("""
                    UPDATE oj_contests SET solved_count = :solved, total_problems = :total, upsolved_count = :upsolved
                    WHERE oj_account_id = :account AND contest_id = :contest
                        AND source = 'AUTO' AND participant_type = 'OFFICIAL'
                    """, params.addValue("solved", solved).addValue("total", entry.problemIds().size())
                    .addValue("upsolved", upsolved));
        }
    }

    record ContestProblems(RatedContest contest, Set<String> problemIds) {}

    private static final class Attempts {
        private final Set<String> accepted = new HashSet<>();
        private final Set<String> unresolved = new HashSet<>();
        private boolean unidentified;

        private void add(String key, boolean isAccepted) {
            if (key == null) {
                unidentified = true;
            } else if (isAccepted) {
                accepted.add(key);
            } else {
                unresolved.add(key);
            }
        }

        private boolean complete() {
            return !unidentified && accepted.containsAll(unresolved);
        }
    }
}
