# H2, partie C : mettre en ligne la première version

L'API d'abord (elle crée la base et le stockage), le front ensuite. Comptez environ 45 minutes, dont la moitié à
attendre GitHub.

Les blocs `powershell` se tapent **sur le PC**, les blocs `bash` **sur le serveur** (fenêtre
`ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198`). Tout le reste se fait sur **github.com**.

### 1. Enregistrer le code de l'API (commit)

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
git add -A
git status
```

Relisez la liste avant de valider. Elle doit contenir `deploy/`, `.github/workflows/livraison.yml`,
`revenir-version.yml`, `VersionController.java`, etc., et **jamais** `.env.dev`, `.env.prod`, un fichier `.key`
ou `.pem`, ni le dossier `docs/` (ils sont ignorés par git). En cas de doute, envoyez-moi la sortie de
`git status`.

```powershell
git commit -m "H2 : livraison par étiquette (ghcr.io, validation manuelle, retour automatique), pile de production, route /version, procédures de mise en service"
git push origin main
```

### 2. Attendre les tests de l'API

Sur GitHub : dépôt **Kupanga-App/kupanga-Api** → onglet **Actions** → l'exécution **CI Kupanga** de votre commit.
Attendez la coche **verte** (≈ 10 min). Si elle est rouge : ouvrez l'étape en rouge et envoyez-moi son texte.

### 3. Enregistrer le code du front

```powershell
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
git add -A
git status
```

Attendu : `Dockerfile`, `nginx.conf`, `.dockerignore`, `.gitattributes`, `.github/workflows/livraison.yml` et
`revenir-version.yml`, l'ancien `deploy.yml` **supprimé**, `src/app/core/version/`, `versions.component`, etc.

```powershell
git commit -m "H2 : image Docker nginx, livraison par étiquette, API sur api.kupanga-immo.com, version affichée dans Compte et les pages légales"
git push origin main
```

Rien ne se lance sur GitHub à ce moment : les tests du front tournent à la livraison (étape 9).

### 4. Étiquette v0.1.0 de l'API

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
git tag v0.1.0
git push origin v0.1.0
```

Sur GitHub : **kupanga-Api → Actions → Livraison API** → l'exécution **v0.1.0**. Elle enchaîne trois blocs :

| Bloc | Durée | Ce qu'il fait |
|---|---|---|
| **Tests** | ≈ 10 min | les mêmes tests que la CI |
| **Image v0.1.0** | ≈ 4 min | construit et publie `ghcr.io/kupanga-app/kupanga-api:v0.1.0` |
| **Mise en service v0.1.0** | attend | votre accord (étape 6) |

### 5. Rendre l'image de l'API publique (une seule fois)

Dès que **Image v0.1.0** est verte. GitHub crée l'image en **privé** ; le serveur ne pourrait pas la télécharger.

