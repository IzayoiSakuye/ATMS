package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.utc;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.atms.auth.AuthError;
import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjReportData.ContestFields;

/** 填报中超出 JSON 类型检查的比赛规则。 */
final class OjReportInput {
    private static final BigDecimal SCORE_LIMIT = new BigDecimal("100000000");

    /** 比赛值校验的命名空间。 */
    private OjReportInput() {}

    /** 校验完整记录，并规范化缺省赛后补题数与参赛方式。 */
    static ContestFields contest(ContestFields fields) {
        LocalDate date = fields.contestDate();
        if (date == null || date.getYear() < 1000 || date.getYear() > 9999) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        String name = text(fields.contestName(), 256, true);
        String externalId = text(fields.contestId(), 128, false);
        String url = contestUrl(fields.contestUrl());
        int upsolved = fields.upsolvedCount() == null ? 0 : fields.upsolvedCount();
        long knownSolved = fields.solvedCount() == null ? 0 : fields.solvedCount();
        if (upsolved < 0 || !nonnegative(fields.solvedCount()) || !nonnegative(fields.totalProblems())
                || !nonnegative(fields.penalty()) || (fields.contestRank() != null && fields.contestRank() < 1)
                || (fields.totalProblems() != null && knownSolved + upsolved > fields.totalProblems())
                || (fields.score() != null && (fields.score().abs().compareTo(SCORE_LIMIT) >= 0
                    || fields.score().stripTrailingZeros().scale() > 4))) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        requireTimes(date, fields.contestStartAt(), fields.contestEndAt());
        ParticipantType type = fields.participantType() == null ? ParticipantType.UNKNOWN : fields.participantType();
        return new ContestFields(externalId, name, date, millis(fields.contestStartAt()), millis(fields.contestEndAt()),
                type, fields.solvedCount(), fields.totalProblems(), fields.contestRank(), fields.penalty(),
                fields.score() == null ? null : fields.score().setScale(4), fields.oldRating(), fields.newRating(),
                url, upsolved);
    }

    /** 检查精确时刻能入库并与上海比赛日期一致。 */
    private static void requireTimes(LocalDate date, Instant start, Instant end) {
        try {
            if ((start != null && (!validTimestamp(start) || !businessDate(utc(start)).equals(date)))
                    || (end != null && (!validTimestamp(end) || (start != null && end.isBefore(start))))) {
                throw AuthError.INVALID_REQUEST.failure();
            }
        } catch (DateTimeException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 数据库时间字段采用 DATETIME(3)。 */
    private static boolean validTimestamp(Instant value) {
        int year = utc(value).getYear();
        return year >= 1000 && year <= 9999;
    }

    /** 规范化到数据库保存的毫秒精度。 */
    private static Instant millis(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MILLIS);
    }

    /** 计数未知时留空。 */
    private static boolean nonnegative(Integer value) {
        return value == null || value >= 0;
    }

    /** 限制实际保存的文本长度并排除非法 Unicode 与控制字符。 */
    private static String text(String value, int limit, boolean required) {
        if (value == null && !required) {
            return null;
        }
        String result = value == null ? "" : value.strip();
        if (result.isEmpty() || result.codePointCount(0, result.length()) > limit
                || !StandardCharsets.UTF_8.newEncoder().canEncode(result)
                || result.codePoints().anyMatch(Character::isISOControl)) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return result;
    }

    /** 链接只保存可以导航的绝对 HTTP(S) URI。 */
    private static String contestUrl(String value) {
        String url = text(value, 2048, false);
        if (url == null) {
            return null;
        }
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null && uri.getRawUserInfo() == null && uri.getPort() <= 65535
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return url;
            }
        } catch (IllegalArgumentException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        throw AuthError.INVALID_REQUEST.failure();
    }
}
