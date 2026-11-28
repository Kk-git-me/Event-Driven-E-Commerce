package com.ecommerce.observability;

import com.ecommerce.sample.SampleTestApp;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = ObservabilityLocalDefaultsTests.LocalConfig.class,
        properties = {
                "spring.application.name=observability-local-test",
                "observability.environment=local",
                "logging.level.com.ecommerce=DEBUG",
                "logging.level.org.hibernate.SQL=DEBUG",
                "spring.jpa.hibernate.ddl-auto=create-drop"
        }
)
class ObservabilityLocalDefaultsTests {

    private static Path tempLogDir;

    @BeforeAll
    static void initLogDir() throws IOException {
        tempLogDir = Files.createTempDirectory("obs-local-logs-");
        System.setProperty("LOG_DIR", tempLogDir.toString());
    }

    @AfterAll
    static void clearLogDir() {
        System.clearProperty("LOG_DIR");
    }

    @Import({
            SampleTestApp.class,
            SampleTestApp.SampleController.class,
            SampleTestApp.SampleService.class,
            SampleTestApp.InnerHelper.class
    })
    static class LocalConfig {
        @Bean
        ObjectMapper testObjectMapper() {
            return new ObjectMapper();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObservabilityProperties properties;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void localEnvironmentShowsFullDetailsArgsHeadersPayloadsSqlBindsAndUnmaskedFieldsByDefault() throws Exception {
        assertThat(properties.isRedactionEnabled()).isFalse();
        assertThat(properties.isLogFunctionArguments()).isTrue();
        assertThat(properties.isLogPayloads()).isTrue();
        assertThat(properties.isLogHeaders()).isTrue();
        assertThat(properties.isLogSqlWithBindings()).isTrue();
        assertThat(ObservabilityMdc.maskEmail("dev@example.com")).isEqualTo("dev@example.com");

        jakarta.servlet.Filter correlationFilter = context
                .getBean("mdcCorrelationFilter", FilterRegistrationBean.class)
                .getFilter();
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(correlationFilter)
                .build();

        mockMvc.perform(post("/test/items")
                        .param("name", "local-full-item-bind")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer local-jwt-123")
                        .header("X-Correlation-Id", "corr-local-full-1"))
                .andExpect(status().isOk());

        Logger logger = LoggerFactory.getLogger("com.ecommerce.observability.LocalFullCheck");
        try (var ignored = ObservabilityMdc.withFields(Map.of(
                "password", "local-pw-123",
                "uploadUrl", "https://s3.local/bucket?X-Amz-Signature=local-sig-999"))) {
            logger.info("Local secret check Bearer local-tok-xyz and X-Amz-Signature=local-sig-abc");
        }

        Path logFile = tempLogDir.resolve("observability-local-test.log");
        assertThat(Files.exists(logFile)).isTrue();
        List<String> lines = Files.readAllLines(logFile);
        List<JsonNode> events = lines.stream()
                .filter(l -> !l.isBlank())
                .map(l -> {
                    try {
                        return objectMapper.readTree(l);
                    } catch (Exception e) {
                        throw new AssertionError("Invalid JSON log line: " + l, e);
                    }
                })
                .toList();

        String fullDump = String.join("\n", lines);
        // Full diagnostic visibility enabled in local dev by default
        assertThat(fullDump).contains("local-full-item-bind");
        assertThat(fullDump).contains("Bearer local-jwt-123");
        assertThat(fullDump).contains("local-pw-123");
        assertThat(fullDump).contains("local-sig-999");
        assertThat(fullDump).contains("local-tok-xyz");
        assertThat(events).anySatisfy(n ->
                assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.orm.jdbc.bind"));
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("event").path("action").asString("")).isEqualTo("db.query.executed");
            assertThat(n.path("message").asString("")).contains("sql=\"insert into test_items (name,id) values ('local-full-item-bind'");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("event").path("action").asString("")).isEqualTo("function.enter");
            assertThat(n.path("message").asString("")).contains("args=[local-full-item-bind]");
        });
    }
}
