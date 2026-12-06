package com.socaline.app.core.logging

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.FileProvider
import com.socaline.app.R
import java.io.File

class CrashShareActivity : Activity() {
    companion object {
        const val EXTRA_LOG_PATH = "log_path"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val path = intent?.getStringExtra(EXTRA_LOG_PATH).orEmpty()
            val file = File(path)
            val logsDir = File(filesDir, "logs").canonicalFile
            val target = file.canonicalFile
            if (file.isFile && target.parentFile?.canonicalFile == logsDir &&
                target.name.startsWith("socaline-") && target.name.endsWith(".log")
            ) {
                val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", target)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = ClipData.newUri(contentResolver, getString(R.string.log_share), uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(share, getString(R.string.log_share))
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(chooser)
            }
        } catch (e: Exception) {
            AppLogger.e("CrashShare", "Failed to share crash log", e)
        }
        finish()
    }
}
