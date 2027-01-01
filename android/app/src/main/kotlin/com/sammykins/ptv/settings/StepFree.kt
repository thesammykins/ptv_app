package com.sammykins.ptv.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The preference, not consent to any particular search result. */
class StepFree(context: Context) {
    private val kept = context.getSharedPreferences("trip-preferences", Context.MODE_PRIVATE)
    private val choice = MutableStateFlow(kept.getBoolean("step-free", false))
    val enabled = choice.asStateFlow()

    fun choose(on: Boolean) {
        kept.edit { putBoolean("step-free", on) }
        choice.value = on
    }
}
