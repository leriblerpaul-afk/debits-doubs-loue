#!/usr/bin/env bash
# Retélécharge les tables de référence officielles du SIRS Digues V2 puis régénère l'asset JSON.
# Usage : tools/sirs/download_refs.sh <dossier_temporaire_hors_depot> <fichier_liste_des_tables>
# La liste des tables (Ref*) s'obtient à partir des modèles .ecore du code source SIRS
# (github.com/FranceDigues/SIRS-Digues-Desktop : */model/*.ecore).
set -euo pipefail
dir=$1; list=$2; mkdir -p "$dir"
while read -r t; do
  curl -sf -o "$dir/$t.csv" "https://sirs-digues.info/wp-content/tablesReferences/$t.csv" || echo "absente : $t"
done < "$list"
python3 "$(dirname "$0")/convert_refs.py" "$dir" "$(date +%F)"
