package fr.perso.debitsdoubsloue.digues.io

import android.database.sqlite.SQLiteDatabase
import fr.perso.debitsdoubsloue.digues.data.Schema
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Export pour QGIS : copie du GeoPackage enrichie (libellés lisibles à côté des codes SIRS,
 * vue « dernière observation »), avec les photos, dans un ZIP. La base de travail n'est pas modifiée.
 */
object GpkgExport {
    const val VIEW = "desordre_derniere_observation"

    /** Ajoute dans [copy] les colonnes `*_libelle` et la vue `desordre_derniere_observation`. */
    fun enrich(copy: File) {
        val db = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.beginTransaction()
            for (t in Schema.business) {
                val have = db.rawQuery("PRAGMA table_info(${t.name})", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
                for (c in t.cols) {
                    val lib = "${c.name}_libelle"
                    val ref = c.ref
                    val sql = when {
                        t.name == "singularite" && c.name == "type" ->
                            // la liste des types dépend de la classe (les échelles limnimétriques sont des « ouvrages particuliers »)
                            "(SELECT r.libelle FROM ref_valeur r WHERE r.code = singularite.type AND r.liste = COALESCE(" +
                                "(SELECT k.parent FROM ref_valeur k WHERE k.liste='LocalClasseSingularite' AND k.code = singularite.classe)," +
                                " CASE WHEN singularite.classe='EchelleLimnimetrique' THEN 'RefOuvrageParticulier' END))"
                        ref != null -> "(SELECT r.libelle FROM ref_valeur r WHERE r.liste='$ref' AND r.code = ${t.name}.${c.name})"
                        else -> null
                    } ?: continue
                    if (lib !in have) db.execSQL("ALTER TABLE ${t.name} ADD COLUMN $lib TEXT")
                    db.execSQL("UPDATE ${t.name} SET $lib = $sql")
                }
            }
            // urgence sur l'échelle 0-3 du Syndicat (abrégé SIRS)
            db.execSQL("ALTER TABLE observation ADD COLUMN urgence_niveau TEXT")
            db.execSQL("UPDATE observation SET urgence_niveau = (SELECT r.abrege FROM ref_valeur r WHERE r.liste='RefUrgence' AND r.code = observation.urgence)")
            db.execSQL("DROP VIEW IF EXISTS $VIEW")
            db.execSQL(
                """CREATE VIEW $VIEW AS SELECT d.fid AS fid, d.geom AS geom, d.uuid AS uuid,
                d.troncon_id AS troncon_id, (SELECT libelle FROM troncon t WHERE t.uuid = d.troncon_id) AS troncon_libelle,
                d.pr_debut AS pr_debut, d.pr_fin AS pr_fin,
                d.categorie AS categorie, d.categorie_libelle AS categorie_libelle, d.type AS type, d.type_libelle AS type_libelle,
                d.cote AS cote, d.cote_libelle AS cote_libelle, d.position AS position, d.position_libelle AS position_libelle,
                d.source AS source, d.source_libelle AS source_libelle, d.statut AS statut, d.statut_libelle AS statut_libelle,
                d.lieu_dit AS lieu_dit, d.description AS description, d.a_verifier AS a_verifier, d.date_debut AS date_debut, d.date_fin AS date_fin,
                o.uuid AS observation_uuid, o.date AS observation_date, o.observateur AS observateur,
                o.urgence AS urgence, o.urgence_niveau AS urgence_niveau, o.urgence_libelle AS urgence_libelle,
                o.evolution AS evolution, o.evolution_libelle AS evolution_libelle, o.suite AS suite, o.suite_libelle AS suite_libelle,
                o.origine AS origine, o.origine_libelle AS origine_libelle,
                (SELECT COUNT(*) FROM observation x WHERE x.desordre_id = d.uuid AND x.supprime = 0) AS nb_observations,
                (SELECT p.chemin FROM photo p WHERE p.objet_id = d.uuid AND p.supprime = 0 ORDER BY p.date DESC, p.fid DESC LIMIT 1) AS derniere_photo
                FROM desordre d LEFT JOIN observation o ON o.fid =
                  (SELECT y.fid FROM observation y WHERE y.desordre_id = d.uuid AND y.supprime = 0 ORDER BY y.date DESC, y.fid DESC LIMIT 1)
                WHERE d.supprime = 0""",
            )
            db.execSQL("DELETE FROM gpkg_geometry_columns WHERE table_name='$VIEW'")
            db.execSQL("DELETE FROM gpkg_contents WHERE table_name='$VIEW'")
            db.execSQL(
                "INSERT INTO gpkg_contents (table_name, data_type, identifier, description, srs_id, min_x, min_y, max_x, max_y) " +
                    "SELECT '$VIEW', 'features', 'Désordres et dernière observation', 'Désordre + sa dernière observation (vue)', 2154, min_x, min_y, max_x, max_y " +
                    "FROM gpkg_contents WHERE table_name='desordre'",
            )
            db.execSQL("INSERT INTO gpkg_geometry_columns VALUES ('$VIEW', 'geom', 'GEOMETRY', 2154, 0, 0)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.close()
        }
    }

    /** ZIP : le GeoPackage à la racine et les photos dans `photos/` (chemins relatifs inchangés). */
    fun zip(gpkg: File, photosDir: File?, out: File, gpkgName: String = gpkg.name) {
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.putNextEntry(ZipEntry(gpkgName)); gpkg.inputStream().use { it.copyTo(z) }; z.closeEntry()
            photosDir?.listFiles { f -> f.isFile && f.name.endsWith(".jpg", true) }?.sortedBy { it.name }?.forEach { f ->
                z.putNextEntry(ZipEntry("photos/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }
}
