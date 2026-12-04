#!/bin/sh
# Crée (ou remet à jour) le compte de service S3 de l'API dans RustFS : droits limités aux 6 buckets de Kupanga
# (politique-kupanga.json). Lancé par le service « stockage-init » de docker-compose-prod.yml ; sans effet de bord
# si tout existe déjà. Les buckets eux-mêmes sont créés par l'API au démarrage (PreparationBuckets).
set -eu

for essai in $(seq 1 30); do
  if rc alias set racine http://stockage:9000 "$RUSTFS_ROOT_USER" "$RUSTFS_ROOT_PASSWORD" > /dev/null 2>&1; then
    break
  fi
  if [ "$essai" -eq 30 ]; then
    echo "Stockage injoignable après 60 s" >&2
    exit 1
  fi
  sleep 2
done

rc admin policy create racine kupanga-app /init/politique-kupanga.json
rc admin user add racine "$STOCKAGE_ACCESS_KEY" "$STOCKAGE_SECRET_KEY"
rc admin policy attach racine kupanga-app --user "$STOCKAGE_ACCESS_KEY"
echo "Compte de service du stockage prêt"
