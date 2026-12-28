package dev.hiarni.gimbo.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Sicherung im eigenen Ordner und gehaltene Widgets, wirklich ausgeführt: jeder Schritt darf scheitern, eine heile Sicherung bleibt immer. */
class FolderBackupTest {
    private val me = "11111111-aaaa"
    private val other = "22222222-bbbb"
    private fun backup(device: String, mark: String) =
        """{"app":"Gimbo Home","device":"$device","format":1,"version":"$mark","settings":{},"items":[]}""".toByteArray()

    /** Ordner im Speicher. Der [failAt]-te ändernde Schritt scheitert (Schreiben mitten drin), mit [stay] auch alle danach (Netz weg). */
    private class Fake(val canRename: Boolean, val canDelete: Boolean) : BackupDir {
        val files = LinkedHashMap<String, Pair<String, ByteArray>>() // Nummer → Name, Inhalt
        var failAt = -1
        var stay = false
        var steps = 0
        /** Ab dem wievielten Lesen es scheitert, und wie oft hintereinander. */
        var readFail = -1
        var readFails = 1
        private var reads = 0
        /** Dauerhaft nicht lesbar (Platzhalter eines Cloud-Anbieters), bis jemand hineinschreibt. */
        val dead = HashSet<String>()
        private fun canRead(doc: BackupDir.Doc) {
            val n = reads++
            if (doc.id in dead || (readFail in 0..n && n < readFail + readFails)) throw IOException("read")
        }
        private var next = 0
        private fun step(): Boolean { val n = steps++; return failAt >= 0 && (n == failAt || (stay && n > failAt)) }
        fun put(name: String, b: ByteArray) { files["${next++}"] = name to b }
        fun names() = files.values.map { it.first }.sorted()
        fun text(name: String) = files.values.firstOrNull { it.first == name }?.second?.decodeToString()
        fun whole(b: ByteArray) = files.values.any { it.second.contentEquals(b) }
        private fun doc(id: String) = BackupDir.Doc(id, canRename, canDelete)

        override fun find(names: Set<String>) = files.filterValues { it.first in names }.map { (id, f) -> f.first to doc(id) }.toMap()
        override fun create(name: String): BackupDir.Doc {
            if (step()) throw IOException("create")
            put(name, ByteArray(0))
            return BackupDir.Doc("${next - 1}", false, false)
        }
        override fun refresh(doc: BackupDir.Doc) = doc(doc.id)
        override fun rename(doc: BackupDir.Doc, name: String): BackupDir.Doc? {
            if (step() || !canRename) throw IOException("rename")
            files[doc.id] = name to files.getValue(doc.id).second
            return doc
        }
        override fun delete(doc: BackupDir.Doc): Boolean {
            if (step() || !canDelete) return false
            return files.remove(doc.id) != null
        }
        override fun write(doc: BackupDir.Doc, bytes: ByteArray) {
            val n = files.getValue(doc.id).first
            if (step()) { files[doc.id] = n to bytes.copyOf(bytes.size / 2); throw IOException("write") }
            files[doc.id] = n to bytes; dead -= doc.id
        }
        override fun read(doc: BackupDir.Doc): String { canRead(doc); return files.getValue(doc.id).second.decodeToString() }
        override fun head(doc: BackupDir.Doc): String { canRead(doc); return files.getValue(doc.id).second.decodeToString().take(2048) }
    }

    /** Merkt sich wie der Store, wem der Ordner gehört und unter welchem Namen geschrieben wird. */
    private inner class Phone(val dir: Fake, var owned: Boolean = false) {
        var own: String? = null
        val asides = ArrayList<String>()
        fun save(b: ByteArray) = runCatching { FolderBackup(dir, me, { own = it }, { owned = true; asides += it }).save(b, own, !owned) }
    }

    private val main = FolderBackup.MAIN
    private val tmp = "Gimbo-Home-Sicherung.neu.json"
    private val kinds = listOf(true to true, false to true, true to false, false to false)

