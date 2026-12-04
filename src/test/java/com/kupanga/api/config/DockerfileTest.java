package com.kupanga.api.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D2/D7 : garde-fous sur le {@code Dockerfile} (lu à la racine du projet, répertoire de travail de Maven).
 */
@DisplayName("Dockerfile (D2, D7)")
class DockerfileTest {

    private static String dockerfile;

    @BeforeAll
    static void lire() throws IOException {
        // Fins de ligne normalisées (dépôt cloné sous Windows)
        dockerfile = Files.readString(Path.of("Dockerfile"), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    @DisplayName("D2 : l'application tourne avec un utilisateur non root, le JAR reste à root")
    void nonRoot() {
        assertThat(dockerfile).contains("\nUSER app\n");
        assertThat(dockerfile).doesNotContain("--chown");
    }

    @Test
    @DisplayName("D2 : profil prod par défaut (une variable oubliée ne démarre pas en dev)")
    void profilProdParDefaut() {
        assertThat(dockerfile).contains("ENV SPRING_PROFILES_ACTIVE=prod");
    }

    @Test
    @DisplayName("D2 : mémoire JVM bornée, sonde de vivacité, java en PID 1 (SIGTERM)")
    void jvmEtHealthcheck() {
        // Tas borné : en pourcentage de la limite du conteneur ou en valeur fixe (-Xmx, offre gratuite de Render)
        assertThat(dockerfile).containsPattern("-XX:MaxRAMPercentage=\\d+|-Xmx\\d+[mMgG]");
        assertThat(dockerfile).contains("-XX:+ExitOnOutOfMemoryError");
        assertThat(dockerfile).contains("HEALTHCHECK").contains("/actuator/health/liveness");
        assertThat(dockerfile).contains("exec java $JAVA_OPTS");
    }

    @Test
    @DisplayName("H2 : port 8089 et tas de 512 Mo pour le VPS ; version passée par la pipeline")
    void vpsEtVersion() {
        assertThat(dockerfile).contains("ENV PORT=8089").doesNotContain("ENV PORT=10000");
        assertThat(dockerfile).contains("-Xmx512m");
        assertThat(dockerfile).contains("ARG APP_VERSION=dev").contains("ENV APP_VERSION=${APP_VERSION}");
    }

    @Test
    @DisplayName("D7 : images de base figées (pas de latest ni d'étiquette majeure seule)")
    void versionsFigees() {
        assertThat(dockerfile).doesNotContain(":latest");
        assertThat(dockerfile).containsPattern("FROM eclipse-temurin:\\d+\\.\\d+\\.\\d+_\\d+-jdk-alpine AS build");
        assertThat(dockerfile).containsPattern("FROM eclipse-temurin:\\d+\\.\\d+\\.\\d+_\\d+-jre-alpine\\n");
    }
}
