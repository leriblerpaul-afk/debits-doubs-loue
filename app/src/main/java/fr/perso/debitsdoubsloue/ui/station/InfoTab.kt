package fr.perso.debitsdoubsloue.ui.station

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.perso.debitsdoubsloue.data.StationStats
import fr.perso.debitsdoubsloue.ui.components.KeyValue
import fr.perso.debitsdoubsloue.ui.components.SectionCard
import fr.perso.debitsdoubsloue.util.Format
import fr.perso.debitsdoubsloue.util.Time
import java.time.LocalDate
import java.util.Locale

@Composable
fun InfoTab(vm: StationViewModel) {
    val info by vm.info.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val st = vm.station
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionCard("Station") {
            KeyValue("Libellé", info?.libelle ?: st.label)
            KeyValue("Cours d'eau", info?.coursEau ?: st.group)
            info?.commune?.let { KeyValue("Commune", Format.placeName(it) + (info?.departement?.let { d -> " ($d)" } ?: "")) }
            KeyValue("Code station (H, temps réel)", st.codeStation)
            KeyValue("Code site (Q, données élaborées)", st.codeSite)
            KeyValue("Grandeurs mesurées", if (st.hasDischarge) "Hauteur et débit" else "Hauteur uniquement")
            info?.enService?.let { KeyValue("En service", if (it) "Oui" else "Non") }
        }
        SectionCard("Localisation") {
            val lat = info?.latitude
            val lon = info?.longitude
            if (lat != null && lon != null) {
                KeyValue("Latitude", "%.5f".format(Locale.FRANCE, lat))
                KeyValue("Longitude", "%.5f".format(Locale.FRANCE, lon))
            }
            info?.altitude?.let { KeyValue("Altitude de référence", "${it.toInt()} m") }
            if (lat != null && lon != null) {
                Button(
                    onClick = {
                        val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(st.label)})")
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Icon(Icons.Outlined.Map, null)
                    Text("  Ouvrir dans Maps")
                }
            } else if (info == null) {
                Text("Informations du référentiel indisponibles (connexion ?).", style = MaterialTheme.typography.bodySmall)
            }
        }
        SectionCard("Période couverte") {
            info?.dateOuverture?.let { KeyValue("Ouverture de la station", Time.day(LocalDate.parse(it.take(10)))) }
            info?.dateFermeture?.let { KeyValue("Fermeture", Time.day(LocalDate.parse(it.take(10)))) }
            when (val s = stats.stats) {
                is StationStats.Discharge -> {
                    s.stats.firstDate?.let { a ->
                        KeyValue("Débits journaliers (QmnJ)", "${Time.day(LocalDate.parse(a))} → ${s.stats.lastDate?.let { Time.day(LocalDate.parse(it)) }}")
                    }
                    KeyValue("Années complètes", s.stats.period.label)
                }
                is StationStats.Height -> {
                    s.stats.firstDate?.let { a ->
                        KeyValue("Hauteurs (HIXnJ)", "${Time.day(LocalDate.parse(a))} → ${s.stats.lastDate?.let { Time.day(LocalDate.parse(it)) }}")
                    }
                }
                null -> Text(
                    "La période de données s'affiche une fois les statistiques calculées.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        info?.commentaire?.takeIf { it.isNotBlank() }?.let {
            SectionCard("Commentaire du producteur") { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
        Text(
            "Source : Hub'Eau – API Hydrométrie (eaufrance). Application personnelle non officielle.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp).navigationBarsPadding(),
        )
        Spacer(Modifier.height(16.dp))
    }
}