    @Test fun ersteUndZweiteSicherung() {
        for ((r, d) in kinds) {
            val dir = Fake(r, d); val p = Phone(dir)
            assertTrue(p.save(backup(me, "1")).isSuccess)
            assertTrue(p.save(backup(me, "2")).isSuccess)
            assertTrue("$r $d", dir.text(main)!!.contains("\"version\":\"2\""))
            // Kann der Anbieter löschen, bleibt nur die eine Datei
            if (d) assertEquals(listOf(main), dir.names())
            assertTrue(p.asides.isEmpty())
        }
    }

    /** Nach einem Schaden kommt der Stand aus einer älteren Sicherung: die neuere eigene im Ordner darf er nie ersetzen, auch bei keinem Abbruch. */
    @Test fun nachSchadenBleibtDieDateiImOrdner() {
        fun state(mark: String, cols: Int) = """{"app":"Gimbo Home","device":"$me","format":1,"version":"$mark","settings":{"cols":$cols},"items":[]}""".toByteArray()
        val good = state("gut", 4); val old = state("älter", 5); val later = state("später", 6)
        // Speicher weiter voll: jeder Start lädt dieselbe Sicherung und vermerkt den Ordner neu, die gute Datei wird genau einmal beiseitegelegt
        for ((r, d) in kinds) {
            val dir = Fake(r, d); dir.put(main, good)
            val asides = ArrayList<String>()
            repeat(4) { FolderBackup(dir, me, { }, { asides += it }).save(state("Start $it", 5), null, false, keep = true) }
            assertEquals("$r $d", 1, asides.size); assertTrue("$r $d", dir.whole(good)); assertTrue(dir.text(main)!!.contains("Start 3"))
        }
        for ((r, d) in kinds) for (start in listOf(main, tmp)) for (stay in listOf(false, true)) for (at in -1..10) {
            val dir = Fake(r, d); dir.put(start, good)
            var keep = true
            fun save(b: ByteArray) = runCatching { FolderBackup(dir, me, { }, { keep = false }).save(b, null, false, keep) }
            dir.failAt = at; dir.stay = stay
            save(old)
            val case = "rename=$r delete=$d start=$start at=$at stay=$stay"
            assertTrue(case, dir.whole(good))
            dir.failAt = -1
            assertTrue(case, save(old).isSuccess); assertTrue(case, save(later).isSuccess)
            assertTrue(case, dir.whole(good)); assertEquals(case, later.decodeToString(), dir.text(main))
        }
        // Die Restdatei ist nicht lesbar (Cloud-Platzhalter): die heile Hauptdatei kommt trotzdem daneben, genau einmal, und es geht weiter
        for ((r, d) in kinds) {
            val dir = Fake(r, d); dir.put(main, good); dir.put(tmp, ByteArray(0)); dir.dead += "1"
            var keep = true; val asides = ArrayList<String>()
            fun save(b: ByteArray) = runCatching { FolderBackup(dir, me, { }, { keep = false; asides += it }).save(b, null, false, keep) }
            assertTrue("$r $d", save(old).isSuccess); assertTrue("$r $d", save(later).isSuccess)
            assertTrue("$r $d", dir.whole(good) && dir.whole(later)); assertFalse(keep); assertEquals("$r $d", if (r) 2 else 1, asides.size)
            // Ist die Hauptdatei halb, könnte die unlesbare die einzige heile sein: beide bleiben, der neue Stand bekommt einen eigenen Namen
            val half = Fake(false, d); half.put(main, good.copyOf(20)); half.put(tmp, good); half.dead += "1"
            assertTrue(runCatching { FolderBackup(half, me, { }, { }).save(old, null, false, true) }.isSuccess); assertTrue(half.whole(good) && half.whole(old) && half.whole(good.copyOf(20)))
        }
        // Zweites Gerät im selben Ordner: dessen Hauptdatei bleibt unberührt, nur die eigene Datei wird beiseitegelegt
        val theirs = backup(other, "fremd"); val mine = "Gimbo-Home-Sicherung-eigen.json"
        val dir = Fake(true, true); dir.put(main, theirs); dir.put(mine, good)
        FolderBackup(dir, me, { }, { }).save(old, mine, false, keep = true)
        assertEquals(theirs.decodeToString(), dir.text(main)); assertEquals(old.decodeToString(), dir.text(mine)); assertTrue(dir.whole(good))
    }

