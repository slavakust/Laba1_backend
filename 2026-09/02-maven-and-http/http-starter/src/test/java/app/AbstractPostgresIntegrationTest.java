package app;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

public abstract class AbstractPostgresIntegrationTest {
    protected static final String TEST_SCHEMA = "test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String BASE_URL = resolveBaseUrl();
    private static final String DB_USER = envOrDefault("TEST_DB_USER", "postgres");
    private static final String DB_PASS = envOrDefault("TEST_DB_PASS", "postgres");
    private static final String SCHEMA_URL = appendSchemaParam(BASE_URL, TEST_SCHEMA);

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (Connection conn = DriverManager.getConnection(BASE_URL, DB_USER, DB_PASS);
                 Statement st = conn.createStatement()) {
                st.execute("drop schema if exists " + TEST_SCHEMA + " cascade");
            } catch (Exception ignored) {
            }
        }));
    }

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected DataSource dataSource;

    @DynamicPropertySource
    static void configureIsolatedSchema(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> SCHEMA_URL);
        registry.add("spring.flyway.schemas", () -> TEST_SCHEMA);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
    }

    protected void cleanEphemeralSchemaTables() {
        String currentSchema = jdbcTemplate.queryForObject("select current_schema()", String.class);
        assertEquals(TEST_SCHEMA, currentSchema);
        jdbcTemplate.execute("truncate table " + TEST_SCHEMA + ".rentals, " + TEST_SCHEMA + ".cars, " + TEST_SCHEMA + ".drivers, " + TEST_SCHEMA + ".users cascade");
    }

    private static String resolveBaseUrl() {
        String configured = envOrDefault("TEST_DB_URL", null);
        if (configured != null) {
            return configured;
        }
        return "jdbc:postgresql://localhost:5432/postgres";
    }

    private static String appendSchemaParam(String url, String schema) {
        if (url.contains("currentSchema=")) {
            return url.replaceAll("currentSchema=[^&]+", "currentSchema=" + schema);
        }
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }

    private static String envOrDefault(String key, String fallback) {
        String prop = System.getProperty(key);
        if (prop != null && !prop.isBlank()) {
            return prop;
        }
        String val = System.getenv(key);
        return (val != null && !val.isBlank()) ? val : fallback;
    }
}
