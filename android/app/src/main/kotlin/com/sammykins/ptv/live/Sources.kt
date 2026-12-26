package com.sammykins.ptv.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sammykins.ptv.Parts
import com.sammykins.ptv.server.Standing

/** Whether the rider has a key for live times, or a server that does. A server that's down for now still counts. */
@Composable
fun hasLiveTimes(parts: Parts): Boolean {
    val key by parts.key.current.collectAsStateWithLifecycle()
    val server by parts.server.joined.collectAsStateWithLifecycle()
    return key != null || server?.let { it.live && it.standing != Standing.Removed } == true
}

/** The same for notices about buses and V/Line. */
@Composable
fun hasNotices(parts: Parts): Boolean {
    val key by parts.timetableKey.current.collectAsStateWithLifecycle()
    val server by parts.server.joined.collectAsStateWithLifecycle()
    return key != null || server?.let { it.notices && it.standing != Standing.Removed } == true
}
