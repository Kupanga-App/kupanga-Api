# H1 : préparer le serveur et passer le DNS chez Cloudflare

Serveur : VPS-1 OVHcloud, Ubuntu 26.04 LTS, `57.129.123.198`, utilisateur `ubuntu`, clé `~/.ssh/kupanga_ovh`.
Domaine : `kupanga-immo.com` (OVHcloud), DNS confié à Cloudflare (offre Free).

Durée : environ 1 h de manipulations, puis de quelques minutes à 24 h d'attente pour le DNS.

Règles pour toute la procédure :

- Copiez les commandes **une étape à la fois**. Après chaque étape « Vérifier », collez-moi la sortie si elle diffère de ce qui est attendu.
- **Gardez toujours une 2e fenêtre SSH ouverte** pendant les étapes 3 et 4 : si une erreur vous enferme dehors, cette fenêtre permet de réparer.
- En dernier recours, la **console KVM** de l'espace client OVHcloud (page du VPS, bouton « KVM ») donne toujours accès au serveur, même sans SSH.
- Ne collez jamais dans la conversation un mot de passe, une clé privée ou le contenu d'un certificat.

---

## Partie A : le serveur

### Étape 1. Se connecter et mettre à jour

Depuis PowerShell :

```
ssh -i ~/.ssh/kupanga_ovh ubuntu@57.129.123.198
```

Puis, sur le serveur :

```
sudo apt update && sudo apt full-upgrade -y
sudo apt install -y ca-certificates curl gnupg ufw fail2ban python3-systemd unattended-upgrades netcat-openbsd
sudo reboot
```

La connexion se ferme au redémarrage. Attendez une minute et reconnectez-vous.

**Vérifier** : `uptime` répond « up 1 min » ou presque.

### Étape 2. Mises à jour de sécurité automatiques

```
sudo dpkg-reconfigure -plow unattended-upgrades
```

Répondez **Oui** (« Yes »). Les correctifs de sécurité s'installeront seuls chaque jour.

**Vérifier** : `cat /etc/apt/apt.conf.d/20auto-upgrades` affiche deux lignes qui se terminent par `"1";`.

### Étape 3. SSH : clé seulement, pas de root

Ouvrez d'abord une **2e fenêtre PowerShell** et connectez-vous avec la même commande `ssh`. Laissez-la ouverte.

Dans la 1re fenêtre :

```
sudo tee /etc/ssh/sshd_config.d/00-kupanga.conf > /dev/null <<'EOF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin no
PubkeyAuthentication yes
AllowUsers ubuntu
MaxAuthTries 3
LoginGraceTime 30
X11Forwarding no
EOF
sudo sshd -t && sudo systemctl restart ssh
```

Le fichier commence par `00-` exprès : SSH garde la **première** valeur lue, et OVHcloud pose un fichier
`50-cloud-init.conf` qui réactive le mot de passe.

**Vérifier** :

```
sudo sshd -T | grep -Ei '^(passwordauthentication|kbdinteractiveauthentication|permitrootlogin|allowusers)'
```

Attendu : `passwordauthentication no`, `kbdinteractiveauthentication no`, `permitrootlogin no`, `allowusers ubuntu`.

Puis, depuis une **3e** fenêtre PowerShell, testez une nouvelle connexion avec la clé : elle doit marcher.
Et ce test doit **échouer** (« Permission denied (publickey) »), ce qui prouve que le mot de passe ne suffit plus :

```
ssh -o PubkeyAuthentication=no ubuntu@57.129.123.198
```

**Revenir en arrière** (depuis la 2e fenêtre restée ouverte) : `sudo rm /etc/ssh/sshd_config.d/00-kupanga.conf && sudo systemctl restart ssh`.

### Étape 4. Pare-feu

```
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw limit OpenSSH
sudo ufw allow 443/tcp
sudo ufw enable
```

Répondez `y`. Seuls SSH (22) et HTTPS (443) sont ouverts. Le port 443 sera restreint aux seules adresses de
Cloudflare à l'étape H3 (Docker contourne `ufw` pour ses propres ports, on le traitera à ce moment-là).

**Vérifier** : `sudo ufw status verbose` affiche `22/tcp LIMIT IN` et `443/tcp ALLOW IN` (en IPv4 et IPv6),
et une nouvelle connexion SSH marche toujours.

**Revenir en arrière** : `sudo ufw disable`.

### Étape 5. fail2ban (bannir les essais de connexion répétés)

```
sudo tee /etc/fail2ban/jail.d/kupanga.local > /dev/null <<'EOF'
[DEFAULT]
bantime = 1h
findtime = 10m
maxretry = 5
backend = systemd

[sshd]
enabled = true
EOF
sudo systemctl enable --now fail2ban
sudo systemctl restart fail2ban
```

