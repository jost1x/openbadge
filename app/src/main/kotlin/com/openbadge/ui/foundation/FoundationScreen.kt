package com.openbadge.ui.foundation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import com.openbadge.BuildConfig
import com.openbadge.R
import com.openbadge.core.protocol.DialUpload
import com.openbadge.core.protocol.FitPro
import com.openbadge.core.protocol.FitProFrameCodec
import com.openbadge.core.protocol.toHexString

/**
 * Milestone v0.1.0 foundation screen. Deliberately does not offer scanning or
 * transfer UI until the Bluetooth transport and transfer engine ship; the UI
 * must not advertise unfinished functionality.
 *
 * Runs a protocol self-check (build + parse a dial-info request frame) to
 * demonstrate the pure-Kotlin protocol core is wired and functional.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoundationScreen(modifier: Modifier = Modifier) {
    val selfTest = remember { runProtocolSelfTest() }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = stringResource(R.string.foundation_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.foundation_message),
                style = MaterialTheme.typography.bodyMedium,
            )
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.protocol_selftest_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.protocol_selftest_frame,
                            selfTest.frameHex,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (selfTest.passed) {
                        Text(
                            text = stringResource(R.string.protocol_selftest_ok),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

/** Result of the in-app framing self-check. */
internal data class ProtocolSelfTest(val frameHex: String, val passed: Boolean)

internal fun runProtocolSelfTest(): ProtocolSelfTest {
    val frame = DialUpload.buildDialInfoRequest()
    val decoded = FitProFrameCodec.decode(frame)
    val passed = decoded != null &&
        decoded.moduleId == FitPro.DIAL_INFO_MODULE &&
        decoded.commandId == FitPro.InfoCmd.INFO
    return ProtocolSelfTest(frameHex = frame.toHexString(), passed = passed)
}
