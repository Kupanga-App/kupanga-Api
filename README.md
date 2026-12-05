# Kupanga API

![Java 21](https://img.shields.io/badge/Java_21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot 3.2](https://img.shields.io/badge/Spring_Boot_3.2-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring_Security-6DB33F?style=for-the-badge&logo=spring-security&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL_+_PostGIS-316192?style=for-the-badge&logo=postgresql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?style=for-the-badge&logo=flyway&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=for-the-badge&logo=redis&logoColor=white)
![S3](https://img.shields.io/badge/Stockage-S3_(RustFS)-C72E49?style=for-the-badge)
![SMTP](https://img.shields.io/badge/E--mails-SMTP-0B7285?style=for-the-badge)
![WebSocket](https://img.shields.io/badge/WebSocket_STOMP-010101?style=for-the-badge&logo=websocket&logoColor=white)
![Thymeleaf](https://img.shields.io/badge/Thymeleaf-005F0F?style=for-the-badge&logo=thymeleaf&logoColor=white)
![JUnit5](https://img.shields.io/badge/JUnit5-25A162?style=for-the-badge&logo=junit5&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-2088FF?style=for-the-badge&logo=github-actions&logoColor=white)
![Sentry](https://img.shields.io/badge/Sentry-362D59?style=for-the-badge&logo=sentry&logoColor=white)

**Kupanga** est une plateforme de gestion locative entre propriétaires et locataires, pensée pour la **France** et le
**Congo (RDC, Kinshasa)** : publication et recherche de biens, bail signé en ligne, états des lieux, quittances PDF,
suivi des loyers reçus, messagerie temps réel, notifications et back-office d'administration.

Ce dépôt contient l'**API** (Spring Boot). Le front Angular est dans
[`kupanga-front`](https://github.com/Kupanga-App/kupanga-front).

> **Démarrer en local : [GUIDE-DEMARRAGE.md](GUIDE-DEMARRAGE.md)** (de zéro, environ 30 minutes).

---

## Sommaire

1. [Fonctionnalités](#fonctionnalités)
2. [Démarrage rapide](#démarrage-rapide)
3. [Architecture](#architecture)
4. [Configuration](#configuration)
5. [Sécurité](#sécurité)
6. [Back-office](#back-office)
7. [Tests et CI](#tests-et-ci)
8. [Mise en production](#mise-en-production)
9. [Documentation du projet](#documentation-du-projet)

---

## Fonctionnalités

| Domaine | Ce que fait l'API |
|---|---|
| **Comptes** | Inscription avec **confirmation de l'adresse e-mail** (lien 24 h), connexion e-mail / mot de passe ou **Google**, refresh token en cookie HttpOnly, mot de passe oublié, téléphone de contact facultatif (format international), suppression ou anonymisation d'un compte |
| **Biens** | Création, modification et archivage (jamais supprimés), photos réduites (1600 px + vignette 400 px, sans données EXIF/GPS), repère sur la carte ou position calculée (adresse → quartier → commune → ville), points d'intérêt à proximité (écoles, pharmacies…), recherche publique multi-critères, position publique arrondie à ~100 m |
| **Plusieurs pays** | Un **profil par pays** (FR, CD) : devises (EUR ; USD et CDF), champs d'adresse (code postal, ou commune / quartier / avenue / parcelle), champs obligatoires et masqués, types de bien et équipements, modes de paiement, compteurs d'EDL, canaux de notification. Le pays, la devise et la version du modèle sont **figés sur chaque bail, EDL et quittance** |
| **Documents** | Bail, état des lieux et quittance en PDF, un modèle par pays et par version (modèle RDC provisoire, à faire valider par un juriste), signature en ligne du propriétaire puis du locataire, liens de signature valables 72 h |
| **Loyers** | Le propriétaire déclare le loyer reçu hors application (espèces, Mobile Money, virement…) avec la photo du reçu ; **aucun paiement ne transite par l'application** |
| **Messagerie** | Conversations propriétaire ↔ candidat / locataire en temps réel (WebSocket STOMP), règles d'ouverture d'une conversation, accusés d'envoi, rattrapage après reconnexion |
| **Notifications** | Notifications en base et en temps réel ; liens **WhatsApp** préremplis (`wa.me`) pour les invitations à signer et les rappels de loyer, envoyés par le propriétaire depuis son téléphone |
| **E-mails** | Par **n'importe quel serveur SMTP** ; **aucun e-mail perdu** : file d'envoi en base, écrite avec l'action qui le demande, nouveaux essais pendant ~46 h, alerte en cas d'échec d'un e-mail important |
| **Fichiers** | Stockage **compatible S3** (RustFS en dev et en CI ; tout serveur S3 par configuration) : photos des biens publiques ; documents, reçus et photos de profil privés, lus par URL signée à durée limitée |
| **Back-office** | Interface d'administration web : statistiques, utilisateurs, biens, documents d'un bien, suivi des e-mails |

---

## Démarrage rapide

Prérequis : Git, Docker, JDK 21. Le pas à pas est dans le [guide de démarrage](GUIDE-DEMARRAGE.md).

```bash
git clone https://github.com/Kupanga-App/kupanga-Api.git && cd kupanga-Api
cp .env.dev.exemple .env.dev        # puis changer JWT_SECRET_KEY et ADMIN_PASSWORD
docker compose -f docker-compose-dev.yml up -d --build
```

| Service | Adresse |
|---|---|
| API | http://localhost:8089 |
| Swagger | http://localhost:8089/swagger-ui.html |
| Back-office | http://localhost:8089/backoffice/login |
| Mailpit (e-mails capturés) | http://localhost:8025 |
| Console RustFS (fichiers) | http://localhost:9001 — `kupanga-dev` / `kupanga-dev-secret` |
| PostgreSQL + PostGIS | `localhost:5433` / `kupanga_dev` |
| Redis / RedisInsight | `localhost:6379` / http://localhost:5540 |

---

## Architecture

### Stack

| Couche | Choix |
|---|---|
| Langage, framework | Java 21, Spring Boot 3.2 (Web, Security, Data JPA, Validation, WebSocket, Mail, Cache, Actuator) |
| Base de données | PostgreSQL 15 + PostGIS ; schéma géré par **Flyway** (migrations `V1` à `V52`), vérifié par Hibernate (`validate`) |
| Cache et limites de tentatives | Redis (Bucket4j) ; l'application continue de fonctionner si Redis tombe |
| Fichiers | SDK AWS v2 (S3 générique) — RustFS en dev et en CI |
| E-mails | SMTP générique (`spring.mail.*`) et file d'envoi persistante `emails_sortants` |
| Documents PDF | Thymeleaf + Flying Saucer, modèles `templates/documents/<pays>/<version>/` |
| Temps réel | STOMP sur WebSocket / SockJS (broker en mémoire, battements 5 s / 10 s) |
| Mapping, code | MapStruct, Lombok |
| Observabilité | Sentry (sans données personnelles), Actuator (`/actuator/health`) |
| Documentation de l'API | springdoc OpenAPI (Swagger), désactivé en production |

### Modules (`com.kupanga.api.*`)

| Package | Rôle |
|---|---|
| `authentification` | Inscription, connexion, Google, JWT, refresh token, confirmation d'adresse, limites de tentatives |
| `user` | Comptes, profils, téléphone, recherche de candidats |
| `immobilier` | Biens, photos, localisation, points d'intérêt, contrats, états des lieux, quittances, PDF |
| `juridiction` | Pays, profils de juridiction (`application.yml` → `kupanga.juridictions`), règles par pays, devises, plafonds |
| `chat` | Conversations, messages, WebSocket STOMP |
| `notification` | Notifications en base et temps réel, liens WhatsApp |
| `email` | Préparation des e-mails, envoi SMTP (`envoi`), file d'envoi persistante (`file`) |
| `stockage` | Stockage S3, préparation des buckets, traitement des images (réduction, nettoyage EXIF) |
| `backoffice` | Administration (Thymeleaf) et sa chaîne de sécurité |
| `config`, `exception`, `pagination` | Configuration transverse, erreurs JSON homogènes, pagination |

### Vue d'ensemble

```mermaid
graph LR
    classDef client fill:#e3f2fd,stroke:#1565c0,color:black;
    classDef app fill:#e8f5e9,stroke:#2e7d32,color:black;
    classDef data fill:#fff3e0,stroke:#e65100,color:black;
    classDef ext fill:#fce4ec,stroke:#880e4f,color:black;

    Front["Front Angular (PWA)"]:::client
    Admin["Navigateur admin"]:::client

    subgraph API["API Spring Boot"]
        Rest["API REST (JWT)"]:::app
        Ws["WebSocket STOMP"]:::app
        BO["Back-office Thymeleaf (session)"]:::app
        File["File d'e-mails + envoyeur"]:::app
    end

    PG[("PostgreSQL + PostGIS")]:::data
    Redis[("Redis")]:::data
    S3[("Stockage S3 (RustFS)")]:::data
    SMTP["Serveur SMTP"]:::ext
    Google["Google (connexion)"]:::ext
    OSM["Nominatim / Overpass (OSM)"]:::ext
    Sentry["Sentry"]:::ext

    Front --> Rest
    Front <--> Ws
    Front -->|photos, PDF signés| S3
    Admin --> BO
    Rest --> PG
    Rest --> Redis
    Rest --> S3
    Rest --> Google
    Rest --> OSM
    Rest -->|même transaction| File
    File --> PG
    File --> SMTP
    BO --> PG
    API --> Sentry
```

**Envoi d'un e-mail** : l'action (inscription, signature, quittance…) écrit l'e-mail dans `emails_sortants` **dans
la même transaction** ; rien ne part si elle est annulée. Après le commit, l'envoyeur l'expédie en quelques
secondes ; une tâche planifiée reprend toutes les 30 s ce qui n'est pas parti (panne SMTP, redémarrage). Essais à
1 min, 5 min, 15 min, 1 h, 3 h, 6 h, 12 h puis 24 h ; un e-mail dont le lien a expiré entre-temps n'est pas envoyé ;
le contenu (qui contient des liens à jeton) est effacé dès l'envoi.

---

## Configuration

Tout se règle par variables d'environnement. Profils : `dev` (défaut en local, lit `.env.dev`), `test`, `prod`
(défaut de l'image Docker).

### Développement

Voir [`.env.dev.exemple`](.env.dev.exemple) : seules `JWT_SECRET_KEY` et `ADMIN_PASSWORD` sont à choisir. Le
stockage (RustFS) et les e-mails (Mailpit) sont configurés par `docker-compose-dev.yml`.

### Production

| Variable | Obligatoire | Rôle |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | non (`prod` par défaut dans l'image) | profil |
| `PORT` | non | port HTTP (10000 dans l'image) |
| `DB_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | oui | base PostgreSQL + PostGIS |
| `REDIS_URL` | oui | Redis (`redis://…` ou `rediss://…`) |
| `JWT_SECRET_KEY` | oui | clé de signature des JWT (base64, ≥ 32 octets) |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | oui | compte du back-office |
| `GOOGLE_CLIENT_ID` | non | connexion Google |
| `FRONTEND_URL`, `CORS_ALLOWED_ORIGINS` | non (domaine actuel par défaut) | adresse du front (liens des e-mails), origines autorisées |
| `STOCKAGE_ENDPOINT` | oui | URL du serveur S3 vue par l'API |
| `STOCKAGE_URL_PUBLIQUE` | oui | URL du serveur S3 vue par le navigateur (photos, URL signées) |
| `STOCKAGE_ACCESS_KEY`, `STOCKAGE_SECRET_KEY` | oui | compte de **service** limité aux buckets de Kupanga |
| `STOCKAGE_REGION`, `STOCKAGE_PATH_STYLE`, `STOCKAGE_GERER_POLITIQUES` | non (`us-east-1`, `true`, `true`) | région, style d'URL, droits des buckets posés par l'API (`false` pour un serveur sans politiques de bucket) |
| `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD` | oui | serveur SMTP (Brevo : `smtp-relay.brevo.com` et la clé SMTP du compte) |
| `SMTP_PORT`, `SMTP_STARTTLS`, `SMTP_SSL`, `SMTP_AUTH` | non (`587`, `true`, `false`, `true`) | connexion SMTP ; **chiffrement obligatoire en prod** (STARTTLS ou SSL, sinon refus de démarrer) |
| `EMAIL_EXPEDITEUR` | oui | adresse d'envoi, sur un domaine authentifié (SPF, DKIM, DMARC) |
| `EMAIL_NOM_EXPEDITEUR`, `EMAIL_REPONDRE_A` | non (`Kupanga`, vide) | nom affiché, adresse de réponse |
| `EMAIL_ENVOI_INTERVALLE` | non (`PT30S`) | reprise de la file d'e-mails (format ISO-8601 : `PT30S`, `PT5M` ; « 30s » empêche le démarrage) |
| `SENTRY_DSN` | oui | suivi des erreurs |

**Buckets** créés au démarrage : `bucket-photo-immobilier` (public) ; `bucket-photo-profil`, `contrat-de-bail`,
`bucket-etats-des-lieux`, `bucket-des-quittances`, `bucket-recus-paiement` (privés). Droits du compte de service :
`s3:ListBucket` et `s3:GetBucketLocation` sur les buckets ; `s3:GetObject`, `s3:PutObject`, `s3:DeleteObject` sur
leurs objets ; `s3:GetBucketPolicy`, `s3:PutBucketPolicy`, `s3:DeleteBucketPolicy` si `STOCKAGE_GERER_POLITIQUES=true` ;
`s3:CreateBucket` pour le premier démarrage. Si un bucket privé se révèle lisible sans authentification, l'API le
signale (log ERROR) et refuse d'y écrire.

---

## Sécurité

- **Deux chaînes Spring Security** : `/backoffice/**` (session + formulaire, CSRF, compte admin unique défini par
  variables d'environnement) et le reste de l'API (**JWT sans état**, fermée par défaut, rôles propriétaire /
  locataire, 401 sans jeton, 403 sur la ressource d'autrui).
- Comptes : adresse confirmée avant la première connexion, adresse Google exigée confirmée, inscription et mot de
  passe oublié sans révéler l'existence d'un compte, e-mails insensibles à la casse.
- **Limites de tentatives** (Bucket4j sur Redis) : connexion, inscription, mot de passe oublié, renvoi du lien,
  Google, login du back-office, ouverture de conversations.
- Données personnelles : aucune adresse e-mail ni donnée du locataire dans les vues publiques ; documents, reçus
  et photos de profil en buckets privés (URL signées : 5 min pour les documents, 24 h pour les avatars) ; ni contenu
  de message, ni adresse, ni jeton dans les logs ; Sentry sans données personnelles.
- Fichiers envoyés reconnus à leur contenu (et non à leur nom), photos réencodées sans métadonnées, bornes contre
  les images piégées ; tailles limitées (10 Mo par fichier, 50 Mo par requête).
- WebSocket : JWT exigé à la connexion, abonnements limités à ses propres files, destinations contrôlées.
- CORS et origines WebSocket restreintes ; Swagger désactivé en production ; SMTP chiffré exigé en production.

Le détail des contrôles est dans [`AUDIT-PRODUCTION.md`](AUDIT-PRODUCTION.md), l'historique dans `.claude/CLAUDE.md`.

---

## Back-office

Interface web **côté serveur** (Thymeleaf + Bootstrap 5) servie par l'API sous `/backoffice`, avec sa propre
authentification (session, compte admin unique `ADMIN_EMAIL` / `ADMIN_PASSWORD`, limite de tentatives).

| Route | Contenu |
|---|---|
| `/backoffice/login` | Connexion |
| `/backoffice/dashboard` | Utilisateurs, propriétaires, locataires, biens, villes, contrats, EDL, quittances, **e-mails en échec** |
| `/backoffice/analytics` | Statistiques détaillées |
| `/backoffice/users` | Recherche des comptes ; suppression (ou anonymisation si le compte a des biens ou des documents) |
| `/backoffice/biens` | Recherche des biens (dont filtre par pays) ; **archivage** et désarchivage (un bien n'est jamais supprimé) ; documents du bien |
| `/backoffice/emails` | File d'envoi : en attente, envoyés, en échec (adresse masquée, erreur SMTP) ; **renvoi** d'un e-mail en échec |

---

## Tests et CI

```bash
docker compose -f docker-compose-dev.yml --profile test up -d db-test   # base de test PostGIS (port 5434)
./mvnw verify
```

- ~840 tests : unitaires (JUnit 5, Mockito), intégration sur base réelle (`@DataJpaTest`, `@SpringBootTest`),
  sécurité (401 / 403 sur toutes les routes), WebSocket, SMTP réel (GreenMail), S3 réel (RustFS, ignorés s'il
  est absent), file d'e-mails avec deux envoyeurs concurrents.
- CI GitHub Actions (`.github/workflows/ci.yml`) : PostGIS, migrations Flyway, RustFS, Redis, build Maven, tests,
  image Docker.

---

## Mise en production

Le pilote est **en ligne depuis le 2026-12-04** sur **https://kupanga-immo.com** (Sprint 6). Procédures pas à pas
dans [`deploy/runbooks/`](deploy/runbooks/), fichiers de la pile dans [`deploy/`](deploy/README.md).

### Architecture de déploiement

```mermaid
flowchart LR
    U[Navigateurs et PWA] -->|HTTPS| CF[Cloudflare Free<br/>DNS, proxy, TLS, HSTS]
    CF -->|"HTTPS 443, certificat d'origine<br/>+ Authenticated Origin Pulls"| FW
    subgraph VPS["VPS-1 OVHcloud, Francfort (Ubuntu 26.04, 2 vCPU, 4 Go, 40 Go)"]
        FW[Pare-feu DOCKER-USER<br/>443 : IP Cloudflare seulement] --> CADDY[Caddy]
        CADDY -->|kupanga-immo.com| FRONT[front<br/>nginx + Angular]
        CADDY -->|api.| API[api<br/>Spring Boot]
        CADDY -->|"fichiers. (lecture seule)"| S3[(stockage<br/>RustFS S3)]
        API --> DB[(db<br/>PostgreSQL + PostGIS)]
        API --> REDIS[(redis<br/>cache, limites)]
        API --> S3
    end
    API -->|SMTP 587 STARTTLS| BREVO[Brevo]
    API -->|erreurs| SENTRY[Sentry UE]
    GH[GitHub Actions] -->|"image ghcr.io<br/>+ SSH kupanga-deployer"| VPS
    HC[healthchecks.io<br/>UptimeRobot] -.->|alertes| ADMIN[admin@kupanga-immo.com]

    classDef client fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef reseau fill:#ffedd5,stroke:#c2410c,color:#7c2d12
    classDef securite fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    classDef appli fill:#dbeafe,stroke:#1d4ed8,color:#1e3a8a
    classDef donnees fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef externe fill:#f3e8ff,stroke:#7e22ce,color:#581c87
    classDef livraison fill:#e5e7eb,stroke:#374151,color:#111827
    class U client
    class CF reseau
    class FW,CADDY securite
    class FRONT,API appli
    class DB,REDIS,S3 donnees
    class BREVO,SENTRY,HC,ADMIN externe
    class GH livraison
    style VPS fill:#f8fafc,stroke:#475569,stroke-width:2px,color:#0f172a
```

Couleurs : bleu clair = utilisateurs, orange = Cloudflare, rouge = protection du serveur, bleu = applications,
vert = données, violet = services externes et alertes, gris = livraison.

| Conteneur | Rôle | Limite mémoire |
|---|---|---|
| `kupanga-caddy` | Reverse proxy, seul port publié (443, IPv4), vérifie le certificat client de Cloudflare | 128 Mo |
| `kupanga-front` | Front Angular servi par nginx (non root, lecture seule, CSP) | 64 Mo |
| `kupanga-api` | API Spring Boot (tas Java 256-512 Mo) | 900 Mo |
| `kupanga-db` | PostgreSQL 15 + PostGIS (`shared_buffers` 256 Mo, 30 connexions) | 768 Mo |
| `kupanga-redis` | Cache et limites de tentatives (64 Mo, sans persistance, mot de passe) | 128 Mo |
| `kupanga-stockage` | Stockage S3 RustFS (photos, PDF, reçus ; 6 buckets) | 384 Mo |
| `kupanga-stockage-init` | Crée buckets et compte de service au démarrage, puis s'arrête | 64 Mo |

Soit environ 2,4 Go au plus pour 3,7 Go utiles, avec 2 Go de swap. Les données vivent dans les volumes Docker
`db-data`, `stockage-data`, `redis-data` et `caddy-data`.

**Domaines** : `kupanga-immo.com` (front, `www` redirigé), `api.kupanga-immo.com` (REST + WebSocket `/ws`),
`fichiers.kupanga-immo.com` (photos et liens signés, `GET`/`HEAD` seulement). DNS chez Cloudflare (proxy actif,
mode **Full (strict)**), domaine et e-mails entrants chez OVHcloud (redirections vers une boîte Gmail).

**Livraison** : par étiquette `vX.Y.Z`, avec validation manuelle et retour automatique en cas d'échec ; détail
dans la section suivante.

### Livraison continue (CD)

L'intégration continue (`ci.yml`) teste chaque push et chaque pull request sur `main`. La **mise en production**
ne part jamais d'un simple push : elle part d'une **étiquette de version** poussée par un humain, et passe par une
**validation manuelle** avant de toucher le serveur.

```mermaid
flowchart TD
    DEV([Commit fusionné sur main]) --> TAG["git tag vX.Y.Z<br/>git push origin vX.Y.Z"]
    TAG --> CI["1. Tests<br/>ci.yml : Maven, PostGIS, RustFS, Redis"]
    CI -->|échec| STOP1([Arrêt : rien n'est publié])
    CI -->|vert| CTRL{"2. Contrôles<br/>format vX.Y.Z<br/>commit présent sur main<br/>version jamais publiée"}
    CTRL -->|non| STOP2([Arrêt])
    CTRL -->|oui| IMG["Construction et publication<br/>ghcr.io/kupanga-app/kupanga-api:vX.Y.Z<br/>+ empreinte sha256 affichée"]
    IMG --> GATE{{"3. Validation manuelle<br/>environnement GitHub « production »<br/>relecteur obligatoire"}}
    GATE -->|refusée| STOP3([Arrêt : image publiée, serveur inchangé])
    GATE -->|approuvée| SSH["4. SSH vers l'utilisateur deploiement<br/>clé limitée à kupanga-deployer<br/>commande « api vX.Y.Z »"]
    SSH --> DEPLOY["kupanga-deployer sur le serveur<br/>verrou : une mise en service à la fois<br/>docker pull puis docker compose up"]
    DEPLOY --> HEALTH{"État « healthy »<br/>en moins de 5 min ?"}
    HEALTH -->|oui| OK["versions.env mis à jour<br/>nouvelle version en ligne"]
    HEALTH -->|non| ROLLBACK["Retour automatique<br/>à la version précédente<br/>journaux gardés sur le serveur"]
    OK --> CHECK["5. Vérification publique<br/>GET https://api.kupanga-immo.com/version"]
    ROLLBACK --> FAIL([Workflow en échec : alerte GitHub])

    MANUEL(["Workflow « Revenir à une version »<br/>lancé à la main"]) --> GATE2{{"Validation manuelle<br/>« production »"}}
    GATE2 --> SSH2["Image existante, sans reconstruction<br/>SSH : « api vA.B.C »"]
    SSH2 --> DEPLOY

    classDef humain fill:#e0f2fe,stroke:#0369a1,color:#0c4a6e
    classDef github fill:#e5e7eb,stroke:#374151,color:#111827
    classDef controle fill:#fef9c3,stroke:#a16207,color:#713f12
    classDef serveur fill:#dbeafe,stroke:#1d4ed8,color:#1e3a8a
    classDef succes fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef echec fill:#fee2e2,stroke:#b91c1c,color:#7f1d1d
    class DEV,TAG,MANUEL humain
    class CI,IMG,CHECK github
    class CTRL,GATE,GATE2,HEALTH controle
    class SSH,SSH2,DEPLOY serveur
    class OK succes
    class STOP1,STOP2,STOP3,ROLLBACK,FAIL echec
```

Couleurs : bleu clair = action humaine, gris = GitHub Actions, jaune = contrôle ou validation, bleu = serveur,
vert = succès, rouge = arrêt ou retour arrière.

| Workflow | Déclencheur | Rôle |
|---|---|---|
| `ci.yml` | push et pull request sur `main` ; appelé par `livraison.yml` | Compilation et tests (PostGIS, RustFS, Redis) |
| `livraison.yml` | étiquette `vX.Y.Z` | Tests → image `ghcr.io` → validation manuelle → mise en service |
| `revenir-version.yml` | à la main (« Run workflow », version à saisir) | Remet en service une image déjà publiée, sans reconstruction |

Le front (`kupanga-front`) suit le même circuit avec ses propres workflows et son image
`ghcr.io/kupanga-app/kupanga-front` ; API et front sont versionnés et livrés séparément.

**Règles de la livraison**

- **Une version publiée ne se reconstruit jamais** : pousser deux fois la même étiquette échoue ; une correction
  donne une nouvelle version (`v0.1.3`).
- **L'étiquette doit désigner un commit de `main`** : on ne livre pas une branche de travail.
- **Personne ne se connecte au serveur pour livrer.** GitHub Actions utilise une clé SSH dédiée (secret de
  l'environnement `production`), acceptée seulement pour le compte `deploiement` et forcée sur la commande
  `kupanga-deployer` (`command=…,restrict` dans `authorized_keys`) : elle ne peut ni ouvrir un terminal ni lancer
  autre chose. Le script refuse toute demande autre que `api|front vX.Y.Z` ou `etat`.
- **Rien de secret dans les journaux** : la sortie du script apparaît dans GitHub Actions (journaux publics) ; les
  journaux d'un démarrage raté restent sur le serveur.
- **Retour arrière** : automatique si la nouvelle version n'est pas « healthy » en 5 minutes (le premier démarrage
  de l'API joue les migrations Flyway) ; manuel par « Revenir à une version ». **Attention** : une version qui a
  joué une migration Flyway ne se défait pas en revenant à l'image précédente (le schéma reste migré) ; préférer
  une version corrective.
- **Version en ligne** : `GET https://api.kupanga-immo.com/version`, affichée aussi dans Compte (front) et en bas du
  menu du back-office ; sur le serveur, `/opt/kupanga/versions.env`.

Livrer une nouvelle version de l'API :

```bash
git switch main && git pull
git tag v0.1.3
git push origin v0.1.3
# GitHub → Actions → « Livraison API » → Review deployments → production → Approve and deploy
```

Procédures détaillées : [`deploy/runbooks/02-mise-en-service.md`](deploy/runbooks/02-mise-en-service.md) et
[`02c-premiere-version.md`](deploy/runbooks/02c-premiere-version.md).

**Sécurité du serveur** : SSH par clé uniquement (comptes listés dans `AllowUsers`), `ufw` + `fail2ban`, mises à
jour de sécurité automatiques ; port 443 réservé aux adresses de Cloudflare (`kupanga-pare-feu`, chaîne
`DOCKER-USER`, liste relue chaque semaine) et Authenticated Origin Pulls ; secrets dans `/opt/kupanga/.env.prod`
(jamais dans le dépôt) ; certificat d'origine dans `/etc/kupanga/certs/`.

**Supervision** : Sentry (erreurs de l'API, jetons et e-mails masqués avant l'envoi), healthchecks.io
(`kupanga-surveillance` toutes les 10 min : disque, mémoire, conteneurs, pare-feu), UptimeRobot (site et
`/actuator/health/liveness` vus d'Internet) ; alertes vers `admin@kupanga-immo.com`. État du serveur en lecture
seule : `sudo kupanga-etat` (mémoire, disque, conteneurs, volumes).

**Sauvegardes** : sauvegarde automatique du VPS par OVHcloud. Les sauvegardes de la base (`pg_dump` quotidien,
copie hors du serveur, restauration testée) restent à faire (H5) **avant d'ouvrir à de vrais utilisateurs**.

Image Docker de l'API (`Dockerfile`) : build Maven, exécution en utilisateur non root, profil `prod` par défaut,
sonde `/actuator/health/liveness`, arrêt propre. Choix du serveur et capacités estimées : [CHOIX-SERVEUR.md](CHOIX-SERVEUR.md).

Avant d'accueillir de vrais clients : sauvegardes (H5), relecture juridique des pages légales et des modèles RDC,
recette sur téléphones réels (`AUDIT-INFRA.md` §5).

---

## Documentation du projet

| Document | Contenu |
|---|---|
| [GUIDE-DEMARRAGE.md](GUIDE-DEMARRAGE.md) | Installation et premier parcours, de zéro |
| [AUDIT-PRODUCTION.md](AUDIT-PRODUCTION.md) | Audit sécurité et fonctionnel (France + Congo), plan des Sprints 1 à 4 |
| [AUDIT-INFRA.md](AUDIT-INFRA.md) | Stockage, e-mails, hébergement (Sprints 5 et 6) |
| [CHOIX-SERVEUR.md](CHOIX-SERVEUR.md) | Choix du VPS OVHcloud : prix, consommation, capacités estimées par offre |
| `.claude/CLAUDE.md` | Mémoire du projet : décisions, avancement, points ouverts, journal |
| [`kupanga-front`](https://github.com/Kupanga-App/kupanga-front) | Front Angular (PWA) |
