package uk.newbroman.dune

import android.app.Activity
import android.os.Environment
import android.os.StatFs

/**
 * Phone care: back this phone up to Google Drive through the L14 and set junk aside, from one tap.
 *
 * The work is done by `phone-care` (l14/termux/phone-care in the repo, bundled as an asset like the L14 connect
 * script) talking to `phone-care` on the L14 (l14/phone-care.py). Dune first saves one of its own backups, since
 * tracks, map layers and settings live inside the app where Termux can't reach them; then Termux sends what the
 * backup on Drive lacks, and moves installers, duplicate downloads and stale downloads into _to_delete on the
 * phone. Nothing is deleted. The L14's status report says when each phone was last backed up.
 */
object PhoneCare {
    const val SCRIPT_ASSET = "termux/phone-care"

    /** This phone's folder name in the backup, from its model: "Armor 29 Ultra" → "Armor_29_Ultra". Matches safe_name in l14/phone-care.py. */
    fun name(model: String): String = model.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifEmpty { "phone" }

    /** Puts this Dune's copy of the script into Termux as ~/bin/phone-care, then runs it. */
    fun command(script: String, tidy: Boolean = true): String {
        val d = L14Connect.delimiter(script)
        return "mkdir -p \"\$HOME/bin\" && cat > \"\$HOME/bin/phone-care\" <<'$d'\n${script.trimEnd('\n')}\n$d\n" +
            "chmod +x \"\$HOME/bin/phone-care\" && \"\$HOME/bin/phone-care\"" + if (tidy) "" else " --no-tidy"
    }

    /** What to paste into Termux when Dune can't run commands there. */
    fun pasteLine(tidy: Boolean = true) = "curl -fsSL https://raw.githubusercontent.com/newbroman/Dune/main/l14/termux/phone-care -o ~/bin/phone-care && " +
        "chmod +x ~/bin/phone-care && ~/bin/phone-care" + if (tidy) "" else " --no-tidy"

    fun run(act: Activity, tidy: Boolean = true) {
        val script = act.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }
        Actions.termux(act, command(script, tidy), pasteLine(tidy))
    }

    /** The L14's line about this phone ("backed up 2 days ago · …"), if it has backed it up and the status has arrived. */
    fun lastBackup(st: L14Status?, model: String): L14Item? = st?.items?.firstOrNull { it.group == "Phones" && it.name == name(model) }

    /** "41 GB free of 512 GB (92% full)" for the phone's shared storage; null if it can't be read. */
    fun storageLine(): String? = runCatching {
        val fs = StatFs(Environment.getExternalStorageDirectory().path)
        storageLine(fs.availableBytes, fs.totalBytes)
    }.getOrNull()

    fun storageLine(free: Long, total: Long): String? {
        if (total <= 0) return null
        val gb = 1024.0 * 1024 * 1024
        return "%.0f GB free of %.0f GB (%d%% full)".format(java.util.Locale.UK, free / gb, total / gb, 100 * (total - free) / total)
    }
}
