#!/usr/bin/env bash
# kupanga-etat : état du serveur en lecture seule (mémoire, disque, conteneurs, volumes).
# Installé en /usr/local/bin/kupanga-etat ; un compte de consultation peut le lancer par sudo sans pouvoir rien
# modifier (règle sudoers limitée à ce seul script, sans argument). N'affiche aucun secret : ni variables
# d'environnement des conteneurs, ni fichiers de /etc/kupanga.
set -uo pipefail
export LC_ALL=C.UTF-8
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

if [ "$#" -ne 0 ]; then
  echo "usage : sudo kupanga-etat (sans argument)" >&2
  exit 2
fi
if [ "$(id -u)" -ne 0 ]; then
  echo "À lancer avec sudo : sudo kupanga-etat" >&2
  exit 1
fi

titre() { printf '\n=== %s ===\n' "$1"; }

titre "Serveur"
echo "Date (UTC)   : $(date -u '+%Y-%m-%d %H:%M:%S')"
echo "Allumé depuis: $(uptime -p)"
echo "Charge       : $(cut -d' ' -f1-3 /proc/loadavg) (sur $(nproc) cœurs)"

titre "Mémoire (colonne available = encore utilisable)"
free -h

titre "Mémoire et processeur par conteneur"
docker stats --no-stream --format "table {{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}\t{{.CPUPerc}}"

titre "État des conteneurs"
docker ps -a --filter "name=kupanga-" --format "table {{.Names}}\t{{.Status}}\t{{.Image}}"

titre "Disque"
df -h /

titre "Place prise par Docker"
docker system df

titre "Taille des volumes (données)"
du -sh /var/lib/docker/volumes/*/ 2>/dev/null | sort -h

titre "Journaux et sauvegardes locales"
journalctl --disk-usage
if [ -d /var/backups/kupanga ]; then
  du -sh /var/backups/kupanga
fi

titre "Services de protection"
for unite in kupanga-pare-feu.service kupanga-surveillance.timer fail2ban.service; do
  printf '%-28s %s\n' "$unite" "$(systemctl is-active "$unite" 2>/dev/null)"
done
