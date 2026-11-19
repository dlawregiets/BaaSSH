package com.dlawregiets.baassh

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Back on a root surface moves the task to the background instead of finishing the app. */
@Composable
fun BackToTaskOnBack() {
    val context = LocalContext.current
    BackHandler { (context as? Activity)?.moveTaskToBack(true) }
}
