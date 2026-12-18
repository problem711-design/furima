package com.example.myapplication

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.myapplication.ui.components.ClaudeApprovalDialog
import com.example.myapplication.ui.components.ClaudeCompletionDialog
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.myapplication.ui.FleaMarketViewModel
import com.example.myapplication.ui.screens.ItemDetailScreen
import com.example.myapplication.ui.screens.ItemEditScreen
import com.example.myapplication.ui.screens.ItemListScreen
import com.example.myapplication.ui.screens.PcSyncScreen
import com.example.myapplication.ui.screens.SalesAnalysisScreen
import com.example.myapplication.ui.screens.SettingsStorageScreen
import com.example.myapplication.ui.screens.TrashScreen
import com.example.myapplication.ui.theme.MyApplicationTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Coil.setImageLoader {
            ImageLoader.Builder(applicationContext)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(0.15)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(applicationContext.cacheDir, "coil_image_cache"))
                        .maxSizeBytes(64L * 1024L * 1024L)
                        .build()
                }
                .allowRgb565(true)
                .crossfade(false)
                .build()
        }
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    FleaMarketApp()
                }
            }
        }
    }
}

@Composable
fun FleaMarketApp() {
    val navController = rememberNavController()
    val viewModel: FleaMarketViewModel = viewModel()

    // Build 13 (13-4): 承認・確認の送信失敗を一度だけ Toast で知らせる
    val claudeActionInProgress by viewModel.claudeActionInProgress.collectAsState()
    val claudeActionMessage by viewModel.claudeActionMessage.collectAsState()
    val appContext = LocalContext.current
    LaunchedEffect(claudeActionMessage) {
        val msg = claudeActionMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
            viewModel.clearClaudeActionMessage()
        }
    }

    // フェーズ 5-4 / 6-2: 「Museに送る」一括承認ダイアログ (NavHost の外側のアプリレベルオーバーレイ, Q3)。
    // 承認はアプリがフォアグラウンドの間に届く。フェーズ 6-2 (6-2-7) で画面連動の抑止を追加:
    // 商品編集画面にいる間は、承認待ちが全てスマホ発の場合に限り表示を抑止する
    // (編集画面には帯が出る。PC 発が混ざる場合と、帯タップで解除された場合は即時表示)。
    // 「いったん閉じる」で非表示にした分は、新しい承認待ちが来るまで再表示しない (6-2-2)。
    val pendingClaudeApprovals by viewModel.pendingClaudeApprovals.collectAsState()
    val dismissedClaudeApprovalIds by viewModel.dismissedClaudeApprovalIds.collectAsState()
    val claudeApprovalThumbnails by viewModel.pendingClaudeApprovalThumbnails.collectAsState()
    val claudeApprovalPeekRequested by viewModel.claudeApprovalPeekRequested.collectAsState()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route ?: ""
    // フェーズ 6-5 是正 (37-3): 詳細・編集以外の画面へ移ったら加工ラベルの閲覧セッションを終了する
    LaunchedEffect(currentRoute) {
        if (!currentRoute.startsWith("item_detail") && !currentRoute.startsWith("item_edit")) {
            viewModel.endLabelVisit()
        }
    }
    val inItemEditScreen = currentRoute.startsWith("item_edit")
    val visibleClaudeApprovals = pendingClaudeApprovals.filter { !dismissedClaudeApprovalIds.contains(it.jobId) }
    val anyPcOriginPending = visibleClaudeApprovals.any { it.origin == "pc" }
    val showClaudeApprovalDialog = visibleClaudeApprovals.isNotEmpty() &&
        (!inItemEditScreen || anyPcOriginPending || claudeApprovalPeekRequested)
    if (showClaudeApprovalDialog) {
        ClaudeApprovalDialog(
            jobs = visibleClaudeApprovals.take(10),
            totalPendingCount = visibleClaudeApprovals.size,
            thumbnails = claudeApprovalThumbnails,
            isProcessing = claudeActionInProgress,
            onRespond = { checkedIds, displayedIds -> viewModel.respondToClaudeApprovals(checkedIds, displayedIds) },
            onCloseForNow = { viewModel.dismissClaudeApprovalForNow() }
        )
    }

    // フェーズ 5-5: 完了通知ダイアログ (確認は全端末で共有される)
    // レビュー 24-2: 表示条件は承認ダイアログの実表示に連動させる (抑止中の承認待ちに長くマスクされないため)。
    // 「いったん閉じる」で非表示にした完了は、非表示集合で除外して数える (残件表示も除外後の件数)。
    val unackedClaudeCompletions by viewModel.unackedClaudeCompletions.collectAsState()
    val dismissedClaudeCompletionIds by viewModel.dismissedClaudeCompletionIds.collectAsState()
    val visibleClaudeCompletions = unackedClaudeCompletions.filter { !dismissedClaudeCompletionIds.contains(it.jobId) }
    if (!showClaudeApprovalDialog) {
        visibleClaudeCompletions.minByOrNull { it.createdAt }?.let { job ->
            ClaudeCompletionDialog(
                job = job,
                remainingCount = visibleClaudeCompletions.size,
                isProcessing = claudeActionInProgress,
                onAcknowledge = { viewModel.acknowledgeClaudeCompletion(job.jobId) },
                onCloseForNow = { viewModel.dismissClaudeCompletionForNow(job.jobId) }
            )
        }
    }

    NavHost(
        navController = navController,
        startDestination = "main_tabs"
    ) {
        composable("main_tabs") {
            MainTabsContainer(
                viewModel = viewModel,
                onNavigateToDetail = { itemId ->
                    navController.navigate("item_detail/$itemId")
                },
                onNavigateToAdd = {
                    navController.navigate("item_edit/0")
                },
                onNavigateToEdit = { itemId ->
                    navController.navigate("item_edit/$itemId")
                },
                onNavigateToTrash = {
                    navController.navigate("trash")
                }
            )
        }

        composable("trash") {
            TrashScreen(
                viewModel = viewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = "item_detail/{itemId}",
            arguments = listOf(navArgument("itemId") { type = NavType.IntType })
        ) { backStackEntry ->
            val itemId = backStackEntry.arguments?.getInt("itemId") ?: 0
            ItemDetailScreen(
                itemId = itemId,
                viewModel = viewModel,
                onNavigateToEdit = { editItemId ->
                    navController.navigate("item_edit/$editItemId")
                },
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = "item_edit/{itemId}",
            arguments = listOf(navArgument("itemId") { type = NavType.IntType })
        ) { backStackEntry ->
            val itemId = backStackEntry.arguments?.getInt("itemId") ?: 0
            ItemEditScreen(
                itemId = itemId,
                viewModel = viewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}

@Composable
fun MainTabsContainer(
    viewModel: FleaMarketViewModel,
    onNavigateToDetail: (Int) -> Unit,
    onNavigateToAdd: () -> Unit,
    onNavigateToEdit: (Int) -> Unit,
    onNavigateToTrash: () -> Unit
) {
    val context = LocalContext.current
    val isSelectionMode by viewModel.isSelectionMode.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        when {
            selectedTab != 0 -> selectedTab = 0
            isSelectionMode -> viewModel.clearSelection()
            else -> showExitConfirmDialog = true
        }
    }

    if (showExitConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showExitConfirmDialog = false },
            title = { Text("アプリを終了しますか？") },
            text = { Text("フリマ出品・売上管理を終了しますか？") },
            confirmButton = {
                Button(
                    onClick = {
                        showExitConfirmDialog = false
                        (context as? Activity)?.finish()
                    },
                    modifier = Modifier.testTag("confirm_exit_app_button")
                ) {
                    Text("終了する")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showExitConfirmDialog = false },
                    modifier = Modifier.testTag("cancel_exit_app_button")
                ) {
                    Text("キャンセル")
                }
            }
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = (selectedTab == 0),
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Inventory2, contentDescription = "出品一覧") },
                    label = { Text("出品一覧") }
                )
                NavigationBarItem(
                    selected = (selectedTab == 1),
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Computer, contentDescription = "PC連携") },
                    label = { Text("PC連携") }
                )
                NavigationBarItem(
                    selected = (selectedTab == 2),
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Analytics, contentDescription = "売上分析") },
                    label = { Text("売上分析") }
                )
                NavigationBarItem(
                    selected = (selectedTab == 3),
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "設定・容量") },
                    label = { Text("設定・容量") }
                )
            }
        }
    ) { paddingValues ->
        Surface(modifier = Modifier.padding(paddingValues)) {
            when (selectedTab) {
                0 -> ItemListScreen(
                    viewModel = viewModel,
                    onNavigateToDetail = onNavigateToDetail,
                    onNavigateToAdd = onNavigateToAdd,
                    onNavigateToEdit = onNavigateToEdit,
                    onNavigateToTrash = onNavigateToTrash
                )
                1 -> PcSyncScreen(
                    viewModel = viewModel
                )
                2 -> SalesAnalysisScreen(
                    viewModel = viewModel,
                    onNavigateToEdit = onNavigateToEdit,
                    onNavigateToList = { selectedTab = 0 }
                )
                3 -> SettingsStorageScreen(
                    viewModel = viewModel
                )
            }
        }
    }
}
