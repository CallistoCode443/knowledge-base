package io.github.callistocode443.knowledgebase.indexing;

import io.github.callistocode443.knowledgebase.indexing.IndexQueue.Job;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static io.github.callistocode443.knowledgebase.indexing.DocumentIndex.ALIAS;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndexWorker {
    private final DocumentIndex index;
    private final IndexQueue queue;
    private final ApplicationEventPublisher events;
    private volatile String readyIndex;
    private boolean catchingUp;
    private boolean checkAlias = true;

    public record BatchVisible(Set<Long> owners, boolean publicChanged) {}
    public record AliasChanged(String name) {}

    public String readyIndex() {
        return readyIndex;
    }

    // One writer per application. The same monitor protects maintenance and scheduled batches.
    public synchronized void tick() throws IOException {
        if (checkAlias) {
            String current = index.current();
            if (current == null) {
                rebuild();
                return;
            }
            checkAlias = false;
            if (!catchingUp) {
                readyIndex = current;
            }
        }
        var jobs = queue.pending();
        if (!jobs.isEmpty()) {
            process(jobs);
        }
        if (catchingUp && !queue.outstanding()) {
            index.count(ALIAS);
            readyIndex = index.current();
            catchingUp = false;
        }
    }

    void process(List<Job> jobs) {
        List<DocumentIndex.Result> results;
        try {
            results = index.write(ALIAS, jobs);
        } catch (IOException | RuntimeException e) {
            checkAlias = true;
            String reason = e.getClass().getSimpleName();
            jobs.forEach(job -> queue.fail(job, false, reason));
            log.warn("Index batch deferred, cause={}", reason);
            return;
        }
        var owners = new HashSet<Long>();
        boolean publicChanged = false;
        for (int i = 0; i < jobs.size(); i++) {
            if (results.get(i).success()) {
                owners.add(jobs.get(i).owner());
                publicChanged |= jobs.get(i).invalidatePublic();
            }
        }
        // Synchronous listeners invalidate the visible batch before its tasks are acknowledged.
        if (!owners.isEmpty()) {
            events.publishEvent(new BatchVisible(Set.copyOf(owners), publicChanged));
        }
        for (int i = 0; i < jobs.size(); i++) {
            var result = results.get(i);
            var job = jobs.get(i);
            if (result.success()) {
                queue.finish(job);
            } else {
                checkAlias = checkAlias || result.missingIndex();
                queue.fail(job, result.permanent(), result.reason());
            }
        }
    }

    public synchronized void rebuild() throws IOException {
        String old = index.current();
        readyIndex = null;
        checkAlias = true;
        catchingUp = false;
        String next = index.create();
        long cursor = 0;
        long end = queue.lastId();
        long loaded = 0;
        while (cursor < end) {
            var batch = queue.scan(cursor, end);
            if (batch.isEmpty()) {
                break;
            }
            var results = index.write(next, batch);
            for (var result : results) {
                if (!result.success()) {
                    throw new IOException("Reindex failed: " + result.reason());
                }
            }
            loaded += batch.size();
            cursor = batch.getLast().id();
        }
        if (index.count(next) != loaded) {
            throw new IOException("Reindex count mismatch");
        }
        index.activate(old, next);
        events.publishEvent(new AliasChanged(next));
        checkAlias = false;
        catchingUp = true;
        log.info("Activated index {}, replaying pending changes", next);
        tick();
    }
}
