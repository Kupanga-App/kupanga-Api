#!/bin/bash
# Surveillance du serveur de Kupanga (H6) : toutes les 10 minutes (timer systemd), vérifie le disque, la mémoire et
# les conteneurs, puis prévient healthchecks.io :
#   - tout va bien      → ping de l'adresse du contrôle (healthchecks.io ne dit rien) ;
#   - un problème       → ping « /fail » avec la liste des problèmes (healthchecks.io envoie un e-mail) ;
#   - serveur arrêté    → plus aucun ping (healthchecks.io envoie un e-mail après le délai de grâce).
# Installé en /usr/local/sbin/kupanga-surveillance. Adresse du contrôle (secrète : quiconque la connaît peut faire
# croire que tout va bien) dans /etc/kupanga/healthchecks-url, root, 600, jamais dans le dépôt.
#
#   sudo kupanga-surveillance            contrôle et ping
#   sudo kupanga-surveillance --essai    contrôle seulement, affiche le résultat, aucun ping
#   sudo SEUIL_DISQUE=1 kupanga-surveillance   simule une alerte (disque « plein ») pour tester l'e-mail
set -uo pipefail

FICHIER_URL=/etc/kupanga/healthchecks-url
SEUIL_DISQUE=${SEUIL_DISQUE:-80}         # % d'occupation de / au-delà duquel on alerte
SEUIL_MEMOIRE_MO=${SEUIL_MEMOIRE_MO:-200}    # Mo disponibles en dessous desquels on alerte
CONTENEURS="kupanga-caddy kupanga-front kupanga-api kupanga-db kupanga-redis kupanga-stockage"

problemes=()

disque=$(df --output=pcent / | tail -n 1 | tr -dc '0-9')
[ "${disque:-100}" -lt "$SEUIL_DISQUE" ] || problemes+=("disque / occupé à ${disque} % (seuil ${SEUIL_DISQUE} %)")

memoire=$(awk '/^MemAvailable:/ {print int($2 / 1024)}' /proc/meminfo)
[ "${memoire:-0}" -ge "$SEUIL_MEMOIRE_MO" ] || problemes+=("mémoire disponible ${memoire} Mo (seuil ${SEUIL_MEMOIRE_MO} Mo)")

for c in $CONTENEURS; do
  etat=$(docker inspect -f '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}}' "$c" 2> /dev/null) \
    || { problemes+=("$c absent"); continue; }
  case "$etat" in
    "running healthy" | "running -") ;;
    "running starting") ;;   # démarrage en cours (mise en service) : pas une panne
    *) problemes+=("$c : $etat") ;;
  esac
done

systemctl is-active --quiet kupanga-pare-feu.service || problemes+=("pare-feu kupanga-pare-feu inactif : port 443 ouvert sans Cloudflare")

if [ ${#problemes[@]} -eq 0 ]; then
  rapport="OK : disque ${disque} %, mémoire disponible ${memoire} Mo, conteneurs en service"
  suffixe=""
else
  rapport=$(printf '%s\n' "${problemes[@]}")
  suffixe="/fail"
fi

if [ "${1:-}" = "--essai" ]; then
  echo "$rapport"
  exit 0
fi

if [ ! -r "$FICHIER_URL" ]; then
  logger -t kupanga-surveillance -- "adresse healthchecks.io absente ($FICHIER_URL) : rien n'est envoyé"
  echo "$rapport"
  exit 0
fi
url=$(head -n 1 "$FICHIER_URL" | tr -d '[:space:]')
case "$url" in
  https://hc-ping.com/*) ;;
  *) logger -t kupanga-surveillance -- "adresse healthchecks.io refusée (doit commencer par https://hc-ping.com/)"; exit 1 ;;
esac

[ -z "$suffixe" ] || logger -t kupanga-surveillance -- "problème : $(echo "$rapport" | tr '\n' ';')"
# Adresse passée par une configuration lue sur l'entrée standard : jamais visible dans la liste des processus (ps)
curl -fsS -m 10 --retry 3 -o /dev/null --data-raw "$rapport" -K - <<< "url = \"$url$suffixe\"" \
  || logger -t kupanga-surveillance -- "healthchecks.io injoignable"
