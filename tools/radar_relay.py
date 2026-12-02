#!/usr/bin/env python3
"""
Relais radar pour l'appli Débits Doubs-Loue (exécuté par GitHub Actions toutes les 5 minutes).

1. Télécharge la dernière mosaïque radar « lame d'eau » 5 min (HDF5, 500 m) de Météo-France.
2. La reprojette sur la grille AROME 0,01° limitée au bassin du Doubs (centres 4,85→7,45 E, 47,95→46,50 N).
3. Tient à jour un état : images 5 min des 6 dernières heures, cumuls horaires des 72 dernières heures.
4. Écrit des fichiers légers (gzip) que l'appli télécharge sans clé :
   radar_index.json, radar_q15.bin.gz (cumuls 15 min, 6 h), radar_h1.bin.gz (cumuls horaires, 72 h).

Usage : MF_API_KEY=... python radar_relay.py <dossier_etat_entree> <dossier_sortie> [fichier_hdf5_local]
"""
import gzip, io, json, os, struct, sys, time, urllib.request
from datetime import datetime, timezone

import h5py
import numpy as np
from pyproj import Transformer

WEST, NORTH, D, W, H = 4.85, 47.95, 0.01, 261, 146  # centres de mailles, identiques à AROME
API = "https://public-api.meteofrance.fr/public/DPRadar/v1/mosaiques/METROPOLE/observations/LAME_D_EAU"
KEEP_5MIN_S = 6 * 3600 + 900
KEEP_HOURS = 72


