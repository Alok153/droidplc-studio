package com.droidplc.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.droidplc.studio.ui.DroidPlcTheme
import com.droidplc.studio.ui.MainPlcScreen
import com.droidplc.studio.ui.PlcViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val vm = PlcViewModel(applicationContext)
        setContent {
            DroidPlcTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainPlcScreen(vm = vm)
                }
            }
        }
    }
}
