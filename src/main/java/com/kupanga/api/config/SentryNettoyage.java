package com.kupanga.api.config;

import io.sentry.Breadcrumb;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Message;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * H6 : dernier filtre avant l'envoi à Sentry. Depuis sentry-logback, chaque journal ERROR devient un événement et les
 * journaux INFO et WARN l'accompagnent : un jeton de signature (dans l'URL des routes {@code /signer/{token}}) ou une
 * adresse e-mail (message d'exception métier, détail d'une erreur SQL) ne doit jamais quitter le serveur.
 * Masque ces valeurs dans l'URL, la requête, le message, les exceptions et le contexte (breadcrumbs).
 */
@Configuration
public class SentryNettoyage {

    private static final Pattern JETON_SIGNATURE = Pattern.compile("(/signer/)[^/?#\\s\"']+");
    private static final Pattern JETON_PARAMETRE = Pattern.compile("(?i)((?:^|[?&])(?:token|jeton)=)[^&#\\s\"']+");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    static String masquer(String texte) {
        if (texte == null || texte.isEmpty()) {
            return texte;
        }
        String s = JETON_SIGNATURE.matcher(texte).replaceAll("$1***");
        s = JETON_PARAMETRE.matcher(s).replaceAll("$1***");
        return EMAIL.matcher(s).replaceAll("***@***");
    }

    @Bean
    public SentryOptions.BeforeSendCallback sentryAvantEnvoi() {
        return (event, hint) -> nettoyer(event);
    }

    @Bean
    public SentryOptions.BeforeBreadcrumbCallback sentryAvantContexte() {
        return (breadcrumb, hint) -> nettoyer(breadcrumb);
    }

    static SentryEvent nettoyer(SentryEvent event) {
        Request requete = event.getRequest();
        if (requete != null) {
            requete.setUrl(masquer(requete.getUrl()));
            requete.setQueryString(masquer(requete.getQueryString()));
        }
        Message message = event.getMessage();
        if (message != null) {
            message.setFormatted(masquer(message.getFormatted()));
            message.setMessage(masquer(message.getMessage()));
            if (message.getParams() != null) {
                List<String> params = new ArrayList<>();
                message.getParams().forEach(p -> params.add(masquer(p)));
                message.setParams(params);
            }
        }
        if (event.getExceptions() != null) {
            for (SentryException e : event.getExceptions()) {
                e.setValue(masquer(e.getValue()));
            }
        }
        if (event.getBreadcrumbs() != null) {
            event.getBreadcrumbs().forEach(SentryNettoyage::nettoyer);
        }
        event.setTransaction(masquer(event.getTransaction()));
        return event;
    }

    static Breadcrumb nettoyer(Breadcrumb breadcrumb) {
        breadcrumb.setMessage(masquer(breadcrumb.getMessage()));
        for (Map.Entry<String, Object> entree : breadcrumb.getData().entrySet()) {
            if (entree.getValue() instanceof String texte) {
                breadcrumb.setData(entree.getKey(), masquer(texte));
            }
        }
        return breadcrumb;
    }
}
