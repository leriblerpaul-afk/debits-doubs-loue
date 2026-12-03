package fr.perso.debitsdoubsloue

import androidx.test.core.app.ApplicationProvider
import fr.perso.debitsdoubsloue.digues.bench.Generator
import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Crs
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.map.DLayer
import fr.perso.debitsdoubsloue.digues.map.LayerEngine
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Mesures indicatives sur le jeu de test complet (50 km, 2 000 désordres, 5 000 photos, 30 000 parcelles),
 * sur la machine d'intégration continue (JVM + SQLite de Robolectric : ce n'est PAS un téléphone).
 * Lancé seulement si DIGUES_BENCH est défini ; résultat écrit dans build/digues-bench.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiguesBenchTest {
    @Test fun mesures() {
        assumeTrue(!System.getenv("DIGUES_BENCH").isNullOrBlank())
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val f = File(ctx.filesDir, "bench.gpkg"); f.delete()
        val lines = ArrayList<String>()
        fun ms(t0: Long) = (System.nanoTime() - t0) / 1e6
        var t = System.nanoTime()
        val db = TerrainDb.open(f, "bench", { ctx.assets.open("sirs_refs.json").bufferedReader().readText() })
        lines += "| Création de la base + listes SIRS | %.0f ms |".format(ms(t))
        t = System.nanoTime()
        val w = Generator.generate(db)
        lines += "| Génération du jeu complet (${w.entries.joinToString(", ") { "${it.key} ${it.value} ms" }}) | %.0f ms |".format(ms(t))
        db.checkpoint()
        lines += "| Taille du fichier GeoPackage | %.1f Mo |".format(f.length() / 1e6)
        t = System.nanoTime()
        val e = LayerEngine(db).apply { rebuild() }
        lines += "| Index spatiaux (${DLayer.entries.sumOf { e.count(it) }} objets) | %.0f ms |".format(ms(t))
        val sw = Crs.lambert93.unproject(Generator.X0 - 1000, Generator.Y0 - 4000); val ne = Crs.lambert93.unproject(Generator.X0 + 41000, Generator.Y0 + 4000)
        val all = DLayer.entries.toSet()
        t = System.nanoTime(); var s = e.scene(sw[0], sw[1], ne[0], ne[1], 12.0, all)
        lines += "| Vue d'ensemble z12 à froid (${s.total} objets) | %.0f ms |".format(ms(t))
        t = System.nanoTime(); s = e.scene(sw[0], sw[1], ne[0], ne[1], 12.0, all)
        lines += "| Vue d'ensemble z12 en cache | %.1f ms |".format(ms(t))
        val axis = Generator.river(9000.0); val c = Crs.lambert93.unproject(axis[0], axis[1])
        t = System.nanoTime(); s = e.scene(c[0] - 0.012, c[1] - 0.008, c[0] + 0.012, c[1] + 0.008, 15.5, all)
        lines += "| Vue rapprochée z15,5 avec parcelles, à froid (${s.total} objets) | %.0f ms |".format(ms(t))
        t = System.nanoTime(); e.scene(c[0] - 0.012, c[1] - 0.008, c[0] + 0.012, c[1] + 0.008, 15.5, all)
        lines += "| Vue rapprochée en cache | %.1f ms |".format(ms(t))
        t = System.nanoTime()
        repeat(20) { db.insert("desordre", mapOf("description" to "mesure"), Geom.Point(Generator.X0, Generator.Y0)) }
        lines += "| Enregistrement d'un désordre (moyenne sur 20) | %.1f ms |".format(ms(t) / 20)
        db.close()
        val report = "| Mesure (CI, JVM) | Durée |\n|---|---|\n" + lines.joinToString("\n") + "\n"
        println(report)
        File("build/digues-bench.md").writeText(report)
    }
}
