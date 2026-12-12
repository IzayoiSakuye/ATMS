package org.atms.oj;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.atms.auth.AuthError;
import org.atms.oj.OjData.Platform;

/** 校验 OJ 路径、过滤条件与输入标识。 */
final class OjInput {
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,18}");

    /** OJ 请求校验的命名空间。 */
    private OjInput() {}

    /** 将字符串形式的主键安全转换为有符号 BIGINT。 */
    static long id(String value) {
        if (!ID.matcher(value).matches()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 读取平台，只有可省略的接口可以使用默认值。 */
    static Platform platform(String value, boolean defaultAllowed) {
        if (value == null && defaultAllowed || Platform.CODEFORCES.name().equals(value)) {
            return Platform.CODEFORCES;
        }
        throw OjError.INVALID_PLATFORM.failure();
    }

    /** 规范化首尾空白，保留用户输入的 Handle 大小写。 */
    static String identifier(String value) {
        String handle = value == null ? "" : value.strip();
        if (!validHandle(handle)) {
            throw OjError.INVALID_IDENTIFIER.failure();
        }
        return handle;
    }

    /** 拒绝批量标识、URL、空白与控制字符。 */
    static boolean validHandle(String handle) {
        return !handle.isEmpty() && handle.codePointCount(0, handle.length()) <= 128
                && StandardCharsets.UTF_8.newEncoder().canEncode(handle)
                && handle.codePoints().noneMatch(ch -> Character.isWhitespace(ch) || Character.isSpaceChar(ch)
                        || Character.isISOControl(ch) || ch == ':' || ch == ';' || ch == '/' || ch == '\\');
    }

    /** 仅接受契约定义的布尔过滤值。 */
    static boolean includeUnbound(String value) {
        return switch (value) {
            case null -> false;
            case "false" -> false;
            case "true" -> true;
            default -> throw AuthError.INVALID_REQUEST.failure();
        };
    }
}
