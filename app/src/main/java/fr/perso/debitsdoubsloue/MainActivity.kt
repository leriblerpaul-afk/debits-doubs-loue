package fr.perso.debitsdoubsloue

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import fr.perso.debitsdoubsloue.data.Settings
import fr.perso.debitsdoubsloue.data.ThemeMode
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Fence
import fr.perso.debitsdoubsloue.ui.pluie.PluieScreen
import androidx.compose.material.icons.outlined.Water
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.runtime.LaunchedEffect
import fr.perso.debitsdoubsloue.ui.crues.CrueStationScreen
import fr.perso.debitsdoubsloue.ui.crues.CruesAddScreen
import fr.perso.debitsdoubsloue.ui.crues.CruesManageScreen
import fr.perso.debitsdoubsloue.ui.crues.CruesScreen
import fr.perso.debitsdoubsloue.work.Notifier
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import fr.perso.debitsdoubsloue.ui.home.HomeScreen
import fr.perso.debitsdoubsloue.ui.nappes.NappesScreen
import fr.perso.debitsdoubsloue.ui.nappes.PiezoAddScreen
import fr.perso.debitsdoubsloue.ui.nappes.PiezoManageScreen
import fr.perso.debitsdoubsloue.ui.nappes.PiezoScreen
import fr.perso.debitsdoubsloue.ui.manage.AddStationScreen
import fr.perso.debitsdoubsloue.ui.manage.ManageScreen
import fr.perso.debitsdoubsloue.ui.settings.SettingsScreen
import fr.perso.debitsdoubsloue.ui.station.StationScreen
import fr.perso.debitsdoubsloue.ui.theme.DebitsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by app.prefs.settings.collectAsStateWithLifecycle(initialValue = Settings())
            val dark = when (settings.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DebitsTheme(darkTheme = dark) {
                val nav = rememberNavController()
                val entry by nav.currentBackStackEntryAsState()
                val route = entry?.destination?.route
                // ouverture depuis une notification d'alerte
                val target = remember { intent?.getStringExtra(Notifier.EXTRA_ROUTE) }
                LaunchedEffect(target) {
                    target ?: return@LaunchedEffect
                    if (target != "crues") goTabSafe(nav, "crues")
                    nav.navigate(target) { launchSingleTop = true }
                }
                val showBar = route == "home" || route == "nappes" || route == "pluie" || route == "crues" || route == "digues"
                fun goTab(r: String) = nav.navigate(r) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (showBar) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                NavigationBarItem(
                                    selected = route == "home", onClick = { goTab("home") },
                                    icon = { Icon(Icons.Outlined.Water, null) }, label = { Text("Rivières") },
                                )
                                NavigationBarItem(
                                    selected = route == "nappes", onClick = { goTab("nappes") },
                                    icon = { Icon(Icons.Outlined.Layers, null) }, label = { Text("Nappes") },
                                )
                                NavigationBarItem(
                                    selected = route == "crues", onClick = { goTab("crues") },
                                    icon = { Icon(Icons.Outlined.Warning, null) }, label = { Text("Crues") },
                                )
                                NavigationBarItem(
                                    selected = route == "pluie", onClick = { goTab("pluie") },
                                    icon = { Icon(Icons.Outlined.Umbrella, null) }, label = { Text("Pluie") },
                                )
                                NavigationBarItem(
                                    selected = route == "digues", onClick = { goTab("digues") },
                                    icon = { Icon(Icons.Outlined.Fence, null) }, label = { Text("Digues") },
                                )
                            }
                        }
                    },
                ) { inner ->
                    NavHost(
                        navController = nav,
                        startDestination = "home",
                        modifier = Modifier.padding(bottom = inner.calculateBottomPadding()),
                        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
                        exitTransition = { fadeOut() },
                        popEnterTransition = { fadeIn() },
                        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
                    ) {
                        composable("home") {
                            HomeScreen(
                                onOpenStation = { code -> nav.navigate("station/$code") },
                                onManage = { nav.navigate("manage") },
                                onSettings = { nav.navigate("settings") },
                            )
                        }
                        composable("nappes") {
                            NappesScreen(
                                onOpen = { id -> nav.navigate("piezo/$id") },
                                onManage = { nav.navigate("piezo_manage") },
                                onSettings = { nav.navigate("settings") },
                            )
                        }
                        composable("pluie") {
                            PluieScreen(
                                onOpenStation = { code -> nav.navigate("station/$code") },
                                onSettings = { nav.navigate("settings") },
                            )
                        }
                        composable("crues") {
                            CruesScreen(
                                onOpen = { code -> nav.navigate("crue/$code") },
                                onManage = { nav.navigate("crues_manage") },
                                onSettings = { nav.navigate("settings") },
                            )
                        }
                        composable("crue/{code}") { CrueStationScreen(onBack = { nav.popBackStack() }) }
                        composable("crues_manage") { CruesManageScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate("crues_add") }) }
                        composable("crues_add") { CruesAddScreen(onBack = { nav.popBackStack() }) }
                        composable("station/{code}") { StationScreen(onBack = { nav.popBackStack() }) }
                        composable("piezo/{id}") { PiezoScreen(onBack = { nav.popBackStack() }) }
                        composable("manage") { ManageScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate("add") }) }
                        composable("add") { AddStationScreen(onBack = { nav.popBackStack() }) }
                        composable("piezo_manage") { PiezoManageScreen(onBack = { nav.popBackStack() }, onAdd = { nav.navigate("piezo_add") }) }
                        composable("piezo_add") { PiezoAddScreen(onBack = { nav.popBackStack() }) }
                        composable("digues") {
                            fr.perso.debitsdoubsloue.ui.digues.DiguesScreen(
                                onSettings = { nav.navigate("digues_settings") },
                                onImport = { nav.navigate("digues_import") },
                            )
                        }
                        composable("digues_settings") {
                            fr.perso.debitsdoubsloue.ui.digues.DiguesSettingsScreen(onBack = { nav.popBackStack() }, onImport = { nav.navigate("digues_import") })
                        }
                        composable("digues_import") { fr.perso.debitsdoubsloue.ui.digues.DiguesImportScreen(onBack = { nav.popBackStack() }) }
                        composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
                    }
                }
            }
        }
    }
}

private fun goTabSafe(nav: androidx.navigation.NavHostController, r: String) = runCatching {
    nav.navigate(r) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true }
}
