package id.kilau.app

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity

@Composable
fun imeShown(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

@Composable
fun Modifier.navUnlessIme(): Modifier = if (imeShown()) this else this.navigationBarsPadding()