    /** Jeder einzelne Schritt scheitert einmal, danach alles weitere oder nur dieser: nie ohne heile Sicherung, der nächste Lauf stellt alles richtig. */
    @Test fun jederAbbruchLaesstEineHeileSicherung() {
        val old = backup(me, "alt"); val new = backup(me, "neu"); val later = backup(me, "später")
        // Ausgangslagen: nur Hauptdatei; dazu eine heile oder halbe neue Datei; nur die neue Datei; halbe Hauptdatei neben heiler neuer
        val half = old.copyOf(old.size / 2)
        val starts = listOf(listOf(main to old), listOf(main to old, tmp to old), listOf(main to old, tmp to half), listOf(tmp to old), listOf(main to half, tmp to old))
        var runs = 0
        for ((r, d) in kinds) for (start in starts) for (stay in listOf(false, true)) for (at in 0..12) {
            val dir = Fake(r, d); start.forEach { (n, b) -> dir.put(n, b) }
            val p = Phone(dir, owned = true)
            dir.failAt = at; dir.stay = stay
            p.save(new)
            val case = "rename=$r delete=$d start=${start.map { it.first }} at=$at stay=$stay"
            assertTrue(case, dir.whole(old) || dir.whole(new))
            dir.failAt = -1
            assertTrue(case, p.save(later).isSuccess)
            assertTrue(case, dir.whole(later))
            // Was danach noch heil daliegt, ist der neue Stand (keine alte Hauptdatei neben einer neuen)
            assertEquals(case, later.decodeToString(), dir.text(main))
            if (d) assertEquals(case, listOf(main), dir.names())
            runs++
        }
        assertEquals(4 * 5 * 2 * 13, runs)
    }

    /** Dazu scheitert auch das Lesen, einmal oder durchgehend: „nicht lesbar“ gilt nie als kaputt oder herrenlos. */
    @Test fun lesefehlerKostetKeineSicherung() {
        val old = backup(me, "alt"); val new = backup(me, "neu"); val later = backup(me, "später"); val theirs = backup(other, "fremd")
        val half = old.copyOf(old.size / 2)
        val starts = listOf(listOf(main to old), listOf(main to old, tmp to half), listOf(tmp to old), listOf(main to half, tmp to old), listOf(main to theirs), listOf(tmp to theirs))
        for ((r, d) in kinds) for (start in starts) for (stay in listOf(false, true)) for (at in -1..10) for (rf in 0..4) for (n in listOf(1, 99)) {
            val dir = Fake(r, d); start.forEach { (f, b) -> dir.put(f, b) }
            val p = Phone(dir, owned = true)
            dir.failAt = at; dir.stay = stay; dir.readFail = rf; dir.readFails = n
            p.save(new)
            val case = "rename=$r delete=$d start=${start.map { it.first }} at=$at stay=$stay read=$rf×$n"
            val foreign = start.any { it.second === theirs }
            assertTrue(case, if (foreign) dir.whole(theirs) else dir.whole(old) || dir.whole(new))
            dir.failAt = -1; dir.readFail = -1
            assertTrue(case, p.save(later).isSuccess)
            assertTrue(case, dir.whole(later))
            if (foreign) assertTrue(case, dir.whole(theirs))
        }
    }

