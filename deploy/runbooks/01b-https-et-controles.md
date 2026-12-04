# Finir H1 (HTTPS) et tout contrôler avant la partie C

Cette page termine H1 (étape 14 : HTTPS chez Cloudflare et certificat d'origine sur le serveur), puis passe en revue
tout ce qui doit être en place avant la première version (partie C de H2). Comptez 20 à 30 minutes.

Les blocs `bash` se tapent **sur le serveur** (fenêtre `ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198`,
invite `ubuntu@vps-65c6f530:~$`). Les blocs `powershell` se tapent **sur le PC**.

**Déjà vérifié par Claude le 2026-12-04 au soir**, rien à faire :

| Contrôle | Résultat |
|---|---|
| Serveurs de noms | `alexa` / `dante` de Cloudflare, domaine actif |
| `kupanga-immo.com`, `www`, `api`, `fichiers` | répondent par Cloudflare (nuage orange) |
| MX d'OVHcloud (`mx1`, `mx2`, `mx3`) | conservés |
| SPF d'OVHcloud | conservé (réécrit en H4 avec Brevo) |
| `https://kupanga-immo.com` | erreur **521** : normal, rien n'écoute encore sur le serveur |

### 1. Mode de chiffrement : Full (strict)

Cloudflare → `kupanga-immo.com` → **SSL/TLS → Overview** → **Configure** → **Full (strict)** → **Save**.

Avec ce mode, Cloudflare n'accepte de parler au serveur que si celui-ci présente un certificat valide : celui de
l'étape 3. Ne choisissez ni **Flexible** (le trafic entre Cloudflare et le serveur passerait en clair) ni **Full**
sans « strict » (n'importe quel certificat serait accepté).

Si Cloudflare propose un mode **Automatic**, désactivez-le au profit de **Custom → Full (strict)**.

### 2. Certificats de bord : HTTPS forcé, TLS 1.2 au moins

**SSL/TLS → Edge Certificates** :

- **Always Use HTTPS** : activé. Le port 80 du serveur est fermé : c'est Cloudflare qui redirige `http://` vers
  `https://`.
- **Minimum TLS Version** : **TLS 1.2**.
- **Automatic HTTPS Rewrites** : activé (valeur par défaut).
- **HSTS** : **ne pas activer maintenant**. Le serveur envoie déjà l'en-tête ; on l'activera chez Cloudflare en H3,
  une fois le site vérifié (c'est difficile à défaire).

### 3. Créer le certificat d'origine

**SSL/TLS → Origin Server → Create Certificate** :

- **Generate private key and CSR with Cloudflare** ;
- **Private key type** : **RSA (2048)** ;
- **Hostnames** : laissez `kupanga-immo.com` et `*.kupanga-immo.com` (le second couvre `www`, `api` et `fichiers`) ;
- **Certificate Validity** : **15 years** ;
- **Create**.

Cloudflare affiche deux blocs : **Origin Certificate** et **Private Key**. La clé privée n'est montrée **qu'une
seule fois**. **Laissez cette page ouverte** et passez à l'étape 4 sans l'enregistrer sur votre PC (pas de fichier
texte, pas de capture d'écran).

### 4. Copier le certificat et la clé sur le serveur

Sur le serveur, ouvrez le fichier du certificat :

```bash
sudo nano /etc/kupanga/certs/origine.pem
```

Dans Cloudflare, cliquez sur **Copy** sous **Origin Certificate**. Dans la fenêtre du serveur, **clic droit** pour
coller (Ctrl+V ne colle pas toujours dans PowerShell). Le texte va de `-----BEGIN CERTIFICATE-----` à
`-----END CERTIFICATE-----`. Enregistrez avec **Ctrl+O** puis **Entrée**, quittez avec **Ctrl+X**.

Même chose pour la clé :

```bash
sudo nano /etc/kupanga/certs/origine.key
```

Collez le bloc **Private Key** (de `-----BEGIN PRIVATE KEY-----` à `-----END PRIVATE KEY-----`), **Ctrl+O**,
**Entrée**, **Ctrl+X**.

Droits des fichiers (la clé n'est lisible que par root ; Caddy la lit en root dans son conteneur) :

```bash
sudo chown root:root /etc/kupanga/certs/origine.pem /etc/kupanga/certs/origine.key
sudo chmod 644 /etc/kupanga/certs/origine.pem
sudo chmod 600 /etc/kupanga/certs/origine.key
sudo sed -i 's/\r$//' /etc/kupanga/certs/origine.pem /etc/kupanga/certs/origine.key
```

La dernière ligne retire d'éventuelles fins de ligne Windows laissées par le copier-coller.

Vous pouvez maintenant fermer la page de Cloudflare. **Ne m'envoyez jamais la clé privée** ; le certificat seul
n'est pas secret, mais inutile de me l'envoyer non plus.

**Si la clé a été perdue avant d'être copiée** : dans **Origin Server**, **Revoke** sur ce certificat, puis
recommencez l'étape 3.

### 5. Vérifier le certificat sur le serveur

```bash
sudo openssl x509 -in /etc/kupanga/certs/origine.pem -noout -subject -enddate -ext subjectAltName
sudo openssl pkey -in /etc/kupanga/certs/origine.key -check -noout
a=$(sudo openssl x509 -in /etc/kupanga/certs/origine.pem -noout -pubkey | sha256sum)
b=$(sudo openssl pkey -in /etc/kupanga/certs/origine.key -pubout | sha256sum)
[ "$a" = "$b" ] && echo "OK : la clé correspond au certificat" || echo "ERREUR : la clé ne correspond pas au certificat"
sudo ls -l /etc/kupanga/certs
```

Attendu (ces lignes ne contiennent rien de secret, vous pouvez me les envoyer) :

- `subject=O = "CloudFlare, Inc.", … CN = CloudFlare Origin Certificate` ;
- `notAfter=` une date en **2041** ;
- `DNS:*.kupanga-immo.com, DNS:kupanga-immo.com` ;
- `Key is valid` (ou `RSA key ok`) ;
- `OK : la clé correspond au certificat` ;
- `origine.key` en `-rw------- root root`, `origine.pem` en `-rw-r--r-- root root`.

### 6. Contrôler la configuration du serveur, sans rien démarrer

Ces commandes lisent la configuration comme le fera la mise en service, mais ne démarrent rien.

**La pile Docker** (vérifie que `.env.prod` contient toutes les variables obligatoires) :

```bash
sudo -u deploiement docker compose -f /opt/kupanga/deploy/docker-compose-prod.yml \
  --project-directory /opt/kupanga/deploy --env-file /opt/kupanga/.env.prod config --quiet \
  && echo "OK : configuration Docker valide"
```

Attendu : `OK : configuration Docker valide`. Un message `… manquant dans .env.prod` désigne la variable absente.

**Caddy avec le vrai certificat** (télécharge l'image de Caddy, ~50 Mo, la première fois) :

```bash
sudo docker run --rm \
  -v /opt/kupanga/deploy/Caddyfile:/etc/caddy/Caddyfile:ro \
  -v /etc/kupanga/certs:/certs:ro \
  -e DOMAINE=kupanga-immo.com \
  caddy:2.11.9-alpine@sha256:003a97808e781aa9f7e75cc2f43d34d461099031faf5e20faefb9f61126836f0 \
  caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile 2>&1 | tail -n 3
```

Attendu : `Valid configuration` en dernière ligne. Une erreur qui cite `origine.pem` ou `origine.key` renvoie à
l'étape 4.

**Le déployeur et SSH** (depuis le PC, déjà fait à l'étape 9 de H2, à refaire si vous avez un doute) :

```powershell
ssh -i $HOME\.ssh\kupanga_deploiement deploiement@57.129.123.198 etat
```

Attendu : `Aucune version en service`.

### 7. Contrôles depuis le PC

HTTPS forcé par Cloudflare :

```powershell
curl.exe -sI http://kupanga-immo.com/ | Select-String -Pattern '^HTTP|^Location'
```

Attendu : `HTTP/1.1 301 Moved Permanently` et `Location: https://kupanga-immo.com/`.

Le site répond toujours **521** tant que la partie C n'est pas faite : c'est normal.

```powershell
curl.exe -s -o NUL -w "%{http_code}`n" https://kupanga-immo.com/
```

Redirections e-mail : depuis une autre adresse que votre Gmail (par exemple une boîte de test ou celle d'un proche),
envoyez un e-mail à `contact@kupanga-immo.com`. Il doit arriver dans votre Gmail (regardez aussi dans
**Spam**).

### 8. Contrôles côté GitHub

À vérifier dans **les deux dépôts**, `kupanga-Api` et `kupanga-front`, dans **Settings → Environments →
production** :

| Réglage | Attendu |
|---|---|
| Required reviewers | votre compte |
| Deployment branches and tags | **Selected** : tag `v*` et branche `main` |
| Environment secrets | `DEPLOY_SSH_KEY` et `DEPLOY_KNOWN_HOSTS` (noms exacts, en majuscules) |
| Environment variables | `DEPLOY_HOST` = `57.129.123.198` |

Dans l'organisation **Kupanga-App** → **Settings** :

- **Actions → General → Policies** : **Allow all actions and reusable workflows** (ou au moins les actions de
  `docker/*` et `actions/*` autorisées). Sinon, la construction de l'image s'arrête avec « action not allowed ».
- **Packages → GitHub Packages** (dans le menu de gauche, rubrique **Packages**) : en haut de la page, section
  **Package creation**, la case **Public** doit être cochée (c'est le cas par défaut). Si la section n'apparaît pas,
  rien à faire : la création de paquets publics est alors permise. On le saura de toute façon à l'étape 12 de H2,
  quand vous rendrez l'image publique.

### 9. Ce qui ne marchera pas encore (normal)

- **E-mails de l'application** : `SMTP_USERNAME` et `SMTP_PASSWORD` sont vides dans `.env.prod` jusqu'à H4
  (Brevo). L'API démarre quand même (une alerte « contrôle SMTP » apparaît dans ses journaux) ; les e-mails
  d'inscription restent en file et partiront après H4, dans la limite de leur durée de validité. **N'invitez
  personne à s'inscrire avant H4.**
- **Connexion Google** : l'origin `https://kupanga-immo.com` n'est pas encore autorisée dans Google Cloud (H6).
- **Sentry** et la supervision : H6.

### 10. Liste finale avant la partie C

- [ ] Cloudflare : **Full (strict)**, **Always Use HTTPS**, **TLS 1.2** minimum, HSTS **non** activé.
- [ ] Serveur : `origine.pem` et `origine.key` vérifiés (étape 5 : `OK : la clé correspond au certificat`).
- [ ] Serveur : `OK : configuration Docker valide` et `Valid configuration` (étape 6).
- [ ] PC : `http://` redirigé vers `https://` ; e-mail de test reçu sur Gmail.
- [ ] GitHub : environnement `production` complet dans les deux dépôts ; actions et paquets publics permis dans
      l'organisation.

Quand tout est coché, H1 est terminée : passez à la **partie C** de la procédure H2 (commits, puis étiquette
`v0.1.0` de l'API).
