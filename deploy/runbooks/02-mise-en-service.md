# H2 — Mise en service par étiquette

Une étiquette Git `vX.Y.Z` = une version = une mise en service. GitHub teste, construit l'image, puis **attend votre
« Approve »** avant de la mettre en service sur le serveur. Si la nouvelle version ne démarre pas, le serveur revient
seul à la précédente. L'API et le front ont chacun leurs versions.

```
git tag v0.1.0 → tests → image ghcr.io/kupanga-app/… :v0.1.0 → [Approve] → SSH → kupanga-deployer → santé OK
                                                                                     └─ sinon : version précédente
```

**Ce qu'il faut avant** : H1 terminé (Cloudflare actif, étape 14 faite : certificat d'origine dans
`/etc/kupanga/certs/`). Les parties A et B peuvent se faire avant.

**Règles** : la clé privée de déploiement ne quitte votre PC que pour être collée dans GitHub ; aucun secret ne
passe dans la conversation ; les secrets du serveur sont tirés au hasard **sur le serveur**.

---

## Partie A — Sur votre PC et sur GitHub

### 1. Créer la clé de déploiement (PC, PowerShell)

```powershell
ssh-keygen -t ed25519 -f $HOME\.ssh\kupanga_deploiement -C "github-actions-kupanga"
```

