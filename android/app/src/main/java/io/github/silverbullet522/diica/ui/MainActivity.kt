package io.github.silverbullet522.diica.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DiiCaTheme { GalleryApp() }
        }
    }
}

/** Callbacks screens use to start downloads and show the save location. */
class AppActions(
    val download: (start: () -> Unit) -> Unit,
    val showSaveLocation: () -> Unit,
)

@Composable
fun GalleryApp(viewModel: GalleryViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSaveLocation by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending?.invoke()
        pending = null
    }
    fun startWithPermission(start: () -> Unit) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pending = start
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            start()
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val start = pending
        pending = null
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            viewModel.chooseSaveTree(uri)
            start?.let { startWithPermission(it) }
        }
    }
    val actions = remember {
        AppActions(
            download = { start ->
                if (viewModel.refreshSaveTree() == null) {
                    pending = start
                    folderPicker.launch(null)
                } else {
                    startWithPermission(start)
                }
            },
            showSaveLocation = {
                viewModel.refreshSaveTree()
                showSaveLocation = true
            },
        )
    }

    val motion = LocalGalleryMotion.current
    fun openDraw(artist: String, pack: String, tab: DrawTab) {
        navController.navigate("draw/${Uri.encode(artist)}/${Uri.encode(pack)}/${tab.name}") { launchSingleTop = true }
    }
    NavHost(navController, startDestination = "artists",
        enterTransition = {
            if (motion) fadeIn(tween(180)) + slideInHorizontally(tween(275)) { it / 12 } else EnterTransition.None
        },
        exitTransition = { if (motion) fadeOut(tween(130)) else ExitTransition.None },
        popEnterTransition = { if (motion) fadeIn(tween(210)) else EnterTransition.None },
        popExitTransition = {
            if (motion) fadeOut(tween(155)) + slideOutHorizontally(tween(205)) { it / 14 } else ExitTransition.None
        },
    ) {
        composable("artists") {
            ArtistsScreen(viewModel, actions) { artist, drawing ->
                val route = if (drawing) "drawPacks" else "packs"
                navController.navigate("$route/${Uri.encode(artist.key)}")
            }
        }
        composable("packs/{key}") { entry ->
            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
            PacksScreen(viewModel, actions, key, onBack = { navController.popBackStack() },
                onOpen = { navController.navigate("detail/${Uri.encode(key)}/${Uri.encode(it.id)}") })
        }
        composable("drawPacks/{key}") { entry ->
            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
            PacksScreen(viewModel, actions, key, onBack = { navController.popBackStack() },
                onAlbum = { openDraw(key, it.id, DrawTab.Album) },
                onOpen = { openDraw(key, it.id, DrawTab.Pool) })
        }
        composable("detail/{key}/{id}") { entry ->
            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
            val id = Uri.decode(entry.arguments?.getString("id").orEmpty())
            DetailScreen(viewModel, actions, key, id, onBack = { navController.popBackStack() },
                onPreview = {
                    navController.navigate("preview/${Uri.encode(key)}/${Uri.encode(id)}/${Uri.encode(it.id)}")
                })
        }
        composable("draw/{key}/{id}/{tab}") { entry ->
            DrawScreen(viewModel,
                artistKey = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                packId = Uri.decode(entry.arguments?.getString("id").orEmpty()),
                initialTab = DrawTab.entries.firstOrNull { it.name == entry.arguments?.getString("tab") } ?: DrawTab.Pool,
                onClose = { if (navController.currentBackStackEntry == entry) navController.popBackStack() })
        }
        composable("preview/{key}/{id}/{item}",
            enterTransition = {
                if (motion) scaleIn(tween(330), initialScale = 0.88f) + fadeIn(tween(180)) else EnterTransition.None
            },
            popExitTransition = {
                if (motion) scaleOut(tween(200), targetScale = 0.92f) + fadeOut(tween(150)) else ExitTransition.None
            },
        ) { entry ->
            PreviewScreen(viewModel,
                artistKey = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                packId = Uri.decode(entry.arguments?.getString("id").orEmpty()),
                itemId = Uri.decode(entry.arguments?.getString("item").orEmpty()),
                onBack = { navController.popBackStack() })
        }
    }

    if (showSaveLocation) {
        SaveLocationDialog(viewModel.saveTree, onChange = { folderPicker.launch(null) },
            onDismiss = { showSaveLocation = false })
    }
}
