#!/usr/bin/env python3
"""
Prépare la liste des stations « qualité » du bassin du Doubs (données publiques Hub'Eau), embarquée dans l'appli :
 - physico-chimie (Naïades) : stations ayant au moins un prélèvement depuis ANNEE_MIN ;
 - hydrobiologie : stations avec I2M2 / IBGN / IBD / IBMR ;
 - poissons (ASPE) : stations avec un indicateur IPR.
Les trois réseaux partagent le code Sandre de station : une seule fiche par station.
Filtre géographique : bassin du Doubs (anneaux de niveau 0 de assets/hydro_layers.json).
Usage : python3 tools/qualite/build_stations.py  (≈ quelques minutes : la liste Naïades est lente à obtenir)
"""
import datetime as dt, gzip, json, os, sys, time, urllib.request, urllib.parse
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
H = "https://hubeau.eaufrance.fr/api"
DEPTS = ["25", "39", "70", "90", "71", "21", "68"]
ANNEE_MIN = 2015
UA = {"User-Agent": "debits-doubs-loue/outil-stations-qualite", "Accept-Encoding": "gzip"}

def get(url, params, tries=4):
    q = url + ("?" + urllib.parse.urlencode(params) if params else "")
    for k in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(q, headers=UA), timeout=300) as r:
                b = r.read()
                if r.headers.get("Content-Encoding") == "gzip": b = gzip.decompress(b)
                return json.loads(b)
        except Exception as e:
            print("  nouvel essai", k + 1, e, file=sys.stderr); time.sleep(5 * (k + 1))
    raise SystemExit("échec " + q)

def pages(url, params):
    d = get(url, params)
    yield from d.get("data", [])
    while d.get("next"):
        d = get(d["next"], {})
        yield from d.get("data", [])

def operations(dep, start, end, out):
    """Dernière année de prélèvement par station ; découpe la période si elle dépasse 20 000 lignes (limite du service)."""
    params = {"code_departement": dep, "date_debut_prelevement": start.isoformat(), "date_fin_prelevement": end.isoformat(),
              "size": 5000, "fields": "code_station,date_prelevement"}
    first = get(f"{H}/v2/qualite_rivieres/operation_pc", params)
    if first.get("count", 0) > 20000 and (end - start).days > 1:
        mid = start + (end - start) / 2
        operations(dep, start, mid, out); operations(dep, mid + dt.timedelta(days=1), end, out)
        return
    d = first
    while True:
        for o in d.get("data", []):
            y = int(o["date_prelevement"][:4]); out[o["code_station"]] = max(out.get(o["code_station"], 0), y)
        if not d.get("next"): break
        d = get(d["next"], {})

def inside(rings, lon, lat):
    c = False
    for r in rings:
        j = len(r) - 1
        for i in range(len(r)):
            xi, yi = r[i]; xj, yj = r[j]
            if (yi > lat) != (yj > lat) and lon < (xj - xi) * (lat - yi) / (yj - yi) + xi: c = not c
            j = i
    return c

def main():
    layers = json.load(open(os.path.join(ASSETS, "hydro_layers.json")))
    rings = [r for b in layers["basins"] if b["level"] == 0 for r in b["rings"]]
    st = {}

    def station(code, nom, lon, lat, riviere=None, commune=None):
        if not code or lon is None or lat is None or not inside(rings, lon, lat): return None
        s = st.setdefault(code, {"c": code, "n": nom, "lon": round(lon, 5), "lat": round(lat, 5)})
        if riviere and not s.get("r"): s["r"] = riviere
        if commune and not s.get("cm"): s["cm"] = commune
        return s

    def fetch(dep):
        print("Département", dep, file=sys.stderr)
        last = {}
        for an in range(ANNEE_MIN, dt.date.today().year + 1):
            operations(dep, dt.date(an, 1, 1), dt.date(an, 12, 31), last)
        pcs = list(pages(f"{H}/v2/qualite_rivieres/station_pc", {"code_departement": dep, "size": 5000,
                                                               "fields": "code_station,libelle_station,longitude,latitude,libelle_commune,nom_cours_eau"}))
        bio = list(pages(f"{H}/v1/hydrobio/indices", {"code_departement": dep, "code_indice": "7613,5910,5856,2928", "size": 10000,
                                                      "fields": "code_station_hydrobio,libelle_station_hydrobio,longitude,latitude,libelle_cours_eau,libelle_commune,date_prelevement"}))
        fish = list(pages(f"{H}/v1/etat_piscicole/indicateurs", {"code_departement": dep, "size": 5000,
                                                                 "fields": "code_station,libelle_station,longitude,latitude,libelle_entite_hydrographique,libelle_commune,date_operation,ipr_note"}))
        print("Département", dep, "terminé", file=sys.stderr)
        return last, pcs, bio, fish

    # téléchargements gardés en cache (dossier QUALITE_CACHE) : une relance ne refait pas les requêtes lentes
    cache = os.environ.get("QUALITE_CACHE")
    def cached(dep):
        f = os.path.join(cache, f"dep_{dep}.json") if cache else None
        if f and os.path.exists(f): return json.load(open(f))
        r = fetch(dep)
        if f: os.makedirs(cache, exist_ok=True); json.dump(r, open(f, "w"))
        return r
    with ThreadPoolExecutor(4) as ex:
        results = list(ex.map(cached, DEPTS))
    for last, pcs, bio, fish in results:
        for s in pcs:
            if s["code_station"] in last:
                x = station(s["code_station"], s["libelle_station"], s.get("longitude"), s.get("latitude"), s.get("nom_cours_eau"), s.get("libelle_commune"))
                if x: x["pc"] = max(x.get("pc", 0), last[s["code_station"]])
        for r in bio:
            x = station(r["code_station_hydrobio"], r["libelle_station_hydrobio"], r.get("longitude"), r.get("latitude"), r.get("libelle_cours_eau"), r.get("libelle_commune"))
            if x: x["bio"] = max(x.get("bio", 0), int(r["date_prelevement"][:4]))
        for r in fish:
            if r.get("ipr_note") is None: continue
            x = station(r["code_station"], r["libelle_station"], r.get("longitude"), r.get("latitude"), r.get("libelle_entite_hydrographique"), (r.get("libelle_commune") or "").title())
            if x: x["fish"] = max(x.get("fish", 0), int(r["date_operation"][:4]))

    out = sorted(st.values(), key=lambda s: s["c"])
    meta = {"source": "Hub'Eau (Naïades, hydrobiologie, ASPE)", "genere_le": time.strftime("%Y-%m-%d"), "annee_min_pc": ANNEE_MIN, "stations": out}
    path = os.path.join(ASSETS, "qualite_stations.json")
    with open(path, "w", encoding="utf-8") as f: json.dump(meta, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(out)} stations ({sum('pc' in s for s in out)} physico-chimie, {sum('bio' in s for s in out)} hydrobio, {sum('fish' in s for s in out)} poissons) → {path}", file=sys.stderr)

if __name__ == "__main__":
    main()
