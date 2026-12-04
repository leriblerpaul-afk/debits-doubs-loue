package fr.perso.debitsdoubsloue.digues.data

/**
 * Modèle de données du module Digues & Terrain, aligné sur le SIRS Digues V2
 * (voir docs/correspondance_SIRS.md). Stockage : GeoPackage, Lambert-93 (EPSG:2154).
 *
 * [Col.ref] = nom de la liste de valeurs (table ref_valeur) : tables officielles du SIRS (« Ref… »)
 * ou listes propres à l'appli (« Local… »).
 */
data class Col(val name: String, val type: String, val ref: String? = null, val label: String = name)

data class TableDef(
    val name: String,
    val label: String,
    /** null = table attributaire (sans géométrie). */
    val geometry: String?,
    val cols: List<Col>,
    /** Objet daté (date de début / date de fin, comme dans le SIRS : rien ne s'efface). */
    val dated: Boolean = true,
)

object Schema {
    const val SRS = 2154
    const val GEOM = "geom"

    /** Colonnes communes à toutes les tables métier (synchronisation multi-utilisateurs). */
    val common = listOf(
        Col("uuid", "TEXT", label = "Identifiant (UUID)"),
        Col("cree_le", "DATETIME", label = "Créé le"),
        Col("modifie_le", "DATETIME", label = "Modifié le"),
        Col("cree_par", "TEXT", label = "Créé par"),
        Col("appareil_id", "TEXT", label = "Appareil"),
        Col("supprime", "BOOLEAN", label = "Supprimé"),
    )
    private val dates = listOf(Col("date_debut", "DATE", label = "Date de début"), Col("date_fin", "DATE", label = "Date de fin"))
    private val reperage = listOf(
        Col("troncon_id", "TEXT", label = "Tronçon"),
        Col("pr_debut", "REAL", label = "PR début (m)"),
        Col("pr_fin", "REAL", label = "PR fin (m)"),
        Col("borne_ref_id", "TEXT", label = "Borne de référence (début)"),
        Col("distance_borne", "REAL", label = "Distance à la borne (m)"),
        Col("sens", "TEXT", "LocalSens", "Amont/aval de la borne"),
        Col("borne_fin_id", "TEXT", label = "Borne de référence (fin)"),
        Col("distance_borne_fin", "REAL", label = "Distance à la borne de fin (m)"),
        Col("sens_fin", "TEXT", "LocalSens", "Amont/aval de la borne de fin"),
    )

