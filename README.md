# Débits Doubs-Loue

Application Android **personnelle** (non officielle) pour consulter, sur le terrain, les débits (Q) et
hauteurs d'eau (H) des stations hydrométriques du Doubs, de la Loue et de leurs affluents, à partir des
données publiques [Hub'Eau](https://hubeau.eaufrance.fr/page/api-hydrometrie) (les mêmes que l'Hydroportail).

> Projet personnel : il n'est ni produit ni validé par le Syndicat Mixte Doubs Loue. Seule sa charte de
> couleurs est reprise.

---

## Fonctionnalités

- **Navigation** : l'appli s'ouvre sur un **tableau de bord** à 4 tuiles (rivières en hausse / en baisse et station la plus haute par rapport au module,
  tendance des nappes, vigilance crues la plus élevée sur nos tronçons, pluie tombée et prévue en 24 h sur le bassin).
  Une tuile ouvre la rubrique ; les onglets en haut (Rivières · Nappes · Crues · Pluie) permettent de passer de
  l'une à l'autre ; le retour ramène au tableau de bord. L'appli se souvient de la dernière rubrique.
- **Rapidité (v3.0)** : toutes les rubriques sont préchargées en arrière-plan dès l'ouverture, avec des requêtes
  groupées (2 requêtes Hub'Eau pour toutes les stations au lieu de 2 par station, idem pour les nappes et VigiCrues).
  Chaque écran affiche immédiatement les dernières valeurs connues puis se met à jour tout seul ; le radar s'affiche
  avant les prévisions. Le temps des dernières mises à jour est indiqué en bas du tableau de bord.
- **Qualité de l'eau et biologie (v3.1)** : rubrique « Qualité » avec la carte des stations du bassin du Doubs
  (physico-chimie Naïades, invertébrés, poissons ; filtre par réseau, recherche par station, cours d'eau ou commune).
  Fiche d'une station : **synthèse SEQ-Eau v2 par année** et par altération (couleurs bleu → rouge), chaque paramètre
  avec sa dernière mesure, sa classe annuelle (90e percentile) et le graphique de toutes ses mesures sur fond de classes ;
  **indices biologiques** (I2M2, IBGN, IBD, IBMR) colorés par classe et **tableau des macroinvertébrés** inventoriés ;
  **pêches électriques** (IPR et sa classe) et **tableau des espèces pêchées**. Liste des stations embarquée
  (`tools/qualite/build_stations.py`) et données de chaque station gardées sur le téléphone : ouverture instantanée.
- **Appli Digues** (dossier `appdigues/`) : le volet Digues & Terrain est une appli à part, installée à côté de
  celle-ci (nom « Digues », identifiant `fr.perso.digues`). Ses versions sont publiées sous les tags `digues-vX.Y.Z`
  (fichier `appdigues/VERSION`, workflow `digues.yml`). Les données Digues saisies avec les versions 2.x de
  Débits Doubs-Loue se transfèrent depuis Réglages → « Données Digues (ancienne version) » → « Envoyer vers Digues ».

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
- **Gestion des stations** (icône ✎ sur l'accueil) : recherche dans le référentiel Hub'Eau par nom, commune
  ou n° de département, ajout (débit/hauteur détectés automatiquement, mêmes écrans que les stations d'origine),
  renommage, choix du groupe, glisser-déposer, suppression.
- **Réglages** (icône ⚙) : thème, gros téléchargements en Wi-Fi uniquement, fréquence d'archivage,
  recalcul des statistiques, vidage du cache, recherche de mise à jour.
- **Mise à jour** : bannière « Nouvelle version disponible » sur l'accueil (vérification une fois par jour).
- **En arrière-plan** : archivage des mesures (au-delà des 30 jours de Hub'Eau) et recalcul mensuel
  des statistiques.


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
