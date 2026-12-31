package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.MinigameManifest
import com.openschedule.app.games.MinigameStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 元旦限定 H5 像素空战小游戏「雷霆战机甲」：把内置资源铺到私有目录，再进小游戏沙箱宿主。 */
@Composable
internal fun NewYearGameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var installed by remember { mutableStateOf<Pair<MinigameManifest, File>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        val res = withContext(Dispatchers.IO) {
            runCatching { MinigameStore(context.applicationContext).installAssetDir(MinigameStore.DROP2026_ASSET_DIR) }.getOrNull()
        }
        if (res != null) installed = res else failed = true
    }
    val game = installed
    when {
        game != null -> MinigameHostScreen(manifest = game.first, dir = game.second, onBack = onBack)
        failed -> {
            BackHandler { onBack() }
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("小游戏加载失败，请重试", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { attempt++ }) { Text("重试") }
                    Spacer(Modifier.width(10.dp))
                    Button(onClick = onBack) { Text("返回") }
                }
            }
        }
        else -> {
            BackHandler { onBack() }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}
