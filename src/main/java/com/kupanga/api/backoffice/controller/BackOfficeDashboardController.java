package com.kupanga.api.backoffice.controller;

import com.kupanga.api.backoffice.service.TableauDeBordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;

@Slf4j
@Controller
@RequestMapping("/backoffice/dashboard")
@RequiredArgsConstructor
public class BackOfficeDashboardController {

    private final TableauDeBordService tableauDeBordService;

    @GetMapping
    public String dashboard(Model model, Principal principal) {
        model.addAttribute("adminEmail", principal.getName());
        model.addAttribute("tdb", tableauDeBordService.calculer());
        model.addAttribute("aujourdhui", LocalDate.now());
        return "backoffice/dashboard";
    }

    /**
     * H6 : erreur volontaire pour vérifier la chaîne de supervision (journal ERROR → Sentry → e-mail d'alerte).
     * Réservé à l'admin du back-office (chaîne de sécurité dédiée, jeton CSRF exigé) ; aucune donnée personnelle.
     */
    @PostMapping("/test-supervision")
    public String testSupervision(RedirectAttributes redirect) {
        log.error("Test de supervision : erreur volontaire déclenchée depuis le back-office (aucune action requise)");
        redirect.addFlashAttribute("message",
                "Erreur de test journalisée. Elle doit apparaître dans Sentry d'ici une minute (si SENTRY_DSN est renseigné).");
        return "redirect:/backoffice/dashboard";
    }
}
