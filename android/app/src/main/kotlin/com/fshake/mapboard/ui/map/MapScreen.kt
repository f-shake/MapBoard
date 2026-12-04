package com.fshake.mapboard.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 主屏占位页，A2 换成真实地图。
 *
 * 只放标题、两句说明、版本行与两个等价入口；不做启动动画、插画或卡片网格。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    buildInfo: BuildInfo,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSpike: (() -> Unit)? = null,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.map_screen_title)) },
                actions = {
                    TextButton(onClick = onOpenDiagnostics) {
                        Text(stringResource(R.string.action_diagnostics))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = MbSpacing.page, vertical = MbSpacing.section),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.map_placeholder_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(MbSpacing.sm))
            Text(
                text = stringResource(R.string.map_placeholder_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(MbSpacing.md))
            Text(
                text = stringResource(
                    R.string.map_version_line,
                    buildInfo.versionName,
                    buildInfo.versionCode,
                    buildInfo.buildType,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(MbSpacing.section))
            FilledTonalButton(onClick = onOpenDiagnostics) {
                Text(stringResource(R.string.action_open_diagnostics))
            }
            if (onOpenSpike != null) {
                Spacer(Modifier.height(MbSpacing.md))
                TextButton(onClick = onOpenSpike) {
                    Text(stringResource(R.string.action_open_spike))
                }
            }
        }
    }
}
