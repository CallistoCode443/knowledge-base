package io.github.callistocode443.knowledgebase.indexing;

import java.time.Clock;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "indexing.scheduled", matchIfMissing = true)
class IndexSchedule {
    private final IndexWorker worker;
    private final Clock clock;
    private Instant retryAt = Instant.MIN;
    private int delay = 1;

    @Value("${indexing.rebuild:false}")
    private boolean rebuild;

    @Scheduled(fixedDelayString = "${indexing.interval-ms:1000}", initialDelayString = "${indexing.interval-ms:1000}")
    void run() {
        if (clock.instant().isBefore(retryAt)) {
            return;
        }
        try {
            if (rebuild) {
                rebuild = false;
                worker.rebuild();
            } else {
                worker.tick();
            }
            delay = 1;
        } catch (Exception e) {
            retryAt = clock.instant().plusSeconds(delay);
            delay = Math.min(300, delay * 2);
            log.warn("Indexing interrupted: {}", e.getClass().getSimpleName());
        }
    }
}
