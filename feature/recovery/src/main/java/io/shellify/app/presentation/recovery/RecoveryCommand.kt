package io.shellify.app.presentation.recovery

sealed interface RecoveryCommand {
    data object AskForDeviceLock : RecoveryCommand
    data object ChooseBackupTarget : RecoveryCommand
    data object ChooseBackupFile : RecoveryCommand

    /** Opens the app from the start and ends this process, which may still hold data that was replaced. */
    data object RestartApp : RecoveryCommand
}
