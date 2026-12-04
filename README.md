# Débits Doubs-Loue

Application Android **personnelle** (non officielle) pour consulter, sur le terrain, les débits (Q) et
hauteurs d'eau (H) des stations hydrométriques du Doubs, de la Loue et de leurs affluents, à partir des
données publiques [Hub'Eau](https://hubeau.eaufrance.fr/page/api-hydrometrie) (les mêmes que l'Hydroportail).

> Projet personnel : il n'est ni produit ni validé par le Syndicat Mixte Doubs Loue. Seule sa charte de
> couleurs est reprise.

---

## Fonctionnalités

- **Navigation (v2.3)** : deux onglets en bas, **Données publiques** et **Digues**. Données publiques s'ouvre sur un
  **tableau de bord** à 4 tuiles (rivières en hausse / en baisse et station la plus haute par rapport au module,
  tendance des nappes, vigilance crues la plus élevée sur nos tronçons, pluie tombée et prévue en 24 h sur le bassin).
  Une tuile ouvre la rubrique ; les onglets en haut (Rivières · Nappes · Crues · Pluie) permettent de passer de
  l'une à l'autre ; le retour ramène au tableau de bord. L'appli se souvient du dernier onglet et de la dernière rubrique.

- **Accueil** : vos stations par cours d'eau (amont → aval), débit et hauteur actuels, tendance,
  heure de la dernière mesure, mini-graphique 48 h, pastille d'état (sous QMNA5, basses eaux, normal,
  hautes eaux, > crue biennale). Tirer vers le bas pour rafraîchir ; mode liste compacte.
- **Fiche station** :
  - *Direct* : graphique Q ou H (24 h, 3 j, 7 j, 30 j, archive locale), valeur au toucher, zoom à deux
    doigts, lignes de référence (module, QMNA5, crues 2/5/10 ans), min/max, export CSV ;
  - *Historique* : toute la chronique Hub'Eau (QmnJ, QmM, QIXnJ, QINnJ, QIXM, HIXnJ, HIXM), dates « du … au … »
    et raccourcis, graphique, synthèse, tableau avec statut/qualification, export CSV ;
  - *Statistiques* : calculées dans l'appli (module, QMNA2/5, VCN3/10, crues de Gumbel 2 à 50 ans avec
    intervalle de confiance, débits classés, débits mensuels, situation actuelle) ; saisie des valeurs officielles ;
  - *Infos* : codes, coordonnées (ouvrir dans Maps), dates.
- **Nappes (eaux souterraines, données ADES)** – onglet « Nappes » en bas de l'écran :
  - accueil : profondeur de la nappe, niveau NGF, variation sur 7 jours, classe de situation
    (très bas → très haut, comme les bulletins BRGM), mini-graphique 4 mois ;
  - *Situation* : graphique de l'année en cours sur l'enveloppe colorée des années passées, avec les
    années de votre choix superposées (2003, année du record bas…), comparaison chiffrée à la même date,
    indicateur mensuel (IPS) ;
  - *Chronique* : temps réel horaire, 1 an, 5 ans, tout ; zoom, export CSV ;
  - *Statistiques* : records, battement annuel, IPS des 24 derniers mois, années les plus basses ;
  - *Infos* : fiche, coordonnées, et saisie des **seuils sécheresse** (vigilance, alerte, alerte renforcée,
    crise) de l'arrêté cadre, tracés sur les graphiques ;
  - ajout de piézomètres par département, filtre commune/nappe, « en service uniquement ».
