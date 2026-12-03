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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = ObservabilityStarterTests.TestConfig.class,
        properties = {
                "spring.application.name=observability-test-service",
                "observability.service-version=1.2.3-test",
                "observability.environment=test",
                "logging.level.com.ecommerce=DEBUG",
                "logging.level.org.hibernate.SQL=DEBUG",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "observability.mdc-parameter-mappings.id=order.id"
        }
)
class ObservabilityStarterTests {

    private static Path tempLogDir;

    @BeforeAll
    static void initLogDir() throws IOException {
        tempLogDir = Files.createTempDirectory("obs-starter-logs-");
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
    static class TestConfig {
        @Bean
        ObjectMapper testObjectMapper() {
            return new ObjectMapper();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SampleTestApp.SampleService sampleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void emitsEcsJsonWithTimestampsCorrelationFunctionsSqlAndRedaction() throws Exception {
        jakarta.servlet.Filter correlationFilter = context
                .getBean("mdcCorrelationFilter", FilterRegistrationBean.class)
                .getFilter();
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(correlationFilter)
                .build();

        mockMvc.perform(post("/test/items")
                        .param("name", "secret-item-name")
                        .header("X-Correlation-Id", "corr-test-123456"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "corr-test-123456"));

        mockMvc.perform(get("/test/items")
                        .header("X-Correlation-Id", "corr-test-read-999"))
                .andExpect(status().isOk());

        UUID crudId = sampleService.createItem("temp-crud-secret");
        sampleService.updateAndDeleteExercise(crudId);

        try (var ignored = ObservabilityMdc.withFields(java.util.Map.of(
                ObservabilityMdc.CORRELATION_ID, "corr-sql-err-1",
                ObservabilityMdc.TRANSACTION_ID, "corr-sql-err-1"))) {
            assertThatThrownBy(() -> jdbcTemplate.execute("SELECT * FROM non_existent_table_xyz"))
                    .isInstanceOf(Exception.class);
        }

        jdbcTemplate.batchUpdate(
                "INSERT INTO test_items (id, name) VALUES (?, ?)",
                List.of(
                        new Object[]{UUID.randomUUID(), "batch-one"},
                        new Object[]{UUID.randomUUID(), "batch-two"}
                )
        );

        assertThatThrownBy(() -> sampleService.failDeeply())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("boom");

        Logger logger = LoggerFactory.getLogger("com.ecommerce.observability.RedactionCheck");
        try (var ignored = ObservabilityMdc.withFields(java.util.Map.of(
                "password", "hunter2",
                "uploadUrl", "https://s3.amazonaws.com/bucket/key?X-Amz-Signature=deadbeef",
                ObservabilityMdc.ORDER_ID, "order-abc-123"))) {
            logger.info("Auth header Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig email buyer@example.com and url https://s3.test?X-Amz-Signature=secret123");
        }

        Path logFile = tempLogDir.resolve("observability-test-service.log");
        assertThat(Files.exists(logFile)).isTrue();
        List<String> lines = Files.readAllLines(logFile);
        assertThat(lines).isNotEmpty();

        List<JsonNode> events = lines.stream()
                .filter(l -> !l.isBlank())
                .map(l -> {
                    try {
                        return objectMapper.readTree(l);
                    } catch (Exception e) {
                        throw new AssertionError("Log line is not valid JSON: " + l, e);
                    }
                })
                .toList();

        // 1. Valid ECS JSON with UTC @timestamp and service metadata
        assertThat(events).allSatisfy(node -> {
            assertThat(node.path("@timestamp").asString("")).endsWith("Z");
            assertThat(node.path("log").path("level").asString("")).isNotBlank();
            assertThat(node.path("service").path("name").asString("")).isEqualTo("observability-test-service");
            assertThat(node.path("service").path("version").asString("")).isEqualTo("1.2.3-test");
            assertThat(node.path("service").path("environment").asString("")).isEqualTo("test");
        });

        // 2. HTTP lifecycle and correlation IDs
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("event").path("action").asString("")).isEqualTo("http.request.completed");
            assertThat(n.path("correlation").path("id").asString("")).isEqualTo("corr-test-123456");
            assertThat(n.path("transaction").path("id").asString("")).isEqualTo("corr-test-123456");
            assertThat(n.path("duration_ms").asString("")).isNotBlank();
        });

        // 3. Function entry/exit at DEBUG with duration_ms
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("level").asString("")).isEqualTo("DEBUG");
            assertThat(n.path("event").path("action").asString("")).isEqualTo("function.enter");
            assertThat(n.path("message").asString("")).contains("SampleService.createItem");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("level").asString("")).isEqualTo("DEBUG");
            assertThat(n.path("event").path("action").asString("")).isEqualTo("function.exit");
            assertThat(n.path("message").asString("")).contains("SampleService.createItem");
            assertThat(n.path("duration_ms").asString("")).isNotBlank();
        });

        // 4. SQL statements logged via org.hibernate.SQL (INSERT, SELECT, UPDATE, DELETE, JPQL, Criteria, native) and DataSource duration/batch/error events
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.SQL");
            assertThat(n.path("message").asString("").toLowerCase()).contains("insert into test_items");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.SQL");
            assertThat(n.path("message").asString("").toLowerCase()).contains("update test_items");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.SQL");
            assertThat(n.path("message").asString("").toLowerCase()).contains("delete from test_items");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.SQL");
            assertThat(n.path("message").asString("").toLowerCase()).contains("select count(*) from test_items");
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("event").path("action").asString("")).isEqualTo("db.query.failed");
            assertThat(n.path("correlation").path("id").asString("")).isEqualTo("corr-sql-err-1");
            assertThat(n.path("error").path("stack_trace").asString("")).isNotBlank();
        });
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("event").path("action").asString("")).isEqualTo("db.query.executed");
            assertThat(n.path("db").path("operation").asString("")).contains("BATCH");
            assertThat(n.path("db").path("batch").path("size").asString("")).isEqualTo("2");
            assertThat(n.path("duration_ms").asString("")).isNotBlank();
        });

        // 5. Boundary ERROR logged once with stack trace
        List<JsonNode> boomErrors = events.stream()
                .filter(n -> "ERROR".equals(n.path("log").path("level").asString(""))
                        && n.path("error").path("message").asString("").contains("boom"))
                .toList();
        assertThat(boomErrors).hasSize(1);
        assertThat(boomErrors.get(0).path("error").path("stack_trace").asString(""))
                .contains("IllegalStateException: boom");

        // 6. Redaction enforced
        String fullDump = String.join("\n", lines);
        assertThat(fullDump).doesNotContain("hunter2");
        assertThat(fullDump).doesNotContain("eyJhbGciOiJIUzI1NiJ9");
        assertThat(fullDump).doesNotContain("deadbeef");
        assertThat(fullDump).doesNotContain("secret123");
        assertThat(fullDump).doesNotContain("buyer@example.com");
        assertThat(fullDump).contains("b***@example.com");
        assertThat(fullDump).doesNotContain("secret-item-name");
        assertThat(fullDump).doesNotContain("temp-crud-secret");
        assertThat(fullDump).doesNotContain("updated-secret-value");

        // 7. Generic config-driven MDC parameter mapping bound order.id automatically during updateAndDeleteExercise
        assertThat(events).anySatisfy(n -> {
            assertThat(n.path("log").path("logger").asString("")).isEqualTo("org.hibernate.SQL");
            assertThat(n.path("message").asString("").toLowerCase()).contains("update test_items");
            assertThat(n.path("order").path("id").asString("")).isEqualTo(crudId.toString());
        });
    }

    @Test
    void derivesGenericOperationActionFromClassAndMethodNames() {
        assertThat(ExecutionLoggingAspect.deriveOperationAction("SellerFulfillmentService", "rejectFulfillment"))
                .isEqualTo("seller_fulfillment.reject_fulfillment");
        assertThat(ExecutionLoggingAspect.deriveOperationAction("OrderSagaOrchestrator", "onPaymentCompleted"))
                .isEqualTo("order_saga.on_payment_completed");
        assertThat(ExecutionLoggingAspect.deriveOperationAction("InventoryServiceImpl", "reserveStock"))
                .isEqualTo("inventory.reserve_stock");
    }
}
