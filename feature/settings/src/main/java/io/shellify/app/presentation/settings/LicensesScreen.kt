package io.shellify.app.presentation.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import io.shellify.core.ui.R

/**
 * @param libraries the libraries to list, or null to load the app's own list in the background. Screenshot
 * tests pass a list: the background load can finish before or after the capture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit, libraries: Libs? = null) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.04f),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.licenses_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        if (libraries == null) {
            LibrariesContainer(
                modifier = modifier,
                showAuthor = true,
                showVersion = true,
                showLicenseBadges = true,
            )
        } else {
            LibrariesContainer(
                libraries = libraries,
                modifier = modifier,
                showAuthor = true,
                showVersion = true,
                showLicenseBadges = true,
            )
        }
    }
}
