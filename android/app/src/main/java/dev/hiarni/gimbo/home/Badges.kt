package dev.hiarni.gimbo.home

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationManagerCompat

/**
 * Zählt nur, was Android als „Marke erlaubt“ führt (canShowBadge), ohne laufende Dienste, Gruppen-Zusammenfassungen
 * und von der App ausgeblendete stille Hinweise. Nach jeder Verbindung komplett neu, danach nur die geänderte Meldung;
 * verliert Android die Verbindung (Update, Speicher knapp), wird sie beim nächsten Anzeigen neu angefordert.
 */
object Badges {
    /** Paket + Profil-Seriennummer → Anzahl. Ein Wert für alle, unveränderlich: Compose sieht jede Änderung. */
    val counts = mutableStateOf<Map<String, Int>>(emptyMap())
    val connected = mutableStateOf(false)
    /** Paket + Profil → neueste sichtbare Meldungen (höchstens 3), nur im Speicher; fürs Menü beim langen Drücken. */
    val recent = mutableStateOf<Map<String, List<Note>>>(emptyMap())

    data class Note(val key: String, val title: String, val text: String, val time: Long, val intent: android.app.PendingIntent?, val clearable: Boolean, val autoCancel: Boolean)

    /** Meldung öffnen wie aus der Leiste; „automatisch schließen“ wertet Android nur beim eigenen Antippen aus, also hier selbst. */
    fun open(ctx: Context, n: Note, bounds: android.graphics.Rect? = null): Boolean {
        val pi = n.intent ?: return false
        val ok = runCatching {
            // Aus der Zeile heraus aufziehen wie beim Öffnen einer App (wenn eingeschaltet)
            val view = (ctx as? android.app.Activity)?.window?.decorView
            val reveal = if (bounds != null && view != null && Store.settings.value.launchAnim)
                android.app.ActivityOptions.makeClipRevealAnimation(view, bounds.left, bounds.top, bounds.width(), bounds.height()) else null
            pi.send(ctx, 0, null, null, null, null, startOptions(reveal))
            true
        }.getOrDefault(false)
        if (ok && n.autoCancel && n.clearable) dismiss(n)
        return ok
    }

    /** Eigenes Startrecht an einen fremden Start weitergeben, sonst blockiert Android ihn ab 14 still. */
    internal fun startOptions(reveal: android.app.ActivityOptions?): android.os.Bundle? {
        if (android.os.Build.VERSION.SDK_INT < 34) return reveal?.toBundle()
        // Der Launcher ist beim Antippen sichtbar: mehr Recht als „wenn sichtbar“ braucht es nicht
        val mode = if (android.os.Build.VERSION.SDK_INT >= 36) android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
            else @Suppress("DEPRECATION") android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        return (reveal ?: android.app.ActivityOptions.makeBasic()).setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    }