**Vérifier** : `sudo fail2ban-client status sshd` affiche `Status for the jail: sshd`.

Si vous vous faites bannir vous-même : attendez 1 h, ou passez par la console KVM et tapez
`sudo fail2ban-client unban --all`.

### Étape 6. Mémoire d'appoint (swap de 2 Go)

```
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
echo 'vm.swappiness=10' | sudo tee /etc/sysctl.d/99-kupanga.conf
sudo sysctl --system > /dev/null
```

**Vérifier** : `free -h` affiche `Swap: 2.0Gi`.

### Étape 7. Docker

D'abord, vérifier que Docker publie déjà des paquets pour Ubuntu 26.04 :

```
. /etc/os-release && echo "$VERSION_CODENAME" && curl -fsS "https://download.docker.com/linux/ubuntu/dists/$VERSION_CODENAME/Release" | head -3
```

**Si la commande affiche quelques lignes (`Architectures`, `Components`, `Date`…)**, installez depuis le dépôt officiel de Docker :

```
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
. /etc/os-release
sudo tee /etc/apt/sources.list.d/docker.sources > /dev/null <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $VERSION_CODENAME
Components: stable
Signed-By: /etc/apt/keyrings/docker.asc
EOF
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

**Si la commande affiche une erreur 404**, Docker ne publie pas encore pour cette version : installez les paquets
d'Ubuntu à la place, et dites-le-moi :

```
sudo apt install -y docker.io docker-compose-v2
```

Ensuite, dans les deux cas :

```
sudo tee /etc/docker/daemon.json > /dev/null <<'EOF'
{
  "log-driver": "json-file",
  "log-opts": { "max-size": "10m", "max-file": "3" },
  "live-restore": true
}
EOF
sudo systemctl restart docker
sudo usermod -aG docker ubuntu
```

Déconnectez-vous (`exit`) et reconnectez-vous pour que le groupe `docker` soit pris en compte.

**Vérifier** :

```
docker --version && docker compose version && docker run --rm hello-world
```

Attendu : deux numéros de version, puis « Hello from Docker! ».

### Étape 8. Dossiers de l'application et accès sortants

```
sudo mkdir -p /opt/kupanga /etc/kupanga/certs /var/backups/kupanga
sudo chown ubuntu:ubuntu /opt/kupanga /var/backups/kupanga
sudo chmod 700 /etc/kupanga/certs
nc -vz smtp-relay.brevo.com 587
nc -vz ghcr.io 443
```

**Vérifier** : les deux `nc` répondent `succeeded` (le serveur peut joindre Brevo pour les e-mails et GitHub pour
les images).

### Étape 9. Sauvegarde automatique OVHcloud

Dans l'espace client OVHcloud, page du VPS : vérifiez que la **sauvegarde automatisée** est **activée** et notez
l'heure et la durée de conservation affichées.

### Fin de la partie A

Collez-moi la sortie de ce bilan :

```
lsb_release -ds; free -h | grep -i swap; sudo ufw status | head -8; sudo sshd -T | grep -Ei '^(passwordauthentication|permitrootlogin)'; sudo fail2ban-client status sshd | head -3; docker --version; docker compose version
```

---

## Partie B : le DNS chez Cloudflare

Le site n'existe pas encore : changer de DNS maintenant ne coupe rien, sauf, pendant quelques minutes au plus,
les redirections e-mail (`contact@` et les autres).

### Étape 10. Ajouter le domaine dans Cloudflare

1. Tableau de bord Cloudflare → **Add a domain** (ou « Ajouter un domaine ») → `kupanga-immo.com`.
2. Choisissez l'offre **Free** (tout en bas de la liste des offres).
3. Cloudflare importe les enregistrements DNS actuels d'OVHcloud. **Ne supprimez rien encore** : copiez-moi
   la liste affichée (type, nom, contenu, état du nuage orange ou gris). Je vous dirai lesquels garder.
4. Notez les **deux serveurs de noms** donnés par Cloudflare (du type `xxx.ns.cloudflare.com`). Ce ne sont pas
   des secrets.

### Étape 11. Ranger les enregistrements (avec moi)

Le résultat visé, une fois la liste revue ensemble :

| Type | Nom | Contenu | Proxy |
|---|---|---|---|
| A | `kupanga-immo.com` (`@`) | `57.129.123.198` | orange (proxifié) |
| A | `www` | `57.129.123.198` | orange |
| A | `api` | `57.129.123.198` | orange |
| A | `fichiers` | `57.129.123.198` | orange |
| MX | `@` | les serveurs `mx…mail.ovh.net` importés, mêmes priorités | (pas de proxy) |
| TXT | `@` | SPF : on le réécrira en H4 avec Brevo ; garder celui d'OVHcloud d'ici là | (pas de proxy) |

Les MX **doivent rester** : ce sont eux qui font marcher les redirections vers votre Gmail.

### Étape 12. Désactiver DNSSEC chez OVHcloud (avant de changer de DNS)

Espace client OVHcloud → Noms de domaine → `kupanga-immo.com` → **DNSSEC** → **Désactiver**.

Attendez que la désactivation soit effective. **Vérifier** (depuis PowerShell, sur votre PC) :

```
Resolve-DnsName kupanga-immo.com -Type DS -Server 1.1.1.1
```

Quand la commande ne renvoie **plus** d'enregistrement `DS` (souvent moins d'une heure, parfois jusqu'à 24 h),
passez à l'étape 13. Changer de DNS avec DNSSEC encore actif rendrait le domaine injoignable.

### Étape 13. Confier le DNS à Cloudflare

Espace client OVHcloud → `kupanga-immo.com` → onglet **Serveurs DNS** → **Modifier les serveurs DNS** →
choisissez « Utiliser mes serveurs DNS » (ou équivalent) → remplacez `dns17.ovh.net` et `ns17.ovh.net` par les
**deux serveurs Cloudflare** notés à l'étape 10 → validez.

Puis, dans Cloudflare, cliquez sur **Check nameservers**. Le domaine passe à l'état **Active** en quelques minutes à
24 h ; Cloudflare envoie un e-mail à ce moment-là.

**Vérifier** (PowerShell) :

```
Resolve-DnsName kupanga-immo.com -Type NS -Server 1.1.1.1
```

Attendu : les deux serveurs `*.ns.cloudflare.com`. Puis envoyez un e-mail de test à `contact@kupanga-immo.com`
depuis une autre adresse : il doit toujours arriver dans votre Gmail.

**Revenir en arrière** : remettre `dns17.ovh.net` et `ns17.ovh.net` chez OVHcloud.

### Étape 14. HTTPS dans Cloudflare

Une fois le domaine **Active** :

1. **SSL/TLS → Overview** : mode **Full (strict)**.
2. **SSL/TLS → Edge Certificates** : **Always Use HTTPS** activé ; **Minimum TLS Version** : 1.2.
   Ne touchez pas encore à **HSTS** : on l'activera en H3, une fois le site vérifié.
3. **SSL/TLS → Origin Server → Create Certificate** : clé **RSA (2048)**, noms `kupanga-immo.com` et
   `*.kupanga-immo.com`, durée **15 ans** → **Create**.

Cloudflare affiche alors le certificat et sa **clé privée**. La clé n'est montrée **qu'une seule fois**.
Copiez-les directement sur le serveur, sans les enregistrer sur votre PC :

```
sudo nano /etc/kupanga/certs/origine.pem
```

Collez le **certificat** (de `-----BEGIN CERTIFICATE-----` à `-----END CERTIFICATE-----`), enregistrez
(Ctrl+O, Entrée) et quittez (Ctrl+X). Puis :

```
sudo nano /etc/kupanga/certs/origine.key
```

Collez la **clé privée** (de `-----BEGIN PRIVATE KEY-----` à `-----END PRIVATE KEY-----`), enregistrez et quittez.

```
sudo chmod 600 /etc/kupanga/certs/origine.key && sudo chmod 644 /etc/kupanga/certs/origine.pem
sudo openssl x509 -in /etc/kupanga/certs/origine.pem -noout -subject -enddate
sudo openssl rsa -in /etc/kupanga/certs/origine.key -check -noout
```

**Vérifier** : la 1re commande affiche `CloudFlare Origin Certificate` et une date de fin vers 2041 ;
la 2e affiche `RSA key ok`.

Si la clé a été perdue avant d'être copiée : **Revoke** sur ce certificat dans Cloudflare, puis recommencez le 3.

### Étape 15 (facultative, plus tard). Réactiver DNSSEC, par Cloudflare cette fois

Cloudflare → **DNS → Settings → DNSSEC → Enable** : Cloudflare donne un enregistrement `DS` à recopier dans
l'espace client OVHcloud (DNSSEC → ajouter un enregistrement DS). On pourra le faire en fin de sprint.

---

## Résultat attendu à la fin de H1

- Serveur à jour, mises à jour de sécurité automatiques, SSH par clé seule, pas de root, pare-feu 22 + 443, fail2ban,
  swap de 2 Go, Docker et Compose installés, dossiers `/opt/kupanga`, `/etc/kupanga/certs`, `/var/backups/kupanga`.
- Domaine actif chez Cloudflare (offre Free), quatre enregistrements `A` proxifiés, MX d'OVHcloud conservés,
  redirections e-mail toujours fonctionnelles.
- Cloudflare en **Full (strict)**, certificat d'origine installé sur le serveur.
- Le site répond une **erreur 521 ou 522** de Cloudflare : c'est normal, rien n'écoute encore sur le serveur. C'est
  l'étape H2 qui installera l'application.