- **Pluie** (onglet « Pluie ») : carte IGN du bassin du Doubs complet (Loue et affluents compris), radar observé
  (6 h d'animation, cumuls tombés jusqu'à 72 h) et prévisions AROME-PI / AROME / ARPEGE (jusqu'à 4 jours),
  intensité ou cumuls, valeur au toucher, vigilance Doubs/Jura. Nécessite une clé gratuite Météo-France
  (Réglages › Météo-France) ; le radar passe par un relais GitHub Actions (`.github/workflows/radar.yml`, secret
  `MF_API_KEY`). Données Météo-France, fond © IGN, contours Sandre (BD TOPAGE).
- **Crues** (onglet « Crues ») : vigilance VigiCrues des tronçons suivis (Doubs amont/aval, Loue, Allan,
  Savoureuse…), 14 stations de prévision par défaut (hauteur, débit, tendance, écart à la crue historique la plus
  proche), fiche avec graphique et **prévision VigiCrues** (fourchette), repères des crues historiques ; ajout de
  n'importe quelle station VigiCrues de France par tronçon, renommage, glisser-déposer, suppression.
  **Alertes** : seuils personnels (hauteur ou débit) avec notification au dépassement, au retour sous le seuil
  et dès que VigiCrues *prévoit* de l'atteindre ; notification des changements de vigilance (réglable). Contrôle
  par le téléphone toutes les 15 min (pas de serveur) ; la vigilance est relayée par `radar.yml` (`vigicrues.json`).
- **Digues & Terrain** (onglet « Digues », v2.0 : socle) : base GeoPackage 1.3 en Lambert-93 (lisible par QGIS),
  modèle aligné sur SIRS Digues V2 (systèmes d'endiguement → digues → tronçons → bornes, repérage PR/borne,
  désordres à observations multiples, rien n'est effacé ; voir `docs/correspondance_SIRS.md`), 100 listes de
  référence SIRS embarquées et modifiables (CSV). Import GeoPackage / shapefile (Lambert-93, CC42-50, WGS84),
  carte avec index spatial (R-tree) et seuils de zoom, fiche au toucher, recherche, fond IGN plan/photo
  **hors ligne** (MBTiles), sauvegarde quotidienne (7 jours), export `.gpkg`. Jeu de test **fictif**
  (rivière inventée) et mesures de performance intégrées. Les vraies données restent sur le téléphone :
  **jamais dans ce dépôt** (garde-fou `tools/check_no_data.sh`, CI et hook pre-commit).
- **Digues : saisie sur le terrain** (v2.1) : boutons **📷 Photo** (appareil photo intégré) et **📍 Point**
  (ma position GPS, croix au centre de la carte, appui long, ou objet linéaire début → fin). Aimantation sur le
  tronçon le plus proche (PR, borne de référence amont/aval + distance, côté Rivière/Terre proposé). Formulaire
  rapide au toucher : catégorie SIRS, type filtré (récents et fréquents en tête, recherche par mot), position,
  côté, **urgence 0-1-2-3** (codes SIRS `RefUrgence`), origine, description (clavier ou dictée), photos.
  Fiche désordre : frise des observations avec photos, **nouvelle observation**, modifier, déplacer, statut
  (clore = date de fin), historique, suppression logique. Doublon probable (même type à moins de 15 m),
  liste « À compléter », filtres « clos » et « à vérifier », « Annuler » pendant 5 s. Import des désordres
  (fichiers du Syndicat, codes SIRS vérifiés). Fonctionne hors réseau.
- **Digues v2.2** : **singularités** (réseaux, vannes et clapets, buses, poteaux, échelles limnimétriques… classes et
  types SIRS, libellé proposé « Clapet Petit-Noir n°3 », photos) et **bornes** (PR calculé, borne fictive ; les bornes
  de référence des objets du tronçon sont recalculées). Import des singularités. **Ré-import par uuid** d'un fichier
  corrigé dans QGIS, avec aperçu « modifiés / nouveaux / supprimés ». **Export ZIP** (GeoPackage + photos, libellés
  lisibles à côté des codes SIRS, vue `desordre_derniere_observation`). Attributs des systèmes, digues et tronçons
  modifiables ; photos : légende, côté, orientation, retrait.
- **Documents par ouvrage (v2.4)** : conventions, VPF, VTA, rapports post-crue, études de dangers, arrêtés, plans…
  Bouton « Documents » dans la fiche de chaque système, digue, tronçon, désordre ou singularité (les documents d'une
  digue apparaissent en grisé dans ses tronçons), recherche globale (titre, type, date, mots-clés). Ajout par fichier,
  **numérisation** d'un document papier (scanner de Google, PDF) ou **Partager → Débits Doubs-Loue**. Lecteur PDF
  intégré (page par page, zoom, aller à la page), visionneuse d'images, autres formats dans l'appli adaptée.
  La base ne garde que les métadonnées ; cache local limité (1 Go par défaut), documents épinglables.
- **Gestion des stations** (icône ✎ sur l'accueil) : recherche dans le référentiel Hub'Eau par nom, commune
  ou n° de département, ajout (débit/hauteur détectés automatiquement, mêmes écrans que les stations d'origine),
  renommage, choix du groupe, glisser-déposer, suppression.
- **Réglages** (icône ⚙) : thème, gros téléchargements en Wi-Fi uniquement, fréquence d'archivage,
  recalcul des statistiques, vidage du cache, recherche de mise à jour.
- **Mise à jour** : bannière « Nouvelle version disponible » sur l'accueil (vérification une fois par jour).
- **En arrière-plan** : archivage des mesures (au-delà des 30 jours de Hub'Eau) et recalcul mensuel
  des statistiques.

## Module Digues : mesures de performance (jeu de test fictif)

Jeu fictif : 50 km de digues, 572 bornes, 2 000 désordres, ~3 000 observations, 5 000 photos, 30 000 parcelles
(fichier GeoPackage de 15,7 Mo). Mesures sur la machine d'intégration continue (indicatif, ce n'est pas un téléphone) :

| Mesure | CI (JVM) | Objectif |
|---|---|---|
| Index spatiaux (37 598 objets) | 94 ms | — |
| Vue d'ensemble z12, à froid (≈ 2 000 objets) | 45 ms | < 1 s |
| Vue d'ensemble, en cache | 1,5 ms | < 16 ms (60 i/s) |
| Vue rapprochée z15,5 avec parcelles, à froid (≈ 1 100 objets) | 18 ms | < 1 s |
| Vue rapprochée, en cache | 0,6 ms | < 16 ms |
| Enregistrement d'un désordre | 0,3 ms | < 200 ms |

**Sur téléphone** : Digues → ⚙ → « Jeu de test fictif » → « Mesurer » (résultats à reporter ici).

## 1. Installer l'appli sur le téléphone

1. Sur le téléphone, ouvrez la page **Releases** du dépôt (public, aucune connexion nécessaire) :
   `https://github.com/leriblerpaul-afk/debits-doubs-loue/releases/latest`
2. Dans *Assets*, touchez le fichier **`Debits-Doubs-Loue-vX.Y.Z.apk`** pour le télécharger.
3. Ouvrez le fichier téléchargé. La première fois, Android affiche
   « Pour votre sécurité, votre téléphone n'est pas autorisé à installer des applis inconnues… » :
   touchez **Paramètres** puis activez **Autoriser cette source** pour votre navigateur (Chrome…),
   revenez en arrière et touchez **Installer**.
4. Si Play Protect affiche un avertissement (« appli inconnue »), choisissez
   **Plus de détails → Installer quand même**. C'est normal pour une appli qui ne vient pas du Play Store.

**Mises à jour** : l'appli vérifie elle-même (au plus une fois par jour) s'il existe une nouvelle version
et affiche une bannière « Nouvelle version disponible ». Il suffit de télécharger et d'installer le
nouvel APK par-dessus l'ancien : les stations et réglages sont conservés.

> ⚠️ Une mise à jour ne s'installe par-dessus que si elle est signée avec **le même keystore**.
> Ne perdez jamais le keystore (voir §3).

## 2. Publier une nouvelle version

Tout est automatique grâce à GitHub Actions (`.github/workflows/android.yml`) :

- **À chaque push sur `main`** : l'appli est compilée et testée. L'APK de test (debug) est disponible
  dans l'onglet *Actions* → le dernier build → *Artifacts*.
- **Quand le fichier `VERSION` change sur `main`** (ex. `0.2.0`) et que cette version n'a pas encore
  de Release : un APK **release signé** est compilé et publié dans la **GitHub Release `v0.2.0`**
  (le tag est créé automatiquement).
- **À chaque tag `v*`** créé à la main : même chose.

Pour publier sans ligne de commande, depuis le site GitHub :
1. Ouvrez le fichier `VERSION`, cliquez sur le crayon ✏️, remplacez le numéro (ex. `0.2.0`),
   puis **Commit changes**.
2. Le workflow se lance (onglet *Actions*) et, après ~5 minutes, l'APK apparaît dans **Releases**.

Le plus simple reste de demander à Claude Code : « publie la version 0.2.0 ».

## 3. Signature de l'APK (à faire une seule fois)

Le keystore de signature **n'est jamais commité** dans le dépôt. Il est fourni à GitHub Actions sous
forme de *secrets* :

1. Sur GitHub, ouvrez le dépôt → **Settings** → **Secrets and variables** → **Actions**.
2. Cliquez **New repository secret** et créez ces 4 secrets (nom exact, puis valeur) :

| Nom | Valeur |
|---|---|
| `KEYSTORE_BASE64` | le contenu complet du fichier `keystore.b64` (une seule longue ligne) |
| `KEYSTORE_PASSWORD` | le mot de passe du keystore |
| `KEY_ALIAS` | `debits` |
| `KEY_PASSWORD` | le mot de passe de la clé (identique au précédent) |

3. **Sauvegardez** le fichier `debits-doubs-loue.jks` et ses mots de passe en lieu sûr
   (clé USB, gestionnaire de mots de passe, Drive privé…). Sans eux, il faudra désinstaller l'appli
   pour installer une nouvelle version (et perdre les données locales).

Pour recréer `keystore.b64` à partir du `.jks` : `base64 -w0 debits-doubs-loue.jks > keystore.b64`.

## 4. Reprendre le projet dans Claude Code

1. Ouvrez [claude.ai/code](https://claude.ai/code) et démarrez une session sur le dépôt
   `debits-doubs-loue`.
2. Décrivez simplement ce que vous voulez (« ajoute la station X », « corrige l'affichage de… »,
   « publie la version 1.1.0 »). Le fichier `CLAUDE.md` donne à Claude le contexte technique du projet.
3. Claude compile, pousse sur `main`, vérifie que le build GitHub Actions est vert, puis crée le tag de
   version si vous le demandez.

## 5. Technique (pour mémoire)

- Kotlin, Jetpack Compose + Material 3, MVVM, minSdk 26, target/compile SDK 37.
- Réseau Retrofit + kotlinx.serialization, cache Room, tâches de fond WorkManager, préférences DataStore.
- Graphiques : Vico.
- Police : Raleway (SIL Open Font License), chiffres alignés forcés (`lnum`).
- Compilation locale (si un SDK Android est installé) : `./gradlew assembleDebug testDebugUnitTest`.
