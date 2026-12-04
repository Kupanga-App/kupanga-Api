package com.kupanga.api.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Version de l'API en production (H2) : le numéro de l'étiquette Git ({@code v1.2.3}), passé à l'image Docker par la
 * pipeline de livraison ({@code APP_VERSION}), « dev » en local. Publique : affichée par le front (Compte, pages
 * légales). Seul le numéro de Kupanga est donné, jamais les versions de Spring, Java ou du serveur.
 */
@RestController
public class VersionController {

    /** Une valeur inattendue (variable mal remplie) n'est jamais renvoyée telle quelle. */
    private static final Pattern FORMAT = Pattern.compile("v\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}|dev");

    private final String version;

    public VersionController(@Value("${app.version:dev}") String version) {
        this.version = nettoyer(version);
    }

    /** Valeur renvoyée et affichée : la version si elle a la forme attendue, sinon « inconnue ». */
    public static String nettoyer(String version) {
        return version != null && FORMAT.matcher(version).matches() ? version : "inconnue";
    }

    @GetMapping("/version")
    public ResponseEntity<Map<String, String>> version() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(Map.of("version", version));
    }

    public String getVersion() {
        return version;
    }
}
