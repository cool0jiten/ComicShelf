package com.comicshelf


import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.comicshelf.data.local.ReaderDatabase
import com.comicshelf.ui.library.LibraryScreen
import com.comicshelf.ui.reader.ReaderScreen
import com.comicshelf.ui.theme.ComicsReaderTheme
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        var isSystemSplashReady = false

        splashScreen.setKeepOnScreenCondition { !isSystemSplashReady }

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dao = ReaderDatabase.getInstance(this).dao()

        setContent {
            ComicsReaderTheme {
                val navController = rememberNavController()
                val readerDao = remember { dao }
                var showCustomSplash by remember { mutableStateOf(true) }

                LaunchedEffect(Unit) {
                    isSystemSplashReady = true
                    delay(1550L.milliseconds)
                    showCustomSplash = false
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(navController = navController, startDestination = "library") {
                        composable("library") {
                            LibraryScreen(
                                dao = readerDao,
                                onOpenComic = { comic ->
                                    val encoded = Uri.encode(comic.uri)
                                    navController.navigate("reader/$encoded")
                                },
                                onOpenSettings = { /* Wire SettingsScreen here */ }
                            )
                        }
                        composable("reader/{uri}") { backStack ->
                            val rawUri = backStack.arguments?.getString("uri") ?: return@composable
                            val decodedUri = Uri.decode(rawUri)
                            Log.d("TAG", "decodedUri: $decodedUri raw uri $rawUri")
                            ReaderScreen(
                                comicUri = rawUri,
                                dao = readerDao,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    CustomSplashOverlay(
                        visible = showCustomSplash,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomSplashOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(durationMillis = 260)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0F19))
        ) {
            Image(
                painter = painterResource(R.drawable.background_img),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x990B0F19),
                                Color(0x660B0F19),
                                Color(0xE60B0F19)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
//                Image(
//                    painter = painterResource(R.drawable.bg_img),
//                    contentDescription = "Comic Shelf",
//                    modifier = Modifier.size(140.dp)
//                )
//                Spacer(Modifier.height(14.dp))
//                Text(
//                    text = "Created by Gemini",
//                    style = MaterialTheme.typography.headlineMedium,
//                    color = Color.White
//                )
            }
        }
    }
}