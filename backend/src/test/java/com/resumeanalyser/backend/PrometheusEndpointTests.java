package com.resumeanalyser.backend;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health,prometheus",
        "spring.mongodb.uri=mongodb://127.0.0.1:1/resume_analyser_test_metrics?serverSelectionTimeoutMS=100",
        "jwt.secret=metrics-test-only-secret-at-least-32-bytes",
        "logging.level.root=ERROR" })
class PrometheusEndpointTests {
    @Value("${local.server.port}") int applicationPort;
    @Value("${local.management.port}") int managementPort;

    private HttpResponse<String> get(int port, String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void prometheusCanScrapeJvmMetricsOnManagementPortWithoutJwt() throws Exception {
        assertNotEquals(applicationPort, managementPort);
        var response = get(managementPort, "/actuator/prometheus");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("jvm_memory_used_bytes"));
        assertTrue(response.body().contains("application=\"resume-backend\""));
    }

    @Test
    void publicApplicationPortDoesNotAllowAnonymousMetrics() throws Exception {
        assertEquals(401, get(applicationPort, "/actuator/prometheus").statusCode());
    }

    @Test
    void otherManagementEndpointsRemainProtected() throws Exception {
        assertEquals(401, get(managementPort, "/actuator/env").statusCode());
    }
}
