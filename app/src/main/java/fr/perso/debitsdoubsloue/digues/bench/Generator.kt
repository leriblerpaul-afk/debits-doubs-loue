package fr.perso.debitsdoubsloue.digues.bench

import fr.perso.debitsdoubsloue.digues.data.TerrainDb
import fr.perso.debitsdoubsloue.digues.geo.Geom
import fr.perso.debitsdoubsloue.digues.geo.LinearRef
import java.time.LocalDate
import java.util.UUID
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Jeu de données de test **entièrement fictif** : une rivière inventée (« la Fictive ») et ses digues,
 * dessinées par des formules, sur un territoire sans rapport avec celui du Syndicat.
 * Volumes : 50 km de tronçons, 500 bornes, 2 000 désordres (≈ 3 000 observations), 5 000 photos, 30 000 parcelles.
 */
object Generator {
    /** Centre du territoire fictif (Lambert-93), loin du bassin du Doubs. */
    const val X0 = 600_000.0
    const val Y0 = 6_650_000.0

    data class Volumes(val kmDigues: Int = 50, val desordres: Int = 2000, val photos: Int = 5000, val parcelles: Int = 30_000, val singularites: Int = 150)

    /** Axe de la rivière fictive : x de 0 à 40 km, méandres. */
    fun river(t: Double): DoubleArray {
        val x = X0 + t
        val y = Y0 + 2500 * sin(t / 4200.0) + 600 * sin(t / 1300.0 + 1.0)
        return doubleArrayOf(x, y)
    }

    /** Ligne de digue parallèle à la rivière, décalée de [offset] m (gauche > 0), de [from] à [to] m, un sommet tous les 10 m. */
    private fun levee(from: Double, to: Double, offset: Double): DoubleArray {
        val pts = ArrayList<Double>()
        var t = from
        while (t <= to + 1e-6) {
            val p = river(t); val q = river(t + 1.0)
            val dx = q[0] - p[0]; val dy = q[1] - p[1]; val l = hypot(dx, dy)
            pts += p[0] - dy / l * offset; pts += p[1] + dx / l * offset
            t += 10.0
        }
        return pts.toDoubleArray()
    }

