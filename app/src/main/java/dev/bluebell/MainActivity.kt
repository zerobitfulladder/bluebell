package dev.bluebell

import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File
import java.time.Instant

class MainActivity : ComponentActivity() {
    private val model: Model by viewModels {
        viewModelFactory {
            initializer { Model(Store(File(filesDir, "progress.json")), PianoPlayer(applicationContext),
                TrialLog(File(filesDir, "answers.csv")), EventLog(File(filesDir, "events.jsonl"), installedBuild())) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContent { HudTheme { App(model) } }
    }

    /** Changes with every install, so each line in the log says which rules were running. */
    private fun installedBuild(): String {
        val p = packageManager.getPackageInfo(packageName, 0)
        return "${p.versionName} ${Instant.ofEpochMilli(p.lastUpdateTime)}"
    }

    override fun onStart() {
        super.onStart()
        model.refresh()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.leave()
    }
}