    fun dismiss(n: Note) { runCatching { listener?.cancelNotification(n.key) } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun key(pkg: String, serial: Long) = "$pkg#$serial"

    fun allowed(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    /** Beim Zurückkehren zum Startbildschirm: Erlaubnis da, aber keine Verbindung → neu anbinden lassen. */
    fun ensure(ctx: Context) {
        if (Store.settings.value.badges == "off" || connected.value || !allowed(ctx)) return
        runCatching { NotificationListenerService.requestRebind(ComponentName(ctx, Listener::class.java)) }
    }

    @android.annotation.SuppressLint("StaticFieldLeak") // nur solange verbunden, beim Trennen wieder null
    @Volatile private var listener: Listener? = null

    /** Nach Wechsel zwischen Punkt und Zahl sofort neu zählen; abgeschaltet: Verbindung lösen (Einschalten bindet über [ensure] neu). */
    fun refresh() {
        val l = listener
        when {
            Store.settings.value.badges == "off" -> runCatching { l?.requestUnbind() }
            l != null -> l.recount()
            else -> runCatching { ensure(Apps.context) }
        }
    }

    internal fun publish(map: Map<String, Int>, notes: Map<String, List<Note>> = recent.value) = main.post {
        if (counts.value != map) counts.value = map
        // Inhaltlich vergleichen: jeder Lauf baut eine neue Liste, ein gleicher Stand soll nichts neu aufbauen
        if (recent.value != notes) recent.value = notes
    }

    /** Reine Zählregel (testbar): je Paket und Profil die sichtbaren Benachrichtigungen, Gruppen ohne Zusammenfassung. */
    fun count(list: List<Entry>): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (e in list) {
            if (!e.badge || e.ongoing || e.summary) continue
            out[e.key] = (out[e.key] ?: 0) + e.number.coerceAtLeast(1).coerceAtMost(99)
        }
        return out
    }

    data class Entry(val key: String, val badge: Boolean, val ongoing: Boolean, val summary: Boolean, val number: Int)

    class Shown(val key: String, val visible: Boolean, val badge: Boolean, val ongoing: Boolean, val summary: Boolean, val note: Note?)

    /** Meldungen fürs Menü: je App höchstens 3, neueste zuerst; laufende, Sammelmeldungen, Kanäle ohne Marke und geheime (ohne [Note]) fallen weg. */
    fun notes(list: List<Shown>): Map<String, List<Note>> = list.filter { it.visible && it.badge && !it.ongoing && !it.summary && it.note != null }
        .groupBy { it.key }.mapValues { (_, l) -> l.mapNotNull { it.note }.sortedByDescending { it.time }.take(3) }

    /** Zählen läuft hier, nie auf dem Bedien-Thread. */
    private val worker by lazy { Handler(HandlerThread("gimbo-badges").apply { start() }.looper) }

    class Listener : NotificationListenerService() {
        /** Eine Meldung, wie sie für die Marke zählt; nur im [worker] benutzt. [badge] folgt dem Ranking (Kanal-Einstellung). */
        private class Raw(val key: String, val visible: Boolean, val ongoing: Boolean, val summary: Boolean, val number: Int, var badge: Boolean, val note: Note?)

        private val items = HashMap<String, Raw>()
        /** Profilnummer je Nutzer (nur im Arbeitsthread): sonst je Meldung eine Systemabfrage. */
        private val serials = HashMap<android.os.UserHandle, Long>()

        override fun onListenerConnected() {
            // Marken aus: nicht mitzählen, sondern gleich wieder lösen
            if (Store.settings.value.badges == "off") { runCatching { requestUnbind() }; return }
            listener = this
            connected.value = true
            worker.post { full() }
        }

        override fun onListenerDisconnected() {
            listener = null
            connected.value = false
            worker.post { items.clear() }
            publish(emptyMap(), emptyMap())
            if (Store.settings.value.badges != "off") runCatching { requestRebind(ComponentName(this, Listener::class.java)) }
        }

        // Android liefert die Meldung mit: nur sie wird eingetragen, nicht alle neu geholt. Ein sekündlich
        // aktualisierter Timer oder eine Navigation kostet so fast nichts (und ändert die Zahlen ohnehin nicht).
        override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
            sbn ?: return
            worker.post {
                val now = raw(sbn, rankingMap)
                val was = items.put(sbn.key, now)
                // Laufende und Sammelmeldungen zählen nicht und stehen nicht im Menü: ein sekündlich neu gemeldeter Timer löst so nichts aus
                if (was != null && (was.ongoing || was.summary) && (now.ongoing || now.summary)) return@post
                schedule()
            }
        }

        override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
            sbn ?: return
            worker.post { if (items.remove(sbn.key) != null) schedule() }
        }

