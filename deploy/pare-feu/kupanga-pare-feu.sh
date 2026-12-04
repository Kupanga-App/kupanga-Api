#!/bin/bash
# Pare-feu Docker de Kupanga (H3) : seules les adresses de Cloudflare atteignent le port 443 publié par Caddy.
# Installé en /usr/local/sbin/kupanga-pare-feu, lancé au démarrage (après Docker) et chaque semaine par systemd
# (deploy/pare-feu/*.service, *.timer).
#
# Pourquoi : Docker publie ses ports en passant AVANT ufw (règles NAT et FORWARD) ; « ufw allow 443 » ne protège
# donc rien. Sans ce script, n'importe qui peut joindre le serveur en direct sur 57.129.123.198:443 sans passer
# par Cloudflare. La chaîne DOCKER-USER est l'endroit prévu par Docker pour ce filtrage.
#
#   sudo kupanga-pare-feu            applique (liste de Cloudflare à jour si possible)
#   sudo kupanga-pare-feu --etat     affiche les règles en place
#   sudo kupanga-pare-feu --retirer  retire le filtrage (dépannage : le serveur redevient joignable en direct)
#
# Ne touche ni au SSH ni à ufw : seul le trafic entrant vers les conteneurs sur le port 443 est concerné.
set -euo pipefail

CHAINE=KUPANGA-CLOUDFLARE
NOUVELLE=KUPANGA-CLOUDFLARE-NEW
CACHE=/etc/kupanga
CADDYFILE=/opt/kupanga/deploy/Caddyfile

# Liste de secours, identique à trusted_proxies du Caddyfile (https://www.cloudflare.com/ips/, relue le 2026-12-04)
SECOURS_V4="173.245.48.0/20 103.21.244.0/22 103.22.200.0/22 103.31.4.0/22 141.101.64.0/18 108.162.192.0/18 190.93.240.0/20 188.114.96.0/20 197.234.240.0/22 198.41.128.0/17 162.158.0.0/15 104.16.0.0/13 104.24.0.0/14 172.64.0.0/13 131.0.72.0/22"
SECOURS_V6="2400:cb00::/32 2606:4700::/32 2803:f800::/32 2405:b500::/32 2405:8100::/32 2a06:98c0::/29 2c0f:f248::/32"

dire() { echo "kupanga-pare-feu : $*" >&2; logger -t kupanga-pare-feu -- "$*" 2>/dev/null || true; }

[ "$(id -u)" -eq 0 ] || { echo "À lancer avec sudo" >&2; exit 1; }

INTERFACE=$(ip -4 route show default | awk '{print $5; exit}')
[ -n "$INTERFACE" ] || { dire "interface réseau principale introuvable"; exit 1; }
FILTRE=(-i "$INTERFACE" -p tcp -m conntrack --ctstate NEW --ctorigdstport 443 --ctdir ORIGINAL)
REGLE=("${FILTRE[@]}" -j "$CHAINE")

familles() {
  echo iptables
  if command -v ip6tables > /dev/null && ip6tables -S DOCKER-USER > /dev/null 2>&1; then echo ip6tables; fi
}

retirer() {
  local ipt
  for ipt in $(familles); do
    while "$ipt" -D DOCKER-USER "${REGLE[@]}" 2> /dev/null; do :; done
    while "$ipt" -D DOCKER-USER "${FILTRE[@]}" -j "$NOUVELLE" 2> /dev/null; do :; done
    for c in "$CHAINE" "$NOUVELLE"; do "$ipt" -F "$c" 2> /dev/null || true; "$ipt" -X "$c" 2> /dev/null || true; done
  done
}

case "${1:-}" in
  --etat)
    for ipt in $(familles); do echo "== $ipt"; "$ipt" -S DOCKER-USER; { "$ipt" -S "$CHAINE" 2> /dev/null || true; } | head -n 3 || true; echo "…"; done
    exit 0 ;;
  --retirer)
    retirer; dire "filtrage retiré : le port 443 est de nouveau joignable sans Cloudflare"; exit 0 ;;
  "") ;;
  *) echo "Usage : kupanga-pare-feu [--etat|--retirer]" >&2; exit 2 ;;
esac

