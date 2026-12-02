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

## Plan
v0.1 squelette/thème/CI · v0.2 accueil direct · v0.3 fiche station Direct+Historique+CSV ·
v0.4 statistiques (module Kotlin pur testé) · v1.0 gestion stations, archive locale, réglages, MAJ in-app.
