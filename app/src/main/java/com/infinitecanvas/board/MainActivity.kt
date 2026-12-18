package com.infinitecanvas.board

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil.Coil
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme

class MainActivity : ComponentActivity() {
    private var showLogo by mutableStateOf(false)

    // Доска, открытая извне (ACTION_VIEW по .infcanvas): импортируем её как новую
    // и переходим в неё. Живёт в Activity, потому что HomeViewModel создаётся
    // внутри навигации; после обработки очищается, чтобы поворот экрана не импортировал повторно.
    private var pendingBoardUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // При пересоздании (поворот) intent остаётся тем же — повторно не открываем.
        pendingBoardUri = if (savedInstanceState == null) openBoardUri(intent) else null
        showLogo = savedInstanceState == null &&
            pendingBoardUri == null &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0

        val container = AppContainer(this)
        Coil.setImageLoader(container.imageLoader)

        // Зависимости передаются готовыми: контент setContent пересоздаётся при
        // рекомпозиции, а создавать Room/репозиторий внутри composable нельзя — дубликаты.
        setContent {
            InfCanvasTheme {
                AppNavHost(
                    repository = container.repository,
                    thumbnailGenerator = container.thumbnailGenerator,
                    imageStore = container.imageStore,
                    idGenerator = container.idGenerator,
                    applicationScope = container.applicationScope,
                    settingsStore = container.settingsStore,
                    boardTransfer = container.boardTransfer,
                    formulaStore = container.formulaStore,
                    incomingBoardUri = pendingBoardUri,
                    onIncomingBoardUriHandled = { pendingBoardUri = null }
                )
                if (showLogo) LaunchLogo { showLogo = false }
            }
        }
    }

    // launchMode="singleTop": файл открывают при уже запущенном приложении.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openBoardUri(intent)?.let { pendingBoardUri = it }
    }

    override fun onStop() {
        // Если свернули во время заставки, вернуться сразу к содержимому.
        showLogo = false
        super.onStop()
    }
}
