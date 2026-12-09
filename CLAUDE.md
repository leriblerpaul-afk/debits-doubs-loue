# Contexte projet — Débits Doubs-Loue

App Android perso de consultation des débits/hauteurs (Hub'Eau Hydrométrie v2). Utilisateur non développeur :
expliquer simplement, tout faire soi-même, ne jamais livrer une version qui ne compile pas.

## Build
- AGP 9.x (Kotlin intégré : pas de plugin `kotlin-android`), Gradle wrapper, KSP pour Room.
- CI : `.github/workflows/android.yml`. Push `main` → tests + APK debug. **Publier = modifier `VERSION`** et pousser sur main
  (le workflow crée tag + Release signée si absente ; autorisé par l'utilisateur). Le push de tags depuis la session cloud est bloqué.
- Version = fichier VERSION / tag (`-PappVersionName`), versionCode = MAJ*10000 + MIN*100 + PATCH.
- Signature via secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (jamais de keystore commité).
- Si pas de SDK Android local : pousser et lire le résultat du workflow GitHub Actions.

## Hub'Eau (constaté)
- Base `https://hubeau.eaufrance.fr/api/v2/hydrometrie/`, sans clé ; User-Agent explicite ; cache ; pas de boucle.
- `observations_tr` : 30 jours max ; sans `timestep` tri décroissant ; avec `timestep` résultats désordonnés (trier).
  Codes **station** (ex. U263401001). H en mm, Q en l/s. Réponse 206 + `next` si pagination.
- `obs_elab` : code **site** (ex. U2634010), `QmnJ` (pas QmJ), `QmM`, `QIXnJ`, `QINnJ`, `HIXnJ`, `HIXM`…
  Tri croissant, `size` ≤ 20000, 206 + `next` (curseur) → paginer.
- Affichage : Q en m³/s (3 déc. < 1, 2 déc. < 10, 1 sinon), H en m (2 déc.), heure de Paris.

## Charte
Marine #084873, canard #009BBD, vert #95C11F, turquoise #11E9BF, nuit #211841 (fond sombre), sable #E5E3DF.
Police Raleway (forcer `lnum`). Motif vagues. Pas de logo du Syndicat.

## Plan / état
- v0.1 squelette/thème/CI. v0.4 (étapes 2-4 regroupées) : accueil direct, fiche station Direct/Historique/
  Statistiques/Infos, stats (`stats/`, Kotlin pur testé), archive horaire (ArchiveWorker), recalcul mensuel.
- v0.5 : stations en base Room (table `stations`, v2, seed unique des 10 par défaut), recherche référentiel,
  ajout/suppression/glisser-déposer ; réglages (thème, Wi-Fi only pour chroniques, archivage) ; mise à jour
  in-app via GitHub releases/latest (dépôt public). Réponses Hub'Eau gzip (~15× plus petites, géré par OkHttp).
- v0.6 : volet Nappes. Hub'Eau Piézométrie v1 (`/api/v1/niveaux_nappes/` : stations, chroniques, chroniques_tr),
  clé `bss_id` (le code BSS contient « / »). Room v3 (piezos, piezo_day, piezo_tr, piezo_seuils). Stats pures dans
  `stats/PiezoStats.kt` : enveloppe par jour (clé 1–366, fenêtre ±7 j, lissage ±5 j, quantiles 0/10/20/40/60/80/90/100),
  classes BRGM, IPS mensuel (z-score), minima annuels. Seuils sécheresse : saisie manuelle (pas d'API).
- v0.7 : module Pluie, étape 1. Carte maison (pas MapLibre : APK +15–20 Mo et rendu GPU invérifiable ici) :
  tuiles IGN WMTS `data.geopf.fr` (PLANIGNV2 PM, gris = désaturé, ORTHOPHOTOS), tuiles demandées hors dessin
  (Robolectric ne dessine qu'à la capture). Couches embarquées `assets/hydro_layers.json` (Sandre zonage :
  sous-secteurs U20–U27 = bassin du Doubs complet, partie suisse incluse ; U26 Loue ; zone U256 Clauge ;
  cours d'eau classes 1–4). Emprise de travail 4,85–7,45 E / 46,50–47,95 N.
  Clé Météo-France chiffrée (Android Keystore) ; en-tête `apikey`, ou Application ID → OAuth2
  `portail-api.meteofrance.fr/token`. Limiteur 40/min, 250 ms, pause 429/5xx. GeoTIFF : `meteo/GeoTiff.kt` (testé).
- Météo-France (specs publiques : `portail-api.meteofrance.fr/api/am/devportal/v3/apis/{id}/swagger`) :
  AROME/AROME-PI/ARPEGE = WCS 2.0.1 (GetCapabilities, DescribeCoverage, GetCoverage format image/tiff, subsets
  répétés), 50 req/min. Radar DPRadar : dernière image seulement, HDF5 (500 m) ou BUFR (1 km), pas d'historique.
  Vigilance : `/public/DPVigilance/v1/cartevigilance/encours` (JSON).
- v0.8 : Pluie complet. Coverages `TOTAL_PRECIPITATION__GROUND_OR_WATER_SURFACE___<run yyyy-MM-ddTHH.mm.ssZ>_<fenêtre>`
  (fenêtres glissantes PT15M (PI), PT1H…PT42H, P1D, P2D, P3D/P4D (ARPEGE)), valeurs en mm (kg/m²) malgré les
  métadonnées GRIB « rate ». GRIB2 simple packing (`meteo/Grib2.kt`) 4× plus léger que le GeoTIFF float64.
  Runs publiés progressivement → `latestRun` choisit le run le plus récent ayant assez d'échéances (DescribeCoverage).
  Radar : relais `.github/workflows/radar.yml` + `tools/radar_relay.py` (secret MF_API_KEY), release `radar-data`
  (prerelease), format binaire « RDR1 » gzip (uint16 1/100 mm), cumuls 15 min (6 h) et horaires (72 h).
  Captures : le job lit MF_API_KEY et l'injecte via `SecretStore.testOverride`.
- v0.9 : onglet Crues (VigiCrues, `vigicrues/`). Services sans clé : `station.json/index.php?CdStationHydro=`
  (CruesHistoriques, StationPrevision), `previsions.json/index.php?CdStationHydro=&FormatDate=iso[&GrdSimul=Q]`
  (vide hors crue), `TronEntVigiCru.json[?CdEntVigiCru=RS41&TypEntVigiCru=8]` (tronçons, stations aNMoinsUn).
  `observations.json` trop lourd (1 mois, sans gzip) → mesures via Hub'Eau (mêmes codes station, table obs).
  Vigilance : `InfoVigiCru.geojson` (2 Mo) résumé par le relais en `vigicrues.json` (release radar-data).
  Tronçons locaux RS31/RS32/RS41/RS70/RS17/RS18. Room v4 (vc_stations, alert_rules, vigi_state).
  AlertWorker 15 min + `AlertLogic` (pur, testé : hystérésis 2 %, prévision renotifiée si avancée ≥ 3 h).
  Relais radar : se relance lui-même en chaîne (cron GitHub trop irrégulier).
- v2.0 : module Digues & Terrain (`digues/`, `ui/digues/`), prompt `PROMPT_Claude_Code_Module_Digues_1.md`.
  **Dépôt public : aucune donnée réelle** (digues, photos, traces, noms) ; `tools/check_no_data.sh` (CI garde-fous.yml
  + hook `git config core.hooksPath tools/hooks`) ; `testdata/` = fictif uniquement. Cadastre public seul, rien sur
  les propriétaires/MAJIC. GeoPackage écrit en SQLite Android brut (`TerrainDb`, L93 EPSG:2154, en-tête GP + WKB,
  colonnes communes uuid/cree_le/modifie_le/cree_par/appareil_id/supprime, table journal). Listes SIRS : asset
  `sirs_refs.json` (tools/sirs, source sirs-digues.info/wp-content/tablesReferences). Carte = TileMap maison +
  `LayerEngine` (R-tree STR en mémoire depuis substr(geom,1,40), LRU, Mercator float, seuils DLayer.minZoom).
  Fond hors ligne MBTiles (`OfflineTiles`, branché via `IgnTiles.offline`). Jeu fictif `bench/Generator`
  (base séparée demo/demo.gpkg). Bench CI : `DiguesBenchTest` (DIGUES_BENCH=1) → résumé du job.
  v2.0.1 : `DiguesRepository.changes` (version + emprise à cadrer) émis après import/annulation → DiguesViewModel
  recharge (l'objet `base` ne change pas). Import : `Importer.suggestTarget`, MultiLineString via `geo/LineMerge`
  (ordre + sens, sauts > 5 m signalés), avertissements comptés (`ImportResult.warningCount`). Annulation d'import :
  `TerrainDb.imports()/undoImport()` (lot = ligne journal « import … », objets de même cree_le + appareil_id).
  v2.1 (prompt `PROMPT_Claude_Code_Saisie_Desordres_Singularites.md`) : `digues/terrain/` (Reperage = snap + PR/borne/côté,
  UrgenceScale 0-3 ↔ RefUrgence, TerrainEditor = créer/observation/photo/déplacer/statut/suppression/undo/doublons/à compléter,
  PhotoStore 2048 px q80 + mini 256, PositionSource = LocationManager + boussole), `io/DesordreImport`, UI `TerrainViewModel` +
  `TerrainPanels` (CameraX LifecycleCameraController). Schéma GPKG v2 (migration : ajout de colonnes manquantes). Carte mise à
  jour par `LayerEngine.touch()` (sans reconstruire).
  v2.2 : singularités (DLayer.SINGULARITE, `io/SingulariteImport`, libellé auto `nextLibelle`), bornes (`createBorne`,
  `recomputeTroncon`), ré-import par uuid (`ImportSupport`, `TerrainDb.update(skipIfUnchanged)`, aperçu `Importer.preview` =
  `db.dryRun`), export ZIP (`io/GpkgExport` : *_libelle, urgence_niveau, vue desordre_derniere_observation, sur la copie).
  Étapes suivantes : v2.1 visites/saisie photo/GPS, v2.2 VTA/exports/PDF, v2.3 documents/cadastre,
  v2.4 présenter 3 options de synchro et ATTENDRE le choix, v2.5 GNSS BT. Licence : proposée (GPL-3.0 ou
  EUPL-1.2), ne pas ajouter LICENSE avant validation.
- v2.3 (prompt `PROMPT_Claude_Code_v2.3_Navigation_Documents_Drive.md`) : barre du bas = « Données publiques » + « Digues ».
  Route de départ `public` = tableau de bord (`ui/publicdata/` : Summaries pur testé, DashboardViewModel sur les caches,
  pluie = moyenne sur le bassin niveau 0). Rubriques home/nappes/crues/pluie enveloppées dans `RubriqueFrame` (onglets en
  haut, insets barre d'état consommés), ouvertes par `openRubrique` (popUpTo public). `NavMemory` (SharedPreferences
  « navigation ») : dernier onglet + dernière rubrique, lus avant la 1re mise à jour.
  v2.4 : documents (`digues/docs/` : Documents = store SHA-256 + liens multiples + héritage ancestors + search ;
  CachePolicy pur (LRU, jamais épinglés ni sans drive_id) ; FileNames (type deviné par préfixe CONV_/VPF_/VTA_…)).
  Schéma GPKG v3 (document.mime/nom_fichier/drive_id ; listes locales re-semées INSERT OR IGNORE). UI : routes
  digues_docs[/{table}/{uuid}], digues_doc/{uuid} (PdfRenderer + Mutex, LruCache), scanner ML Kit, partage entrant
  (MainActivity singleTop, intent-filter SEND → repo.incoming). Suite :
  v2.5 synchro Drive partagé (PRÉSENTER le schéma + actions admin et ATTENDRE la validation avant de coder).
- **v3.0 : volet Digues RETIRÉ de cette appli** (tout est dans la branche `digues`, état v2.4.0 ; plus de barre du bas :
  tableau de bord `public` + onglets de rubriques). Rapidité : `data/LiveRefresh` (domaines RIVERS/NAPPES/CRUES/RADAR,
  mutex + fraîcheur, `updated` observé par les VM qui rechargent le cache, `prefetchAll` au lancement du tableau de bord) ;
  requêtes groupées `HydroRepository.refreshRealtimeMany` (code_entite séparés par virgules, champ code_station) et
  `PiezoRepository.refreshMany` (bss_id multiples). Mesuré : 1 requête Hub'Eau = 1 à 3 s quelle que soit la taille.
  Prochaines étapes demandées : étiage/restrictions VigiEau (communes du SMDL), qualité (Naïades, SEQ-Eau v2),
  hydrobiologie + poissons (carte des stations, notes colorées, tableau des espèces), mode crise + temps de propagation,
  bulletins PDF. Règles : même charte, ergonomie, et RAPIDITÉ avant tout.
- v3.1 : rubrique Qualité (`qualite/` : Classes.kt = SeqEau v2 grille aptitude biologie (PDF MEDD/agences 21/03/2003)
  + nitrates classes de qualité 2/10/25/50, classe annuelle = P90 (P10 O2) dès 10 mesures sinon la pire ; BioIndices
  I2M2 0,665/0,443/0,295/0,148, IBGN/IBD 17/13/9/5 indicatifs, IBMR trophie, IPR = classe fournie par l'API).
  Liste des stations embarquée `assets/qualite_stations.json` générée par `tools/qualite/build_stations.py`
  (station_pc ≈ 60 s par département ; operation_pc limité à 20 000 lignes → découpage ; QUALITE_CACHE=dossier).
  `QualiteRepository` : cache fichier `files/qualite/*.json` 7 jours ; hydrobio/taxons exige des dates-heures
  (…T00:00:00Z) et une fenêtre autour du jour ; poissons = somme des effectif_lot par code_lot (tous passages). hydrobio/taxons : ne pas passer `fields` (libelles_taxons_parents devient null).
  Deux pêches le même jour = protocoles différents (protocole_peche affiché).
  UI `ui/qualite/` (carte TileMap + fiche à onglets). Codes Sandre des paramètres vérifiés via l'API.
- Appli **Digues autonome** : module Gradle `appdigues/` (package/applicationId `fr.perso.digues`, code repris de la
  branche `digues` v2.4.0, TileMap/thème copiés). Version = `appdigues/VERSION` (-PdiguesVersionName), CI
  `.github/workflows/digues.yml` (tests, bench, captures `DiguesScreenshotTest`, Release `digues-vX.Y.Z` avec
  `--latest=false` car l'updater de Débits lit releases/latest ; l'updater Digues filtre le préfixe `digues-v`).
  Transfert des anciennes données : Débits `data/DiguesTransfer` (ZIP de files/digues hors fonds/demo, action
  `fr.perso.digues.action.TRANSFER` + device_id/agent) → Digues `DiguesRepository.restoreTransfer`.
  Prochaine étape Digues : v2.5 synchro Drive (PRÉSENTER et ATTENDRE la validation).
- Reste pour v1.0 : export CSV complet de l'archive, finitions (accessibilité, états vides).
- Robolectric : éviter les AlertDialog dans le parcours de captures (le test ne devient jamais « idle »).

## Vérifier l'interface sans téléphone
Mettre `[captures]` dans le message de commit : le job CI `captures` lance `AppScreenshotTest`
(Robolectric, réseau Hub'Eau réel) et publie les PNG en artefact (`captures`), téléchargeables via l'API GitHub.
Localement, Maven Central renvoie souvent 429 depuis la session cloud : se fier à la CI.
