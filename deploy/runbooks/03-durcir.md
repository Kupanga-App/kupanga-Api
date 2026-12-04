# H3 : fermer le serveur à tout ce qui ne passe pas par Cloudflare

Aujourd'hui, le serveur répond encore **en direct** sur `57.129.123.198:443`, sans passer par Cloudflare (vérifié le
2026-12-04) : Docker publie ses ports avant ufw. H3 ferme cette porte par deux verrous indépendants, règle le cache de
Cloudflare, ajoute une politique de sécurité (CSP) au front et vérifie que l'API voit la vraie adresse des visiteurs.
Comptez une heure, dont 15 minutes d'attente pour le test de l'étape 12.

Les blocs `powershell` se tapent **sur le PC**, les blocs `bash` **sur le serveur** (fenêtre
`ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198`). Le reste se fait dans **Cloudflare** ou **GitHub**.

| Verrou | Ce qu'il bloque |
|---|---|
| Pare-feu Docker (`kupanga-pare-feu`) | toute connexion au port 443 qui ne vient pas d'une adresse de Cloudflare |
| Authenticated Origin Pulls | toute connexion qui ne présente pas le certificat client de Cloudflare (deuxième verrou si le pare-feu manquait, par exemple quelques secondes au démarrage du serveur). Ce certificat est commun à tous les clients de Cloudflare : il prouve que la connexion vient du réseau Cloudflare, pas qu'elle vient de **notre** compte |
| Port en IPv4 seulement | rien n'écoute plus en IPv6 |

## Partie A : Cloudflare

### 1. Authenticated Origin Pulls

**À faire avant l'étape 5**, sinon le site tombera.

Cloudflare → `kupanga-immo.com` → **SSL/TLS → Origin Server** → **Authenticated Origin Pulls** : activez la
section **Global** (certificat client commun de Cloudflare, celui que le serveur attend). Ne touchez pas à
**Zone-level** ni à **Per-hostname** : ils demandent un certificat qu'on n'a pas créé, et le site tomberait.

Rien ne change encore pour les visiteurs : Cloudflare présente désormais son certificat, le serveur ne l'exige qu'à
partir de l'étape 5.

### 2. Durée de cache dans les navigateurs

**Caching → Configuration → Browser Cache TTL** : **Respect Existing Headers**.

