package com.kupanga.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("VersionController (H2)")
class VersionControllerTest {

    @Test
    @DisplayName("renvoie le numéro de l'étiquette, avec un cache court")
    void versionEtiquette() {
        var reponse = new VersionController("v1.2.3").version();

        assertThat(reponse.getBody()).containsEntry("version", "v1.2.3");
        assertThat(reponse.getHeaders().getCacheControl()).contains("max-age=300");
    }

    @Test
    @DisplayName("« dev » en local")
    void versionDev() {
        assertThat(new VersionController("dev").getVersion()).isEqualTo("dev");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "latest", "v1.2", "1.2.3", "v1.2.3-rc1", "<script>", "v1.2.3\nX-Injection: 1"})
    @DisplayName("une valeur inattendue n'est jamais renvoyée telle quelle")
    void valeurInattendue(String valeur) {
        assertThat(new VersionController(valeur).getVersion()).isEqualTo("inconnue");
    }
}