    val systeme = TableDef(
        "systeme_endiguement", "Systèmes d'endiguement", "GEOMETRY",
        listOf(
            Col("libelle", "TEXT", label = "Libellé"), Col("classement", "TEXT", label = "Classe"),
            Col("niveau_protection", "TEXT", label = "Niveau de protection"), Col("population_protegee", "INTEGER", label = "Population protégée"),
            Col("commentaire", "TEXT", label = "Commentaire"), Col("code_externe", "TEXT", label = "Identifiant d'origine"),
        ),
    )
    val digue = TableDef(
        "digue", "Digues", "GEOMETRY",
        listOf(
            Col("libelle", "TEXT", label = "Libellé"), Col("systeme_id", "TEXT", label = "Système d'endiguement"),
            Col("commentaire", "TEXT", label = "Commentaire"), Col("code_externe", "TEXT", label = "Identifiant d'origine"),
        ),
    )
    val troncon = TableDef(
        "troncon", "Tronçons de gestion", "LINESTRING",
        listOf(
            Col("libelle", "TEXT", label = "Libellé"), Col("digue_id", "TEXT", label = "Digue"),
            Col("type_troncon", "TEXT", "RefTypeTroncon", "Type de tronçon"), Col("typologie", "TEXT", "RefTypologieTroncon", "Typologie"),
            Col("rive", "TEXT", "RefRive", "Rive"), Col("longueur", "REAL", label = "Longueur (m)"),
            Col("commentaire", "TEXT", label = "Commentaire"), Col("code_externe", "TEXT", label = "Identifiant d'origine"),
        ),
    )
    val borne = TableDef(
        "borne", "Bornes", "POINT",
        listOf(
            Col("libelle", "TEXT", label = "Libellé"), Col("troncon_id", "TEXT", label = "Tronçon"), Col("pr", "REAL", label = "PR (m)"),
            Col("fictive", "BOOLEAN", label = "Borne fictive"), Col("commentaire", "TEXT", label = "Commentaire"),
            Col("code_externe", "TEXT", label = "Identifiant d'origine"),
        ),
    )
    val visite = TableDef(
        "visite", "Visites", "LINESTRING",
        listOf(
            Col("nom", "TEXT", label = "Nom"), Col("type_visite", "TEXT", "LocalTypeVisite", "Type de visite"),
            Col("debut", "DATETIME", label = "Début"), Col("fin", "DATETIME", label = "Fin"), Col("agents", "TEXT", label = "Agents"),
            Col("meteo", "TEXT", label = "Météo"), Col("station_ref", "TEXT", label = "Station hydrométrique de référence"),
            Col("debit", "REAL", label = "Débit à la station (m³/s)"), Col("hauteur", "REAL", label = "Hauteur à la station (m)"),
            Col("commentaire", "TEXT", label = "Commentaire"),
        ),
        dated = false,
    )
    val desordre = TableDef(
        "desordre", "Désordres", "GEOMETRY",
        reperage + listOf(
            Col("categorie", "TEXT", "RefCategorieDesordre", "Catégorie"), Col("type", "TEXT", "RefTypeDesordre", "Type"),
            Col("cote", "TEXT", "RefCote", "Côté"), Col("position", "TEXT", "RefPosition", "Position"),
            Col("source", "TEXT", "RefSource", "Source"), Col("lieu_dit", "TEXT", label = "Lieu-dit"),
            Col("description", "TEXT", label = "Description"), Col("statut", "TEXT", "LocalStatutDesordre", "Statut"),
            Col("a_verifier", "TEXT", label = "À vérifier"),
        ),
    )
    val observation = TableDef(
        "observation", "Observations", null,
        listOf(
            Col("desordre_id", "TEXT", label = "Désordre"), Col("visite_id", "TEXT", label = "Visite"),
            Col("date", "DATETIME", label = "Date"), Col("observateur", "TEXT", label = "Observateur"),
            Col("urgence", "TEXT", "RefUrgence", "Urgence"), Col("evolution", "TEXT", "LocalEvolution", "Évolution"),
            Col("suite", "TEXT", "RefSuiteApporter", "Suite à apporter"), Col("origine", "TEXT", "LocalOrigine", "Type d'origine"),
            Col("longueur", "REAL", label = "Longueur (m)"), Col("largeur", "REAL", label = "Largeur (m)"),
            Col("profondeur", "REAL", label = "Profondeur (m)"), Col("description", "TEXT", label = "Description"),
        ),
        dated = false,
    )
    val photo = TableDef(
        "photo", "Photos", "POINT",
        listOf(
            Col("observation_id", "TEXT", label = "Observation"), Col("objet_table", "TEXT", label = "Table de l'objet lié"),
            Col("objet_id", "TEXT", label = "Objet lié"), Col("chemin", "TEXT", label = "Fichier (chemin relatif)"),
            Col("date", "DATETIME", label = "Date"), Col("precision_gps", "REAL", label = "Précision GPS (m)"),
            Col("azimut", "REAL", label = "Azimut (°)"), Col("orientation", "TEXT", "RefOrientationPhoto", "Orientation"),
            Col("cote", "TEXT", "RefCote", "Côté"), Col("auteur", "TEXT", label = "Auteur"), Col("legende", "TEXT", label = "Légende"),
        ),
        dated = false,
    )
    val singularite = TableDef(
        "singularite", "Singularités (réseaux et ouvrages)", "GEOMETRY",
        reperage + listOf(
            Col("classe", "TEXT", "LocalClasseSingularite", "Classe SIRS"), Col("type", "TEXT", label = "Type (liste de la classe)"),
            Col("cote", "TEXT", "RefCote", "Côté"), Col("position", "TEXT", "RefPosition", "Position"),
            Col("libelle", "TEXT", label = "Libellé"), Col("description", "TEXT", label = "Description"),
            Col("largeur", "REAL", label = "Largeur (m)"), Col("diametre", "REAL", label = "Diamètre (m)"),
            Col("a_verifier", "TEXT", label = "À vérifier"),
        ),
    )
    val document = TableDef(
        "document", "Documents", null,
        listOf(
            Col("titre", "TEXT", label = "Titre"), Col("type", "TEXT", "LocalTypeDocument", "Type"), Col("date", "DATE", label = "Date"),
            Col("auteur", "TEXT", label = "Auteur"), Col("mots_cles", "TEXT", label = "Mots-clés"),
            Col("chemin", "TEXT", label = "Fichier local (chemin relatif)"), Col("url", "TEXT", label = "Adresse du stockage central"),
            Col("taille", "INTEGER", label = "Taille (octets)"), Col("empreinte", "TEXT", label = "Empreinte SHA-256"),
            Col("mime", "TEXT", label = "Format (type MIME)"), Col("nom_fichier", "TEXT", label = "Nom du fichier d'origine"),
            Col("drive_id", "TEXT", label = "Identifiant dans le Drive partagé"),
        ),
        dated = false,
    )
    val documentLien = TableDef(
        "document_lien", "Liens documents ↔ objets", null,
        listOf(Col("document_id", "TEXT", label = "Document"), Col("objet_table", "TEXT", label = "Table de l'objet"), Col("objet_id", "TEXT", label = "Objet")),
        dated = false,
    )
    val parcelle = TableDef(
        "parcelle", "Parcelles cadastrales (plan public)", "MULTIPOLYGON",
        listOf(
            Col("idu", "TEXT", label = "IDU"), Col("commune", "TEXT", label = "Commune"), Col("insee", "TEXT", label = "Code INSEE"),
            Col("section", "TEXT", label = "Section"), Col("numero", "TEXT", label = "Numéro"), Col("contenance", "INTEGER", label = "Contenance (m²)"),
            Col("millesime", "TEXT", label = "Millésime"),
        ),
        dated = false,
    )

