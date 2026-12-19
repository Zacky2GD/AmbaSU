package com.rifsxd.ksunext.ui.util

import top.yukonga.miuix.kmp.basic.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf

// AmbaSU fix: safe fallback instead of error(). The throwing default
// crashed the app when a sheet reading this local was composed outside
// the provider (music sheet opened from the nav overlay). The real host
// is provided scaffold-wide in MainActivity; this fallback only guards
// against future out-of-provider reads.
val LocalSnackbarHost = compositionLocalOf<SnackbarHostState> {
    SnackbarHostState()
}