Appuyez deux fois sur Entrée (pas de phrase de passe : GitHub l'utilise sans vous). Deux fichiers sont créés :
`kupanga_deploiement` (privée, secrète) et `kupanga_deploiement.pub` (publique).

### 2. Relever l'empreinte du serveur (PC, PowerShell)

On reprend la clé du serveur déjà enregistrée par vos connexions `ubuntu` (le `ssh-keyscan` de Windows ne sait pas
négocier avec OpenSSH 10 : « unsupported KEX method ») :

```powershell
ssh-keygen -F 57.129.123.198 | Select-String 'ssh-ed25519' | ForEach-Object { $_.Line } | Out-File -Encoding ascii $HOME\.ssh\kupanga_hote.txt
ssh-keygen -lf $HOME\.ssh\kupanga_hote.txt
```

La 2e commande doit afficher une seule ligne `256 SHA256:… (ED25519)` avec **`SHA256:3toh9AR6Vn7exMQ437YQbD5WDziZmyL4t4OtXT6j/k4`** (empreinte notée en H1). Si ce
n'est pas exactement celle-là, arrêtez-vous et dites-le-moi.

### 3. Créer l'environnement « production » (deux fois : kupanga-Api puis kupanga-front)

Sur GitHub, dans le dépôt : **Settings → Environments → New environment** → nom `production` → **Configure
environment**. Quatre réglages, A à D :

**A. Required reviewers** : cochez, ajoutez votre compte. Laissez « Prevent self-review » décoché (vous approuvez
vos propres versions).

**B. Deployment branches and tags** : choisissez **Selected branches and tags**, puis **Add deployment branch or tag
rule** deux fois : type **Tag** avec le motif `v*`, puis type **Branch** avec le motif `main` (pour « Revenir à une
version », lancé depuis main).

**C. Environment secrets → Add environment secret**, deux secrets :

`DEPLOY_SSH_KEY` = la clé **privée**. Pour la copier sans l'afficher, puis la coller dans la case (Ctrl+V) :

```powershell
Get-Content $HOME\.ssh\kupanga_deploiement -Raw | Set-Clipboard
```

`DEPLOY_KNOWN_HOSTS` = l'empreinte du serveur de l'étape 2 :

```powershell
Get-Content $HOME\.ssh\kupanga_hote.txt -Raw | Set-Clipboard
```

**D. Environment variables → Add environment variable** : `DEPLOY_HOST` = `57.129.123.198`.

Faites A à D dans **kupanga-Api**, puis **les mêmes A à D** dans **kupanga-front** (même clé, même empreinte, même
adresse : il n'y a qu'un serveur).

### 4. Ménage des anciens secrets (facultatif, à tout moment)

- kupanga-Api : **Settings → Secrets and variables → Actions** → supprimez `RENDER_DEPLOY_HOOK`.
- kupanga-front : supprimez les secrets FTP de Hostinger (l'ancien `deploy.yml` est retiré).

---

## Partie B — Sur le serveur

Les blocs `bash` se tapent **sur le serveur**, dans la fenêtre ouverte par `ssh -i $HOME\.ssh\kupanga_ovh ubuntu@57.129.123.198` (invite `ubuntu@vps-65c6f530:~$`). Les blocs `powershell` se tapent **sur le PC**, dans une autre fenêtre PowerShell.

### 5. Créer l'utilisateur `deploiement`

```bash
sudo adduser --system --group --shell /bin/bash --home /home/deploiement deploiement
sudo usermod -aG docker deploiement
id deploiement
```

`id` doit afficher les groupes `deploiement` et `docker`. Cet utilisateur n'a ni mot de passe ni `sudo`.

### 6. Copier les fichiers de déploiement

Sur le **PC**, dans PowerShell, depuis le dossier du dépôt de l'API :

```powershell
cd C:\Users\Leclerc\Workflow\BackEnd\Java\SpringBoot\Kupanga\kupanga-Api
scp -i $HOME\.ssh\kupanga_ovh -r deploy ubuntu@57.129.123.198:/tmp/kupanga-deploy
```

Puis **sur le serveur** (fenêtre `ssh`, invite `ubuntu@vps-65c6f530:~$` ; dans PowerShell, `sudo` est refusé) :

```bash
sudo rm -rf /opt/kupanga/deploy
sudo mv /tmp/kupanga-deploy /opt/kupanga/deploy
sudo rm -f /opt/kupanga/deploy/.env.prod.exemple
sudo chown -R root:root /opt/kupanga/deploy
sudo chmod -R u=rwX,go=rX /opt/kupanga/deploy
sudo install -o root -g root -m 755 /opt/kupanga/deploy/deployer.sh /usr/local/bin/kupanga-deployer
sudo chown root:deploiement /opt/kupanga
sudo chmod 775 /opt/kupanga
ls -l /opt/kupanga /opt/kupanga/deploy /usr/local/bin/kupanga-deployer
```

### 7. Créer les secrets du serveur

```bash
sudo bash /opt/kupanga/deploy/generer-env.sh
```

Le script affiche **une seule fois** le mot de passe du back-office : notez-le tout de suite dans votre gestionnaire
de mots de passe (ne me l'envoyez pas). Les autres secrets (base, Redis, stockage, jetons) restent dans
`/opt/kupanga/.env.prod`, que personne n'a besoin de lire. Les cases SMTP restent vides jusqu'à H4.

Vérification (n'affiche que les noms, pas les valeurs) :

```bash
sudo cut -d= -f1 /opt/kupanga/.env.prod | grep -v '^#' | grep -v '^$'
sudo ls -l /opt/kupanga/.env.prod /etc/kupanga/certs
```

Attendu : `-rw-r----- root deploiement … .env.prod`, et `origine.pem` + `origine.key` dans `/etc/kupanga/certs`.

### 8. Autoriser la clé de GitHub, limitée à la mise en service

Sur le **PC**, affichez la clé **publique** (elle n'est pas secrète) :

```powershell
Get-Content $HOME\.ssh\kupanga_deploiement.pub
```

Sur le **serveur**, remplacez `COLLER_ICI_LA_CLE_PUBLIQUE` par la ligne entière affichée
(`ssh-ed25519 AAAA… github-actions-kupanga`), en gardant les apostrophes :

```bash
CLE='COLLER_ICI_LA_CLE_PUBLIQUE'
sudo install -d -m 755 -o root -g root /home/deploiement/.ssh
echo "command=\"/usr/local/bin/kupanga-deployer\",restrict $CLE" | sudo tee /home/deploiement/.ssh/authorized_keys
sudo chmod 644 /home/deploiement/.ssh/authorized_keys
```

Avec cette ligne, la clé ne peut **que** lancer `kupanga-deployer` (pas de terminal, pas de transfert, pas d'autre
commande). Le fichier appartient à root : l'utilisateur `deploiement` ne peut pas le modifier.

### 9. Ouvrir SSH à `deploiement`

```bash
sudo sed -i 's/^AllowUsers ubuntu$/AllowUsers ubuntu deploiement/' /etc/ssh/sshd_config.d/00-kupanga.conf
grep AllowUsers /etc/ssh/sshd_config.d/00-kupanga.conf
sudo sshd -t && sudo systemctl reload ssh
```

Attendu : `AllowUsers ubuntu deploiement`, aucune erreur.

Test depuis le **PC** (gardez votre session `ubuntu` ouverte à côté) :

```powershell
ssh -i $HOME\.ssh\kupanga_deploiement deploiement@57.129.123.198 etat
ssh -i $HOME\.ssh\kupanga_deploiement deploiement@57.129.123.198 bash
```

Attendu : la 1re affiche `Aucune version en service` ; la 2e affiche `Usage : api|front vX.Y.Z, ou etat` (la clé ne
donne pas de terminal).

---

## Partie C — Première version

Procédure détaillée, écran par écran : [`02c-premiere-version.md`](02c-premiere-version.md) (commits, étiquette
`v0.1.0` de l'API, image rendue publique, validation, puis le front, vérifications et cas d'échec). Avant de
commencer, finir H1 et faire les contrôles de [`01b-https-et-controles.md`](01b-https-et-controles.md).

---

## Au quotidien

**Nouvelle version** : `git tag vX.Y.Z` → `git push origin vX.Y.Z` → **Approve**. Numérotation : `v0.1.1` pour une
correction, `v0.2.0` pour une nouveauté. Une étiquette déjà publiée ne peut pas être reconstruite : en cas d'erreur,
passez à la suivante.

**Revenir à une version** : **Actions → Revenir à une version de l'API** (ou du front) → **Run workflow** → saisir
`v0.1.0` → **Approve**. Rien n'est reconstruit. Attention : si la version plus récente a modifié la base (nouvelle
migration Flyway qui supprime ou rend obligatoire une colonne), l'ancienne API peut refuser de démarrer ; le retour
n'est sûr qu'entre versions sans changement de base, ou avec des migrations seulement additives.

**En cas d'échec au démarrage** : la version précédente est remise seule ; les journaux de l'échec sont sur le
serveur, jamais dans GitHub :

```bash
ls /opt/kupanga/echec-*.log
docker logs --tail 100 kupanga-api
```

**Changer un fichier de `deploy/`** (Caddyfile, compose) : refaire l'étape 6, puis

```bash
docker restart kupanga-caddy                                   # Caddyfile
cd /opt/kupanga/deploy && sudo docker compose -f docker-compose-prod.yml \
  --env-file ../.env.prod --env-file ../versions.env up -d    # compose
```

**À savoir** : l'utilisateur `deploiement` est dans le groupe `docker`, ce qui revient à des droits d'administrateur
sur le serveur. Ce qui le protège : sa clé ne peut lancer que `kupanga-deployer` (versions contrôlées), et GitHub ne
l'utilise qu'après votre « Approve ».
