"""Convertit les tables de référence officielles du SIRS Digues V2 (CSV publiés sur
https://sirs-digues.info/wp-content/tablesReferences/<Table>.csv) en un fichier JSON embarqué
dans l'appli (appdigues/src/main/assets/sirs_refs.json).

Usage : python3 tools/sirs/convert_refs.py <dossier_des_csv> <date_de_téléchargement>
Les CSV ne sont pas versionnés (dépôt public sans fichiers de données) : on les retélécharge
au besoin avec tools/sirs/download_refs.sh.
"""
import csv, json, os, sys

SKIP = {"RefProprietaire"}  # aucun élément lié aux propriétaires dans l'appli

src, when = sys.argv[1], sys.argv[2]
tables = {}
for name in sorted(os.listdir(src)):
    if not name.endswith(".csv"):
        continue
    table = name[:-4]
    if table in SKIP:
        continue
    with open(os.path.join(src, name), encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f, skipinitialspace=True))
    out = []
    for r in rows:
        r = {(k or "extra").strip(): (", ".join(v) if isinstance(v, list) else (v or "")).strip() for k, v in r.items()}
        if not r.get("id"):
            continue
        item = {"id": r.pop("id"), "libelle": r.pop("libelle", ""), "abrege": r.pop("abrege", "")}
        r.pop("dateMaj", None)
        extra = {k: v for k, v in r.items() if v}
        if extra:
            item["x"] = extra
        out.append(item)
    tables[table] = out
json.dump({
    "source": "SIRS Digues V2 - tables de référence officielles (sirs-digues.info/wp-content/tablesReferences/)",
    "telecharge_le": when,
    "tables": tables,
}, open(sys.argv[3] if len(sys.argv) > 3 else "appdigues/src/main/assets/sirs_refs.json", "w", encoding="utf-8"),
    ensure_ascii=False, separators=(",", ":"))
print(f"{len(tables)} tables, {sum(len(v) for v in tables.values())} valeurs")
