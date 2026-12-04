package com.kupanga.api.securite;

import com.kupanga.api.juridiction.Devise;
import com.kupanga.api.juridiction.Pays;
import com.kupanga.api.immobilier.validation.SignaturesDeTest;
import com.kupanga.api.authentification.utils.JwtUtils;
import com.kupanga.api.chat.entity.Conversation;
import com.kupanga.api.chat.repository.ConversationRepository;
import com.kupanga.api.immobilier.entity.*;
import com.kupanga.api.immobilier.repository.BienRepository;
import com.kupanga.api.immobilier.repository.ContratRepository;
import com.kupanga.api.immobilier.repository.EtatDesLieuxRepository;
import com.kupanga.api.immobilier.repository.QuittanceRepository;
import com.kupanga.api.notification.entity.Notification;
import com.kupanga.api.notification.enums.NotificationType;
import com.kupanga.api.notification.repository.NotificationRepository;
import com.kupanga.api.user.entity.Role;
import com.kupanga.api.user.entity.User;
import com.kupanga.api.user.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.math.BigDecimal;

/**
 * TESTS-SECU : tests d'intégration de sécurité sur le contexte complet (vraie chaîne de filtres,
 * vrais services, base de test).
 * <ol>
 *   <li>Toute route REST non publique renvoie le 401 de la sécurité sans token (routes découvertes
 *       automatiquement : une nouvelle route oubliée dans {@code SecurityConfig} fait échouer le test).</li>
 *   <li>Un propriétaire ou un locataire qui vise la ressource d'un autre reçoit le statut exact attendu
 *       (403, ou 404 quand le service ne doit pas révéler l'existence) et rien n'est modifié.</li>
 *   <li>Témoins : le propriétaire et le locataire légitimes accèdent à leurs ressources.</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
// Schéma généré par Hibernate, comme les @DataJpaTest du projet : indépendant de l'état de la base
// (les @DataJpaTest en create-drop suppriment les tables en fin de run sans toucher à l'historique Flyway).
@TestPropertySource(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Transactional
@DisplayName("Tests d'intégration — sécurité de l'API (401 / 403)")
class SecuriteApiIntegrationTest {

    /**
     * Routes publiques (méthode + motif). Doit rester alignée sur la liste {@code permitAll} de
     * {@code SecurityConfig} : chacune est vérifiée accessible sans le 401 de la sécurité.
     */
    private static final Set<String> ROUTES_PUBLIQUES = Set.of(
            "POST /auth/login", "POST /auth/register", "POST /auth/google", "POST /auth/refresh",
            "POST /auth/forgot-password", "POST /auth/reset-password", "POST /auth/logout",
            "POST /auth/verifier-email", "POST /auth/renvoyer-verification",
            "GET /biens/{bienId}", "POST /biens/search", "GET /juridictions", "GET /juridictions/{pays}",
            "GET /contrats/signer/{token}", "POST /contrats/signer/{token}",
            "GET /etats-des-lieux/signer/{token}", "POST /etats-des-lieux/signer/{token}",
            "GET /health", "GET /version"
    );

    // Signature valide (B6) : sinon la validation répond 400 avant le contrôle de propriété testé ici
    private static final String SIGNATURE =
            "{\"signatureBase64\": \"" + SignaturesDeTest.signatureValide() + "\"}";
    /** C8-bis : marquer payée exige aussi le mode de paiement. */
    private static final String PAIEMENT =
            "{\"signatureBase64\": \"" + SignaturesDeTest.signatureValide() + "\", \"modePaiement\": \"VIREMENT\"}";

    @Autowired private MockMvc mockMvc;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping handlerMapping;
    @Autowired private JwtUtils jwtUtils;
    @Value("${jwt.secret-key}") private String cleJwt;

    @Autowired private UserRepository userRepository;
    @Autowired private BienRepository bienRepository;
    @Autowired private ContratRepository contratRepository;
    @Autowired private QuittanceRepository quittanceRepository;
    @Autowired private EtatDesLieuxRepository etatDesLieuxRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private com.kupanga.api.immobilier.repository.DemandeLocationRepository demandeLocationRepository;

    // A et son locataire sont les victimes ; B et l'autre locataire sont les « intrus »
    private User proprietaireA;
    private User proprietaireB;
    private User locataireA;
    private User autreLocataire;
    private Bien bienA;
    private Bien bienB;
    private Bien autreBienA;
    private Contrat contratA;
    private Contrat contratAutreBienA;
    private Quittance quittanceA;
    private EtatDesLieux edlA;
    private Notification notificationA;

    @BeforeEach
    void setUp() {
        proprietaireA = utilisateur("proprio-a@secu.test", Role.ROLE_PROPRIETAIRE);
        proprietaireB = utilisateur("proprio-b@secu.test", Role.ROLE_PROPRIETAIRE);
        locataireA = utilisateur("locataire-a@secu.test", Role.ROLE_LOCATAIRE);
        autreLocataire = utilisateur("locataire-b@secu.test", Role.ROLE_LOCATAIRE);

        // Volontairement sans photo : un bien sans image doit rester consultable (régression findWithAllProperties)
        bienA = bien("Appartement A", proprietaireA, locataireA);
        autreBienA = bien("Studio A", proprietaireA, locataireA);
        bienB = bien("Maison B", proprietaireB, null);

        contratA = contrat(bienA);
        contratAutreBienA = contrat(autreBienA);

        quittanceA = quittanceRepository.save(Quittance.builder().pays(Pays.FR).devise(Devise.EUR).modeleVersion("fr-v1")
                .bien(bienA).proprietaire(proprietaireA).locataire(locataireA).contrat(contratA)
                .mois("JANVIER").annee(2026).loyerMensuel(new BigDecimal("800.0")).chargesMensuelles(new BigDecimal("50.0")).montantTotal(new BigDecimal("850.0"))
                .statut(StatutQuittance.EN_ATTENTE)
                .build());

        edlA = etatDesLieuxRepository.save(EtatDesLieux.builder().pays(Pays.FR).modeleVersion("fr-v1")
                .bien(bienA).proprietaire(proprietaireA).locataire(locataireA)
                .type(TypeEtat.ENTREE).dateRealisation(LocalDate.now())
                .statut(StatutEdl.EN_ATTENTE_SIGNATURE_PROPRIO)
                .build());

        notificationA = notificationRepository.save(Notification.builder()
                .destinataire(proprietaireA).type(NotificationType.CONTRAT_SIGNE)
                .titre("Contrat signé").message("Le contrat est signé")
                .build());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. 401 de la sécurité sans token sur toute route non publique
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Toute route REST non publique renvoie le 401 de la sécurité sans token (découverte automatique)")
    void routesProtegees_sansToken_401() throws Exception {
        List<String> routesProtegees = new ArrayList<>();
        List<String> echecs = new ArrayList<>();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entree : routesKupanga().entrySet()) {
            Set<RequestMethod> methodes = entree.getKey().getMethodsCondition().getMethods();
            for (String motif : entree.getKey().getPatternValues()) {
                if (methodes.isEmpty()) {
                    // @RequestMapping sans méthode : accepte tout, à déclarer explicitement
                    echecs.add("Route sans méthode HTTP explicite : " + motif);
                    continue;
                }
                for (RequestMethod methode : methodes) {
                    String route = methode.name() + " " + motif;
                    if (ROUTES_PUBLIQUES.contains(route)) continue;
                    routesProtegees.add(route);

                    MockHttpServletResponse reponse = appeler(methode, motif);
                    // 401 de la sécurité = corps vide (un 401 métier porterait un ApiErrorResponse)
                    if (reponse.getStatus() != 401 || !reponse.getContentAsString().isEmpty()) {
                        echecs.add(route + " → " + reponse.getStatus() + " " + reponse.getContentAsString());
                    }
                }
            }
        }

        // Garde-fou : la découverte a bien trouvé les routes (sinon le test ne prouverait rien)
        assertThat(routesProtegees).hasSizeGreaterThan(20).contains("GET /auth/me", "POST /contrats", "GET /notifications");
        assertThat(echecs).as("Routes protégées accessibles sans token").isEmpty();
    }

    @Test
    @DisplayName("Chaque route publique existe et n'est pas bloquée par la sécurité")
    void routesPubliques_existentEtNeSontPasBloquees() throws Exception {
        Set<String> routesExistantes = new java.util.HashSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entree : routesKupanga().entrySet()) {
            for (RequestMethod methode : entree.getKey().getMethodsCondition().getMethods()) {
                for (String motif : entree.getKey().getPatternValues()) {
                    String route = methode.name() + " " + motif;
                    if (!ROUTES_PUBLIQUES.contains(route)) continue;
                    routesExistantes.add(route);
                    MockHttpServletResponse reponse = appeler(methode, motif);
                    // Un éventuel 401 doit venir du métier (corps JSON), pas de la sécurité (corps vide)
                    assertThat(reponse.getStatus() == 401 && reponse.getContentAsString().isEmpty())
                            .as(route + " bloquée par la sécurité").isFalse();
                    assertThat(reponse.getStatus()).as(route).isNotEqualTo(403);
                }
            }
        }
        assertThat(routesExistantes).as("Routes publiques déclarées mais inexistantes").isEqualTo(ROUTES_PUBLIQUES);
    }

    @Test
    @DisplayName("Bien sans photo : consultable en public (200), sans e-mail du propriétaire ni locataire (P0-6)")
    void vuePubliqueBien_sansPhoto_sansDonneePersonnelle() throws Exception {
        assertThat(statut(get("/biens/" + bienA.getId()))).isEqualTo(200);
        mockMvc.perform(get("/biens/" + bienA.getId()))
                .andExpect(jsonPath("$.proprietaire.mail").doesNotExist())
                .andExpect(jsonPath("$.locataire").doesNotExist())
                .andExpect(jsonPath("$.contrats").doesNotExist())
                .andExpect(jsonPath("$.quittances").doesNotExist());
        // Token de signature inconnu : refus métier (corps JSON), pas le 401 vide de la sécurité
        mockMvc.perform(get("/contrats/signer/token-inconnu"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Lien de signature invalide"));
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. Vrai JWT (JwtFilter)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("JWT réel : valide → 200 ; mal signé, expiré ou illisible → 401")
    void jwtReel() throws Exception {
        String valide = jwtUtils.generateAccessToken(proprietaireA.getMail(), Role.ROLE_PROPRIETAIRE.name());
        String malSigne = Jwts.builder().setSubject(proprietaireA.getMail()).claim("role", "ROLE_PROPRIETAIRE")
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.secretKeyFor(SignatureAlgorithm.HS256)).compact();

        assertThat(statut(get("/users/biens/" + bienA.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + valide)))
                .isEqualTo(200);
        assertThat(statut(get("/users/biens/" + bienA.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + malSigne)))
                .isEqualTo(401);
        assertThat(statut(get("/users/biens/" + bienA.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer pas-un-jwt")))
                .isEqualTo(401);

        // Bien signé avec la vraie clé, mais expiré
        String expire = Jwts.builder().setSubject(proprietaireA.getMail()).claim("role", "ROLE_PROPRIETAIRE")
                .setIssuedAt(new Date(System.currentTimeMillis() - 120_000))
                .setExpiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(Keys.hmacShaKeyFor(Base64.getDecoder().decode(cleJwt)), SignatureAlgorithm.HS256).compact();
        assertThat(statut(get("/users/biens/" + bienA.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + expire)))
                .isEqualTo(401);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Ressources d'un autre utilisateur : statut exact, rien n'est modifié
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Propriétaire B sur les ressources du propriétaire A : 403 (404 pour la notification), rien n'est modifié")
    void autreProprietaire_ressourcesDeA_refuse() throws Exception {
        RequestPostProcessor b = connecte(proprietaireB);

        assertStatut(403, patch("/biens/" + bienA.getId()).with(b)
                .contentType(MediaType.APPLICATION_JSON).content("{\"typeBien\": \"STUDIO\", \"titre\": \"Piraté\"}"));
        assertStatut(403, post("/biens/" + bienA.getId() + "/demandes-location/" + autreLocataire.getId()).with(b));
        assertStatut(403, get("/biens/" + bienA.getId() + "/demandes-location").with(b));
        assertStatut(403, get("/users/biens/" + bienA.getId()).with(b));
        assertStatut(403, post("/users/" + bienA.getId() + "/recherche-locataire").with(b)
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
        assertStatut(403, post("/contrats/" + contratA.getId() + "/signer-proprio").with(b)
                .contentType(MediaType.APPLICATION_JSON).content(SIGNATURE));
        assertStatut(403, post("/etats-des-lieux/" + edlA.getId() + "/signer-proprietaire").with(b)
                .contentType(MediaType.APPLICATION_JSON).content(SIGNATURE));
        assertStatut(403, post("/quittances/" + quittanceA.getId() + "/marquer-payee").with(b)
                .contentType(MediaType.APPLICATION_JSON).content(PAIEMENT));
        assertStatut(403, get("/quittances/bien/" + bienA.getId()).with(b));
        assertStatut(403, get("/quittances/" + quittanceA.getId()).with(b));
        // C8-bis : reçu de paiement sur la quittance de A
        assertStatut(403, multipart("/quittances/" + quittanceA.getId() + "/recu")
                .file(new org.springframework.mock.web.MockMultipartFile("recu", "r.jpg", "image/jpeg",
                        com.kupanga.api.stockage.image.ImagesDeTest.jpeg(40, 30)))
                .with(b));
        // C7-C16 : liens WhatsApp des documents de A (propriété contrôlée avant le pays)
        assertStatut(403, get("/contrats/" + contratA.getId() + "/lien-whatsapp").with(b));
        assertStatut(403, get("/etats-des-lieux/" + edlA.getId() + "/lien-whatsapp").with(b));
        assertStatut(403, get("/quittances/" + quittanceA.getId() + "/lien-whatsapp").with(b));
        // Notification d'autrui : 404, le service ne révèle pas qu'elle existe
        assertStatut(404, patch("/notifications/" + notificationA.getId() + "/lire").with(b));

        // Rien n'a bougé côté A
        Bien bienApres = bienRepository.findById(bienA.getId()).orElseThrow();
        assertThat(bienApres.getTitre()).isEqualTo("Appartement A");
        assertThat(bienApres.getLocataire().getId()).isEqualTo(locataireA.getId());
        assertThat(contratRepository.findById(contratA.getId())).get()
                .extracting(Contrat::getStatut).isEqualTo(StatutContrat.EN_ATTENTE_SIGNATURE_PROPRIO);
        assertThat(etatDesLieuxRepository.findById(edlA.getId())).get()
                .extracting(EtatDesLieux::getStatut).isEqualTo(StatutEdl.EN_ATTENTE_SIGNATURE_PROPRIO);
        assertThat(quittanceRepository.findById(quittanceA.getId())).get()
                .extracting(Quittance::getStatut).isEqualTo(StatutQuittance.EN_ATTENTE);
        assertThat(notificationRepository.findById(notificationA.getId())).get()
                .extracting(Notification::isLue).isEqualTo(false);
    }

    @Test
    @DisplayName("Propriétaire B : création de contrat, EDL ou quittance sur le bien de A → 403, aucune création (P0-5)")
    void autreProprietaire_creationSurBienDeA_refuse() throws Exception {
        RequestPostProcessor b = connecte(proprietaireB);
        long contrats = contratRepository.count();
        long edls = etatDesLieuxRepository.count();
        long quittances = quittanceRepository.count();

        assertStatut(403, post("/contrats").with(b).contentType(MediaType.APPLICATION_JSON).content(contratJson(bienA)));
        assertStatut(403, post("/etats-des-lieux").with(b).contentType(MediaType.APPLICATION_JSON).content(edlJson(bienA)));
        assertStatut(403, post("/quittances").with(b).contentType(MediaType.APPLICATION_JSON)
                .content(quittanceJson(bienA, contratA.getId())));

        assertThat(contratRepository.count()).isEqualTo(contrats);
        assertThat(etatDesLieuxRepository.count()).isEqualTo(edls);
        assertThat(quittanceRepository.count()).isEqualTo(quittances);
    }

    @Test
    @DisplayName("Propriétaire A : quittance rattachée au contrat d'un autre bien → 400, aucune création (P0-5)")
    void quittanceAvecContratDunAutreBien_refusee() throws Exception {
        long quittances = quittanceRepository.count();

        assertStatut(400, post("/quittances").with(connecte(proprietaireA)).contentType(MediaType.APPLICATION_JSON)
                .content(quittanceJson(bienA, contratAutreBienA.getId())));

        assertThat(quittanceRepository.count()).isEqualTo(quittances);
    }

    @Test
    @DisplayName("Propriétaire B : demande de location à un compte sans conversation sur SON bien → 404, rien d'envoyé")
    void demandeLocation_nonCandidat_refusee() throws Exception {
        RequestPostProcessor b = connecte(proprietaireB);
        long demandes = demandeLocationRepository.count();

        assertStatut(404, post("/biens/" + bienB.getId() + "/demandes-location/" + locataireA.getId()).with(b));
        // Conversation avec B sur un AUTRE bien que celui visé : ne rend pas candidat (filtre bienId)
        Bien autreBienB = bien("Garage B", proprietaireB, null);
        conversationRepository.save(Conversation.builder()
                .bien(autreBienB).emailExpediteur(locataireA.getMail()).emailDestinataire(proprietaireB.getMail())
                .build());
        assertStatut(404, post("/biens/" + bienB.getId() + "/demandes-location/" + locataireA.getId()).with(b));
        // Id inconnu : même réponse (pas d'énumération des comptes)
        assertStatut(404, post("/biens/" + bienB.getId() + "/demandes-location/999999").with(b));

        assertThat(demandeLocationRepository.count()).isEqualTo(demandes);
        assertThat(bienRepository.findById(bienB.getId()).orElseThrow().getLocataire()).isNull();
    }

    @Test
    @DisplayName("Demande de location : le bien n'est réservé qu'à l'acceptation, par le seul destinataire")
    void demandeLocation_assigneeSeulementALAcceptation() throws Exception {
        conversationRepository.save(Conversation.builder()
                .bien(bienB).emailExpediteur(autreLocataire.getMail()).emailDestinataire(proprietaireB.getMail())
                .build());

        String reponse = mockMvc.perform(post("/biens/" + bienB.getId() + "/demandes-location/" + autreLocataire.getId())
                        .with(connecte(proprietaireB)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.statut").value("EN_ATTENTE"))
                .andReturn().getResponse().getContentAsString();
        long id = com.jayway.jsonpath.JsonPath.parse(reponse).read("$.id", Long.class);
        // Rien n'est assigné tant que le locataire n'a pas répondu
        assertThat(bienRepository.findById(bienB.getId()).orElseThrow().getLocataire()).isNull();
        // Une seule demande en attente par bien
        assertStatut(409, post("/biens/" + bienB.getId() + "/demandes-location/" + autreLocataire.getId())
                .with(connecte(proprietaireB)));
        // Un autre locataire ne voit pas la demande et ne peut pas y répondre
        assertStatut(404, post("/demandes-location/" + id + "/accepter").with(connecte(locataireA)));
        mockMvc.perform(get("/demandes-location/recues").with(connecte(locataireA)))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        // Le propriétaire ne peut pas accepter à la place du destinataire (même 404 qu'un id inconnu)
        assertStatut(404, post("/demandes-location/" + id + "/accepter").with(connecte(proprietaireB)));

        mockMvc.perform(get("/demandes-location/recues").with(connecte(autreLocataire)))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].nomProprietaire").exists());
        assertStatut(200, post("/demandes-location/" + id + "/accepter").with(connecte(autreLocataire)));

        // Décision du 2026-11-05 : réservé, locataire seulement à la signature du bail
        assertThat(bienRepository.findById(bienB.getId()).orElseThrow().getLocataire()).isNull();
        // Déjà acceptée : ni nouvelle réponse, ni retrait
        assertStatut(409, post("/demandes-location/" + id + "/refuser").with(connecte(autreLocataire)));
        assertStatut(409, delete("/demandes-location/" + id).with(connecte(proprietaireB)));
        // Bien désormais réservé : plus de demande possible
        assertStatut(409, post("/biens/" + bienB.getId() + "/demandes-location/" + autreLocataire.getId())
                .with(connecte(proprietaireB)));
    }

    @Test
    @DisplayName("Recherches de B et de l'autre locataire filtrées sur le bien de A : aucun résultat")
    void recherches_filtreesSurUtilisateur() throws Exception {
        for (User intrus : List.of(proprietaireB, autreLocataire)) {
            for (String route : List.of("/contrats/search", "/quittances/search", "/etats-des-lieux/search")) {
                mockMvc.perform(post(route).with(connecte(intrus)).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"bienId\": " + bienA.getId() + "}"))
                        .andExpect(jsonPath("$.totalElements").value(0));
            }
        }
    }

    @Test
    @DisplayName("Autre locataire sur le bien de A : dashboard, bien privé et quittance → 403")
    void autreLocataire_ressourcesDeA_refuse() throws Exception {
        RequestPostProcessor intrus = connecte(autreLocataire);

        assertStatut(403, get("/locataire/dashboard/" + bienA.getId()).with(intrus));
        assertStatut(403, get("/users/biens/" + bienA.getId()).with(intrus));
        assertStatut(403, get("/quittances/" + quittanceA.getId()).with(intrus));
    }

    @Test
    @DisplayName("Mes quittances : chaque locataire ne voit que les siennes, même sur le même bien (B1)")
    void mesQuittances_parLocataire() throws Exception {
        mockMvc.perform(get("/quittances/mes-quittances").with(connecte(autreLocataire)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Ancien / nouveau locataire du même bien : chacun sa quittance
        Quittance quittanceAutreLocataire = quittanceRepository.save(Quittance.builder().pays(Pays.FR).devise(Devise.EUR).modeleVersion("fr-v1")
                .bien(bienA).proprietaire(proprietaireA).locataire(autreLocataire).contrat(contratA)
                .mois("FEVRIER").annee(2026).loyerMensuel(new BigDecimal("800.0")).chargesMensuelles(new BigDecimal("50.0")).montantTotal(new BigDecimal("850.0"))
                .statut(StatutQuittance.EN_ATTENTE)
                .build());

        mockMvc.perform(get("/quittances/mes-quittances").with(connecte(locataireA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(quittanceA.getId()))
                .andExpect(jsonPath("$[0].emailLocataire").value(locataireA.getMail()));

        mockMvc.perform(get("/quittances/mes-quittances").with(connecte(autreLocataire)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(quittanceAutreLocataire.getId()));
    }

    @Test
    @DisplayName("Lot 3 : plus de rôle, la relation au bien décide (propriétaire ↔ locataire du MÊME bien → 403)")
    void relationsCroisees_refusees() throws Exception {
        RequestPostProcessor a = connecte(proprietaireA);
        RequestPostProcessor locataire = connecte(locataireA);

        // A n'est pas locataire de son propre bien
        assertStatut(403, get("/locataire/dashboard/" + bienA.getId()).with(a));
        // Un propriétaire peut aussi être locataire ailleurs : ses quittances de locataire (aucune ici)
        mockMvc.perform(get("/quittances/mes-quittances").with(a))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        // C7-C16 : réservé au propriétaire
        assertStatut(403, get("/quittances/" + quittanceA.getId() + "/lien-whatsapp").with(locataire));
        assertStatut(403, post("/quittances/" + quittanceA.getId() + "/marquer-payee").with(locataire)
                .contentType(MediaType.APPLICATION_JSON).content(PAIEMENT));
        assertStatut(403, post("/contrats/" + contratA.getId() + "/signer-proprio").with(locataire)
                .contentType(MediaType.APPLICATION_JSON).content(SIGNATURE));
        assertStatut(403, patch("/biens/" + bienA.getId()).with(locataire)
                .contentType(MediaType.APPLICATION_JSON).content("{\"typeBien\": \"STUDIO\", \"titre\": \"Piraté\"}"));
    }

    @Test
    @DisplayName("Lot 3 : le locataire de A sur les actions de propriétaire de SON logement → 403, rien n'est créé")
    void locataire_actionsDeProprietaireSurSonLogement_refusees() throws Exception {
        RequestPostProcessor locataire = connecte(locataireA);
        long contrats = contratRepository.count();
        long edls = etatDesLieuxRepository.count();
        long quittances = quittanceRepository.count();
        long demandes = demandeLocationRepository.count();

        assertStatut(403, post("/contrats").with(locataire).contentType(MediaType.APPLICATION_JSON).content(contratJson(bienA)));
        assertStatut(403, post("/etats-des-lieux").with(locataire).contentType(MediaType.APPLICATION_JSON).content(edlJson(bienA)));
        assertStatut(403, post("/quittances").with(locataire).contentType(MediaType.APPLICATION_JSON)
                .content(quittanceJson(bienA, contratA.getId())));
        assertStatut(403, post("/biens/" + bienA.getId() + "/demandes-location/" + autreLocataire.getId()).with(locataire));
        assertStatut(403, get("/biens/" + bienA.getId() + "/demandes-location").with(locataire));
        assertStatut(403, get("/biens/" + bienA.getId() + "/location").with(locataire));
        assertStatut(403, post("/users/" + bienA.getId() + "/recherche-locataire").with(locataire)
                .contentType(MediaType.APPLICATION_JSON).content("{}"));
        assertStatut(403, get("/quittances/bien/" + bienA.getId()).with(locataire));
        assertStatut(403, multipart("/quittances/" + quittanceA.getId() + "/recu")
                .file(new org.springframework.mock.web.MockMultipartFile("recu", "r.jpg", "image/jpeg",
                        com.kupanga.api.stockage.image.ImagesDeTest.jpeg(40, 30)))
                .with(locataire));
        assertStatut(403, get("/contrats/" + contratA.getId() + "/lien-whatsapp").with(locataire));
        assertStatut(403, get("/etats-des-lieux/" + edlA.getId() + "/lien-whatsapp").with(locataire));
        assertStatut(403, post("/etats-des-lieux/" + edlA.getId() + "/signer-proprietaire").with(locataire)
                .contentType(MediaType.APPLICATION_JSON).content(SIGNATURE));

        assertThat(contratRepository.count()).isEqualTo(contrats);
        assertThat(etatDesLieuxRepository.count()).isEqualTo(edls);
        assertThat(quittanceRepository.count()).isEqualTo(quittances);
        assertThat(demandeLocationRepository.count()).isEqualTo(demandes);
    }

    @Test
    @DisplayName("Lot 3 : un compte propriétaire de A ET locataire de B voit ses documents des deux côtés, rien d'autre")
    void proprietaireEtLocataire_recherches() throws Exception {
        // Le propriétaire B loue aussi le bien d'un autre (ici : un bien de A)
        Bien loueParB = bien("Studio loué par B", proprietaireA, proprietaireB);
        Contrat bailDeB = contrat(loueParB);
        // B possède aussi un bien loué à l'autre locataire
        Bien bienDeB = bien("T3 de B", proprietaireB, autreLocataire);
        Contrat bailDuBienDeB = contrat(bienDeB);

        String reponse = mockMvc.perform(post("/contrats/search").with(connecte(proprietaireB))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Integer> ids = com.jayway.jsonpath.JsonPath.parse(reponse).read("$.contenu[*].id");
        assertThat(ids).extracting(Integer::longValue)
                .containsExactlyInAnyOrder(bailDeB.getId(), bailDuBienDeB.getId());
        // Tableau de bord du logement qu'il loue, mais pas de celui qu'il possède
        assertStatut(200, get("/locataire/dashboard/" + loueParB.getId()).with(connecte(proprietaireB)));
        assertStatut(403, get("/locataire/dashboard/" + bienDeB.getId()).with(connecte(proprietaireB)));
        // Bien inconnu : même 403 (pas d'énumération)
        assertStatut(403, get("/locataire/dashboard/999999").with(connecte(proprietaireB)));
    }

    @Autowired private com.kupanga.api.backoffice.service.UserAdminService userAdminService;

    @Test
    @DisplayName("Lot 3 : statistiques du back-office d'après les biens (un compte peut être propriétaire ET locataire)")
    void statistiques_parRelation() {
        long proprietaires = userAdminService.countProprietaires();
        long locataires = userAdminService.countLocataires();
        long sansRien = userAdminService.countSansBienNiLogement();

        User nouveau = utilisateur("nouveau@secu.test", Role.ROLE_LOCATAIRE);
        assertThat(userAdminService.countSansBienNiLogement()).isEqualTo(sansRien + 1);

        // Inscrit « locataire », il publie un bien loué par le locataire de A (déjà compté comme locataire)
        bien("Bien du nouveau", nouveau, locataireA);
        assertThat(userAdminService.countProprietaires()).isEqualTo(proprietaires + 1);
        assertThat(userAdminService.countLocataires()).isEqualTo(locataires);
        assertThat(userAdminService.countSansBienNiLogement()).isEqualTo(sansRien);
    }

    @Test
    @DisplayName("Témoin : le propriétaire A et son locataire accèdent à leurs ressources (bien sans photo compris)")
    void proprietaireEtLocataireLegitimes_accedent() throws Exception {
        RequestPostProcessor a = connecte(proprietaireA);

        assertStatut(200, get("/users/biens/" + bienA.getId()).with(a));
        assertStatut(200, get("/quittances/" + quittanceA.getId()).with(a));
        assertStatut(200, get("/quittances/bien/" + bienA.getId()).with(a));
        assertStatut(200, patch("/biens/" + bienA.getId()).with(a)
                .contentType(MediaType.APPLICATION_JSON).content("{\"typeBien\": \"APPARTEMENT\", \"titre\": \"Appartement A rénové\"}"));
        assertStatut(200, get("/quittances/" + quittanceA.getId()).with(connecte(locataireA)));
        assertStatut(200, get("/users/biens/" + bienA.getId()).with(connecte(locataireA)));
        assertStatut(200, get("/locataire/dashboard/" + bienA.getId()).with(connecte(locataireA)));
    }

    // ─────────────────────────────────────────────────────────────────────────

    private Map<RequestMappingInfo, HandlerMethod> routesKupanga() {
        Map<RequestMappingInfo, HandlerMethod> routes = new java.util.HashMap<>();
        handlerMapping.getHandlerMethods().forEach((info, handler) -> {
            Class<?> controleur = handler.getBeanType();
            if (controleur.getPackageName().startsWith("com.kupanga.api")
                    && controleur.isAnnotationPresent(RestController.class)) {
                routes.put(info, handler);
            }
        });
        return routes;
    }

    private MockHttpServletResponse appeler(RequestMethod methode, String motif) throws Exception {
        String url = motif.replaceAll("\\{[^}]+}", "1");
        return mockMvc.perform(request(HttpMethod.valueOf(methode.name()), url)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse();
    }

    private User utilisateur(String mail, Role role) {
        return userRepository.save(User.builder()
                .firstName("Test").lastName("Secu").mail(mail).password("{noop}inutilise")
                .role(role).hasCompleteProfil(true)
                .build());
    }

    private Bien bien(String titre, User proprietaire, User locataire) {
        return bienRepository.save(Bien.builder()
                .titre(titre).adresse("1 rue Test").ville("Paris").codePostal("75001").pays(Pays.FR).devise(Devise.EUR)
                .typeBien(TypeBien.APPARTEMENT).loyerMensuel(new BigDecimal("800.0")).chargesMensuelles(new BigDecimal("50.0"))
                .proprietaire(proprietaire).locataire(locataire)
                .build());
    }

    private Contrat contrat(Bien bien) {
        return contratRepository.save(Contrat.builder().pays(Pays.FR).devise(Devise.EUR).modeleVersion("fr-v1")
                .bien(bien).proprietaire(bien.getProprietaire()).locataire(bien.getLocataire())
                .dateDebut(LocalDate.now()).dateFin(LocalDate.now().plusYears(1)).dureeBailMois(12)
                .loyerMensuel(new BigDecimal("800.0")).chargesMensuelles(new BigDecimal("50.0")).depotGarantie(new BigDecimal("800.0")).adresseBien("1 rue Test")
                .statut(StatutContrat.EN_ATTENTE_SIGNATURE_PROPRIO)
                .build());
    }

    private String contratJson(Bien bien) {
        return """
                {"bienId": %d, "emailLocataire": "%s", "dateDebut": "%s", "dateFin": "%s",
                 "dureeBailMois": 12, "loyerMensuel": 800.0, "chargesMensuelles": 50.0, "depotGarantie": 800.0}
                """.formatted(bien.getId(), locataireA.getMail(), LocalDate.now().plusDays(1), LocalDate.now().plusYears(1));
    }

    private String edlJson(Bien bien) {
        return """
                {"bienId": %d, "emailLocataire": "%s", "type": "ENTREE", "dateRealisation": "%s"}
                """.formatted(bien.getId(), locataireA.getMail(), LocalDate.now());
    }

    private String quittanceJson(Bien bien, Long contratId) {
        return """
                {"bienId": %d, "emailLocataire": "%s", "contratId": %d, "mois": "FEVRIER", "annee": 2026,
                 "loyerMensuel": 800.0, "chargesMensuelles": 50.0, "dateEcheance": "%s"}
                """.formatted(bien.getId(), locataireA.getMail(), contratId, LocalDate.now().plusDays(5));
    }

    private RequestPostProcessor connecte(User user) {
        return SecurityMockMvcRequestPostProcessors.user(user.getMail())
                .authorities(new SimpleGrantedAuthority(user.getRole().name()));
    }

    private int statut(MockHttpServletRequestBuilder requete) throws Exception {
        return mockMvc.perform(requete).andReturn().getResponse().getStatus();
    }

    private void assertStatut(int attendu, MockHttpServletRequestBuilder requete) throws Exception {
        var resultat = mockMvc.perform(requete).andReturn();
        assertThat(resultat.getResponse().getStatus())
                .as(resultat.getRequest().getMethod() + " " + resultat.getRequest().getRequestURI()
                        + " → " + resultat.getResponse().getContentAsString())
                .isEqualTo(attendu);
    }
}
