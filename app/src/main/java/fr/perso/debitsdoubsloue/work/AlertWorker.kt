package fr.perso.debitsdoubsloue.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.perso.debitsdoubsloue.MainActivity
import fr.perso.debitsdoubsloue.R
import fr.perso.debitsdoubsloue.app
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import fr.perso.debitsdoubsloue.vigicrues.AlertLogic
import fr.perso.debitsdoubsloue.vigicrues.VigiLevel
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Notifications locales (aucun serveur : c'est le téléphone qui vérifie, toutes les 15 min). */
object Notifier {
    const val CH_ALERTS = "alertes"
    const val CH_VIGI = "vigilance"
    const val EXTRA_ROUTE = "route"

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Alertes de seuil", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Dépassement (ou retour sous) d'un seuil que vous avez choisi, et dépassement prévu par VigiCrues"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_VIGI, "Vigilance crues", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Changement de couleur de vigilance des tronçons suivis"
            },
        )
    }

    fun allowed(ctx: Context): Boolean =
        NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun show(ctx: Context, id: Int, channel: String, title: String, text: String, route: String?) {
        if (!allowed(ctx)) return
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            if (route != null) putExtra(EXTRA_ROUTE, route)
        }
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFF009BBD.toInt())
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(if (channel == CH_ALERTS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ALARM.takeIf { channel == CH_ALERTS } ?: NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }
}

/** Contrôle des seuils d'alerte et de la vigilance des tronçons suivis. */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val s = app.prefs.current()
        if (!s.alertsEnabled) return Result.success()
        val repo = app.vigicrues
        val stations = repo.stations().associateBy { it.code }
        val vigi = repo.vigilance(maxAgeMs = 60_000L)?.second

        // 1. Vigilance des tronçons suivis
        if (vigi != null) {
            val followed = stations.values.map { it.tronconCode }.toSet()
            val old = repo.vigiStates()
            if (s.vigiNotifyLevel > 0) {
                for (c in AlertLogic.vigilanceChanges(old, vigi, followed, s.vigiNotifyLevel)) {
                    val up = c.to > c.from
                    Notifier.show(
                        applicationContext, ("vigi" + c.troncon).hashCode(), Notifier.CH_VIGI,
                        if (up) "Vigilance ${VigiLevel.label(c.to)} : ${c.name}" else "Vigilance abaissée : ${c.name}",
                        if (up) VigiLevel.meaning(c.to) else "Passage de ${VigiLevel.label(c.from)} à ${VigiLevel.label(c.to)}.",
                        "crues",
                    )
                }
            }
            repo.saveVigiStates(followed.associateWith { vigi[it]?.second ?: 1 })
        }

        // 2. Seuils personnels
        val rules = repo.rules().filter { it.enabled }
        val now = Instant.now().epochSecond
        for ((code, rs) in rules.groupBy { it.station }) {
            val st = stations[code]
            for ((g, gr) in rs.groupBy { it.grandeur }) {
                val obs = runCatching { repo.observations(code, g, 6) }.getOrDefault(emptyList())
                val latest = obs.lastOrNull()?.takeIf { now - it.t < 6 * 3600 }?.v
                val level = st?.let { vigi?.get(it.tronconCode)?.second } ?: 1
                val needFc = (st?.prevision ?: true) && gr.any { r -> !r.above && (level >= 2 || (latest != null && latest >= 0.7 * r.value)) }
                val fc = if (needFc) repo.forecast(code, g)?.points.orEmpty() else emptyList()
                for (r in gr) {
                    val res = AlertLogic.evaluate(r.value, r.above, latest, fc, r.forecastNotified)
                    val name = r.stationName
                    val v = { x: Double -> if (g == "Q") Format.dischargeWithUnit(x) else Format.heightWithUnit(x) }
                    val what = if (g == "Q") "Débit" else "Hauteur"
                    val seuil = "${r.label.ifBlank { "seuil" }} (${v(r.value)})"
                    val id = ("rule" + r.id).hashCode()
                    when {
                        res.notifyUp -> Notifier.show(
                            applicationContext, id, Notifier.CH_ALERTS, "⚠ $name : $seuil dépassé",
                            "$what actuelle ${v(latest!!)} au-dessus de $seuil.", "crue/$code",
                        )
                        res.notifyDown -> Notifier.show(
                            applicationContext, id, Notifier.CH_ALERTS, "$name : retour sous $seuil",
                            "$what actuelle ${v(latest!!)}.", "crue/$code",
                        )
                        res.notifyForecast -> {
                            val h = res.forecastHit!!
                            Notifier.show(
                                applicationContext, id, Notifier.CH_ALERTS, "Prévision : $name dépasserait $seuil",
                                "VigiCrues prévoit ${v(h.mean)} le ${Time.dateTime(h.t)}" +
                                    (fc.maxByOrNull { it.mean }?.let { m -> ", jusqu'à ${v(m.mean)} le ${Time.dateTime(m.t)}." } ?: "."),
                                "crue/$code",
                            )
                        }
                    }
                    val fcMark = when {
                        res.notifyForecast -> res.forecastHit!!.t
                        res.forecastHit == null && !res.above -> null
                        else -> r.forecastNotified
                    }
                    if (res.above != r.above || fcMark != r.forecastNotified) repo.saveRule(r.copy(above = res.above, forecastNotified = fcMark))
                }
            }
        }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            if (!enabled) { wm.cancelUniqueWork("alerts"); return }
            wm.enqueueUniquePeriodicWork(
                "alerts", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }

        /** Contrôle immédiat (après ajout d'un seuil). */
        fun runNow(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                "alerts-now", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<AlertWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}
