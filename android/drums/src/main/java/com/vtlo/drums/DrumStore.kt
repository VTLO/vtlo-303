package com.vtlo.drums

import android.content.Context
import android.util.Log
import com.vtlo.drums.dsp.SampleBank
import java.io.File

/** Loading the bundled kits (the drum machine's state lives in project files, see com.vtlo.project.Project). */
object DrumStore {
    private const val TAG = "DrumStore"

    /**
     * The kits converted to [rate]. Conversion runs once per rate and app install;
     * the result is cached in no-backup storage and rebuilt if unreadable.
     */
    fun loadSamples(context: Context, rate: Int): SampleBank {
        // Keyed by install time so an app update with new samples rebuilds it.
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val dir = context.noBackupFilesDir
        val cache = File(dir, "kits-$rate-$installed.bin")
        try {
            if (cache.exists()) cache.inputStream().use { SampleBank.readFrom(it, rate) }?.let { return it }
        } catch (e: Exception) {
            Log.w(TAG, "Sample cache unreadable, rebuilding", e)
        }
        val bank = SampleBank.load(rate) { context.assets.open(it) }
        try {
            dir.listFiles { f -> f.name.startsWith("kits-$rate-") }?.forEach { it.delete() }
            val tmp = File(cache.path + ".tmp")
            tmp.outputStream().use(bank::writeTo)
            tmp.renameTo(cache)
        } catch (e: Exception) {
            Log.w(TAG, "Could not cache samples", e)
        }
        return bank
    }
}
