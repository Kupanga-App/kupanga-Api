# H6 : connexion Google, supervision et recette « prêt pour le pilote »

Kupanga tourne et envoie ses e-mails. H6 ajoute ce qui manque avant d'inviter des testeurs : la **connexion
Google** sur le domaine, la **supervision** (vous êtes prévenu par e-mail si le site, l'API ou le serveur tombe, ou si
une erreur survient) et une **recette complète** de bout en bout. Comptez 2 à 3 heures, en plusieurs fois si besoin.

Les blocs `powershell` se tapent **sur le PC**, les blocs `bash` **sur le serveur** (fenêtre
`ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198`).

| Outil | Rôle | Gratuit, sans carte |
|---|---|---|
| **Sentry** | vous envoie un e-mail à chaque nouvelle erreur de l'API | oui (offre Developer) |
| **healthchecks.io** | vous envoie un e-mail si le disque se remplit, si la mémoire manque, si un conteneur s'arrête, ou si le serveur ne donne plus signe de vie | oui |
| **UptimeRobot** | vous envoie un e-mail si le site ou l'API ne répond plus depuis Internet | oui |

Toutes les alertes vont à **`admin@kupanga-immo.com`** (redirigé vers votre Gmail). Chaque compte : mot de passe propre
dans votre gestionnaire de mots de passe, double authentification activée quand le service la propose.

**Nouvelles versions** livrées pendant H6 :

| Dépôt | Version | Contenu |
|---|---|---|
| API | `v0.1.1` | les erreurs de l'API partent enfin vers Sentry (avant, aucune n'y arrivait) ; bouton « Tester les alertes » au back-office |
| front | `v0.1.2` | éditeur et hébergeur dans les pages légales, Cloudflare cité dans la politique de confidentialité, `/cdn-cgi/` n'est plus intercepté par l'application |

## Partie A : Sentry (erreurs de l'API)

### 1. Créer le compte et le projet

1. **sentry.io** → **Get started** (ou **Sign up**) avec `admin@kupanga-immo.com`.
2. **Data storage location** : **European Union** (les données restent en Europe ; ce choix est définitif).
3. Organisation : `kupanga`. Offre : **Developer** (gratuite), ignorez l'essai de l'offre payante s'il est proposé.
4. **Create project** → plateforme **Spring Boot** → nom **`kupanga-api`** → **Alert frequency** : « Alert me on
   every new issue » → **Create Project**.
5. Ignorez les instructions d'installation (le code est déjà prêt). Récupérez le **DSN** : **Settings → Projects →
   kupanga-api → Client Keys (DSN)** → copier la valeur (`https://…@o….ingest.de.sentry.io/…`).

Le DSN ne donne que le droit d'**envoyer** des erreurs, mais rangez-le quand même dans votre gestionnaire de mots de
passe et ne le mettez pas dans le dépôt.

**Confidentialité** (Settings → Projects → kupanga-api → **Security & Privacy**) : **Data Scrubber** activé,
**Use Default Scrubbers** activé, **Prevent Storing of IP Addresses** activé. L'API n'envoie ni IP, ni cookies, ni en-têtes d'authentification, et
masque elle-même avant l'envoi les jetons de signature et les adresses e-mail ; ces réglages sont une sécurité de
plus.

Activez la double authentification : avatar → **User settings → Security**.

### 2. Mettre le DSN sur le serveur

```bash
sudo nano /opt/kupanga/.env.prod
```

Complétez la ligne `SENTRY_DSN=` avec le DSN (sans guillemets), **Ctrl+O**, **Entrée**, **Ctrl+X**. Puis :

```bash
sudo sed -i 's/\r$//' /opt/kupanga/.env.prod
sudo grep -c '^SENTRY_DSN=https://' /opt/kupanga/.env.prod
```

Attendu : `1`. Le DSN sera pris en compte au démarrage de l'API `v0.1.1` (partie D).

## Partie B : healthchecks.io (santé du serveur)

### 3. Créer le contrôle

1. **healthchecks.io** → **Sign Up** avec `admin@kupanga-immo.com` (lien de connexion reçu par e-mail).
2. Projet par défaut → **Add Check** :
   - **Name** : `kupanga-serveur` ;
   - **Schedule** : **Simple**, **Period** `10 minutes`, **Grace Time** `20 minutes` ;
   - **Save**.
3. Copiez l'**adresse de ping** du contrôle (`https://hc-ping.com/…`). Elle est **secrète** : quiconque la connaît
   peut faire croire que tout va bien. Gestionnaire de mots de passe, jamais dans le dépôt, ne me l'envoyez pas.