1. Ouvrez **github.com/orgs/Kupanga-App/packages** (ou : page de l'organisation → onglet **Packages**).
2. Cliquez sur **kupanga-api**.
3. À droite : **Package settings**.
4. Tout en bas, **Danger Zone** → **Change visibility** → **Public** → tapez `kupanga-api` pour confirmer →
   **I understand the consequences, change package visibility**.

Les images ne contiennent aucun secret : tout passe par `/opt/kupanga/.env.prod` sur le serveur.

**Contrôle** (PC, sans être connecté) :

```powershell
docker manifest inspect ghcr.io/kupanga-app/kupanga-api:v0.1.0 > $null; if ($?) { "OK : image publique" }
```

(Si Docker Desktop n'est pas lancé, ouvrez simplement la page du paquet dans une fenêtre de navigation privée :
elle doit s'afficher.)

### 6. Approuver la mise en service de l'API

Revenez sur l'exécution **Livraison API v0.1.0**. Un bandeau jaune indique **Waiting for review**.

1. **Review deployments**.
2. Cochez **production**.
3. **Approve and deploy**.

Ouvrez le bloc **Mise en service v0.1.0** → étape **Mise en service sur le serveur**. Le premier démarrage dure 2 à
5 minutes (téléchargement de PostgreSQL, Redis, RustFS, création de la base). Attendu à la fin :

```
… Demande : api v0.1.0 (version en service : aucune)
… OK : api v0.1.0 en service
```

Puis l'étape **Vérification publique** : `https://api.kupanga-immo.com/version répond v0.1.0`.

Vérifiez vous-même dans le navigateur : **https://api.kupanga-immo.com/version** → `{"version":"v0.1.0"}`.

À ce stade, **https://kupanga-immo.com** répond une erreur 502 : normal, le front n'est pas encore en service.

### 7. Si la mise en service de l'API échoue

| Message dans GitHub | Cause | Que faire |
|---|---|---|
| `ÉCHEC : image … introuvable` | image encore privée | étape 5, puis **Re-run jobs → Re-run failed jobs** (et réapprouver) |
| `Permission denied (publickey)` | secret `DEPLOY_SSH_KEY` faux | recoller la clé privée (H2, étape 3 C), relancer |
| `Host key verification failed` | secret `DEPLOY_KNOWN_HOSTS` faux | recoller l'empreinte (H2, étape 2), relancer |
| `L'étiquette doit désigner un commit de main` | étiquette posée avant le `push` de main | voir ci-dessous |
| `… ne démarre pas (journaux : …)` | l'API refuse de démarrer | voir ci-dessous |

**Étiquette posée trop tôt** (l'image n'a pas été publiée, on peut réutiliser `v0.1.0`) :

```powershell
git push origin main
git push origin :refs/tags/v0.1.0
git tag -f v0.1.0
git push origin v0.1.0
```

**L'API ne démarre pas** : sur le serveur,

```bash
sudo tail -n 60 /opt/kupanga/echec-api-v0.1.0.log
sudo -u deploiement kupanga-deployer etat
```

Relisez la sortie (elle ne doit contenir ni mot de passe ni clé ; Spring n'en écrit pas) et envoyez-la-moi. Après
correction, il faudra une nouvelle étiquette (`v0.1.1`) : une version publiée ne se reconstruit jamais.

Pour **relancer seulement la mise en service** (l'image existe déjà) : sur l'exécution, **Re-run jobs → Re-run
failed jobs**, jamais « Re-run all jobs » (la construction refuserait de remplacer l'image).

### 8. Étiquette v0.1.0 du front

```powershell
cd C:\Users\Leclerc\Workflow\FrontEnd\Angular\kupanga-front
git tag v0.1.0
git push origin v0.1.0
```

**kupanga-front → Actions → Livraison front → v0.1.0** : **Tests et construction** (≈ 4 min), **Image v0.1.0** (≈ 3 min), puis
**Mise en service** qui attend.

### 9. Rendre l'image du front publique, puis approuver

Comme aux étapes 5 et 6, avec le paquet **kupanga-front** :

1. **github.com/orgs/Kupanga-App/packages → kupanga-front → Package settings → Change visibility → Public**
   (taper `kupanga-front`).
2. Exécution **Livraison front v0.1.0** → **Review deployments** → **production** → **Approve and deploy**.

Attendu dans **Mise en service sur le serveur** : `OK : front v0.1.0 en service` (moins d'une minute).

### 10. Vérifications

Dans le navigateur :

| Adresse | Attendu |
|---|---|
| https://kupanga-immo.com | page d'accueil de Kupanga |
| https://www.kupanga-immo.com | redirige vers https://kupanga-immo.com |
| http://kupanga-immo.com | redirige vers https://kupanga-immo.com |
| https://api.kupanga-immo.com/version | `{"version":"v0.1.0"}` |
| https://kupanga-immo.com/conditions, en bas de page | `Version : application v0.1.0 · serveur v0.1.0` |
| https://api.kupanga-immo.com/backoffice/login | connexion avec `admin@kupanga-immo.com` et le mot de passe noté à l'étape 7 de H2 ; `Version v0.1.0` en bas du menu |

Depuis le PC (les fichiers sont en lecture seule depuis Internet) :

```powershell
curl.exe -s -o NUL -w "%{http_code}`n" -X PUT https://fichiers.kupanga-immo.com/x
```

Attendu : `405`.

Sur le serveur :

```bash
sudo -u deploiement kupanga-deployer etat
cat /opt/kupanga/journal-deploiements.log
free -h
```

Attendu : `API_VERSION=v0.1.0` et `FRONT_VERSION=v0.1.0` ; `kupanga-front`, `kupanga-api`, `kupanga-db`,
`kupanga-redis` en `Up … (healthy)`, `kupanga-caddy` et `kupanga-stockage` en `Up` ; il reste de la
mémoire disponible (`available` au-dessus de 1 Gi).

Envoyez-moi ces trois sorties : elles ne contiennent rien de secret.

### 11. Ce qui ne marche pas encore (normal)

- **E-mails** (inscription, mot de passe oublié) : rien ne part avant H4 (Brevo). Une inscription reste « non
  confirmée ». **N'invitez personne avant H4.**
- **Connexion Google** : l'adresse `https://kupanga-immo.com` doit d'abord être autorisée dans Google Cloud (H6).
- **Supervision** (UptimeRobot, Sentry, healthchecks.io) : H6.

Quand l'étape 10 est bonne, **H2 est terminée** : prochaine étape **H3** (pare-feu Docker, IP réelle, réglages
Cloudflare).