    val business = listOf(systeme, digue, troncon, borne, visite, desordre, observation, photo, singularite, document, documentLien, parcelle)

    /** Listes de valeurs : tables officielles du SIRS + listes propres à l'appli (modifiables, CSV). */
    val refValeur = TableDef(
        "ref_valeur", "Listes de valeurs", null,
        listOf(
            Col("liste", "TEXT", label = "Liste"), Col("code", "TEXT", label = "Code"), Col("libelle", "TEXT", label = "Libellé"),
            Col("abrege", "TEXT", label = "Abrégé"), Col("parent", "TEXT", label = "Parent"), Col("ordre", "INTEGER", label = "Ordre"),
            Col("actif", "BOOLEAN", label = "Active"),
        ),
        dated = false,
    )
    /** Journal des modifications par appareil (base de la future synchronisation). */
    val journal = TableDef(
        "journal", "Journal des modifications", null,
        listOf(
            Col("table_nom", "TEXT"), Col("objet_uuid", "TEXT"), Col("operation", "TEXT"),
            Col("horodatage", "DATETIME"), Col("appareil_id", "TEXT"), Col("cree_par", "TEXT"),
            Col("detail", "TEXT"),
        ),
        dated = false,
    )

    fun table(name: String) = business.first { it.name == name }

    /** Listes propres à l'appli (pas d'équivalent direct dans les tables de référence du SIRS). */
    val localLists: Map<String, List<Pair<String, String>>> = mapOf(
        "LocalTypeVisite" to listOf("VSP" to "Surveillance programmée", "VTA" to "Visite technique approfondie", "POSTCRUE" to "Post-crue", "CRUE" to "En crue", "AUTRE" to "Autre"),
        "LocalStatutDesordre" to listOf("OUVERT" to "Ouvert", "SURVEILLE" to "Surveillé", "TRAITE" to "Traité", "CLOS" to "Clos"),
        "LocalEvolution" to listOf("NOUVEAU" to "Nouveau", "STABLE" to "Stable", "AGGRAVE" to "Aggravé", "AMELIORE" to "Amélioré"),
        "LocalOrigine" to listOf("EXPLOITATION" to "Exploitation", "STRUCTUREL" to "Structurel", "AUTRE" to "Autre"),
        "LocalSens" to listOf("amont" to "En amont de la borne", "aval" to "En aval de la borne"),
        "LocalTypeDocument" to listOf(
            "CONVENTION" to "Convention", "VPF" to "VPF", "VTA" to "VTA (visite technique approfondie)", "POSTCRUE" to "Rapport post-crue",
            "EDD" to "Étude de dangers", "ARRETE" to "Arrêté", "ETUDE" to "Étude", "PV" to "PV de travaux", "PLAN" to "Plan",
            "MARCHE" to "Marché", "COURRIER" to "Courrier", "PHOTO_ANCIENNE" to "Photo ancienne", "AUTRE" to "Autre", "A_CLASSER" to "À classer",
        ),
        // classe SIRS → liste de types correspondante (colonne « parent »)
        "LocalClasseSingularite" to listOf(
            "VoieAcces" to "Rampe et voie d'accès", "VoieDigue" to "Voie sur digue", "OuvrageFranchissement" to "Ouvrage de franchissement",
            "OuvrageVoirie" to "Ouvrage de voirie", "ReseauHydrauliqueFerme" to "Buse / ouvrage traversant (réseau fermé)",
            "OuvrageHydrauliqueAssocie" to "Ouvrage hydraulique associé (vanne, clapet…)", "ReseauHydrauliqueCielOuvert" to "Réseau hydraulique à ciel ouvert",
            "ReseauTelecomEnergie" to "Réseau électrique / télécom / pipeline", "OuvrageTelecomEnergie" to "Poteau, transformateur, coffret…",
            "EchelleLimnimetrique" to "Échelle limnimétrique", "OuvrageParticulier" to "Ouvrage particulier", "Autre" to "Autre",
        ),
    )

    /** Pour chaque classe de singularité, la liste SIRS qui donne ses types. */
    val singulariteTypes = mapOf(
        "VoieAcces" to "RefUsageVoie", "VoieDigue" to "RefVoieDigue", "OuvrageFranchissement" to "RefOuvrageFranchissement",
        "OuvrageVoirie" to "RefOuvrageVoirie", "ReseauHydrauliqueFerme" to "RefConduiteFermee",
        "OuvrageHydrauliqueAssocie" to "RefOuvrageHydrauliqueAssocie", "ReseauHydrauliqueCielOuvert" to "RefReseauHydroCielOuvert",
        "ReseauTelecomEnergie" to "RefReseauTelecomEnergie", "OuvrageTelecomEnergie" to "RefOuvrageTelecomEnergie",
        "OuvrageParticulier" to "RefOuvrageParticulier",
    )
}
