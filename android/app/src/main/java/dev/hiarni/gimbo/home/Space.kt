package dev.hiarni.gimbo.home

import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Vertrauliches Profil von Android 15+; [open] = entsperrt, [entryHidden] = gesperrt soll nichts darauf hinweisen (Einstellung von Android). */
data class PrivateSpace(val user: UserHandle, val serial: Long, val open: Boolean, val entryHidden: Boolean)

internal enum class ProfileKind { NORMAL, PRIVATE, UNKNOWN }

/** Ohne Auskunft über ein pausiertes Profil lieber nichts zeigen: es könnte das gesperrte vertrauliche sein. */
internal fun profileKind(type: String?, quiet: Boolean) = when {
    type == "android.os.usertype.profile.PRIVATE" -> ProfileKind.PRIVATE
    type == null && quiet -> ProfileKind.UNKNOWN
    else -> ProfileKind.NORMAL
}

/** Wer den verborgenen Zugang sucht, tippt den Namen aus, wie ihn Android nennt. */
internal fun namesSpace(query: String) = query.trim().lowercase() in setOf("vertrauliches profil", "privater bereich", "private space")

/** Ohne Auskunft (Android 15 nennt die Einstellung keiner App) gilt der Zugang als verborgen: ihn trotzdem zu zeigen verriete das Profil. */
internal fun entryHidden(reported: Boolean?) = reported ?: true

/** Treffer des Bereichs; über seinen Namen gefunden, zeigt er nach dem Entsperren alle Apps. */
internal fun <T> spaceHits(apps: List<T>, query: String, filter: (List<T>, String) -> List<T>): List<T> = if (namesSpace(query)) apps else filter(apps, query)

/** Steht der Bereich in der App-Übersicht? Gesperrt findet ihn die Suche nur über seinen Namen. */
internal fun showsSpace(open: Boolean, entryHidden: Boolean, query: String, hits: Int): Boolean = when {
    query.isBlank() -> open || !entryHidden
    open -> hits > 0 || namesSpace(query)
    else -> namesSpace(query)
}

/**
 * Apps des vertraulichen Profils stehen bewusst nicht in [Apps.list]: so tauchen sie weder in Suche, Auswahllisten, Widgets, Sicherung
 * noch auf dem Startbildschirm auf. Gesperrt ist die Liste leer; gespeichert wird von ihnen nichts.
 */
object Spaces {
    val now = mutableStateOf<PrivateSpace?>(null)
    val apps = mutableStateOf<List<AppInfo>>(emptyList())
    /** Bleibt nach dem Sperren gemerkt, damit auch dann nichts davon gezählt oder gespeichert wird. */
    @Volatile internal var serial = -1L

    fun isPrivate(serial: Long) = serial >= 0 && serial == this.serial

    private val um: UserManager get() = Apps.context.getSystemService(UserManager::class.java)

    private fun kind(user: UserHandle): ProfileKind {
        if (Build.VERSION.SDK_INT < 35 || user == Apps.myUser) return ProfileKind.NORMAL
        val type = runCatching { Apps.la.getLauncherUserInfo(user)?.userType }.getOrNull()
        return profileKind(type, runCatching { um.isQuietModeEnabled(user) }.getOrDefault(true))
    }

    /** Eigenes Profil und Arbeitsprofile, nie das vertrauliche. */
    fun others(): List<UserHandle> = runCatching { Apps.la.profiles }.getOrDefault(listOf(Apps.myUser)).filter { kind(it) == ProfileKind.NORMAL }

    /** Gibt es das vertrauliche Profil und ist es offen? Android nennt es nur dem Standard-Startbildschirm. */
    fun find(): PrivateSpace? {
        if (Build.VERSION.SDK_INT < 35) return null
        val user = runCatching { Apps.la.profiles }.getOrDefault(emptyList()).firstOrNull { kind(it) == ProfileKind.PRIVATE } ?: return null
        val nr = Apps.serial(user)
        serial = nr
        return PrivateSpace(user, nr, open = !runCatching { um.isQuietModeEnabled(user) }.getOrDefault(true),
            entryHidden = entryHidden(if (Build.VERSION.SDK_INT >= 36) reported(user) else null))
    }

    @RequiresApi(36)
    private fun reported(user: UserHandle): Boolean? = runCatching {
        val key = android.content.pm.LauncherUserInfo.PRIVATE_SPACE_ENTRYPOINT_HIDDEN
        Apps.la.getLauncherUserInfo(user)?.userConfig?.takeIf { it.containsKey(key) }?.getBoolean(key)
    }.getOrNull()