    /** Eine Restdatei, die sich nie wieder lesen lässt, hält die Sicherung nicht auf; eine nicht lesbare Hauptdatei wird nie ersetzt. */
    @Test fun unlesbareRestdateiBlockiertNicht() {
        for ((r, d) in kinds) {
            val dir = Fake(r, d); dir.put(main, backup(me, "alt")); dir.put(tmp, ByteArray(0)); dir.dead += "1"
            val p = Phone(dir, owned = true)
            assertTrue("$r $d", p.save(backup(me, "neu")).isSuccess)
            assertTrue(dir.whole(backup(me, "neu")))
            // Ohne Hauptdatei (die allererste Sicherung brach ab): geht trotzdem hinaus, unter eigenem Namen
            val first = Fake(r, d); first.put(tmp, ByteArray(0)); first.dead += "0"
            val q = Phone(first, owned = true)
            assertTrue("$r $d", q.save(backup(me, "neu")).isSuccess); assertTrue(first.whole(backup(me, "neu")))
            assertTrue("$r $d", q.save(backup(me, "neu 2")).isSuccess); assertTrue(first.whole(backup(me, "neu 2")))
            // Leere Hauptdatei, daneben die gerade nicht lesbare einzige Sicherung des anderen Geräts: bleibt
            val two = Fake(r, d); val only = backup(other, "einzige"); two.put(main, ByteArray(0)); two.put(tmp, only); two.dead += "1"
            assertTrue("$r $d", Phone(two, owned = true).save(backup(me, "neu")).isSuccess)
            assertTrue("$r $d", two.whole(only)); assertTrue(two.whole(backup(me, "neu")))
            val alone = Fake(r, d); val theirs = backup(other, "fremd"); alone.put(main, theirs); alone.dead += "0"
            assertTrue(Phone(alone, owned = true).save(backup(me, "neu")).isFailure)
            assertTrue(alone.whole(theirs))
        }
    }

    /** Beiseitelegen scheitert mehrmals beim Schreiben (Speicher voll): keine leeren Dateien sammeln, die fremde Sicherung bleibt. */
    @Test fun beiseitelegenHinterlaesstNichts() {
        val dir = Fake(false, true); val theirs = backup(other, "fremd"); dir.put(main, theirs)
        val p = Phone(dir)
        repeat(3) { dir.steps = 0; dir.failAt = 1; assertTrue(p.save(backup(me, "neu")).isFailure) }
        assertEquals(listOf(main), dir.names())
        assertTrue(dir.whole(theirs))
    }

    /** Zweites Gerät, dessen letztes Umbenennen scheiterte: seine Sicherung liegt nur als neue Datei da und bleibt; danach findet es sie wieder. */
    @Test fun zweitesGeraetNurNeueDatei() {
        for ((r, d) in kinds) {
            val dir = Fake(r, d); val theirs = backup(other, "fremd"); dir.put(tmp, theirs)
            val p = Phone(dir, owned = true)
            assertTrue(p.save(backup(me, "1")).isSuccess)
            assertTrue(dir.whole(theirs))
            assertEquals(backup(me, "1").decodeToString(), dir.text(p.own!!))
            FolderBackup(dir, other, { }, { }).save(backup(other, "fremd 2"), null, false)
            assertEquals(backup(other, "fremd 2").decodeToString(), dir.text(main))
        }
    }

