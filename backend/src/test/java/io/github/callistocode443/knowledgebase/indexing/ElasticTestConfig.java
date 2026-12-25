package io.github.callistocode443.knowledgebase.indexing;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

@TestConfiguration(proxyBeanMethods = false)
public class ElasticTestConfig {
    @Bean
    GenericContainer<?> elastic() {
        return new GenericContainer<>("docker.elastic.co/elasticsearch/elasticsearch:9.4.2")
                .withEnv("discovery.type", "single-node")
                .withEnv("xpack.security.enabled", "false")
                .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                .withExposedPorts(9200).waitingFor(Wait.forHttp("/").forPort(9200));
    }

    @Bean
    GenericContainer<?> redisServer() {
        return new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    }

    @Bean
    DynamicPropertyRegistrar cacheAddress(@Qualifier("redisServer") GenericContainer<?> server) {
        return registry -> {
            registry.add("spring.data.redis.host", server::getHost);
            registry.add("spring.data.redis.port", () -> server.getMappedPort(6379));
        };
    }

    @Bean
    DynamicPropertyRegistrar address(@Qualifier("elastic") GenericContainer<?> elastic) {
        return registry -> registry.add("spring.elasticsearch.uris",
                () -> "http://" + elastic.getHost() + ":" + elastic.getMappedPort(9200));
    }
}