        override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
            rankingMap ?: return
            worker.post {
                val r = Ranking()
                var changed = false
                for ((k, x) in items) {
                    val b = !rankingMap.getRanking(k, r) || visible(r)
                    if (b != x.badge) { x.badge = b; changed = true }
                }
                if (changed) schedule()
            }
        }

        /** Nach Wechsel zwischen Punkt und Zahl (Einstellungen) oder Wiederherstellen. */
        fun recount() = worker.post { full() }

        /** Alles neu holen: nur beim Verbinden und auf Wunsch (Kanal-Einstellungen kommen über das Ranking). */
        private fun full() {
            val active = runCatching { activeNotifications }.getOrNull() ?: return
            val ranking = runCatching { currentRanking }.getOrNull()
            items.clear()
            for (sbn in active) items[sbn.key] = raw(sbn, ranking)
            schedule()
        }

        private fun raw(sbn: StatusBarNotification, ranking: RankingMap?): Raw {
            val n = sbn.notification
            val r = Ranking()
            // Leere Meldungen (ohne Titel und Text) zeigt auch Android nicht als Marke
            val title = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (n.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            val empty = title.isEmpty() && text.isEmpty()
            // Gesperrte Inhalte (Sperrbildschirm „privat“) zeigt auch Gimbo Home nicht im Menü
            val secret = n.visibility == Notification.VISIBILITY_SECRET
            // Anderes Profil (Arbeitsprofil mit eigener PIN): Inhalte nur, wenn die App sie als öffentlich markiert, sonst die öffentliche Fassung.
            // Gesperrt blendet Android sie selbst aus, Gimbo Home weiß nicht, ob das Profil gerade entsperrt ist
            val pub = if (sbn.user == android.os.Process.myUserHandle() || n.visibility == Notification.VISIBILITY_PUBLIC) n else n.publicVersion
            val pubTitle = if (pub === n) title else pub?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val pubText = if (pub === n) text else pub?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            return Raw(
                key = key(sbn.packageName, serials[sbn.user] ?: runCatching { Apps.serial(sbn.user) }.getOrNull()?.also { serials[sbn.user] = it } ?: 0),
                visible = !empty && sbn.packageName != packageName,
                ongoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0,
                summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                number = n.number,
                badge = ranking?.getRanking(sbn.key, r) != true || visible(r),
                note = if (empty || secret || (pubTitle.isEmpty() && pubText.isEmpty())) null else Note(sbn.key, pubTitle.take(80), pubText.take(160), sbn.postTime, n.contentIntent, sbn.isClearable, n.flags and Notification.FLAG_AUTO_CANCEL != 0),
            )
        }

        /** Mehrere Meldungen kurz hintereinander (z. B. Chat-Gruppe) nur einmal veröffentlichen. */
        private val run = Runnable {
            // Schon getrennt: sonst käme dieser Stand nach dem leeren an und hielte alte Meldungen fest
            if (listener !== this) return@Runnable
            val numbers = Store.settings.value.badges == "count"
            val notes = notes(items.values.map { Shown(it.key, it.visible, it.badge, it.ongoing, it.summary, it.note) })
            val counts = count(items.values.map { Entry(it.key, it.badge && it.visible, it.ongoing, it.summary, if (numbers) it.number else 1) })
            // Getrennt wird im Hauptthread: nur dort ist die Prüfung sicher, sonst überholte dieser Stand den leeren
            main.post { if (listener === this) publish(counts, notes) }
        }

        private fun schedule() {
            worker.removeCallbacks(run)
            worker.postDelayed(run, 150)
        }

        override fun onDestroy() {
            worker.removeCallbacks(run)
            if (listener === this) listener = null
            connected.value = false
            super.onDestroy()
        }
    }
}

/** Marke zeigen: der Kanal erlaubt sie und die App ist nicht pausiert (App-Timer, Konzentrationsmodus verstecken ihre Meldungen). */
private fun visible(r: android.service.notification.NotificationListenerService.Ranking) =
    r.canShowBadge() && !(android.os.Build.VERSION.SDK_INT >= 29 && r.isSuspended)
