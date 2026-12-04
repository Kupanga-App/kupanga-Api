#!/bin/bash
# Met en service une version de l'API ou du front (H2). Installé sur le serveur en /usr/local/bin/kupanga-deployer
# (propriété de root, non modifiable par l'utilisateur deploiement).
#
# Appelé :
#   - par GitHub Actions, en SSH, avec la clé « deploiement » limitée à cette commande (authorized_keys :
#     command="/usr/local/bin/kupanga-deployer",restrict). La demande arrive dans SSH_ORIGINAL_COMMAND : « api v1.2.3 ».
#   - à la main sur le serveur : sudo -u deploiement kupanga-deployer api v1.2.3   (ou : … etat)
#
# Étapes : contrôle de la demande → téléchargement de l'image → démarrage → attente de l'état « healthy »
# → en cas d'échec, retour automatique à la version précédente. Une seule mise en service à la fois.
# Rien de secret n'est écrit sur la sortie (elle apparaît dans les journaux publics de GitHub Actions).
set -euo pipefail
umask 027

RACINE=/opt/kupanga
VERSIONS=$RACINE/versions.env
JOURNAL=$RACINE/journal-deploiements.log
ATTENTE_MAX=300   # secondes (premier démarrage de l'API : migrations Flyway)

compose() {
  docker compose -f "$RACINE/deploy/docker-compose-prod.yml" --project-directory "$RACINE/deploy" \
    --env-file "$RACINE/.env.prod" --env-file "$VERSIONS" "$@"
}

noter() { echo "$(date -u +%Y-%m-%dT%H:%M:%SZ) $*" | tee -a "$JOURNAL"; }

# ── Demande ────────────────────────────────────────────────────────────────────────────────────────────────────
DEMANDE=${SSH_ORIGINAL_COMMAND:-"$*"}
if [ "${#DEMANDE}" -gt 40 ]; then echo "Demande refusée" >&2; exit 2; fi
read -r SERVICE VERSION RESTE <<< "$DEMANDE" || true

if [ "${SERVICE:-}" = "etat" ] && [ -z "${VERSION:-}" ]; then
  cat "$VERSIONS" 2>/dev/null || echo "Aucune version en service"
  docker ps --filter "name=^kupanga-" --format '{{.Names}}\t{{.Status}}'
  exit 0
fi

case "${SERVICE:-}" in
  api)   VARIABLE=API_VERSION;   IMAGE=ghcr.io/kupanga-app/kupanga-api;   CONTENEUR=kupanga-api ;;
  front) VARIABLE=FRONT_VERSION; IMAGE=ghcr.io/kupanga-app/kupanga-front; CONTENEUR=kupanga-front ;;
  *) echo "Usage : api|front vX.Y.Z, ou etat" >&2; exit 2 ;;
esac
if ! [[ "${VERSION:-}" =~ ^v[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,4}$ ]] || [ -n "${RESTE:-}" ]; then
  echo "Version refusée (forme attendue : v1.2.3)" >&2
  exit 2
fi

# ── Une seule mise en service à la fois ────────────────────────────────────────────────────────────────────────
exec 9> "$RACINE/.deploiement.lock"
if ! flock -w 600 9; then echo "Une autre mise en service ne se termine pas" >&2; exit 3; fi

touch "$VERSIONS"
PRECEDENTE=$(sed -n "s/^${VARIABLE}=//p" "$VERSIONS")

ecrire_version() {
  local tmp
  tmp=$(mktemp "$RACINE/.versions.XXXXXX")
  grep -v "^${VARIABLE}=" "$VERSIONS" > "$tmp" || true
  echo "${VARIABLE}=$1" >> "$tmp"
  chmod 664 "$tmp"
  mv "$tmp" "$VERSIONS"
}

attendre_sante() {
  local debut etat redemarrages
  debut=$(date +%s)
  # Redémarrages déjà comptés avant cette mise en service (conteneur non recréé)
  redemarrages=$(docker inspect -f '{{.RestartCount}}' "$CONTENEUR" 2>/dev/null || echo 0)
  while true; do
    etat=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$CONTENEUR" 2>/dev/null || echo absent)
    # Un conteneur qui s'arrête et redémarre en boucle (restart: unless-stopped) est un échec
    if [ "$(docker inspect -f '{{.RestartCount}}' "$CONTENEUR" 2>/dev/null || echo 0)" != "$redemarrages" ]; then etat=redemarre; fi
    case "$etat" in
      healthy) return 0 ;;
      unhealthy|exited|dead|absent|redemarre) return 1 ;;
    esac
    if [ $(( $(date +%s) - debut )) -ge "$ATTENTE_MAX" ]; then return 1; fi
    sleep 5
  done
}

mettre_en_service() {
  ecrire_version "$1"
  compose up -d "$SERVICE" caddy && attendre_sante
}

noter "Demande : $SERVICE $VERSION (version en service : ${PRECEDENTE:-aucune})"
if ! docker pull -q "$IMAGE:$VERSION" > /dev/null; then
  noter "ÉCHEC : image $IMAGE:$VERSION introuvable"
  exit 4
fi

if mettre_en_service "$VERSION"; then
  noter "OK : $SERVICE $VERSION en service"
  docker image prune -af --filter "until=720h" > /dev/null 2>&1 || true
  exit 0
fi

# ── Échec : journaux gardés sur le serveur seulement, puis retour à la version précédente ──────────────────────
docker logs --tail 200 "$CONTENEUR" > "$RACINE/echec-$SERVICE-$VERSION.log" 2>&1 || true
noter "ÉCHEC : $SERVICE $VERSION ne démarre pas (journaux : $RACINE/echec-$SERVICE-$VERSION.log)"

if [ -n "$PRECEDENTE" ] && [ "$PRECEDENTE" != "$VERSION" ]; then
  if mettre_en_service "$PRECEDENTE"; then
    noter "RETOUR : $SERVICE revenu en $PRECEDENTE"
  else
    noter "RETOUR IMPOSSIBLE : $SERVICE $PRECEDENTE ne démarre pas non plus"
  fi
else
  noter "Pas de version précédente : $SERVICE reste arrêté ou en échec"
fi
exit 1