4. **Integrations** : l'e-mail de votre compte est déjà branché (rien à faire).

### 4. Installer la surveillance sur le serveur

Sur le PC, copiez les fichiers de déploiement (comme à l'étape 5 de H3) :

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
scp -i $HOME\.ssh\kupanga_ovh -r deploy ubuntu@57.129.123.198:/tmp/kupanga-deploy
```

Sur le serveur :

```bash
sudo rm -rf /opt/kupanga/deploy
sudo mv /tmp/kupanga-deploy /opt/kupanga/deploy
sudo rm -rf /opt/kupanga/deploy/.env.prod.exemple /opt/kupanga/deploy/.env.prod /opt/kupanga/deploy/certs
sudo find /opt/kupanga/deploy -type f \( -name '*.sh' -o -name '*.service' -o -name '*.timer' -o -name '*.yml' -o -name 'Caddyfile' \) -exec sed -i 's/\r$//' {} +
sudo chown -R root:root /opt/kupanga/deploy
sudo chmod -R u=rwX,go=rX /opt/kupanga/deploy
sudo install -o root -g root -m 755 /opt/kupanga/deploy/deployer.sh /usr/local/bin/kupanga-deployer
sudo install -o root -g root -m 755 /opt/kupanga/deploy/surveillance/kupanga-surveillance.sh /usr/local/sbin/kupanga-surveillance
sudo install -o root -g root -m 644 /opt/kupanga/deploy/surveillance/kupanga-surveillance.service /opt/kupanga/deploy/surveillance/kupanga-surveillance.timer /etc/systemd/system/
```

L'adresse de ping, dans un fichier lisible par root seulement :

```bash
sudo install -o root -g root -m 600 /dev/null /etc/kupanga/healthchecks-url
sudo nano /etc/kupanga/healthchecks-url
```

Collez l'adresse `https://hc-ping.com/…` (une seule ligne), **Ctrl+O**, **Entrée**, **Ctrl+X**. Puis :

```bash
sudo kupanga-surveillance --essai
sudo systemctl daemon-reload
sudo systemctl enable --now kupanga-surveillance.timer
sudo kupanga-surveillance
systemctl list-timers kupanga-surveillance.timer --no-pager
```

Attendu :

- `--essai` : `OK : disque … %, mémoire disponible … Mo, conteneurs en service` (sinon, la liste des problèmes :
  envoyez-la-moi) ;
- le contrôle `kupanga-serveur` passe au **vert** (« up ») sur healthchecks.io dans la minute ;
- une prochaine exécution prévue dans moins de 10 minutes.

**Tester l'alerte** (simule un disque plein, rien n'est touché) :

```bash
sudo SEUIL_DISQUE=1 kupanga-surveillance
```

Attendu : le contrôle passe au **rouge** et un e-mail « kupanga-serveur is DOWN » arrive dans votre Gmail, avec la
ligne `disque / occupé à … %`. Puis remettez-le au vert :

```bash
sudo kupanga-surveillance
```

## Partie C : UptimeRobot (le site vu d'Internet)

### 5. Deux sondes

**uptimerobot.com** → **Register for FREE** avec `admin@kupanga-immo.com`. Puis **New monitor**, deux fois :

| Monitor type | Friendly Name | URL | Option |
|---|---|---|---|
| HTTP(s) | `Kupanga site` | `https://kupanga-immo.com` | intervalle **5 minutes** |
| Keyword | `Kupanga API` | `https://api.kupanga-immo.com/actuator/health/liveness` | mot-clé **`UP`**, « alert when keyword **does not exist** », intervalle **5 minutes** |

**Alert contacts** : votre e-mail (`admin@kupanga-immo.com`), coché sur les deux sondes.

Attendu : les deux sondes passent **Up** (vert) en quelques minutes. Si l'une reste en erreur `403`, dites-le-moi
(protection anti-robots de Cloudflare à régler).

## Partie D : livrer les nouvelles versions

### 6. Compléter les pages légales (front)

Les mentions légales sont remplies pour un **pilote édité à titre non professionnel**, sans structure ni adresse
publiée (`src\app\core\legal\liens-legaux.ts` du front) :

- éditeur : « projet personnel, édité à titre non professionnel » ;
- adresse : « identité et adresse communiquées à l'hébergeur » (la loi pour la confiance dans l'économie numérique,
  art. 6, III, 2, permet à un éditeur **non professionnel** de ne pas publier son identité si l'hébergeur la
  connaît : OVHcloud a celle de votre compte client) ;
