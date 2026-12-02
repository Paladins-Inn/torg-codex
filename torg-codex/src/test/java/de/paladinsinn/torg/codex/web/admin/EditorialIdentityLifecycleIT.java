package de.paladinsinn.torg.codex.web.admin;

import de.paladinsinn.torg.codex.application.port.out.EditorialIdentityPort;
import de.paladinsinn.torg.codex.data.adapter.out.persistence.JpaEditorialIdentityAdapter;
import de.paladinsinn.torg.codex.data.model.EditorialIdentity;
import de.paladinsinn.torg.codex.data.model.EditorialAudit;
import de.paladinsinn.torg.codex.data.model.Article;
import de.paladinsinn.torg.codex.data.repository.ArticleRepository;
import de.paladinsinn.torg.codex.data.repository.editorial.EditorialAuditRepository;
import de.paladinsinn.torg.codex.data.repository.editorial.EditorialIdentityRepository;
import de.paladinsinn.torg.codex.operations.CommandLineJobRunner;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class EditorialIdentityLifecycleIT {
    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    private static final String ISSUER = "https://editorial.test/realm", SUBJECT = "synthetic-editor";
    private Instant now = Instant.parse("2027-03-01T10:00:00Z");

    @Test
    void lifecycleUsesLocalUuidUniqueIssuerSubjectAndCoordinatedThreeYearPurge() throws Exception {
        var source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        var migration = new SpringLiquibase();
        migration.setDataSource(source);
        migration.setChangeLog("classpath:liquibase/catalog-schema-only.yaml");
        migration.afterPropertiesSet();
        var db = new JdbcTemplate(source);
        db.execute(new org.springframework.core.io.ClassPathResource("operations/postgresql/provision-audit-reviewer.sql")
                .getContentAsString(StandardCharsets.UTF_8));
        var resolveApp = new SpringApplication(ResolverConfiguration.class);
        resolveApp.setWebApplicationType(WebApplicationType.NONE);
        try (var context = resolveApp.run(args())) {
            var identities = context.getBean(EditorialIdentityPort.class);
            UUID actor = identities.resolveActive(ISSUER, SUBJECT, "editor").orElseThrow();
            // Role removal/renewal does not close or replace the local account.
            assertThat(identities.resolveActive(ISSUER, SUBJECT, "editor")).contains(actor);
            assertThat(identities.resolveActive(ISSUER + "/other", SUBJECT, "editor").orElseThrow()).isNotEqualTo(actor);
            // preferred_username is the display name; a taken name gets the issuer appended;
            // without the claim the display name is "<subject> (<issuer>)".
            UUID other = identities.resolveActive(ISSUER + "/other", SUBJECT, "ignored-on-relogin").orElseThrow();
            UUID anonymous = identities.resolveActive(ISSUER, "no-username", null).orElseThrow();
            UUID blank = identities.resolveActive(ISSUER, "blank-username", " ").orElseThrow();
            assertThat(identities.displayName(actor)).contains("editor");
            assertThat(identities.displayName(other)).contains("editor (" + ISSUER + "/other)");
            assertThat(identities.displayName(anonymous)).contains("no-username (" + ISSUER + ")");
            assertThat(identities.displayName(blank)).contains("blank-username (" + ISSUER + ")");
            assertThat(identities.displayName(UUID.randomUUID())).isEmpty();
            assertThat(db.queryForList("select id from torg_editorial_identity where issuer=? and subject=?", UUID.class,
                    ISSUER, SUBJECT)).containsExactly(actor);
            var articles = context.getBean(ArticleRepository.class);
            var audits = context.getBean(EditorialAuditRepository.class);
            var accounts = context.getBean(EditorialIdentityRepository.class);
            var article = new Article();
            article.setName("fixture");
            UUID target = articles.save(article).getId();
            audits.save(new EditorialAudit(actor, "article", target, now, "update", 1L));
            try (var connection = source.getConnection(); var statement = connection.createStatement()) {
                statement.execute("set role torg_editorial_audit_reviewer");
                try (var result = statement.executeQuery("select * from torg_editorial_audit_review")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getMetaData().getColumnCount()).isEqualTo(6);
                    assertThat(result.getObject("actor_id", UUID.class)).isEqualTo(actor);
                }
                try (var result = statement.executeQuery("""
                        select has_table_privilege('torg_editorial_identity','select')
                        or has_table_privilege('torg_editorial_audit','select')
                        or has_table_privilege('torg_editorial_audit_review','insert,update,delete')
                        """)) {
                    result.next();
                    assertThat(result.getBoolean(1)).isFalse();
                }
            }
            assertThat(job("unknown", null)).isNotZero();
            assertThat(job("editorial-account-close", null)).isNotZero();
            assertThat(job("editorial-account-close", actor)).isZero();
            assertThat(identities.resolveActive(ISSUER, SUBJECT, "editor")).isEmpty();
            now = Instant.parse("2030-03-01T09:59:59Z");
            assertThat(job("editorial-account-purge", null)).isZero();
            assertThat(identities.resolveActive(ISSUER, SUBJECT, "editor")).isEmpty();
            assertThat(job("editorial-account-hold", actor)).isZero();
            now = now.plusSeconds(1);
            assertThat(job("editorial-account-purge", null)).isZero();
            assertThat(audits.countByActorId(actor)).isOne();
            assertThat(identities.resolveActive(ISSUER, SUBJECT, "editor")).isEmpty();
            assertThat(job("editorial-account-release", actor)).isZero();
            assertThat(job("editorial-account-purge", null)).isZero();
            assertThat(accounts.existsById(actor)).isFalse();
            assertThat(audits.countByActorId(actor)).isZero();
            assertThat(identities.resolveActive(ISSUER, SUBJECT, "editor").orElseThrow()).isNotEqualTo(actor);
            assertThat(articles.findById(target).orElseThrow().getName()).isEqualTo("fixture");
        }
    }

    private int job(String name, UUID actor) {
        List<String> options = new ArrayList<>(List.of(args()));
        options.add("--torg.codex.job=" + name);
        if (actor != null) options.add("--torg.codex.job.account=" + actor);
        return CommandLineJobRunner.run(application(), options.toArray(String[]::new));
    }

    private SpringApplication application() {
        var app = CommandLineJobRunner.application();
        app.addInitializers(context -> {
            assertThat(context).isNotInstanceOf(WebApplicationContext.class);
            context.getBeanFactory().registerSingleton("testClock", Clock.fixed(now, ZoneOffset.UTC));
        });
        return app;
    }

    @ImportAutoConfiguration({DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class, TransactionAutoConfiguration.class})
    @EntityScan(basePackageClasses = EditorialIdentity.class)
    @EnableJpaRepositories(basePackageClasses = ArticleRepository.class)
    @Import(JpaEditorialIdentityAdapter.class)
    static class ResolverConfiguration {}

    private String[] args() {
        return new String[]{"--spring.datasource.url=" + postgres.getJdbcUrl(), "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword()};
    }
}
