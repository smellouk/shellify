package io.shellify.app.presentation.recovery

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import io.shellify.app.core.locale.LocaleHelper
import io.shellify.app.core.recovery.RecoveryServiceProvider
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.feature.recovery.R
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Opens instead of the app after it crashed several times in a row. Works without anything that may be broken. */
class RecoveryActivity : AppCompatActivity() {

    private val provider get() = application as RecoveryServiceProvider
    private val viewModel: RecoveryViewModel by viewModels { RecoveryViewModel.Factory(provider.recoveryCenter) }

    private val chooseTarget =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { viewModel.repair(it) }
    private val chooseFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.setBackupFile(it) }
    private val askForDeviceLock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) viewModel.onDeviceUnlocked()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(runCatching { LocaleHelper.wrap(newBase) }.getOrDefault(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { viewModel.commands.collect(::execute) }
        setContent { Content() }
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post { viewModel.onScreenShown() }
    }

    @Composable
    private fun Content() {
        // The defaults when the settings cannot be read.
        val themeManager = provider.themeManager
        val themeMode by remember { themeManager.themeMode.catch { } }.collectAsState(ThemeMode.SYSTEM)
        val dynamicColor by remember { themeManager.dynamicColor.catch { } }.collectAsState(true)
        val accentColor by remember { themeManager.accentColor.catch { } }.collectAsState(null)
        val isProtected by remember { provider.passwordManager.screenshotProtection.catch { } }.collectAsState(false)
        LaunchedEffect(isProtected) {
            if (isProtected) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        val state by viewModel.uiState.collectAsState()
        ShellifyTheme(themeMode = themeMode, dynamicColor = dynamicColor, accentColor = accentColor) {
            RecoveryScreen(state, remember { actions() })
        }
    }

    private fun actions() = RecoveryActions(
        onFix = viewModel::fix,
        onConfirmRemoveApps = viewModel::confirmRemoveApps,
        onReview = viewModel::review,
        onClearingWebsitesChange = viewModel::setClearingWebsites,
        onChoosePlace = viewModel::choosePlace,
        onOtherPassword = viewModel::chooseBackupPassword,
        onBackupPassword = viewModel::setBackupPassword,
        onRestoreFile = viewModel::askToRestoreFile,
        onConfirmRestoreFile = viewModel::confirmRestoreFile,
        onFilePassword = viewModel::restoreFile,
        onStartFresh = viewModel::askToStartFresh,
        onConfirmStartFresh = viewModel::startFresh,
        onTryAgain = viewModel::tryAgain,
        onLeaveFailure = viewModel::leaveFailure,
        onBack = viewModel::back,
        onUnlock = viewModel::unlock,
        onCloseDialog = viewModel::closeDialog,
        onCopyDetails = ::copy,
        onShareDetails = ::share,
    )

    private fun execute(command: RecoveryCommand) = when (command) {
        RecoveryCommand.AskForDeviceLock -> askForDeviceLock()
        RecoveryCommand.ChooseBackupTarget -> chooseTarget.open(backupName())
        RecoveryCommand.ChooseBackupFile -> chooseFile.open(arrayOf("*/*"))
        RecoveryCommand.RestartApp -> restartApp()
    }

    @Suppress("DEPRECATION") // BiometricPrompt has no way to ask for the lock of the device alone before API 30.
    private fun askForDeviceLock() {
        getSystemService(KeyguardManager::class.java)
            .createConfirmDeviceCredentialIntent(getString(R.string.recovery_unlock_device), null)
            ?.let { askForDeviceLock.open(it) }
    }

    // A device without a file picker must not crash here of all places.
    private fun <T> ActivityResultLauncher<T>.open(input: T) {
        try {
            launch(input)
        } catch (_: ActivityNotFoundException) {
            viewModel.back()
        }
    }

    // As the names of the backups made from the settings.
    private fun backupName() = "shellify_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.pwab"

    private fun restartApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        finish()
        Process.killProcess(Process.myPid())
    }

    private fun copy(details: String) =
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.recovery_details), details))

    private fun share(details: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, details)
        startActivity(Intent.createChooser(intent, getString(R.string.recovery_details)))
    }
}
