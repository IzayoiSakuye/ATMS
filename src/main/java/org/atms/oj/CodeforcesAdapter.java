package org.atms.oj;

import static org.atms.oj.OjData.utc;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.atms.oj.OjData.ParticipantType;
import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.Profile;
import org.atms.oj.OjData.RatedContest;
import org.atms.oj.OjData.Submission;
import org.atms.oj.OjData.Verdict;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

/** 将 Codeforces 的公开账号、提交和 Rated 比赛转换成统一模型。 */
@Component
class CodeforcesAdapter implements OjAdapter {
    private final CodeforcesClient api;
    private final Map<String, CachedProblems> problemCache = new LinkedHashMap<>(128, 0.75f, true);
    private Map<String, ContestTimes> contests = Map.of();
    private Instant refreshAfter = Instant.EPOCH;

    /** 使用唯一的 Codeforces 上游入口。 */
    CodeforcesAdapter(CodeforcesClient api) {
        this.api = api;
    }

    /** 返回首版自动同步平台。 */
    @Override
    public Platform platform() {
        return Platform.CODEFORCES;
    }

    /** 用 user.info 核验一个 Handle 并返回官方大小写。 */
    @Override
    public Profile profile(String identifier, boolean historic) {
        JsonNode result = api.result("user.info", Map.of("handles", identifier, "checkHistoricHandles", historic));
        if (result.size() != 1) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        JsonNode user = result.get(0);
        String handle = text(user, "handle", 128, true);
        if (!OjInput.validHandle(handle)) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        return new Profile(handle, null, integer(user, "rating"), integer(user, "maxRating"),
                text(user, "rank", 32, false));
    }

    /** 批量核验旧 Handle，遇到已失效标识时折半定位。 */
    @Override
    public boolean matchesHistoricHandle(String handle, List<String> identifiers) {
        for (int from = 0; from < identifiers.size(); from += 50) {
            if (matchesBatch(handle, identifiers.subList(from, Math.min(identifiers.size(), from + 50)))) {
                return true;
            }
        }
        return false;
    }

    /** 按 user.info 的批量错误语义隔离明确不存在的 Handle。 */
    private boolean matchesBatch(String handle, List<String> identifiers) {
        try {
            JsonNode users = api.result("user.info",
                    Map.of("handles", String.join(";", identifiers), "checkHistoricHandles", true));
            if (users.size() != identifiers.size()) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            for (JsonNode user : users) {
                if (OjData.handleKey(handle).equals(OjData.handleKey(text(user, "handle", 128, true)))) {
                    return true;
                }
            }
            return false;
        } catch (OjError.Failure error) {
            if (error.error != OjError.EXTERNAL_ACCOUNT_NOT_FOUND) {
                throw error;
            }
            if (identifiers.size() == 1) {
                return false;
            }
            int middle = identifiers.size() / 2;
            return matchesBatch(handle, identifiers.subList(0, middle))
                    || matchesBatch(handle, identifiers.subList(middle, identifiers.size()));
        }
    }

    /** 按稳定题目标识与平台枚举映射公开提交。 */
    @Override
    public List<Submission> submissions(String handle, int from, int count) {
        JsonNode result = api.result("user.status", Map.of("handle", handle, "from", from, "count", count));
        if (result.size() > count) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        var submissions = new ArrayList<Submission>(result.size());
        for (JsonNode row : result) {
            JsonNode problem = row.path("problem");
            JsonNode author = row.path("author");
            if (!problem.isObject() || !author.isObject()) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            submissions.add(new Submission(positive(row, "id"), problemId(problem),
                    optionalId(row, "contestId"), text(problem, "name", 256, true),
                    stringOf(integer(problem, "rating")),
                    tags(problem), verdict(text(row, "verdict", 64, false)), time(row, "creationTimeSeconds"),
                    participant(text(author, "participantType", 64, false))));
        }
        return submissions;
    }

    /** 查询 Rated 记录，比赛元数据短暂不可用时沿用缓存。 */
    @Override
    public List<RatedContest> ratingHistory(String handle) {
        JsonNode result = api.result("user.rating", Map.of("handle", handle));
        if (result.isEmpty()) {
            return List.of();
        }
        Map<String, ContestTimes> metadata = contestTimes();
        var records = new ArrayList<RatedContest>(result.size());
        for (JsonNode row : result) {
            String id = Long.toString(positive(row, "contestId"));
            ContestTimes times = metadata.getOrDefault(id, new ContestTimes(null, null));
            records.add(new RatedContest(id, text(row, "contestName", 256, true), times.start(), times.end(),
                    time(row, "ratingUpdateTimeSeconds"), requiredInt(row, "rank"), requiredInt(row, "oldRating"),
                    requiredInt(row, "newRating")));
        }
        return records;
    }

