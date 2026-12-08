package uk.newbroman.dune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PhoneCareTest {
    /** The same cases as test_name in l14/test_phone_care.py: both halves must pick the same folder on Drive. */
    @Test fun nameMatchesTheL14s() {
        assertEquals("Armor_29_Ultra", PhoneCare.name("Armor 29 Ultra"))
        assertEquals("V31GT", PhoneCare.name(" V31GT\n"))
        assertEquals("x", PhoneCare.name("../x"))
        assertEquals("phone", PhoneCare.name(""))
    }

    @Test fun commandWritesTheScriptThenRunsIt() {
        val c = PhoneCare.command("#!/bin/bash\necho \$HOME 'x'\n")
        val lines = c.lines()
        assertEquals("mkdir -p \"\$HOME/bin\" && cat > \"\$HOME/bin/phone-care\" <<'DUNE_EOF'", lines[0])
        assertEquals(listOf("#!/bin/bash", "echo \$HOME 'x'", "DUNE_EOF"), lines.subList(1, 4))
        assertEquals("chmod +x \"\$HOME/bin/phone-care\" && \"\$HOME/bin/phone-care\"", lines[4])
        assertTrue(PhoneCare.command("x", tidy = false).endsWith("phone-care\" --no-tidy"))
        assertTrue(PhoneCare.command("a\nDUNE_EOF\nb").contains("<<'DUNE_EOF_1'"))
    }

    @Test fun theRealScriptSurvivesTheHeredoc() {
        val f = listOf("../l14/termux/phone-care", "l14/termux/phone-care").map { File(it) }.firstOrNull { it.exists() }
        assumeTrue(f != null)
        val script = f!!.readText()
        val c = PhoneCare.command(script)
        assertTrue(c.contains(script.trimEnd('\n')))
        assertTrue(script.contains("_to_delete"))
        assertTrue("only ever moves", !script.contains("rm -rf \"\$SD") && script.contains("mv -n"))
    }

    @Test fun lastBackupFindsThisPhone() {
        val st = L14Status.parse("""{"generated":"now","items":[
            {"group":"Backups","name":"Armor_29_Ultra","level":"ok","detail":"no"},
            {"group":"Phones","name":"V31GT","level":"warn","detail":"backed up 9 days ago"},
            {"group":"Phones","name":"Armor_29_Ultra","level":"ok","detail":"backed up 2 h ago"}]}""")
        assertEquals("backed up 2 h ago", PhoneCare.lastBackup(st, "Armor 29 Ultra")?.detail)
        assertEquals("warn", PhoneCare.lastBackup(st, "V31GT")?.level)
        assertNull(PhoneCare.lastBackup(st, "Armor 27T"))
        assertNull(PhoneCare.lastBackup(null, "V31GT"))
    }

    /** l14/phone-care.py finds another phone's keys by this exact shape (see _KEYS there). */
    @Test fun keysFileNameIsTheShapeTheL14LooksFor() {
        assertTrue(Regex("""Dune-keys-\d{8}-\d{4}\.zip""").matches(Backup.keysName(java.util.Date(0))))
        assertTrue(Regex("""Dune-keys-\d{8}-\d{4}\.zip""").matches(Backup.keysName()))
    }

    @Test fun storageLine() {
        val gb = 1024L * 1024 * 1024
        assertEquals("41 GB free of 512 GB (91% full)", PhoneCare.storageLine(41 * gb, 512 * gb))
        assertNull(PhoneCare.storageLine(0, 0))
    }
}
