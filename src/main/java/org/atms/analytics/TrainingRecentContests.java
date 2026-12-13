package org.atms.analytics;

import static java.util.Comparator.comparing;
import static java.util.Comparator.nullsLast;
import static java.util.Comparator.reverseOrder;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.atms.analytics.TrainingAnalyticsData.ContestRow;
import org.atms.analytics.TrainingAnalyticsData.RecentContest;
import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;

/** 按已确认的外部比赛标识归并成绩，并投影公开信息。 */
final class TrainingRecentContests {
    private static final String CF_CONTEST_ID = "[1-9][0-9]{0,18}";
    private static final Pattern CF_CONTEST_PATH = Pattern.compile("/contest/(" + CF_CONTEST_ID + ")/?");

    private TrainingRecentContests() {}

    static List<RecentContest> latest(List<ContestRow> rows) {
        Map<ContestKey, ContestRow> automatic = rows.stream()
                .filter(ContestRow::automatic)
                .filter(row -> cfKey(row) != null)
                .collect(Collectors.toMap(TrainingRecentContests::cfKey, Function.identity(), (left, right) -> left));
        Map<ContestKey, ContestRow> matchedManual = rows.stream()
                .filter(row -> !row.automatic())
                .filter(row -> matches(automatic.get(cfKey(row)), row))
                .collect(Collectors.toMap(TrainingRecentContests::cfKey, Function.identity(), (left, right) -> left));

        return rows.stream()
                .filter(row -> row.automatic() || !matches(automatic.get(cfKey(row)), row))
                .sorted(comparing(ContestRow::date, reverseOrder())
                        .thenComparing(ContestRow::startsAt, nullsLast(reverseOrder())))
                .limit(3)
                .map(row -> project(row, row.automatic() ? matchedManual.get(cfKey(row)) : null))
                .toList();
    }

    private static RecentContest project(ContestRow row, ContestRow matchedManual) {
        Integer pending = pending(row);
        ContestRow counts = row;
        if (pending == null && matchedManual != null && pending(matchedManual) != null) {
            counts = matchedManual;
            pending = pending(matchedManual);
        } else if (row.solved() == null && matchedManual != null && matchedManual.solved() != null) {
            counts = matchedManual;
        }
        String url = row.automatic() && cfKey(row) != null ? canonicalCfUrl(row.externalId()) : publicUrl(row.url());
        Long ratingChange = row.oldRating() == null || row.newRating() == null ? null
                : (long) row.newRating() - row.oldRating();
        return new RecentContest(row.platform(), row.name(), row.date(), url, counts.solved(), counts.total(),
                counts.upsolved(), pending, row.rank(), ratingChange, counts.upsolved() == null ? null : counts.coveredUntil());
    }

    private static Integer pending(ContestRow row) {
        Integer total = row.total();
        Integer solved = row.solved();
        Integer upsolved = row.upsolved();
        if (total == null || solved == null || upsolved == null || total < 0 || solved < 0 || upsolved < 0
                || (long) solved + upsolved > total) {
            return null;
        }
        return total - solved - upsolved;
    }

    private static boolean matches(ContestRow automatic, ContestRow manual) {
        return automatic != null && automatic.date().equals(manual.date());
    }

    /** 同账号、同实际日期和官方比赛链接为单独补录建立可靠匹配键。 */
    private static ContestKey cfKey(ContestRow row) {
        if (row.platform() != Platform.CODEFORCES) {
            return null;
        }
        String id = row.externalId();
        if (row.automatic()) {
            return row.participantType() == ParticipantType.OFFICIAL && id != null && id.matches(CF_CONTEST_ID)
                    ? new ContestKey(row.accountId(), id) : null;
        }

        if (row.participantType() != ParticipantType.OFFICIAL && row.participantType() != ParticipantType.UNKNOWN) {
            return null;
        }
        String url = publicUrl(row.url());
        if (url == null) {
            return null;
        }
        URI uri = URI.create(url);
        var path = CF_CONTEST_PATH.matcher(uri.getRawPath());
        if (!"codeforces.com".equalsIgnoreCase(uri.getHost()) || uri.getPort() != -1 || !path.matches()
                || (id != null && !Objects.equals(id, path.group(1)))) {
            return null;
        }
        return new ContestKey(row.accountId(), path.group(1));
    }

    private static String canonicalCfUrl(String id) {
        return "https://codeforces.com/contest/" + id;
    }

    /** 仅返回绝对 HTTP(S) 地址，排除用户凭证和无效端口。 */
    private static String publicUrl(String value) {
        if (value == null) {
            return null;
        }
        try {
            URI uri = URI.create(value);
            if (uri.getHost() != null && uri.getRawUserInfo() == null && uri.getPort() <= 65535
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return value;
            }
        } catch (IllegalArgumentException ex) {
            return null;
        }
        return null;
    }

    private record ContestKey(long accountId, String contestId) {}
}
