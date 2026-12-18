package com.infinitecanvas.board

import android.net.Uri
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.infinitecanvas.board.domain.port.AppSettingsStore
import com.infinitecanvas.board.domain.port.BoardThumbnailer
import com.infinitecanvas.board.domain.port.BoardTransfer
import com.infinitecanvas.board.domain.port.FormulaStore
import com.infinitecanvas.board.domain.port.IdGenerator
import com.infinitecanvas.board.domain.port.ImageStore
import com.infinitecanvas.board.domain.repository.BoardRepository
import com.infinitecanvas.board.presentation.screen.board.BoardRoute
import com.infinitecanvas.board.presentation.screen.home.HomeRoute
import com.infinitecanvas.board.presentation.screen.settings.SettingsRoute
import kotlinx.coroutines.CoroutineScope

@Composable
fun AppNavHost(
    repository: BoardRepository,
    thumbnailGenerator: BoardThumbnailer,
    imageStore: ImageStore,
    idGenerator: IdGenerator,
    applicationScope: CoroutineScope,
    settingsStore: AppSettingsStore,
    boardTransfer: BoardTransfer,
    formulaStore: FormulaStore,
    incomingBoardUri: Uri? = null,
    onIncomingBoardUriHandled: () -> Unit = {}
) {
    val navController = rememberNavController()

    // Файл могли открыть извне, когда приложение уже стоит на экране доски или настроек:
    // сначала возвращаемся на Home — там файл импортируется и откроется уже новая доска.
    LaunchedEffect(incomingBoardUri) {
        if (incomingBoardUri != null) {
            navController.popBackStack(route = "home", inclusive = false)
        }
    }

    SharedTransitionLayout {
        NavHost(
            navController = navController,
            startDestination = "home",
            enterTransition = { fadeIn(tween(BoardDuration)) },
            exitTransition = { fadeOut(tween(BoardDuration)) }
        ) {
            composable("home") {
                HomeRoute(
                    previewModifier = { id -> boardBounds(id, this, isPreview = true) },
                    repository = repository,
                    settingsStore = settingsStore,
                    boardTransfer = boardTransfer,
                    initialImportUri = incomingBoardUri,
                    onInitialImportHandled = onIncomingBoardUriHandled,
                    onOpenSettings = { navController.navigate("settings") { launchSingleTop = true } },
                    onOpenBoard = { boardId ->
                        navController.navigate("board/$boardId") {
                            // launchSingleTop гасит двойной тап по карточке: иначе в бэкстеке две одинаковые доски
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(
                route = "settings",
                enterTransition = { settingsEnter },
                popExitTransition = { settingsExit }
            ) {
                SettingsRoute(settingsStore, onNavigateBack = { navController.popBackStack() })
            }

            composable(
                route = "board/{boardId}",
                arguments = listOf(navArgument("boardId") { type = NavType.LongType })
            ) { backStackEntry ->
                // Тип аргумента объявлен LongType выше: без явного типа Navigation отдал бы строку и getLong вернул бы 0
                val boardId = backStackEntry.arguments?.getLong("boardId") ?: return@composable
                Box(boardBounds(boardId, this, isPreview = false).fillMaxSize()) {
                    BoardRoute(
                        boardId = boardId,
                        repository = repository,
                        thumbnailGenerator = thumbnailGenerator,
                        imageStore = imageStore,
                        idGenerator = idGenerator,
                        applicationScope = applicationScope,
                        formulaStore = formulaStore,
                        settingsStore = settingsStore,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
