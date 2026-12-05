package com.kupanga.api.config;

import io.sentry.Breadcrumb;
import io.sentry.SentryEvent;
import io.sentry.protocol.Message;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("H6 — nettoyage des événements Sentry (jetons, e-mails)")
class SentryNettoyageTest {

    private static final String JETON = "3f2b9c1e-7a4d-4e8b-9f00-1234567890ab";

    @Test
    @DisplayName("Jeton de signature et e-mails masqués dans l'URL, le message, l'exception et le contexte")
    void evenementNettoye() {
        SentryEvent event = new SentryEvent();
        Request requete = new Request();
        requete.setUrl("https://api.kupanga-immo.com/contrats/signer/" + JETON);
        requete.setQueryString("token=" + JETON + "&page=1");
        event.setRequest(requete);
        Message message = new Message();
        message.setFormatted("Erreur inattendue sur POST /etats-des-lieux/signer/" + JETON);
        message.setMessage("Erreur inattendue sur {} {}");
        message.setParams(List.of("POST", "/etats-des-lieux/signer/" + JETON));
        event.setMessage(message);
        SentryException exception = new SentryException();
        exception.setValue("ERROR: duplicate key value violates unique constraint\n  Detail: Key (lower(mail))=(Jean.Dupont@exemple.fr) already exists.");
        event.setExceptions(List.of(exception));
        Breadcrumb breadcrumb = new Breadcrumb("Utilisateur introuvable : jean.dupont@exemple.fr");
        breadcrumb.setData("url", "/contrats/signer/" + JETON);
        event.setBreadcrumbs(List.of(breadcrumb));

        SentryEvent nettoye = SentryNettoyage.nettoyer(event);
        String tout = String.join(" | ", nettoye.getRequest().getUrl(), nettoye.getRequest().getQueryString(),
                nettoye.getMessage().getFormatted(), String.join(",", nettoye.getMessage().getParams()),
                nettoye.getExceptions().get(0).getValue(), nettoye.getBreadcrumbs().get(0).getMessage(),
                String.valueOf(nettoye.getBreadcrumbs().get(0).getData("url")));

        assertThat(tout).doesNotContain(JETON).doesNotContainIgnoringCase("dupont@exemple.fr");
        assertThat(nettoye.getRequest().getUrl()).endsWith("/contrats/signer/***");
        assertThat(nettoye.getRequest().getQueryString()).isEqualTo("token=***&page=1");
        assertThat(nettoye.getExceptions().get(0).getValue()).contains("***@***");
    }

    @Test
    @DisplayName("Trace de performance : URL masquée ; trace au nom contenant un jeton non envoyée")
    void traceNettoyee() {
        io.sentry.protocol.SentryTransaction trace = new io.sentry.protocol.SentryTransaction(
                "POST /contrats/signer/{token}", 0d, 1d, List.of(), java.util.Map.of(), java.util.Map.of(),
                new io.sentry.protocol.TransactionInfo("route"));
        Request requete = new Request();
        requete.setUrl("https://api.kupanga-immo.com/contrats/signer/" + JETON);
        trace.setRequest(requete);
        assertThat(SentryNettoyage.nettoyer(trace).getRequest().getUrl()).endsWith("/contrats/signer/***");

        io.sentry.protocol.SentryTransaction brute = new io.sentry.protocol.SentryTransaction(
                "GET /contrats/signer/" + JETON, 0d, 1d, List.of(), java.util.Map.of(), java.util.Map.of(),
                new io.sentry.protocol.TransactionInfo("url"));
        assertThat(SentryNettoyage.nettoyer(brute)).isNull();
    }

    @Test
    @DisplayName("Texte sans donnée sensible inchangé")
    void texteOrdinaire() {
        assertThat(SentryNettoyage.masquer("Test de supervision : erreur volontaire")).isEqualTo("Test de supervision : erreur volontaire");
        assertThat(SentryNettoyage.masquer(null)).isNull();
    }
}
