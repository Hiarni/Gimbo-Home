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
 * Benachrichtigungsmarken. Zuverlässig, weil:
 * - gezählt wird nur, was Android selbst als „Marke erlaubt“ führt (Kanal-Einstellung canShowBadge), ohne laufende
 *   Dienste, Gruppen-Zusammenfassungen und stille Hinweise, die die App selbst ausgeblendet hat;
 * - nach jeder (Wieder-)Verbindung wird komplett neu gezählt, danach nur die eine geänderte Meldung nachgetragen
 *   (im Hintergrund-Thread): genau und trotzdem sparsam;
 * - verliert Android die Verbindung (Update, Speicher knapp), fordert die App sie beim nächsten Anzeigen neu an.
 */
object Badges {
    /** Paket + Profil-Seriennummer → Anzahl. Ein Wert für alle, unveränderlich: Compose sieht jede Änderung. */
    val counts = mutableStateOf<Map<String, Int>>(emptyMap())
    val connected = mutableStateOf(false)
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

    /** Nach Wechsel zwischen Punkt und Zahl sofort neu zählen. */
    fun refresh() { listener?.recount() }

    internal fun publish(map: Map<String, Int>) = main.post { if (counts.value != map) counts.value = map }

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

    /** Zählen läuft hier, nie auf dem Bedien-Thread. */
    private val worker by lazy { Handler(HandlerThread("gimbo-badges").apply { start() }.looper) }

    class Listener : NotificationListenerService() {
        /** Eine Meldung, wie sie für die Marke zählt; nur im [worker] benutzt. [badge] folgt dem Ranking (Kanal-Einstellung). */
        private class Raw(val key: String, val visible: Boolean, val ongoing: Boolean, val summary: Boolean, val number: Int, var badge: Boolean)

        private val items = HashMap<String, Raw>()

        override fun onListenerConnected() {
            listener = this
            connected.value = true
            worker.post { full() }
        }

        override fun onListenerDisconnected() {
            listener = null
            connected.value = false
            worker.post { items.clear() }
            publish(emptyMap())
            runCatching { requestRebind(ComponentName(this, Listener::class.java)) }
        }

        // Android liefert die Meldung mit: nur sie wird eingetragen, nicht alle neu geholt. Ein sekündlich
        // aktualisierter Timer oder eine Navigation kostet so fast nichts (und ändert die Zahlen ohnehin nicht).
        override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
            sbn ?: return
            worker.post { items[sbn.key] = raw(sbn, rankingMap); schedule() }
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
                    val b = !rankingMap.getRanking(k, r) || r.canShowBadge()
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
            val empty = n.extras?.getCharSequence(Notification.EXTRA_TITLE).isNullOrEmpty() && n.extras?.getCharSequence(Notification.EXTRA_TEXT).isNullOrEmpty()
            return Raw(
                key = key(sbn.packageName, runCatching { Apps.serial(sbn.user) }.getOrDefault(0)),
                visible = !empty && sbn.packageName != packageName,
                ongoing = n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0,
                summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                number = n.number,
                badge = ranking?.getRanking(sbn.key, r) != true || r.canShowBadge(),
            )
        }

        /** Mehrere Meldungen kurz hintereinander (z. B. Chat-Gruppe) nur einmal veröffentlichen. */
        private val run = Runnable {
            val numbers = Store.settings.value.badges == "count"
            publish(count(items.values.map { Entry(it.key, it.badge && it.visible, it.ongoing, it.summary, if (numbers) it.number else 1) }))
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
