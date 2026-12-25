package io.github.callistocode443.knowledgebase.indexing;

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
    DynamicPropertyRegistrar address(GenericContainer<?> elastic) {
        return registry -> registry.add("spring.elasticsearch.uris",
                () -> "http://" + elastic.getHost() + ":" + elastic.getMappedPort(9200));
    }
}
