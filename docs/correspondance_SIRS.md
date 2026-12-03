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

## Tronçons

| SIRS `TronconDigue` | Appli `troncon` | Liste |
|---|---|---|
| `libelle` | `libelle` | |
| `typeTronconId` | `type_troncon` | `RefTypeTroncon` |
| `typologieTronconId` | `typologie` | `RefTypologieTroncon` |
| `typeRiveId` | `rive` | `RefRive` |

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
