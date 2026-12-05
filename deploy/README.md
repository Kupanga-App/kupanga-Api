# Déploiement de Kupanga (pilote)

Serveur : VPS-1 OVHcloud (Francfort), Ubuntu 26.04 LTS. Domaine : `kupanga-immo.com`, DNS chez Cloudflare (offre Free).

```
Visiteurs ──HTTPS──> Cloudflare (DNS, proxy, HTTPS) ──HTTPS, certificat d'origine──> VPS : Caddy (seul port 443)
                                                                                     ├── kupanga-immo.com     → front Angular
                                                                                     ├── api.kupanga-immo.com → API Spring Boot
                                                                                     └── fichiers.…           → RustFS
                                                                         réseau interne : PostgreSQL + PostGIS, Redis
```

- E-mails : redirections OVHcloud (`contact@`, `noreply@`, `dmarc@`, `support@`, `admin@` → Gmail) ; envois de l'application par Brevo depuis `noreply@`.
- Sauvegardes : sauvegarde automatique OVHcloud du VPS + copie quotidienne de la base sur le VPS (7 jours) + copie hebdomadaire sur le PC.
- Images Docker construites par GitHub Actions (`ghcr.io/kupanga-app/…`), jamais sur le VPS.
- Aucun secret dans ce dossier : `.env.prod`, certificat et clé restent sur le serveur.

## Procédures

1. [`runbooks/01-preparer-serveur.md`](runbooks/01-preparer-serveur.md) : serveur durci, DNS chez Cloudflare, certificat d'origine (H1).
   Puis [`runbooks/01b-https-et-controles.md`](runbooks/01b-https-et-controles.md) : HTTPS chez Cloudflare, certificat vérifié et contrôles avant la première version.
2. [`runbooks/02-mise-en-service.md`](runbooks/02-mise-en-service.md) : utilisateur `deploiement`, secrets du serveur,
   environnement GitHub `production`, première version (H2).
   Puis [`runbooks/02c-premiere-version.md`](runbooks/02c-premiere-version.md) : première version, écran par écran (H2, partie C).
3. [`runbooks/03-durcir.md`](runbooks/03-durcir.md) : port 443 réservé à Cloudflare (pare-feu Docker, Authenticated Origin Pulls), cache Cloudflare, CSP du front, IP réelle, HSTS (H3).
4. [`runbooks/04-emails.md`](runbooks/04-emails.md) : e-mails de l'application par le relais SMTP de Brevo, domaine authentifié (SPF, DKIM, DMARC), tests de délivrabilité (H4).
5. [`runbooks/05-mise-en-service.md`](runbooks/05-mise-en-service.md) : Sentry, healthchecks.io (`surveillance/`), UptimeRobot, connexion Google sur le domaine, livraisons, retour arrière, recette « prêt pour le pilote » (H6).

## Fichiers

| Fichier | Rôle |
|---|---|
| `docker-compose-prod.yml` | Caddy, front, API, PostgreSQL + PostGIS, Redis, RustFS (+ création du compte de service) |
| `Caddyfile` | entrée HTTPS, redirection `www`, fichiers en lecture seule, IP du visiteur transmise à l'API |
| `deployer.sh` | `/usr/local/bin/kupanga-deployer` : met en service `api` ou `front` en version `vX.Y.Z`, revient à la précédente en cas d'échec |
| `generer-env.sh` | crée `/opt/kupanga/.env.prod` sur le serveur, secrets tirés au hasard |
| `.env.prod.exemple` | liste des variables (valeurs factices) |
| `stockage/` | compte de service S3 limité aux 6 buckets de Kupanga |
| `pare-feu/` | `/usr/local/sbin/kupanga-pare-feu` + unités systemd : port 443 réservé aux adresses de Cloudflare (chaîne `DOCKER-USER`), liste relue chaque semaine |
| `surveillance/` | `/usr/local/sbin/kupanga-surveillance` + timer systemd (10 min) : disque, mémoire, conteneurs, pare-feu ; ping healthchecks.io (adresse secrète dans `/etc/kupanga/healthchecks-url`) ; `kupanga-etat.sh` → `/usr/local/bin/kupanga-etat` : état en lecture seule (mémoire, disque, conteneurs, volumes), utilisable par un compte de consultation via une règle sudoers limitée |
| `cloudflare/origin-pull-ca.pem` | autorité publique de Cloudflare pour Authenticated Origin Pulls (valable jusqu'au 2029-11-01) |

Sur le serveur : `/opt/kupanga/deploy` (ce dossier, à root), `/opt/kupanga/.env.prod` (secrets),
`/opt/kupanga/versions.env` (versions en service), `/opt/kupanga/journal-deploiements.log`.

## Livrer une version

`git tag v0.2.0 && git push origin v0.2.0` dans le dépôt de l'API ou du front → GitHub teste et construit l'image →
**Approve** dans l'environnement `production` → mise en service. Retour arrière : workflow « Revenir à une version ».
La version en service s'affiche dans Compte, en bas des pages légales et du menu du back-office (`GET /version`).