# ── Liste de Cloudflare : en ligne si possible, sinon la dernière bonne, sinon celle de secours ─────────────────
valide_v4='^[0-9]{1,3}(\.[0-9]{1,3}){3}/[0-9]{1,2}$'
valide_v6='^[0-9a-f:]+/[0-9]{1,3}$'

liste() {   # liste <4|6> <motif> <secours> <minimum>
  local version=$1 motif=$2 secours=$3 minimum=$4 brut fichier=$CACHE/cloudflare-ips-v$1.txt
  if brut=$(curl -fsS --max-time 20 "https://www.cloudflare.com/ips-v$version" 2> /dev/null) \
     && [ "$(printf '%s\n' "$brut" | grep -Ecv "$motif")" -le 0 ] \
     && [ "$(printf '%s\n' "$brut" | grep -Ec "$motif")" -ge "$minimum" ]; then
    printf '%s\n' "$brut" | sort -u > "$fichier.tmp" && mv "$fichier.tmp" "$fichier"
    cat "$fichier"
  elif [ -s "$fichier" ]; then
    dire "liste IPv$version de Cloudflare injoignable : dernière liste connue utilisée"
    cat "$fichier"
  else
    dire "liste IPv$version de Cloudflare injoignable : liste de secours utilisée"
    printf '%s\n' $secours | sort -u
  fi
}

mkdir -p "$CACHE"
V4=$(liste 4 "$valide_v4" "$SECOURS_V4" 10)
V6=$(liste 6 "$valide_v6" "$SECOURS_V6" 5)

# ── Règles ───────────────────────────────────────────────────────────────────────────────────────────────────────
# La nouvelle liste est construite à part, puis le saut est basculé : à aucun moment le port n'est ouvert à tous,
# et une erreur laisse les règles précédentes en place.
appliquer() {   # appliquer <iptables|ip6tables> <plages> <motif>
  local ipt=$1 plages=$2 motif=$3 plage
  if ! "$ipt" -S FORWARD | grep -q -- '-j DOCKER-USER'; then
    dire "ERREUR ($ipt) : la chaîne DOCKER-USER n'est pas appelée par FORWARD (Docker a changé de pare-feu ?) : rien n'est filtré"
    return 1
  fi
  "$ipt" -N "$NOUVELLE" 2> /dev/null || "$ipt" -F "$NOUVELLE"
  for plage in $plages; do
    [[ $plage =~ $motif ]] || { dire "ERREUR ($ipt) : plage refusée « $plage » : règles précédentes gardées"; "$ipt" -F "$NOUVELLE"; "$ipt" -X "$NOUVELLE"; return 1; }
    "$ipt" -A "$NOUVELLE" -s "$plage" -j RETURN
  done
  "$ipt" -A "$NOUVELLE" -j DROP
  "$ipt" -I DOCKER-USER 1 "${FILTRE[@]}" -j "$NOUVELLE"
  while "$ipt" -D DOCKER-USER "${REGLE[@]}" 2> /dev/null; do :; done
  "$ipt" -F "$CHAINE" 2> /dev/null || true
  "$ipt" -X "$CHAINE" 2> /dev/null || true
  "$ipt" -E "$NOUVELLE" "$CHAINE"
}

for ipt in $(familles); do
  if [ "$ipt" = iptables ]; then appliquer iptables "$V4" "$valide_v4"; else appliquer ip6tables "$V6" "$valide_v6"; fi
done
dire "port 443 réservé à Cloudflare ($(echo "$V4" | wc -l) plages IPv4, $(echo "$V6" | wc -l) IPv6, interface $INTERFACE)"

# ── Le Caddyfile fait-il confiance à la même liste ? (IP réelle des visiteurs) ──────────────────────────────────
if [ -r "$CADDYFILE" ]; then
  attendu=$(printf '%s\n' $V4 $V6 | sort -u)
  actuel=$(grep -m1 'trusted_proxies static' "$CADDYFILE" | tr ' \t' '\n\n' | grep '/' | sort -u)
  if [ "$attendu" != "$actuel" ]; then
    dire "ATTENTION : la liste de Cloudflare a changé ; mettre à jour trusted_proxies dans deploy/Caddyfile (et SECOURS_* ici)"
  fi
fi
