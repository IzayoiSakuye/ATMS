package org.atms.oj;

import java.util.List;

import org.atms.oj.OjData.Platform;
import org.atms.oj.OjData.Profile;
import org.atms.oj.OjData.RatedContest;
import org.atms.oj.OjData.Submission;

/** 隔离 OJ 公开接口和平台字段转换。 */
interface OjAdapter {
    /** 标识 Adapter 对应的平台。 */
    Platform platform();

    /** 查询公开资料，可启用曾用 Handle 搜索。 */
    Profile profile(String identifier, boolean historic);

    /** 确认一组曾经绑定的标识是否包含当前账号。 */
    boolean matchesHistoricHandle(String handle, List<String> identifiers);

    /** 从 1 起按提交 ID 降序读取一页。 */
    List<Submission> submissions(String handle, int from, int count);

    /** 读取 Rated 参赛记录并尽可能关联比赛元数据。 */
    List<RatedContest> ratingHistory(String handle);
}