def http(url, key):
    req = urllib.request.Request(url, headers={"apikey": key, "User-Agent": "DebitsDoubsLoue-radar-relay"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=90) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code in (429, 500, 502, 503, 504) and attempt < 3:
                time.sleep(10 * (attempt + 1)); continue
            raise


def fetch_latest(key):
    desc = json.loads(http(API, key))
    link = next(l for l in desc["links"] if "maille=500" in l.get("href", ""))
    validity = link["validity_time"]
    return validity, http(API + "/produit?maille=500", key)


def to_grid(h5bytes):
    """Reprojette la lame d'eau 5 min (mm) sur la grille cible ; moyenne de 4 sous-points par maille."""
    f = h5py.File(io.BytesIO(h5bytes), "r")
    where = f["where"].attrs
    what = f["dataset1/data1/what"].attrs
    raw = f["dataset1/data1/data"][()]
    gain, offset = float(what["gain"]), float(what["offset"])
    nodata, undetect = float(what["nodata"]), float(what["undetect"])
    end = f["dataset1/what"].attrs
    projdef = where["projdef"].decode() if isinstance(where["projdef"], bytes) else where["projdef"]
    tr = Transformer.from_crs("EPSG:4326", projdef, always_xy=True)
    xul, yul = tr.transform(float(where["UL_lon"]), float(where["UL_lat"]))
    xs, ys = float(where["xscale"]), float(where["yscale"])
    lons = WEST + np.arange(W) * D
    lats = NORTH - np.arange(H) * D
    acc = np.zeros((H, W)); n = np.zeros((H, W))
    for dlon, dlat in ((-0.0025, -0.0025), (0.0025, -0.0025), (-0.0025, 0.0025), (0.0025, 0.0025)):
        lo, la = np.meshgrid(lons + dlon, lats + dlat)
        x, y = tr.transform(lo, la)
        col = np.floor((x - xul) / xs).astype(int)
        row = np.floor((yul - y) / ys).astype(int)
        ok = (row >= 0) & (row < raw.shape[0]) & (col >= 0) & (col < raw.shape[1])
        v = np.full((H, W), np.nan)
        rv = raw[np.clip(row, 0, raw.shape[0] - 1), np.clip(col, 0, raw.shape[1] - 1)].astype(float)
        rv = np.where(rv == undetect, 0.0, rv)
        rv = np.where(rv == nodata, np.nan, rv * gain + offset)
        v[ok] = rv[ok]
        good = ~np.isnan(v)
        acc[good] += v[good]; n[good] += 1
    out = np.where(n > 0, acc / np.maximum(n, 1), np.nan)
    return out  # mm sur 5 minutes


def load_state(path):
    frames, hourly = {}, {}
    p = os.path.join(path, "radar_state.npz")
    if os.path.exists(p):
        z = np.load(p, allow_pickle=False)
        for k in z.files:
            if k.startswith("f_"): frames[int(k[2:])] = z[k].astype(np.float32)
            elif k.startswith("hs_"): hourly.setdefault(int(k[3:]), [None, 0])[0] = z[k].astype(np.float32)
            elif k.startswith("hc_"): hourly.setdefault(int(k[3:]), [None, 0])[1] = int(z[k])
    return frames, hourly


def save_state(path, frames, hourly):
    arrs = {f"f_{t}": v.astype(np.float32) for t, v in frames.items()}
    for h, (s, c) in hourly.items():
        if s is not None:
            arrs[f"hs_{h}"] = s.astype(np.float32); arrs[f"hc_{h}"] = np.array(c)
    np.savez_compressed(os.path.join(path, "radar_state.npz"), **arrs)


def pack(frames):
    """Format binaire « RDR1 » : en-tête, puis (fin epoch s, nb d'images 5 min) par trame, puis uint16 LE en 1/100 mm (65535 = absent)."""
    bio = io.BytesIO()
    bio.write(b"RDR1"); bio.write(struct.pack("<iiidddi", W, H, len(frames), WEST - D / 2, NORTH + D / 2, D, 0))
    for end, cnt, _ in frames: bio.write(struct.pack("<qh", end, cnt))
    for _, _, g in frames:
        a = np.where(np.isnan(g), 65535, np.clip(np.round(g * 100), 0, 65534)).astype("<u2")
        bio.write(a.tobytes())
    return gzip.compress(bio.getvalue(), 9)


VIGICRUES = "https://www.vigicrues.gouv.fr/services/InfoVigiCru.geojson"


def vigicrues(out):
    """Niveaux de vigilance crues de tous les tronçons (1 vert, 2 jaune, 3 orange, 4 rouge) dans un petit JSON."""
    try:
        req = urllib.request.Request(VIGICRUES, headers={"User-Agent": "DebitsDoubsLoue-relay"})
        with urllib.request.urlopen(req, timeout=90) as r:
            d = json.loads(r.read())
        t = {}
        for f in d.get("features", []):
            p = f.get("properties", {})
            code = p.get("CdEntCru")
            if code and str(p.get("typentcru")) == "8":
                t[code] = [p.get("lbentcru", ""), int(p.get("NivInfViCr") or 1)]
        json.dump({"updated": datetime.now(timezone.utc).isoformat(timespec="seconds"), "t": t},
                  open(os.path.join(out, "vigicrues.json"), "w"), ensure_ascii=False, separators=(",", ":"))
        jaunes = sum(1 for v in t.values() if v[1] >= 2)
        print(f"Vigicrues : {len(t)} tronçons, {jaunes} en vigilance jaune ou plus")
    except Exception as e:  # le radar ne doit jamais échouer à cause de Vigicrues
        print(f"::warning::Vigicrues indisponible : {e}")


def main():
    state_in, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    if os.environ.get("SKIP_VIGICRUES") != "1":
        vigicrues(out)
    frames, hourly = load_state(state_in)
    if len(sys.argv) > 3:
        h5 = open(sys.argv[3], "rb").read()
        with h5py.File(io.BytesIO(h5), "r") as f:
            a = f["dataset1/what"].attrs
            validity = datetime.strptime((a["enddate"].decode() if isinstance(a["enddate"], bytes) else a["enddate"]) +
                                         (a["endtime"].decode() if isinstance(a["endtime"], bytes) else a["endtime"]), "%Y%m%d%H%M%S").replace(tzinfo=timezone.utc).isoformat()
    else:
        key = os.environ.get("MF_API_KEY", "").strip()
        if not key:
            print("::warning::Secret MF_API_KEY absent : ajoutez-le dans Settings > Secrets and variables > Actions. Relais en attente.")
            return
        validity, h5 = fetch_latest(key)
    t = int(datetime.fromisoformat(validity.replace("Z", "+00:00")).timestamp())
    if t not in frames:
        g = to_grid(h5)
        frames[t] = g.astype(np.float32)
        hour_end = ((t - 1) // 3600 + 1) * 3600  # cumul horaire (h-1, h]
        s, c = hourly.get(hour_end, [None, 0])
        s = np.where(np.isnan(g), s if s is not None else np.nan, (np.nan_to_num(s) if s is not None else 0) + np.nan_to_num(g))
        hourly[hour_end] = [s, c + 1]
        print(f"Nouvelle image {validity} : max {np.nanmax(g):.2f} mm/5 min")
    else:
        print(f"Image {validity} déjà intégrée")
    now = max(frames)
    frames = {k: v for k, v in frames.items() if now - k <= KEEP_5MIN_S}
    hourly = {k: v for k, v in hourly.items() if now - k <= KEEP_HOURS * 3600}
    save_state(out, frames, hourly)

    # Cumuls 15 min des 6 dernières heures (fin alignée sur le quart d'heure)
    last_q = -(-now // 900) * 900  # quart d'heure en cours inclus (partiel)
    q15 = []
    for i in range(24):
        end = last_q - (23 - i) * 900
        parts = [frames[k] for k in frames if end - 900 < k <= end]
        g = np.nansum(np.stack(parts), axis=0) * (3 / len(parts)) if parts else np.full((H, W), np.nan)
        if parts: g[np.all(np.isnan(np.stack(parts)), axis=0)] = np.nan
        q15.append((end, len(parts), g))
    # Cumuls horaires des 72 dernières heures (extrapolés à l'heure entière si ≥ 6 images sur 12)
    last_h = (now // 3600) * 3600
    h1 = []
    for i in range(KEEP_HOURS):
        end = last_h - (KEEP_HOURS - 1 - i) * 3600
        s, c = hourly.get(end, [None, 0])
        g = s * (12 / c) if (s is not None and c >= 6) else (s if s is not None else np.full((H, W), np.nan))
        h1.append((end, c, g))
    # Heure en cours (partielle)
    cur_end = last_h + 3600
    if cur_end in hourly:
        s, c = hourly[cur_end]; h1.append((cur_end, c, s))
    open(os.path.join(out, "radar_q15.bin.gz"), "wb").write(pack(q15))
    open(os.path.join(out, "radar_h1.bin.gz"), "wb").write(pack(h1))
    index = {
        "updated": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "last_validity": datetime.fromtimestamp(now, timezone.utc).isoformat(),
        "grid": {"west": WEST - D / 2, "north": NORTH + D / 2, "d": D, "w": W, "h": H},
        "q15": [{"end": e, "n": c} for e, c, _ in q15],
        "h1": [{"end": e, "n": c} for e, c, _ in h1],
        "source": "Météo-France – mosaïque radar lame d'eau 5 min (500 m), reprojetée 0,01°",
    }
    json.dump(index, open(os.path.join(out, "radar_index.json"), "w"), ensure_ascii=False)
    print(f"{len(frames)} images 5 min, {len(hourly)} heures en mémoire")


if __name__ == "__main__":
    main()
