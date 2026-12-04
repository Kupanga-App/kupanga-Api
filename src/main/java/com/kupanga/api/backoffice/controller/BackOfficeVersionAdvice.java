package com.kupanga.api.backoffice.controller;

import com.kupanga.api.config.VersionController;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * H2 : version de l'application affichée en bas du menu de chaque page du back-office. Lit la propriété elle-même
 * (sans dépendre de VersionController, absent des tranches de test @WebMvcTest).
 */
@ControllerAdvice(basePackages = "com.kupanga.api.backoffice")
public class BackOfficeVersionAdvice {

    private final String version;

    public BackOfficeVersionAdvice(@Value("${app.version:dev}") String version) {
        this.version = VersionController.nettoyer(version);
    }

    @ModelAttribute("versionApplication")
    public String versionApplication() {
        return version;
    }
}
