#!/usr/bin/env bash
# Garde-fou du dépôt public : refuse tout fichier de données (SIG, photos, documents,
# fonds de carte, tableurs, archives) en dehors du dossier testdata/ (données fictives uniquement).
#   tools/check_no_data.sh           → contrôle tous les fichiers suivis par git (CI)
#   tools/check_no_data.sh --staged  → contrôle les fichiers ajoutés au prochain commit (hook)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
if [[ "${1:-}" == "--staged" ]]; then
  files=$(git diff --cached --name-only --diff-filter=ACMR)
else
  files=$(git ls-files)
fi
pattern='\.(gpkg|gpkg-wal|gpkg-shm|sqlite|db|shp|shx|dbf|prj|cpg|qix|sbn|sbx|mbtiles|pmtiles|geojson|kml|kmz|gpx|tab|mif|jpg|jpeg|heic|heif|png|webp|tif|tiff|pdf|doc|docx|odt|xls|xlsx|ods|csv|zip|7z|rar|qgz|qgs)$'
# Exceptions : données fictives de test, ressources graphiques de l'appli, fichiers de test
# météo/radar déjà présents (formats techniques publics, sans lien avec les digues).
allowed='^(testdata/|app/src/main/res/|app/src/test/resources/(arome_pt1h\.tif)$)'
bad=$(printf '%s\n' "$files" | grep -iE "$pattern" | grep -vE "$allowed" || true)
if [[ -n "$bad" ]]; then
  echo "ERREUR : fichiers de données interdits dans le dépôt public (seul testdata/ est autorisé, avec des données fictives) :" >&2
  printf '  %s\n' $bad >&2
  exit 1
fi
echo "Garde-fou : aucun fichier de données hors testdata/."
