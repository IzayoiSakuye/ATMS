package org.atms.oj;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.atms.oj.OjData.Platform;
import org.springframework.stereotype.Component;

/** 按平台选取对应该模块的已注册 Adapter。 */
@Component
class OjAdapters {
    private final Map<Platform, OjAdapter> adapters;

    /** 应用启动时注册适配器并检测重复平台。 */
    OjAdapters(List<OjAdapter> adapters) {
        this.adapters = adapters.stream().collect(Collectors.toUnmodifiableMap(OjAdapter::platform, Function.identity()));
    }

    /** 返回当前平台的适配器。 */
    OjAdapter get(Platform platform) {
        OjAdapter adapter = adapters.get(platform);
        if (adapter == null) {
            throw OjError.INVALID_PLATFORM.failure();
        }
        return adapter;
    }
}