- contact : `contact@kupanga-immo.com` ; hébergeur : OVH SAS (Roubaix), serveur à Francfort ;
- droit applicable : droit français.

**Limites à connaître** : cette dispense ne vaut que tant que Kupanga n'est pas une activité professionnelle (aucun
revenu, aucune publicité, aucun abonnement). Dès qu'une structure existe (micro-entreprise, société, association) ou
qu'une activité commerciale démarre, il faudra publier la raison sociale et une adresse (une domiciliation suffit).
Le RGPD demande aussi l'identité du responsable du traitement : pour un pilote restreint, l'adresse de contact et la
connaissance de l'hébergeur sont un minimum, à faire relire avant une ouverture large.

Vérification en local (aucune valeur ne doit rester entre crochets) :

```powershell
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
Select-String -Path src\app\core\legal\liens-legaux.ts -Pattern "'\["
```

Attendu : **aucune ligne**.

### 7. Commits

API :

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
git add -A
git status
git commit -m "H6 : erreurs de l'API vers Sentry (sentry-logback), test des alertes au back-office, surveillance du serveur (healthchecks.io), procédure de mise en service"
git push origin main
```

Front :

```powershell
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
git add -A
git status
git commit -m "H6 : éditeur et hébergeur dans les pages légales, Cloudflare dans la politique de confidentialité, /cdn-cgi hors du service worker"
git push origin main
```

Comme d'habitude, relisez `git status` : jamais de `.env`, de `.key` ni de `.pem` privé.

### 8. Étiquettes

Attendez la coche verte de **CI Kupanga** sur le commit de l'API, puis :

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
git tag v0.1.1
git push origin v0.1.1
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
git tag v0.1.2
git push origin v0.1.2
```