    /** Ergebnis eines Scans übernehmen (Hauptthread); inzwischen gesperrt: nichts davon zeigen. */
    fun show(list: List<AppInfo>) {
        val cur = find()
        val shown = apps.value.isNotEmpty()
        now.value = cur
        apps.value = if (cur?.open == true) list.filter { it.serial == cur.serial } else emptyList()
        if (shown && cur?.open != true) wipe()
        // Aus der Sicherung eines anderen Geräts: dort trug vielleicht das Arbeitsprofil dieselbe Nummer
        val before = Store.items.value
        val kept = outside(before)
        if (kept.size != before.size) { Store.edit { tidyPages(outside(it)) }; freeRemovedWidgets(before) }
    }

    /** Einträge ohne die des vertraulichen Profils (die gehören nie auf den Startbildschirm). */
    fun outside(items: List<Item>) = if (items.none { isPrivate(it.user) }) items else withoutUsers(items) { !isPrivate(it) }

    /** Auch im Arbeitsspeicher keine Symbole und Namen behalten. */
    private fun wipe() { if (serial >= 0) { Icons.forgetUser(serial); Search.forget() } }

    /** Gesperrt: sofort alles weg, nicht erst nach dem nächsten Scan (Hauptthread). */
    fun closed() {
        apps.value = emptyList()
        now.value = now.value?.copy(open = false)
        wipe()
    }

    /** Entsperren fragt Android selbst nach PIN oder Fingerabdruck; beides darf nur der Standard-Startbildschirm. */
    fun lock(ctx: Context, on: Boolean) {
        val user = now.value?.user ?: return
        if (Build.VERSION.SDK_INT < 35) return
        val asked = runCatching { um.requestQuietModeEnabled(on, user) }
        if (asked.isFailure) return Apps.toast(ctx, t("Das geht nur, solange Gimbo Home der Standard-Startbildschirm ist", "This only works while Gimbo Home is the default home app"))
        if (on && asked.getOrNull() == true) closed()
        Apps.reload()
    }

    fun install(ctx: Context) {
        val user = now.value?.takeIf { it.open }?.user ?: return
        if (Build.VERSION.SDK_INT >= 35) start(ctx) { Apps.la.getAppMarketActivityIntent(null, user) }
    }

    fun settings(ctx: Context) { if (Build.VERSION.SDK_INT >= 36) start(ctx) { Apps.la.privateSpaceSettingsIntent } }

    private fun start(ctx: Context, sender: () -> IntentSender?) {
        val ok = runCatching { sender()?.let { ctx.startIntentSender(it, null, 0, 0, 0, Badges.startOptions(null)); true } }.getOrNull() == true
        if (!ok) Apps.toast(ctx, t("Lässt sich nicht öffnen", "Can't be opened"))
    }
}

/** Kopf des Bereichs: gesperrt eine Zeile zum Öffnen, offen mit Installieren, Einstellungen und Sperren. */
@Composable
internal fun SpaceHeader(space: PrivateSpace, text: Color) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    val base = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 4.dp).clip(shape).background(text.copy(alpha = 0.07f))
    if (!space.open) Row(base.clickable(role = Role.Button) { Spaces.lock(ctx, false) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.Lock, null, tint = text.copy(alpha = 0.8f), modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(t("Vertrauliches Profil", "Private space"), color = text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t("Gesperrt, zum Öffnen tippen", "Locked, tap to open"), color = text.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else Row(base.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Vertrauliches Profil", "Private space"), color = text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        SpaceButton(Ic.Plus, t("Apps im vertraulichen Profil installieren", "Install apps in private space"), text) { Spaces.install(ctx) }
        if (Build.VERSION.SDK_INT >= 36) SpaceButton(Ic.Settings, t("Einstellungen des vertraulichen Profils", "Private space settings"), text) { Spaces.settings(ctx) }
        SpaceButton(Ic.Lock, t("Vertrauliches Profil sperren", "Lock private space"), text) { Spaces.lock(ctx, true) }
    }
}

@Composable
private fun SpaceButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, text: Color, onClick: () -> Unit) {
    Icon(icon, label, tint = text.copy(alpha = 0.8f),
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(13.dp).size(22.dp))
}