    /** 已结束公开比赛的题目清单由各账号共享，短时失败也缓存以避免反复请求。 */
    synchronized Set<String> contestProblems(String contestId) {
        Instant now = Instant.now();
        CachedProblems cached = problemCache.get(contestId);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.ids();
        }
        Set<String> ids = Set.of();
        try {
            JsonNode standings = api.contestStandings(contestId);
            JsonNode contest = standings.path("contest");
            JsonNode problems = standings.path("problems");
            if (contestId.equals(optionalId(contest, "id")) && "FINISHED".equals(contest.path("phase").stringValue())
                    && problems.isArray() && !problems.isEmpty()) {
                var keys = new HashSet<String>();
                for (JsonNode problem : problems) {
                    String key = problemId(problem);
                    if (key == null || !keys.add(key)) {
                        throw OjError.OJ_INVALID_RESPONSE.failure();
                    }
                }
                ids = Set.copyOf(keys);
            }
        } catch (OjError.Failure unavailable) {
            // 题目清单可缺失，现有日报和 Rated 成绩仍能发布。
        }
        problemCache.put(contestId, new CachedProblems(ids, now.plusSeconds(ids.isEmpty() ? 600 : 21600)));
        if (problemCache.size() > 128) {
            problemCache.remove(problemCache.keySet().iterator().next());
        }
        return ids;
    }

    /** 所有账号共享最近的比赛列表，刷新失败后短时间复用原值。 */
    private synchronized Map<String, ContestTimes> contestTimes() {
        Instant now = Instant.now();
        if (now.isBefore(refreshAfter)) {
            return contests;
        }
        try {
            var updated = new HashMap<String, ContestTimes>();
            for (JsonNode contest : api.result("contest.list", Map.of("gym", false))) {
                String id = Long.toString(positive(contest, "id"));
                if (contest.path("startTimeSeconds").isMissingNode() || contest.path("startTimeSeconds").isNull()) {
                    continue;
                }
                LocalDateTime start = time(contest, "startTimeSeconds");
                Integer duration = integer(contest, "durationSeconds");
                updated.put(id, new ContestTimes(start, duration == null ? null : start.plusSeconds(duration)));
            }
            contests = Map.copyOf(updated);
            refreshAfter = now.plusSeconds(3600);
        } catch (OjError.Failure unavailable) {
            refreshAfter = now.plusSeconds(60);
        }
        return contests;
    }

    /** 按题目的正式比赛或题库上下文构造去重键。 */
    private String problemId(JsonNode problem) {
        String index = text(problem, "index", 128, false);
        String context = optionalId(problem, "contestId");
        if (context == null) {
            context = text(problem, "problemsetName", 128, false);
        }
        if (index == null || index.isBlank() || context == null || context.isBlank()) {
            return null;
        }
        String key = context + ":" + index;
        return key.length() <= 128 ? key : null;
    }

    /** 保留公开标签，缺失标签使用空数组。 */
    private List<String> tags(JsonNode problem) {
        JsonNode values = problem.path("tags");
        if (values.isMissingNode() || values.isNull()) {
            return List.of();
        }
        if (!values.isArray()) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        var tags = new ArrayList<String>();
        for (JsonNode value : values) {
            if (!value.isString()) {
                throw OjError.OJ_INVALID_RESPONSE.failure();
            }
            tags.add(value.stringValue());
        }
        return List.copyOf(tags);
    }

    /** 映射上游评测状态，区分未终判、未知和其他结果。 */
    private Verdict verdict(String value) {
        return switch (value) {
            case null -> Verdict.UNKNOWN;
            case "OK" -> Verdict.ACCEPTED;
            case "TESTING", "SUBMITTED" -> Verdict.PENDING;
            case "WRONG_ANSWER" -> Verdict.WRONG_ANSWER;
            case "TIME_LIMIT_EXCEEDED" -> Verdict.TIME_LIMIT_EXCEEDED;
            case "MEMORY_LIMIT_EXCEEDED" -> Verdict.MEMORY_LIMIT_EXCEEDED;
            case "RUNTIME_ERROR" -> Verdict.RUNTIME_ERROR;
            case "COMPILATION_ERROR" -> Verdict.COMPILATION_ERROR;
            case "PARTIAL" -> Verdict.PARTIAL;
            default -> Verdict.OTHER;
        };
    }

    /** 将 Codeforces 正式选手转换为通用参赛类型。 */
    private ParticipantType participant(String value) {
        return switch (value) {
            case null -> ParticipantType.UNKNOWN;
            case "CONTESTANT" -> ParticipantType.OFFICIAL;
            case "VIRTUAL" -> ParticipantType.VIRTUAL;
            case "PRACTICE" -> ParticipantType.PRACTICE;
            case "OUT_OF_COMPETITION" -> ParticipantType.OUT_OF_COMPETITION;
            case "MANAGER" -> ParticipantType.MANAGER;
            default -> ParticipantType.OTHER;
        };
    }

    /** 读取能存入目标字段的可选或必填字符串。 */
    private String text(JsonNode node, String field, int limit, boolean required) {
        JsonNode value = node.path(field);
        if (!required && (value.isMissingNode() || value.isNull())) {
            return null;
        }
        if (!value.isString() || value.stringValue().codePointCount(0, value.stringValue().length()) > limit
                || (required && value.stringValue().isBlank())) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        return value.stringValue();
    }

    /** 读取可空 32 位整数。 */
    private Integer integer(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        return value.intValue();
    }

    /** 读取必填 32 位整数。 */
    private int requiredInt(JsonNode node, String field) {
        Integer value = integer(node, field);
        if (value == null) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        return value;
    }

    /** 读取必填的正整数 ID 或 Unix 秒数。 */
    private long positive(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        return value.longValue();
    }

    /** 读取可缺省的外部比赛号。 */
    private String optionalId(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : Long.toString(positive(node, field));
    }

    /** 将上游 Unix 时间戳转换成 UTC 数据库时间。 */
    private LocalDateTime time(JsonNode node, String field) {
        try {
            LocalDateTime result = utc(Instant.ofEpochSecond(positive(node, field)));
            if (result.getYear() <= 9999) {
                return result;
            }
        } catch (DateTimeException ex) {
            throw OjError.OJ_INVALID_RESPONSE.failure();
        }
        throw OjError.OJ_INVALID_RESPONSE.failure();
    }

    /** 以契约要求的字符串类型存储题目难度。 */
    private String stringOf(Integer value) {
        return value == null ? null : value.toString();
    }

    private record CachedProblems(Set<String> ids, Instant expiresAt) {}

    /** 比赛列表提供的时刻，字段可以缺失。 */
    private record ContestTimes(LocalDateTime start, LocalDateTime end) {}
}