Sur GitHub, dans chaque dépôt : **Actions → Livraison API v0.1.1** puis **Livraison front v0.1.2** → **Review
deployments** → **production** → **Approve and deploy** (les paquets sont déjà publics : rien d'autre à faire).

Attendu : `https://api.kupanga-immo.com/version` → `{"version":"v0.1.1"}` ; en bas de
`https://kupanga-immo.com/conditions` : `application v0.1.2 · serveur v0.1.1`, et plus aucun texte surligné dans les pages légales.

### 9. Tester les alertes Sentry

**https://api.kupanga-immo.com/backoffice** → **Tableau de bord** → **Tester les alertes**.

Attendu en une à deux minutes :

- dans Sentry (**Issues**) : « Test de supervision : erreur volontaire déclenchée depuis le back-office » ;
- un e-mail de Sentry dans votre Gmail.

Ensuite, dans Sentry, ouvrez l'erreur → **Resolve** (elle ne reviendra que si vous recliquez sur le bouton).

## Partie E : connexion Google sur le domaine

### 10. Prouver à Google que le domaine est à vous

1. **search.google.com/search-console** (avec le compte Google qui possède le projet Google Cloud de Kupanga) →
   **Ajouter une propriété** → **Domaine** → `kupanga-immo.com` → **Continuer**.
2. Google affiche un enregistrement `google-site-verification=…` : **Copier**.
3. Cloudflare → `kupanga-immo.com` → **DNS → Records → Add record** : Type **TXT**, Name **`@`**, Content : la valeur
   copiée → **Save**. (Les enregistrements TXT existants, `v=spf1…` et `brevo-code:…`, restent : on en ajoute un.)
4. Retour dans Search Console → **Valider**. Si Google répond « non trouvé », attendez 10 minutes et revalidez.

### 11. Autoriser le domaine dans le client OAuth

**console.cloud.google.com** → projet de Kupanga (celui du client `259313207607-…`) → **Google Auth Platform**
(ou **API et services → Identifiants**) :

1. **Clients** → le client Web de Kupanga → **Authorized JavaScript origins** → **Add URI** →
   `https://kupanga-immo.com` → **Save**. Gardez les origines `http://localhost:…` (développement). Aucune
   « Authorized redirect URI » n'est nécessaire.
2. **Branding** :
   - **App name** : `Kupanga` ; **User support email** : Google ne propose que les adresses de votre compte Google
     (ou d'un groupe Google que vous gérez) ; elle est **visible** des utilisateurs qui cliquent sur « Kupanga » dans
     l'écran de connexion : si vous ne voulez pas montrer votre Gmail personnel, créez un groupe Google dédié ;
   - **Application home page** : `https://kupanga-immo.com` ;
   - **Application privacy policy link** : `https://kupanga-immo.com/confidentialite` ;
   - **Application terms of service link** : `https://kupanga-immo.com/conditions` ;
   - **Authorized domains** : `kupanga-immo.com` ;
   - **Developer contact information** : `admin@kupanga-immo.com` ;
   - **pas de logo** (un logo déclenche un examen de Google de plusieurs jours) ;
   - **Save**.
3. **Audience** → **Publishing status** : **Testing** → **Publish app** → **Confirm**. Avec les seules autorisations
   de base (`openid`, `email`, `profile`), aucune validation de Google n'est demandée : le statut passe à
   **In production**.

La prise en compte de l'origine peut prendre de 5 minutes à quelques heures.

### 12. Essayer

Dans une fenêtre de navigation privée : **https://kupanga-immo.com** → **Se connecter** → **Continuer avec Google**
avec un compte Google qui n'a **pas** de compte Kupanga. Attendu : l'écran de Google affiche « Kupanga », puis
Kupanga demande le choix d'accueil et vous êtes connecté. Si Google affiche `Error 400: origin_mismatch`, l'origine
de l'étape 11 n'est pas encore prise en compte : réessayez plus tard.

## Partie F : retour arrière et recette

### 13. Revenir à la version précédente, puis revenir

Pour savoir le faire le jour où une version pose problème (le front, sans risque pour les données) :

1. **kupanga-front → Actions → Revenir à une version du front → Run workflow** → version `v0.1.1` → **Run** →
   **Approve**.
2. En bas de `https://kupanga-immo.com/conditions` : `application v0.1.1` (rechargez la page deux fois : l'application
   installée se met à jour au second chargement).
3. Recommencez avec `v0.1.2`.

Pour l'API, le même bouton existe (**Revenir à une version de l'API**), mais un retour en arrière après une
migration de la base demande réflexion : ne le faites pas sans me le demander.

### 14. Recette « prêt pour le pilote »

Il faut **deux comptes** : A (propriétaire, votre Gmail) et B (locataire : un second compte Google, ou l'adresse d'un
proche avec son accord). Un téléphone pour B est l'idéal. Cochez au fur et à mesure :

- [ ] **Inscription** de B par e-mail : lien reçu, compte confirmé, connexion.
- [ ] **Connexion Google** (étape 12).
- [ ] A **publie un bien** en France avec deux photos et le repère sur la carte ; l'annonce apparaît dans
      **Explorer** dans une fenêtre privée (sans compte), position arrondie.
- [ ] B **contacte** le propriétaire depuis l'annonce ; le message arrive chez A **sans recharger la page**
      (messagerie en temps réel à travers Cloudflare) ; A répond, B le voit aussitôt.
- [ ] A **propose la location** à B ; B reçoit la notification et l'e-mail, **accepte** (réservation).
- [ ] A **crée le bail** et le signe ; B reçoit l'e-mail, ouvre le lien, **signe** ; le **PDF** s'ouvre pour les deux.
- [ ] A crée l'**état des lieux d'entrée**, B le signe ; PDF lisible.
- [ ] A crée une **quittance**, la **marque payée** (mode « Virement ») ; B la voit dans ses quittances.
- [ ] **Photo de profil** : A en ajoute une dans Compte ; elle s'affiche.
- [ ] **Mot de passe oublié** pour B : e-mail reçu, nouveau mot de passe accepté.
- [ ] **PWA** sur le téléphone de B : « Installer » (Android) ou « Sur l'écran d'accueil » (iPhone) ; l'application
      s'ouvre ; en mode avion, « Mon logement » et les quittances restent lisibles.
- [ ] **Back-office** : le tableau de bord compte les 2 comptes et le bien ; page **E-mails** : tout en **ENVOYE**.
- [ ] **Supervision** : Sentry vide (hors l'erreur de test résolue), healthchecks.io vert, UptimeRobot vert.

Envoyez-moi la liste cochée, et pour chaque point raté : l'écran, le message affiché, l'heure (je retrouve la trace
dans Sentry). Les données de recette peuvent rester (elles serviront de démonstration) ou être supprimées depuis le
back-office (**Utilisateurs → Supprimer** : un compte qui a des documents est anonymisé, pas effacé).

## Ensuite

Quand la recette est bonne, **H6 est terminée**. Il restera **H5** (sauvegardes et restauration testée), à faire
**avant d'inviter de vrais utilisateurs**, puis la fin du Sprint 6.
