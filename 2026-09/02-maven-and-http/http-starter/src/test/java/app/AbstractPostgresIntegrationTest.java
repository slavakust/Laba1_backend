package app;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

public abstract class AbstractPostgresIntegrationTest {
    protected static final String TEST_SCHEMA = "test_" + UUID.randomUUID().toString().replace("-", "");

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.4-bookworm")
            .withDatabaseName("rental_test")
            .withUsername("postgres")
            .withPassword("postgres");

    static {
        POSTGRES.start();
    }

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected DataSource dataSource;

    @DynamicPropertySource
    static void configureIsolatedSchema(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> appendSchemaParam(POSTGRES.getJdbcUrl(), TEST_SCHEMA));
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.schemas", () -> TEST_SCHEMA);
        registry.add("spring.flyway.default-schema", () -> TEST_SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> TEST_SCHEMA);
    }

    protected void cleanEphemeralSchemaTables() {
        String currentSchema = jdbcTemplate.queryForObject("select current_schema()", String.class);
        assertEquals(TEST_SCHEMA, currentSchema);
        jdbcTemplate.execute("truncate table " + TEST_SCHEMA + ".rentals, " + TEST_SCHEMA + ".cars, " + TEST_SCHEMA + ".drivers, " + TEST_SCHEMA + ".users cascade");
    }

    private static String appendSchemaParam(String url, String schema) {
        if (url.contains("currentSchema=")) {
            return url.replaceAll("currentSchema=[^&]+", "currentSchema=" + schema);
        }
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }
}