    /** Neuinstallation: die vorgefundene Sicherung bleibt bei jedem Abbruch ganz erhalten, auch über weitere Läufe. */
    @Test fun fremdeSicherungBleibt() {
        val theirs = backup(other, "fremd")
        for ((r, d) in kinds) for (stay in listOf(false, true)) for (at in -1..12) {
            val dir = Fake(r, d); dir.put(main, theirs)
            val p = Phone(dir)
            dir.failAt = at; dir.stay = stay
            p.save(backup(me, "1"))
            val case = "rename=$r delete=$d at=$at stay=$stay"
            assertTrue(case, dir.whole(theirs))
            dir.failAt = -1
            assertTrue(case, p.save(backup(me, "2")).isSuccess)
            assertTrue(case, p.save(backup(me, "3")).isSuccess)
            assertTrue(case, dir.whole(theirs))
            assertTrue(case, dir.whole(backup(me, "3")))
            assertTrue(case, p.owned)
        }
        // Ohne Kennung (ältere Fassung) ebenso
        val dir = Fake(true, true); dir.put(main, "{\"app\":\"Gimbo Home\"}".toByteArray())
        val p = Phone(dir); p.save(backup(me, "1"))
        assertEquals(1, p.asides.size)
        assertTrue(dir.whole("{\"app\":\"Gimbo Home\"}".toByteArray()))
    }

    /** Ordner gewechselt und zurück: die eigene Datei wird nicht beiseitegelegt. */
    @Test fun eigeneSicherungWirdWeitergefuehrt() {
        val dir = Fake(true, true); dir.put(main, backup(me, "1"))
        val p = Phone(dir)
        assertTrue(p.save(backup(me, "2")).isSuccess)
        assertTrue(p.asides.isEmpty())
        assertEquals(listOf(main), dir.names())
    }

    /** Zweites Gerät schreibt in die Hauptdatei: diese Installation weicht auf eine eigene aus und lässt jene in Ruhe. */
    @Test fun zweitesGeraet() {
        val dir = Fake(true, true); val theirs = backup(other, "fremd"); dir.put(main, theirs)
        val p = Phone(dir, owned = true)
        assertTrue(p.save(backup(me, "1")).isSuccess)
        assertEquals("Gimbo-Home-Sicherung-11111111.json", p.own)
        assertTrue(p.save(backup(me, "2")).isSuccess)
        assertEquals(theirs.decodeToString(), dir.text(main))
        assertEquals(backup(me, "2").decodeToString(), dir.text(p.own!!))
        assertEquals(2, dir.names().size)
    }

    /** Ein Stand hält seine Widgets, bis er weg ist: erst dann darf ihre Nummer frei werden. */
    @Test fun gehalteneWidgets() {
        fun w(id: Long, n: Int) = Item(id, Kind.WIDGET, pkg = "a.b", cls = "a.b.W", widget = n)
        val before = listOf(w(1, 5), w(2, 6), w(3, -1), Item(4, Kind.APP, pkg = "a.b", cls = "a.b.M"))
        val day = "auto-2026-12-22.json"; val snap = "auto-2026-12-22-101010-load.json"
        var json = Store.withHeld(null, day, before)
        json = Store.withHeld(json, snap, listOf(w(2, 6), w(5, 9)))
        val there = hashSetOf(day, snap)
        val (all, same) = Store.heldIn(json) { it in there }
        assertEquals(setOf(5, 6, 9), all)
        assertEquals(null, same)
        // Widget 5 und 9 entfernt, 6 noch auf dem Startbildschirm: nichts davon darf weg, nur die fremde 7
        val now = listOf(w(2, 6))
        assertEquals(listOf(7), listOf(5, 6, 7, 9).filter { it !in Widgets.usedIds(now, all) })
        // Tagesstand gelöscht: 5 wird frei, 9 hält noch der andere Stand
        there -= day
        val (rest, shorter) = Store.heldIn(json) { it in there }
        assertEquals(setOf(6, 9), rest)
        assertNotNull(shorter); assertFalse(shorter!!.contains(day))
        assertEquals(listOf(5, 7), listOf(5, 6, 7, 9).filter { it !in Widgets.usedIds(now, rest) })
        // Kaputter Eintrag: nichts gehalten, kein Absturz; ein Stand ohne Widgets legt nichts an
        assertEquals(emptySet<Int>(), Store.heldIn("kaputt") { true }.first)
        assertEquals("{}", Store.withHeld(null, day, emptyList()))
    }
}
