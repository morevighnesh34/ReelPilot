package com.reelpilot.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.reelpilot.app.ui.AppStateViewModel
import com.reelpilot.app.ui.screens.ReelPilotApp
import com.reelpilot.app.ui.theme.ReelPilotTheme

class MainActivity : ComponentActivity() {
    private val model: AppStateViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ReelPilotTheme { ReelPilotApp(model) } }
    }
    override fun onResume() {
        super.onResume()
        model.refreshPermissions()
    }
}
