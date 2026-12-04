#!/bin/bash
# Crée /opt/kupanga/.env.prod sur le serveur avec des secrets tirés au hasard (H2). À lancer une seule fois :
#   sudo bash /opt/kupanga/deploy/generer-env.sh
# Refuse d'écraser un fichier existant. Le mot de passe du back-office est affiché une seule fois : le noter dans
# un gestionnaire de mots de passe. SMTP et Sentry sont complétés plus tard (H4, H6) avec : sudo nano /opt/kupanga/.env.prod
set -euo pipefail

FICHIER=/opt/kupanga/.env.prod
if [ -e "$FICHIER" ]; then
  echo "$FICHIER existe déjà : rien n'est modifié." >&2
  exit 1
fi

alea() { openssl rand -hex "$1"; }
ADMIN_PASSWORD=$(alea 16)

umask 077
cat > "$FICHIER" <<FIN
# Généré le $(date -u +%Y-%m-%d) par generer-env.sh. Secret : ne jamais copier ce fichier hors du serveur.
DOMAINE=kupanga-immo.com

POSTGRES_DB=kupanga
POSTGRES_USER=kupanga
POSTGRES_PASSWORD=$(alea 24)

REDIS_PASSWORD=$(alea 24)

RUSTFS_ROOT_USER=root-$(alea 6)
RUSTFS_ROOT_PASSWORD=$(alea 24)
STOCKAGE_ACCESS_KEY=kupanga-app
STOCKAGE_SECRET_KEY=$(alea 24)

JWT_SECRET_KEY=$(openssl rand -base64 48 | tr -d '\n')

ADMIN_EMAIL=admin@kupanga-immo.com
ADMIN_PASSWORD=$ADMIN_PASSWORD

GOOGLE_CLIENT_ID=259313207607-eh77jnr12h67arnr0o4n53kndb81lvg4.apps.googleusercontent.com

SMTP_HOST=smtp-relay.brevo.com
SMTP_PORT=587
SMTP_USERNAME=
SMTP_PASSWORD=
EMAIL_EXPEDITEUR=noreply@kupanga-immo.com
EMAIL_NOM_EXPEDITEUR=Kupanga
EMAIL_REPONDRE_A=contact@kupanga-immo.com

SENTRY_DSN=
FIN

chown root:deploiement "$FICHIER"
chmod 640 "$FICHIER"
echo "Fichier créé : $FICHIER (lisible par root et le groupe deploiement)."
echo
echo "Mot de passe du back-office (affiché une seule fois, à noter maintenant) :"
echo "  $ADMIN_PASSWORD"