    fun generate(db: TerrainDb, v: Volumes = Volumes(), progress: (String) -> Unit = {}): Map<String, Long> {
        val r = Random(42)
        val timings = LinkedHashMap<String, Long>()
        fun <T> timed(label: String, f: () -> T): T { val t0 = System.nanoTime(); val x = f(); timings[label] = (System.nanoTime() - t0) / 1_000_000; return x }
        val today = LocalDate.now()

        progress("Systèmes et digues")
        val se = List(2) { i -> UUID.randomUUID().toString() to "SE fictif ${i + 1}" }
        timed("systemes") {
            db.insertMany("systeme_endiguement", se.mapIndexed { i, (u, l) ->
                val x = X0 + i * 20_000; val ring = doubleArrayOf(x, Y0 - 4000, x + 20_000, Y0 - 4000, x + 20_000, Y0 + 4000, x, Y0 + 4000, x, Y0 - 4000)
                mapOf<String, Any?>("uuid" to u, "libelle" to l, "classement" to "B", "commentaire" to "Données fictives") to Geom.Polygon(listOf(ring)) as Geom?
            }.asSequence(), "jeu de test")
        }
        // deux digues par système (rive gauche / rive droite), 12,5 km chacune ; tronçons de 2,5 km
        val half = v.kmDigues * 1000.0 / 2 / 2 // longueur par digue
        val digues = ArrayList<Triple<String, String, Pair<Double, Double>>>() // uuid, libellé, (offset, début)
        se.forEachIndexed { i, (seId, _) ->
            listOf(180.0 to "RG", -180.0 to "RD").forEach { (off, rive) -> digues += Triple(UUID.randomUUID().toString(), "Digue ${rive} ${i + 1}", off to i * half) }
        }
        timed("digues") {
            db.insertMany("digue", digues.mapIndexed { k, (u, l, p) ->
                mapOf<String, Any?>("uuid" to u, "libelle" to l, "systeme_id" to se[k / 2].first) to Geom.Line(levee(p.second, p.second + half, p.first)) as Geom?
            }.asSequence(), "jeu de test")
        }
        progress("Tronçons et bornes")
        data class T(val uuid: String, val label: String, val xy: DoubleArray)
        val troncons = ArrayList<T>()
        digues.forEach { (du, dl, p) ->
            var s = p.second; var k = 1
            while (s < p.second + half - 1) {
                val e = minOf(s + 2500.0, p.second + half)
                troncons += T(UUID.randomUUID().toString(), "${dl.replace("Digue ", "")} T$k", levee(s, e, p.first))
                s = e; k++
            }
        }
        timed("troncons") {
            db.insertMany("troncon", troncons.map { t ->
                mapOf<String, Any?>("uuid" to t.uuid, "libelle" to t.label, "digue_id" to digues.first { t.label.startsWith(it.second.removePrefix("Digue ")) }.first,
                    "type_troncon" to "1", "typologie" to "1", "longueur" to LinearRef.length(t.xy),
                    "rive" to if (t.label.startsWith("RG")) "1" else "2", "code_externe" to t.label.replace(" ", "-")) to Geom.Line(t.xy) as Geom?
            }.asSequence(), "jeu de test")
        }
        val bornes = ArrayList<Triple<String, Pair<T, Double>, Geom.Point>>()
        troncons.forEach { t ->
            var pr = 0.0
            val len = LinearRef.length(t.xy)
            while (pr <= len + 1e-6) { val p = LinearRef.pointAt(t.xy, pr); bornes += Triple(UUID.randomUUID().toString(), t to pr, Geom.Point(p[0], p[1])); pr += 100.0 }
        }
        timed("bornes") {
            db.insertMany("borne", bornes.mapIndexed { i, (u, tp, g) ->
                mapOf<String, Any?>("uuid" to u, "libelle" to "B${i + 1}", "troncon_id" to tp.first.uuid, "pr" to tp.second, "fictive" to false) to g as Geom?
            }.asSequence(), "jeu de test")
        }

        progress("Désordres et observations")
        val types = db.refs("RefTypeDesordre").filter { it.parent != null }
        val positions = db.refs("RefPosition").map { it.code }
        val statuts = listOf("OUVERT", "OUVERT", "SURVEILLE", "TRAITE", "CLOS")
        val urgences = listOf("1", "1", "2", "2", "3", "4")
        data class D(val uuid: String, val p: Geom.Point, val pr: Double, val t: T)
        val desordres = List(v.desordres) {
            val t = troncons[r.nextInt(troncons.size)]
            val len = LinearRef.length(t.xy)
            val pr = r.nextDouble(0.0, len)
            val base = LinearRef.pointAt(t.xy, pr)
            val ang = r.nextDouble(0.0, 6.283)
            D(UUID.randomUUID().toString(), Geom.Point(base[0] + 12 * cos(ang), base[1] + 12 * sin(ang)), pr, t)
        }
        timed("desordres") {
            db.insertMany("desordre", desordres.map { d ->
                val ty = types[r.nextInt(types.size)]
                mapOf<String, Any?>(
                    "uuid" to d.uuid, "troncon_id" to d.t.uuid, "pr_debut" to d.pr, "pr_fin" to d.pr,
                    "categorie" to ty.parent, "type" to ty.code, "cote" to listOf("1", "2")[r.nextInt(2)],
                    "position" to positions[r.nextInt(positions.size)], "statut" to statuts[r.nextInt(statuts.size)],
                    "description" to "Désordre fictif n° ${d.uuid.take(6)}", "date_debut" to today.minusDays(r.nextLong(0, 2000)).toString(),
                ) to d.p as Geom?
            }.asSequence(), "jeu de test")
        }
        val observations = ArrayList<Pair<String, D>>()
        timed("observations") {
            db.insertMany("observation", desordres.flatMap { d ->
                List(1 + r.nextInt(2)) { k ->
                    val ou = UUID.randomUUID().toString(); observations += ou to d
                    mapOf<String, Any?>(
                        "uuid" to ou, "desordre_id" to d.uuid, "date" to today.minusDays(r.nextLong(0, 1500) + 400L * k).toString(),
                        "observateur" to "Agent fictif", "urgence" to urgences[r.nextInt(urgences.size)],
                        "evolution" to listOf("NOUVEAU", "STABLE", "AGGRAVE", "AMELIORE")[r.nextInt(4)],
                        "origine" to listOf("EXPLOITATION", "STRUCTUREL", "AUTRE")[r.nextInt(3)],
                    ) to null as Geom?
                }
            }.asSequence(), "jeu de test")
        }
        progress("Singularités")
        timed("singularites") {
            // (classe SIRS, type, nom court)
            val kinds = listOf(
                Triple("OuvrageHydrauliqueAssocie", "5", "Clapet"), Triple("ReseauHydrauliqueFerme", "2", "Conduite"),
                Triple("OuvrageTelecomEnergie", "1", "Poteau"), Triple("EchelleLimnimetrique", "5", "Échelle"), Triple("OuvrageFranchissement", "1", "Rampe"),
            )
            val counters = HashMap<String, Int>()
            db.insertMany("singularite", (0 until v.singularites).asSequence().map { i ->
                val t = troncons[r.nextInt(troncons.size)]
                val pr = r.nextDouble(0.0, LinearRef.length(t.xy))
                val p = LinearRef.pointAt(t.xy, pr)
                val (classe, type, nom) = kinds[i % kinds.size]
                val digue = t.label.substringBefore(" T")
                val n = counters.merge("$nom $digue", 1, Int::plus)!!
                mapOf<String, Any?>(
                    "classe" to classe, "type" to type, "libelle" to "$nom $digue n°$n", "troncon_id" to t.uuid, "pr_debut" to pr, "pr_fin" to pr,
                    "cote" to listOf("1", "2")[r.nextInt(2)], "description" to "Singularité fictive", "date_debut" to today.minusYears(5).toString(),
                ) to Geom.Point(p[0], p[1]) as Geom?
            }, "jeu de test")
        }
        progress("Photos")
        timed("photos") {
            db.insertMany("photo", (0 until v.photos).asSequence().map { i ->
                val (ou, d) = observations[i % observations.size]
                mapOf<String, Any?>(
                    "uuid" to UUID.randomUUID().toString(), "observation_id" to ou, "objet_table" to "desordre", "objet_id" to d.uuid,
                    "chemin" to "photos/fictive_${i % 50}.jpg", "date" to today.toString(), "precision_gps" to 3.0 + r.nextDouble(5.0),
                    "azimut" to r.nextDouble(360.0), "auteur" to "Agent fictif",
                ) to Geom.Point(d.p.x + r.nextDouble(-3.0, 3.0), d.p.y + r.nextDouble(-3.0, 3.0)) as Geom?
            }, "jeu de test")
        }

        progress("Parcelles")
        timed("parcelles") {
            // bande de 3 km de large le long de la rivière, découpée en parcelles d'environ 65 m × 65 m
            val length = 40_000.0
            val cols = (length / 65).toInt()
            val rows = (v.parcelles + cols - 1) / cols
            val cell = 3000.0 / rows
            db.insertMany("parcelle", (0 until v.parcelles).asSequence().map { i ->
                val c = i % cols; val rr = i / cols
                val t = c * 65.0
                val axis = river(t)
                val x = axis[0]; val y = axis[1] - 1500 + rr * cell
                fun j() = r.nextDouble(-6.0, 6.0)
                val ring = doubleArrayOf(x + j(), y + j(), x + 65 + j(), y + j(), x + 65 + j(), y + cell + j(), x + j(), y + cell + j())
                val closed = ring + doubleArrayOf(ring[0], ring[1])
                val section = "Z" + ('A' + (c / 200) % 26)
                mapOf<String, Any?>(
                    "idu" to "99999000${section}${(i % 10000).toString().padStart(4, '0')}", "commune" to "Fictiveville", "insee" to "99999",
                    "section" to section, "numero" to (i % 10000).toString(), "contenance" to (65 * cell).toLong(), "millesime" to "fictif",
                ) to Geom.Multi(6, listOf(Geom.Polygon(listOf(closed)))) as Geom?
            }, "jeu de test")
        }
        return timings
    }
}
