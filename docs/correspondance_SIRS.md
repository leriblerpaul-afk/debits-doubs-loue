# Correspondance avec SIRS Digues V2

Ce document explique comment le module **Digues & Terrain** reprend le modèle de données de SIRS Digues V2,
pour que les données saisies sur le terrain puissent un jour être versées dans SIRS (ou comparées avec lui)
sans retraitement manuel.

## Sources consultées

- Code source officiel de SIRS Digues V2 (licence GPL-3.0) : dépôt `FranceDigues/SIRS-Digues-Desktop`
  (dérivé de `Geomatys/SIRS-Digues-V2`), en particulier le modèle `sirs-core/model/sirs.ecore`
  et la classe `SirsPreferences` (adresse des tables de référence).
- Tables de référence publiées par le projet : `https://sirs-digues.info/wp-content/tablesReferences/<Table>.csv`.
  Ce sont ces fichiers que SIRS télécharge lui-même pour remplir ses listes.
- Couleurs d'urgence : `UrgenceLayerColors` du code SIRS (1 jaune, 2 orange, 3 rouge, 4 violet).

Les listes ont été téléchargées le 3 décembre 2026 (outil : `tools/sirs/download_refs.sh`, conversion :
`tools/sirs/convert_refs.py`) et embarquées dans `app/src/main/assets/sirs_refs.json` :
**100 tables, 778 valeurs**. La table `RefProprietaire` a été **volontairement exclue** (aucune donnée de
propriétaire dans l'appli). Les identifiants SIRS (`id`) sont conservés tels quels comme `code`.

Les listes restent modifiables dans l'appli : export CSV → tableur → import CSV (clé = liste + code).

## Hiérarchie

| SIRS | Appli (table GeoPackage) | Lien |
|---|---|---|
| `SystemeEndiguement` | `systeme_endiguement` | — |
| `Digue` (`systemeEndiguementId`) | `digue` | `systeme_id` → `systeme_endiguement.uuid` |
| `TronconDigue` (`digueId`) | `troncon` | `digue_id` → `digue.uuid` |
| `BorneDigue` + `SystemeReperageBorne` (`valeurPR`) | `borne` | `troncon_id`, `pr` |

SIRS gère plusieurs systèmes de repérage par tronçon ; l'appli n'en garde qu'un (le système par défaut),
avec le PR de chaque borne en mètres depuis le début du tronçon.

## Repérage linéaire (classe SIRS `Positionable`)

| SIRS | Appli |
|---|---|
| `linearId` | `troncon_id` |
| `prDebut`, `prFin` | `pr_debut`, `pr_fin` (m) |
| `borneDebutId`, `borne_debut_distance`, `borne_debut_aval` | `borne_ref_id`, `distance_borne`, `sens` (`amont`/`aval`) |
| `borneFinId`, `borne_fin_distance`, `borne_fin_aval` | `borne_fin_id`, `distance_borne_fin`, `sens_fin` |
| `geometry` | `geom` (Lambert-93, EPSG:2154) |
| `date_debut`, `date_fin` (`Objet`) | `date_debut`, `date_fin` |

Le PR est calculé par projection orthogonale du point sur l'axe du tronçon ; la borne de référence est la
borne immédiatement en amont (à défaut la première en aval), comme dans SIRS.

## Désordres et observations

| SIRS `Desordre` | Appli `desordre` | Liste |
|---|---|---|
| `categorieDesordreId` | `categorie` | `RefCategorieDesordre` (7 valeurs) |
| `typeDesordreId` | `type` | `RefTypeDesordre` (74 valeurs, rattachées à leur catégorie) |
| `coteId` | `cote` | `RefCote` |
| `positionId` | `position` | `RefPosition` |
| `sourceId` | `source` | `RefSource` |
| `lieuDit` | `lieu_dit` | — |
| `commentaire` | `description` | — |
| — | `statut` | `LocalStatutDesordre` (propre à l'appli) |

| SIRS `ObservationDesordre` | Appli `observation` | Liste |
|---|---|---|
| `date` | `date` | — |
| `observateurId` | `observateur` | (texte : pas de fichier du personnel dans l'appli) |
| `urgenceId` | `urgence` | `RefUrgence` (1 faible → 4 urgente, 99 indéfini) |
| `suiteApporterId` | `suite` | `RefSuiteApporter` |
| `evolution` (texte libre) | `evolution` | `LocalEvolution` (liste propre : nouveau, stable, aggravé, amélioré) |
| `nombreDesordres` | — | |
| `photos` | table `photo` (`observation_id`) | |
| — | `origine`, `longueur`, `largeur`, `profondeur` | `LocalOrigine` |

Un désordre a **plusieurs observations** datées : on ne remplace jamais une observation, on en ajoute une.
La couleur sur la carte est celle de l'urgence de la dernière observation (couleurs SIRS).

### Échelle d'urgence du Syndicat (0 à 3)

Les agents notent la gravité de 0 à 3. À l'écran : gros boutons « 0 », « 1 », « 2 », « 3 », libellé SIRS en petit.
On enregistre le **code SIRS** `RefUrgence` (son abrégé est justement le niveau) :

| Affiché | Code SIRS | Libellé SIRS |
|---|---|---|
| 0 | 1 | Faible urgence |
| 1 | 2 | Pas de grande urgence |
| 2 | 3 | Désordre devant être traité à court ou moyen terme |
| 3 | 4 | Désordre devant être traité de façon urgente |

Anciens relevés « 0/1 », « 1/2 » : conservés tels quels dans la description (`gravite_source`) ; s'il faut
un niveau, on retient le plus haut (prudence).

### Côté proposé à la saisie

Les tronçons sont supposés numérisés de l'amont vers l'aval (PR croissants vers l'aval, comme dans SIRS).
Digue en **rive gauche** (`RefRive` 1) : la rivière est à droite de l'axe ; en **rive droite** (2) : à gauche.
Point à moins de 1,5 m de l'axe : **Crête**. Rive inconnue : pas de proposition. Le côté reste modifiable.

### Import des désordres

Colonnes reconnues par leur nom : `troncon` (code d'origine du tronçon), `pr_debut`, `categorie`, `type`, `cote`,
`position`, `source`, `lieu_dit`, `description`, `statut`, `date_debut`, `date_fin`, `a_verifier`, `visite`, `date`,
`urgence`, `origine`, `suite`, `evolution`, `observateur`, `longueur`, `largeur`, `profondeur`.
- Colonnes `*_libelle` ignorées (relecture QGIS) ; autres colonnes gardées dans la description (« clé : valeur »).
- Valeurs : code SIRS (`id`) ou libellé exact ; une valeur inconnue est laissée vide et signalée.
- Catégorie absente : déduite du type ; catégorie incohérente avec le type : signalée.
- Rattachement : tronçon dont le code d'origine = `troncon`, sinon le plus proche (50 m, réglable) ; PR et borne
  toujours recalculés. Non rattaché : importé quand même, signalé.
- Chaque ligne donne 1 désordre + 1 observation ; `visite` crée ou retrouve la visite de ce nom.

## Photos

| SIRS `Photo` | Appli `photo` |
|---|---|
| `chemin` | `chemin` (relatif au dossier de l'appli) |
| `date` | `date` |
| `orientationPhoto` | `orientation` (`RefOrientationPhoto`) |
| `coteId` | `cote` (`RefCote`) |
| `photographeId` | `auteur` |
| `libelle`, `commentaire` | `legende` |
| — | `azimut`, `precision_gps`, `geom` (point de prise de vue) |

## Singularités (réseaux et ouvrages)

SIRS a une classe par type d'objet ; l'appli les range dans une seule table `singularite`, avec la classe
SIRS dans `classe` et le type pris dans la liste SIRS correspondante :

| Classe SIRS | Liste de types |
|---|---|
| `VoieAcces` | `RefUsageVoie` |
| `VoieDigue` | `RefVoieDigue` |
| `OuvrageFranchissement` | `RefOuvrageFranchissement` |
| `OuvrageVoirie` | `RefOuvrageVoirie` |
| `ReseauHydrauliqueFerme` | `RefConduiteFermee` |
| `OuvrageHydrauliqueAssocie` | `RefOuvrageHydrauliqueAssocie` |
| `ReseauHydrauliqueCielOuvert` | `RefReseauHydroCielOuvert` |
| `ReseauTelecomEnergie` | `RefReseauTelecomEnergie` |
| `OuvrageTelecomEnergie` | `RefOuvrageTelecomEnergie` |
| `OuvrageParticulier` (dont échelles limnimétriques) | `RefOuvrageParticulier` |

### Import des singularités

Colonnes reconnues : `libelle`, `classe` (code `LocalClasseSingularite`, ex. `OuvrageHydrauliqueAssocie`), `type`
(code de la liste SIRS de la classe : `RefOuvrageHydrauliqueAssocie`…, les échelles limnimétriques étant le type 5 de
`RefOuvrageParticulier`), `cote`, `position`, `description`, `troncon`, `pr_debut`, `largeur`, `diametre`, `date_debut`,
`date_fin`, `a_verifier`. Les autres colonnes (`commune`, `cours_eau`, `acces`, `ancien_code_systeme`, `num_source`,
`couche_source`…) vont dans la description. Libellé proposé à la saisie : « type + digue + n° suivant » (« Clapet Petit-Noir n°3 »).

### Ré-import par uuid

Un fichier exporté par l'appli puis corrigé dans QGIS garde la colonne `uuid` : les objets retrouvés sont **mis à jour**
(seulement les champs présents dans le fichier, repérage recalculé), les autres sont créés. Avant d'appliquer, l'appli
affiche « N modifiés, M nouveaux, 0 supprimé » (essai à blanc annulé). Rien n'est jamais supprimé par un import. Pour les
désordres, la mise à jour porte sur le désordre ; les observations s'ajoutent sur le terrain. Tronçons ou bornes
ré-importés : PR et bornes de référence de tous les objets rattachés sont recalculés.

### Export pour QGIS

ZIP : `terrain_AAAA-MM-JJ.gpkg` + `photos/`. Dans le GeoPackage exporté (la base de travail n'est pas modifiée) :
colonnes `*_libelle` à côté de chaque code SIRS, `urgence_niveau` (0 à 3), `uuid`, chemins relatifs des photos, et la vue
`desordre_derniere_observation` (désordre + sa dernière observation, nombre d'observations, dernière photo, tronçon).

## Tronçons

| SIRS `TronconDigue` | Appli `troncon` | Liste |
|---|---|---|
| `libelle` | `libelle` | |
| `typeTronconId` | `type_troncon` | `RefTypeTroncon` |
| `typologieTronconId` | `typologie` | `RefTypologieTroncon` |
| `typeRiveId` | `rive` | `RefRive` |

## Documents par ouvrage

Table `document` (métadonnées seulement : titre, type, date, auteur, mots-clés, chemin du fichier, taille, empreinte
SHA-256, format, nom d'origine, identifiant Drive) et `document_lien` (un document peut être rattaché à plusieurs
objets : système, digue, tronçon, désordre, singularité). Les fichiers sont rangés à part (`documents/`).

Types (`LocalTypeDocument`, modifiable) et listes SIRS correspondantes :

| Type appli | SIRS |
|---|---|
| Convention | `RefConvention` (le type précis de convention reste à choisir dans la liste SIRS lors d'un versement) |
| VPF | `RefRapportEtude` 12 « Rapport de surveillance » ou 14 « Visite de Surveillance Programmée » (à confirmer) |
| VTA | `RefRapportEtude` 17 « Visite Technique Approfondie » |
| Rapport post-crue | `RefRapportEtude` 16 « Visite Post-Crue » |
| Étude de dangers | `RefRapportEtude` 6 « Etude de dangers » |
| Arrêté | `RefRapportEtude` 1 « Arreté » |
| Étude | `RefRapportEtude` 9 « Geotechnique » / 10 « Morphologie » / 3 « Divers » selon le cas |
| PV de travaux | `RefRapportEtude` 4 « Dossier des ouvrages exécutés » ou 18 « Petites réparations » |
| Plan | `RefDocumentGrandeEchelle` 2 « Plan topographique » (1 « Coupe d'ouvrage », 3 « Sondage ») |
| Courrier | `RefRapportEtude` 2 « Courrier » |
| Marché, Photo ancienne, Autre, À classer | `RefRapportEtude` 3 « Divers » |

## Ce qui est propre à l'appli

- Colonnes communes à toutes les tables : `uuid`, `cree_le`, `modifie_le`, `cree_par`, `appareil_id`,
  `supprime` (suppression logique : rien n'est effacé) et la table `journal` (une ligne par modification),
  pour la synchronisation multi-appareils future.
- Listes `Local*` (type de visite, statut, évolution, origine, type de document…), modifiables comme les autres.
- Cadastre : plan cadastral public uniquement (`parcelle` : IDU, commune, section, numéro, contenance).
  **Aucune donnée de propriétaire**, aucun champ ni importeur prévu pour cela.

## Ce qui n'est pas repris (pour l'instant)

Prestations, marchés, conventions détaillées, profils en travers et en long, contacts / organismes,
fichiers MAJIC (exclus par principe). Les documents (étape v2.3) suivront la liste `RefRapportEtude`
quand c'est possible.
