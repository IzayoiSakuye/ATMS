package org.atms.oj;

import static org.atms.oj.OjData.businessDate;
import static org.atms.oj.OjData.dayStart;
import static org.atms.oj.OjData.now;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.atms.oj.OjData.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 以持久化绑定行作为队列，同一账号只保留一项待执行或运行任务。 */
@Component
class OjScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(OjScheduler.class);
    private final OjAccountRepository accounts;
    private final OjSync sync;
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), Thread.ofPlatform().daemon(true).name("atms-oj-sync-", 1).factory());

    /** 保持调度线程和外部 HTTP 工作线程分离。 */
    OjScheduler(OjAccountRepository accounts, OjSync sync) {
        this.accounts = accounts;
        this.sync = sync;
    }

    /** 上海时间每天零点后扫描尚未覆盖上一自然日的有效绑定。 */
    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Shanghai")
    void daily() {
        var time = now();
        accounts.queueDaily(Platform.CODEFORCES, time, dayStart(businessDate(time)));
    }

    /** 为最早入队的账号安排空闲工作线程，剩余任务继续留在数据库。 */
    @Scheduled(fixedDelay = 1000)
    void dispatch() {
        if (workers.isShutdown() || inFlight.size() >= workers.getMaximumPoolSize()) {
            return;
        }
        for (long id : accounts.candidates()) {
            if (!inFlight.add(id)) {
                continue;
            }
            try {
                workers.execute(() -> process(id));
            } catch (RejectedExecutionException full) {
                inFlight.remove(id);
                break;
            }
        }
    }

    /** 选取失败时保留待执行或待恢复行供后续轮次重新领取。 */
    private void process(long id) {
        try {
            sync.process(id);
        } catch (RuntimeException error) {
            LOG.error("OJ worker could not finish account {} with {}", id, error.getClass().getSimpleName());
        } finally {
            inFlight.remove(id);
        }
    }

    /** 应用结束时停止分发，未完成的数据库任务可恢复。 */
    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }
}
