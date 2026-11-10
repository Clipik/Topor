package app.topor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.topor.ui.ToporColors
import app.topor.ui.ToporTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ToporTheme {
                Box(Modifier.fillMaxSize().background(ToporColors.bg), contentAlignment = Alignment.Center) {
                    Text("Топор", color = ToporColors.text)
                }
            }
        }
    }
}
