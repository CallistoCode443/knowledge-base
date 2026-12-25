package io.github.callistocode443.knowledgebase.indexing;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.VersionType;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import io.github.callistocode443.knowledgebase.indexing.IndexQueue.Job;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class DocumentIndex {
    static final String ALIAS = "knowledge_documents";
    private static final String PREFIX = ALIAS + "_v";
    private final ElasticsearchClient client;

    record Result(boolean success, int status, String reason) {
        boolean missingIndex() {
            return status == 404;
        }

        boolean permanent() {
            return status == 400 || status == 413;
        }
    }

    List<Result> write(String target, List<Job> jobs) throws IOException {
        boolean live = target.equals(ALIAS);
        var request = new BulkRequest.Builder().index(target).requireAlias(live)
                .refresh(live ? Refresh.WaitFor : Refresh.False);
        for (Job job : jobs) {
            String id = Long.toString(job.id());
            // PostgreSQL revisions start at zero. Retried operations use the same external version.
            long version = job.revision() + 1;
            if (job.source() == null) {
                request.operations(op -> op.delete(d -> d.id(id).version(version).versionType(VersionType.ExternalGte)));
            } else {
                request.operations(op -> op.index(i -> i.id(id).version(version).versionType(VersionType.ExternalGte)
                        .document(job.source())));
            }
        }
        var items = client.bulk(request.build()).items();
        if (items.size() != jobs.size()) {
            throw new IOException("Incomplete bulk response");
        }
        return items.stream().map(item -> {
            int status = item.status();
            String type = item.error() == null ? "" : item.error().type();
            boolean ok = status < 300 || (status == 404 && item.error() == null)
                    || (status == 409 && "version_conflict_engine_exception".equals(type));
            return new Result(ok, status, status + " " + type);
        }).toList();
    }

    String current() throws IOException {
        var indices = client.indices();
        if (!indices.existsAlias(r -> r.name(ALIAS)).value()) {
            return null;
        }
        return indices.getAlias(r -> r.name(ALIAS)).aliases().keySet().iterator().next();
    }

    String create() throws IOException {
        int last = client.indices().get(r -> r.index(PREFIX + "*").allowNoIndices(true)).indices().keySet()
                .stream().filter(name -> name.matches(PREFIX + "[0-9]+"))
                .mapToInt(name -> Integer.parseInt(name.substring(PREFIX.length()))).max().orElse(0);
        String name = PREFIX + (last + 1);
        try (var stream = new ClassPathResource("knowledge-index.json").getInputStream()) {
            client.indices().create(r -> r.index(name).withJson(stream));
        }
        return name;
    }

    long count(String name) throws IOException {
        client.indices().refresh(r -> r.index(name));
        var result = client.count(r -> r.index(name));
        if (result.shards().failed().intValue() != 0) {
            throw new IOException("Index verification failed");
        }
        return result.count();
    }

    void activate(String old, String next) throws IOException {
        var response = client.indices().updateAliases(r -> {
            if (old != null) {
                r.actions(a -> a.remove(d -> d.index(old).alias(ALIAS).mustExist(true)));
            }
            return r.actions(a -> a.add(d -> d.index(next).alias(ALIAS)));
        });
        if (!response.acknowledged() || !next.equals(current())) {
            throw new IOException("Alias switch not confirmed");
        }
    }
}