Sans ce réglage, Cloudflare impose 4 heures de cache aux navigateurs, même pour les fichiers que le serveur marque
« ne pas garder » (le service worker du front : une nouvelle version arriverait avec jusqu'à 4 heures de retard).

### 3. Règle de cache : jamais de cache pour l'API ni pour les liens signés

**Caching → Cache Rules → Create rule** :

- **Rule name** : `Pas de cache : API et liens signés` ;
- **If incoming requests match** : **Custom filter expression** → **Edit expression**, collez :

```
(http.host eq "api.kupanga-immo.com") or (http.host eq "fichiers.kupanga-immo.com" and http.request.uri.query contains "X-Amz-Signature")
```

- **Cache eligibility** : **Bypass cache** ;
- **Deploy**.

Les photos publiques des annonces (`fichiers.`, sans signature) et les fichiers du front à empreinte restent mis en
cache par Cloudflare : c'est voulu (noms uniques, jamais modifiés), et c'est ce qui accélère le site au Congo.

### 4. Trois réglages à contrôler

- **Speed → Optimization → Content Optimization → Rocket Loader** : **désactivé** (il réécrit les scripts de la page
  et casse Angular et la CSP).
- **Network → WebSockets** : **activé** (messagerie en temps réel).
- **Web Analytics** (selon l'interface : **Analytics & Logs → Web Analytics**, ou **Real User Monitoring** /
  **RUM**) : s'il est activé avec l'injection automatique, désactivez l'injection (le script ajouté serait refusé par la
  CSP de l'étape 10). Si vous ne trouvez pas ce réglage, il n'est pas activé : rien à faire (vérifié le 2026-12-04 :
  aucun script de Cloudflare n'est ajouté aux pages).

## Partie B : le serveur

### 5. Copier les nouveaux fichiers de déploiement

Depuis le PC :

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
scp -i $HOME\.ssh\kupanga_ovh -r deploy ubuntu@57.129.123.198:/tmp/kupanga-deploy
```

Sur le serveur :

```bash
sudo rm -rf /opt/kupanga/deploy
sudo mv /tmp/kupanga-deploy /opt/kupanga/deploy
sudo rm -rf /opt/kupanga/deploy/.env.prod.exemple /opt/kupanga/deploy/.env.prod /opt/kupanga/deploy/certs
sudo chown -R root:root /opt/kupanga/deploy
sudo chmod -R u=rwX,go=rX /opt/kupanga/deploy
sudo install -o root -g root -m 755 /opt/kupanga/deploy/deployer.sh /usr/local/bin/kupanga-deployer
ls -l /opt/kupanga/deploy/cloudflare /opt/kupanga/deploy/pare-feu
```

Attendu : `origin-pull-ca.pem` dans `cloudflare/`, quatre fichiers `kupanga-pare-feu*` dans `pare-feu/`.

### 6. Contrôler la nouvelle configuration de Caddy

```bash
sudo docker run --rm \
  -v /opt/kupanga/deploy/Caddyfile:/etc/caddy/Caddyfile:ro \
  -v /opt/kupanga/deploy/cloudflare/origin-pull-ca.pem:/etc/caddy/cloudflare-origin-pull-ca.pem:ro \
  -v /etc/kupanga/certs:/certs:ro \
  -e DOMAINE=kupanga-immo.com \
  caddy:2.11.9-alpine@sha256:003a97808e781aa9f7e75cc2f43d34d461099031faf5e20faefb9f61126836f0 \
  caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile 2>&1 | tail -n 2
```

Attendu : `Valid configuration`. Sinon, arrêtez-vous et envoyez-moi la sortie.

### 7. Redémarrer Caddy avec Origin Pulls et le port IPv4

**Vérifiez d'abord que l'étape 1 est faite** (Authenticated Origin Pulls activé chez Cloudflare).

```bash
cd /opt/kupanga/deploy
sudo docker compose -f docker-compose-prod.yml --env-file ../.env.prod --env-file ../versions.env up -d caddy
sleep 5
sudo docker ps --filter name=kupanga-caddy --format '{{.Names}} {{.Status}} {{.Ports}}'
```

Attendu : `kupanga-caddy Up … 0.0.0.0:443->443/tcp` (sans ligne `[::]:443`).

Puis, depuis le PC : **https://kupanga-immo.com** et **https://api.kupanga-immo.com/version** s'ouvrent normalement.

**Si le site affiche une erreur 525 ou 526, ou « SSL handshake failed »** : Authenticated Origin Pulls n'est pas
activé chez Cloudflare (étape 1). Activez-le : le site revient en une minute, sans rien toucher au serveur.

### 8. Installer le pare-feu Docker

```bash
sudo install -o root -g root -m 755 /opt/kupanga/deploy/pare-feu/kupanga-pare-feu.sh /usr/local/sbin/kupanga-pare-feu
sudo install -o root -g root -m 644 /opt/kupanga/deploy/pare-feu/kupanga-pare-feu.service \
  /opt/kupanga/deploy/pare-feu/kupanga-pare-feu-maj.service \
  /opt/kupanga/deploy/pare-feu/kupanga-pare-feu-maj.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now kupanga-pare-feu.service kupanga-pare-feu-maj.timer
sudo journalctl -t kupanga-pare-feu -n 3 --no-pager
sudo kupanga-pare-feu --etat
sudo ufw delete allow 443/tcp
sudo ufw status
```

Attendu :

- `port 443 réservé à Cloudflare (15 plages IPv4, 7 IPv6, interface …)` ;
- dans `--etat`, une ligne `-A DOCKER-USER -i … --ctorigdstport 443 … -j KUPANGA-CLOUDFLARE` (pour `iptables`,
  et pour `ip6tables` si Docker y gère IPv6) ;
- **aucune** ligne `ATTENTION : la liste de Cloudflare a changé` ni `ERREUR` ;
- `ufw status` : plus que `OpenSSH LIMIT` (la règle `443` d'ufw ne servait à rien : Docker passe avant ufw ; c'est désormais `kupanga-pare-feu` qui filtre le port 443).

Le pare-feu se réapplique seul au redémarrage du serveur et de Docker, et relit chaque semaine la liste officielle de
Cloudflare. Il ne touche ni au SSH ni à ufw : impossible de vous enfermer dehors.

**Dépannage** (site inaccessible juste après cette étape) : `sudo kupanga-pare-feu --retirer` remet le serveur dans
l'état d'avant, puis envoyez-moi la sortie de `sudo kupanga-pare-feu --etat`.

### 9. Vérifier les deux verrous depuis le PC

Par Cloudflare (doit marcher) :

```powershell
curl.exe -s -o NUL -w "%{http_code}`n" https://api.kupanga-immo.com/version
```

Attendu : `200`.

En direct sur le serveur, sans Cloudflare (doit échouer) :

```powershell
curl.exe -sk --max-time 10 -o NUL -w "%{http_code}`n" --resolve kupanga-immo.com:443:57.129.123.198 https://kupanga-immo.com/
```

Attendu : `000` après une dizaine de secondes (connexion bloquée). Avant H3, cette commande répondait `200`.

Même chose par l'adresse seule, sans nom de site :

```powershell
curl.exe -sk --max-time 10 -o NUL -w "%{http_code}`n" https://57.129.123.198/
```

Attendu : `000`.

Cache des navigateurs (étape 2) :

```powershell
curl.exe -sI https://kupanga-immo.com/ngsw-worker.js | Select-String -Pattern 'cache-control'
```

Attendu : `Cache-Control: no-cache` (et non plus `max-age=14400`).

## Partie C : la CSP du front (version v0.1.1)

### 10. Livrer le front v0.1.1

Ce qui change dans le front : une **politique de sécurité du contenu** (CSP), qui interdit à la page de charger ou
d'exécuter quoi que ce soit en dehors d'une liste fixe (nos fichiers, l'API, `fichiers.`, Google, OpenStreetMap,
YouTube). Un script injecté dans la page (faille XSS) ne s'exécuterait pas. Testée avant livraison dans un vrai
navigateur sur la page d'accueil, la vidéo, Explorer, la carte, la connexion, l'inscription et les pages légales.

Commits, depuis le PC :

```powershell
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
git add -A
git status
git commit -m "H3 : politique de sécurité du contenu (CSP), script de démarrage hors de la page, styles sans chargement en ligne"
git push origin main
git tag v0.1.1
git push origin v0.1.1
```

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
git add -A
git status
git commit -m "H3 : port 443 réservé à Cloudflare (DOCKER-USER), Authenticated Origin Pulls, Caddy en IPv4, procédures"
git push origin main
```

(L'API ne change pas de version : seuls ses fichiers de `deploy/` ont changé, déjà copiés à l'étape 5.)

Sur GitHub : **kupanga-front → Actions → Livraison front → v0.1.1** → quand **Mise en service** attend :
**Review deployments → production → Approve and deploy**. L'image est déjà publique : rien à faire dans les paquets.

### 11. Vérifier la CSP

```powershell
curl.exe -sI https://kupanga-immo.com/ | Select-String -Pattern 'content-security-policy'
```

Attendu : une ligne qui commence par `content-security-policy: default-src 'self'`.

Dans le navigateur, ouvrez https://kupanga-immo.com, puis **F12 → Console**, et parcourez : accueil (lancez la
vidéo), **Explorer** (liste et carte), **Se connecter**, **Conditions d'utilisation**, et **Compte** si vous êtes
connecté. Attendu : **aucun** message rouge contenant `Content Security Policy`.

Les messages `GSI_LOGGER … origin is not allowed` (connexion Google, réglée en H6) et `unload is not allowed` (script
de Google) sont attendus. Pour tout autre message `Content Security Policy`, envoyez-le-moi.

## Partie D : l'API voit-elle la vraie adresse des visiteurs ?

La limite de tentatives de connexion compte par adresse IP. Si l'API voyait l'adresse de Cloudflare au lieu de celle
du visiteur, tous les visiteurs partageraient la même limite : quelques erreurs de mot de passe bloqueraient tout le
monde.

### 12. Test sur deux réseaux

**a. Ce que voit Caddy.** Sur le PC, ouvrez **https://api.kupanga-immo.com/cdn-cgi/trace** et repérez la ligne `ip=`
(votre adresse vue par Cloudflare ; inutile de me l'envoyer). Puis sur le serveur :

```bash
sudo docker logs --since 10m kupanga-caddy 2>&1 | grep -o '"client_ip":"[^"]*"' | sort | uniq -c
```

Attendu : votre adresse `ip=` apparaît. Si vous ne voyez que des adresses de Cloudflare (`104.…`, `172.6…`,
`162.15…`, `2a06:98c…`), dites-le-moi.

**b. Ce que voit l'API.** Depuis le PC, 16 tentatives de connexion ratées sur une adresse de test :

```powershell
$corps = '{"email":"test-ip@kupanga-immo.com","password":"Mauvais-mot-de-passe-1"}'
1..16 | ForEach-Object {
  try { Invoke-WebRequest -Uri https://api.kupanga-immo.com/auth/login -Method Post -ContentType 'application/json' -Body $corps -UseBasicParsing | Out-Null; 'OK' }
  catch { [int]$_.Exception.Response.StatusCode }
}
```

Attendu : quinze fois `401`, puis `429` (trop de tentatives depuis cette adresse).

**c. Depuis un autre réseau, aussitôt.** Sur votre téléphone, **Wi-Fi coupé** (4G), ouvrez
**https://kupanga-immo.com/auth/login**, saisissez `test-ip@kupanga-immo.com` et n'importe quel mot de passe :

| Message affiché | Conclusion |
|---|---|
| « E-mail ou mot de passe incorrect » | **OK** : l'API distingue les deux réseaux, elle voit la vraie adresse |
| « Trop de tentatives » | **KO** : l'API voit la même adresse pour tout le monde ; envoyez-moi le résultat |

Pour refaire le test, attendez 15 minutes (durée de la limite).

## Partie E : HSTS chez Cloudflare (en dernier)

### 13. Activer HSTS

À faire **seulement** quand les étapes 7, 9 et 11 sont bonnes : une fois activé, les navigateurs refusent tout accès
non chiffré à `kupanga-immo.com` **et à ses sous-domaines** pendant 6 mois, et ce réglage ne se défait pas
rapidement.

**SSL/TLS → Edge Certificates → HTTP Strict Transport Security (HSTS) → Enable HSTS** → cochez l'avertissement →

- **Max Age Header** : **6 months** ;
- **Apply HSTS policy to subdomains** : **activé** (`www`, `api`, `fichiers` sont tous en HTTPS) ;
- **Preload** : **désactivé** ;
- **No-Sniff Header** : **activé** ;
- **Save**.

```powershell
curl.exe -sI https://kupanga-immo.com/ | Select-String -Pattern 'strict-transport'
```

Attendu : `strict-transport-security: max-age=15552000; includeSubDomains` (Cloudflare remplace l'en-tête du
serveur).

## Résultat attendu à la fin de H3

- Le serveur ne répond plus qu'à Cloudflare, et seulement avec son certificat client (Authenticated Origin Pulls).
- Rien n'écoute en IPv6 ; le pare-feu se réapplique seul et suit la liste officielle de Cloudflare.
- Pas de cache pour l'API ni pour les liens signés ; les navigateurs respectent le cache décidé par le serveur.
- Front `v0.1.1` avec CSP, sans erreur dans la console.
- L'API voit la vraie adresse des visiteurs (limite de tentatives par personne, pas globale).
- HSTS actif chez Cloudflare, sous-domaines compris.

Envoyez-moi les sorties des étapes 8 et 9, et le résultat du test 12 (sans votre adresse IP).
