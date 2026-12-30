package dev.hiarni.gimbo.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Der Befehl in der Eingabe; Uhrzeit und Wecker rechnen jede Minute neu, solange sie zu sehen sind. */
@Composable
internal fun rememberCommand(query: String): Cmd? {
    val s = Store.settings.value
    var minute by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000) }
    val cmd = remember(query, minute, s.searchCommands, s.searchSites, s.searchPlaces) { Commands.parse(query, s.searchCommands, s.searchSites, s.searchPlaces) }
    if (cmd is Cmd.Info || cmd is Cmd.Alarm) LaunchedEffect(Unit) {
        while (true) {
            delay(60_050 - System.currentTimeMillis() % 60_000)
            minute = System.currentTimeMillis() / 60_000
        }
    }
    return cmd
}

/** Eine Zeile unter dem Suchfeld, die etwas tut; die erste startet auch die Eingabetaste. */
internal class Do(val icon: ImageVector, val title: String, val sub: String?, val run: () -> Unit)

/** Braucht der Befehl etwas, das für diese Eingabe noch gesucht wird: Kontakte, bei der Route auch, ob es eine Karten-App gibt? */
internal fun waits(cmd: Cmd, query: String, found: Found?) = found?.query != query && (cmd is Cmd.Route || cmd is Cmd.Person && Store.settings.value.searchContacts)

/** Was der Befehl anbietet; leer, wenn er ins Leere geht (Kontakt nicht gefunden, keine Karten-App). */
internal fun actionsOf(ctx: Context, cmd: Cmd, query: String, found: Found?): List<Do> {
    val people = found?.takeIf { it.query == query }?.people.orEmpty()
    fun act(icon: ImageVector, title: String, sub: String?, run: () -> Unit) = Do(icon, title, sub) { Recent.add(query); run() }
    return when (cmd) {
        is Cmd.Info -> emptyList()
        is Cmd.Timer -> listOf(act(Ic.Timer, t("Timer: ", "Timer: ") + Commands.spoken(cmd.seconds), t("Antippen startet ihn", "Tap to start it")) { Reach.timer(ctx, cmd.seconds) })
        is Cmd.Alarm -> listOf(act(Ic.Alarm, t("Wecker: ", "Alarm: ") + Dates.time(java.time.LocalTime.of(cmd.hour, cmd.minute)),
            if (cmd.tomorrow) t("Morgen · Antippen stellt ihn", "Tomorrow · tap to set it") else t("Heute · Antippen stellt ihn", "Today · tap to set it")) { Reach.alarm(ctx, cmd) })
        is Cmd.Phone -> listOf(
            act(Ic.Phone, t("Anrufen", "Call"), cmd.number) { Reach.dial(ctx, cmd.number) },
            act(Ic.Message, t("Nachricht schreiben", "Send a message"), null) { Reach.sms(ctx, cmd.number) },
            act(Ic.Person, t("Als Kontakt speichern", "Save as contact"), null) { Reach.save(ctx, cmd.number) })
        is Cmd.Mail -> listOf(act(Ic.Mail, t("Mail schreiben", "Write mail"), cmd.address) { Reach.mail(ctx, cmd.address) })
        is Cmd.Web -> listOf(act(Ic.Globe, t("Im Browser öffnen", "Open in browser"), cmd.url) { Reach.web(ctx, cmd.url) })
        is Cmd.Site -> listOf(act(if (cmd.site.id == "maps") Ic.Place else if (cmd.site.id == "store") Ic.Store else Ic.Search, Sites.name(cmd.site),
            t("Nach „${cmd.term}“ suchen", "Search for “${cmd.term}”")) { Reach.site(ctx, cmd) })
        is Cmd.Route -> if (found?.maps != true) emptyList() else people.flatMap { p -> p.places.take(2).map { l ->
            act(Ic.Navigation, t("Route zu ${p.name}", "Directions to ${p.name}"), l.value) { Reach.route(ctx, l.value) } } }.take(4)
            .ifEmpty { listOf(act(Ic.Navigation, t("Route nach „${cmd.target}“", "Directions to “${cmd.target}”"), null) { Reach.route(ctx, cmd.target) }) }
        is Cmd.Person -> people.flatMap { p ->
            when (cmd.how) {
                Cmd.How.CALL -> p.phones.take(3).map { l -> act(Ic.Phone, t("${p.name} anrufen", "Call ${p.name}"), label(l)) { Reach.dial(ctx, l.value) } }
                Cmd.How.SMS -> p.phones.take(3).map { l -> act(Ic.Message, t("Nachricht an ${p.name}", "Message ${p.name}"), label(l)) { Reach.sms(ctx, l.value) } }
                Cmd.How.MAIL -> p.mails.take(3).map { l -> act(Ic.Mail, t("Mail an ${p.name}", "Mail ${p.name}"), label(l)) { Reach.mail(ctx, l.value) } }
                Cmd.How.CHAT -> listOfNotNull(Reach.chat(p, query.trim().substringBefore(' '))?.let { c -> act(Ic.Chat, t("${p.name} schreiben", "Chat with ${p.name}"), c.app) { Reach.openChat(ctx, c) } })
            }
        }.take(5)
    }
}

private fun label(l: ContactSearch.Line) = if (l.label.isBlank()) l.value else l.value + " · " + l.label

/** Ergebnis oder Aktionen zum Befehl, gleich unter dem Suchfeld. */
@Composable
internal fun CommandCard(cmd: Cmd, query: String, found: Found?, text: Color) {
    val ctx = LocalContext.current
    if (cmd is Cmd.Info) { ResultCard(cmd.title, cmd.value); return }
    if (waits(cmd, query, found)) return
    val acts = actionsOf(ctx, cmd, query, found)
    if (acts.isNotEmpty()) Card(Modifier.padding(vertical = 6.dp)) {
        for (a in acts) ExtraRow(a.icon, AnnotatedString(a.title), a.sub, text, onClick = a.run)
    }
}

@Composable
internal fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))) { content() }
}

/** Jedes Wort der Eingabe im Text fett (Wohnort, Firma, Termin). */
internal fun highlightWords(label: String, query: String): AnnotatedString {
    val l = Search.norm(label)
    return buildAnnotatedString {
        append(label)
        if (l.length == label.length) for (w in query.split(' ', ',').map(Search::norm).filter { it.isNotBlank() }) {
            val i = Search.matchAt(l, w)
            if (i >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), i, i + w.length)
        }
    }
}

/** Kleiner Knopf am Ende einer Zeile. */
@Composable
internal fun RowButton(icon: ImageVector, name: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, name, tint = Accent, modifier = Modifier.size(22.dp))
    }
}

/** Kontakte: passt der erste nach Namen, zeigt er alles, was zu ihm hinterlegt ist; die übrigen je eine Zeile. */
@Composable
internal fun PeopleSection(people: List<ContactSearch.Contact>, query: String, maps: Boolean, text: Color) {
    val ctx = LocalContext.current
    val s = Store.settings.value
    val first = people.first().takeIf { s.searchCards && it.why == null && it.rich }
    val rest = if (first == null) people else people.drop(1)
    SearchHeader(if (s.searchPlaces && Commands.isAddress(query) && people.all { it.why != null }) t("Kontakte an diesem Ort", "Contacts at this place") else t("Kontakte", "Contacts"), text)
    if (first != null) key(first.uri) { Card { PersonCard(first, query, maps, text) } }
    if (rest.isNotEmpty()) Card(if (first != null) Modifier.padding(top = 8.dp) else Modifier) {
        for (c in rest) key(c.uri) {
            val phone = c.phones.firstOrNull()?.value?.takeIf { s.searchCards }
            val place = c.places.firstOrNull()?.value?.takeIf { s.searchCards && maps }
            PersonRow(c, query, c.why ?: (if (s.searchCards) c.places.firstOrNull()?.value ?: c.org ?: c.phones.firstOrNull()?.value else null) ?: t("Kontakt", "Contact"), text,
                if (phone == null && place == null) null else { {
                    if (phone != null) RowButton(Ic.Phone, t("${c.name} anrufen", "Call ${c.name}")) { Recent.add(query); Reach.dial(ctx, phone) }
                    if (place != null) RowButton(Ic.Navigation, t("Route zu ${c.name}", "Directions to ${c.name}")) { Recent.add(query); Reach.route(ctx, place) }
                } })
        }
    }
}

@Composable
private fun PersonRow(c: ContactSearch.Contact, query: String, sub: String?, text: Color, trailing: (@Composable () -> Unit)?) {
    val ctx = LocalContext.current
    ExtraRow(Ic.Person, highlight(c.name, query), sub?.let { if (c.why != null) highlightWords(it, query) else AnnotatedString(it) }, text, initial = c.name.firstOrNull()?.uppercaseChar(),
        image = c.photo?.let { p -> { androidx.compose.foundation.Image(p, null, Modifier.size(36.dp).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } },
        trailing = trailing) {
        Recent.add(query)
        Chooser.openGuarded(ctx, "contact", t("Kontakt öffnen", "Open contact"), Intent(Intent.ACTION_VIEW, c.uri)) { noApp(ctx) }
    }
}

@Composable
private fun PersonCard(c: ContactSearch.Contact, query: String, maps: Boolean, text: Color) {
    val ctx = LocalContext.current
    fun go(run: () -> Unit) = { Recent.add(query); run() }
    PersonRow(c, query, c.org ?: t("Kontakt", "Contact"), text, null)
    val chat = Reach.chat(c)
    val phone = c.phones.firstOrNull()?.value
    val place = c.places.firstOrNull()?.value?.takeIf { maps }
    val buttons = buildList {
        if (phone != null) { add(Triple(Ic.Phone, t("Anrufen", "Call"), go { Reach.dial(ctx, phone) })); add(Triple(Ic.Message, t("SMS", "SMS"), go { Reach.sms(ctx, phone) })) }
        if (chat != null) add(Triple(Ic.Chat, chat.app, go { Reach.openChat(ctx, chat) }))
        if (place != null) add(Triple(Ic.Navigation, t("Route", "Directions"), go { Reach.route(ctx, place) }))
        else c.mails.firstOrNull()?.let { m -> add(Triple(Ic.Mail, t("Mail", "Mail"), go { Reach.mail(ctx, m.value) })) }
    }
    // Bei großer Schrift zwei nebeneinander, sonst wären die Namen abgeschnitten
    val per = if (LocalDensity.current.fontScale > 1.3f) 2 else 4
    val col = MaterialTheme.colorScheme
    for (row in buttons.chunked(per)) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((icon, name, run) in row) Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(col.primaryContainer).clickable(role = Role.Button, onClick = run).padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp))
            Text(name, color = col.onPrimaryContainer, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
    }
    for (l in c.places.take(2)) Detail(Ic.Place, l.value, listOf(l.label, if (maps) t("in Karten ansehen", "view in maps") else "").filter { it.isNotBlank() }.joinToString(" · "), text,
        if (maps) { { RowButton(Ic.Navigation, t("Route hierher", "Directions here"), go { Reach.route(ctx, l.value) }) } } else null, if (maps) go { Reach.map(ctx, l.value) } else { { copy(ctx, l.value) } })
    for (l in c.phones.take(3)) Detail(Ic.Phone, l.value, l.label, text, null, go { Reach.dial(ctx, l.value) })
    for (l in c.mails.take(1)) Detail(Ic.Mail, l.value, l.label, text, null, go { Reach.mail(ctx, l.value) })
    val b = c.birthday
    if (b != null && b <= 30) Detail(Ic.Cake, when (b) { 0 -> t("Hat heute Geburtstag", "Birthday today"); 1 -> t("Geburtstag morgen", "Birthday tomorrow"); else -> t("Geburtstag in $b Tagen", "Birthday in $b days") }, "", text, null, null)
}

/** Eine Angabe der Kontaktkarte; lange drücken kopiert sie. */
@Composable
private fun Detail(icon: ImageVector, value: String, label: String, text: Color, trailing: (@Composable () -> Unit)?, onClick: (() -> Unit)?) {
    val ctx = LocalContext.current
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().then(if (onClick == null) Modifier else Modifier.combinedClickable(onLongClickLabel = t("Kopieren", "Copy"), onLongClick = { copy(ctx, value) }, onClick = onClick))
            .heightIn(min = 48.dp).padding(start = 24.dp, end = if (trailing == null) 16.dp else 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 22.dp)) {
            Text(value, color = text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (label.isNotBlank()) Text(label, color = text.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** Termine; ein Ort, zu dem man fahren kann, bekommt gleich die Route dazu. */
@Composable
internal fun EventSection(events: List<EventSearch.Hit>, query: String, maps: Boolean, text: Color) {
    val ctx = LocalContext.current
    val now = remember(events) { java.time.ZonedDateTime.now() }
    SearchHeader(t("Termine", "Events"), text)
    Card {
        for (e in events) key(e.key != null, e.id, e.begin) {
            val place = e.place.takeIf { maps && EventSearch.drivable(it) }
            ExtraRow(Ic.Calendar, highlight(e.title, query), listOf(Dates.event(e.begin, e.allDay, now), e.place).filter { it.isNotBlank() }.joinToString(" · "), text,
                trailing = if (place == null) null else { { RowButton(Ic.Navigation, t("Route zu „${e.title}“", "Directions to “${e.title}”")) { Recent.add(query); Reach.route(ctx, place) } } }) {
                Recent.add(query); EventSearch.open(ctx, e)
            }
        }
    }
}

/** Die Eingabe ist eine Adresse: hinfahren oder ansehen. */
@Composable
internal fun PlaceSection(query: String, text: Color) {
    val ctx = LocalContext.current
    SearchHeader(t("Ort", "Place"), text)
    Card {
        ExtraRow(Ic.Navigation, AnnotatedString(t("Route hierher", "Directions here")), query.trim(), text) { Recent.add(query); Reach.route(ctx, query.trim()) }
        ExtraRow(Ic.Place, AnnotatedString(t("In Karten ansehen", "View in maps")), null, text) { Recent.add(query); Reach.map(ctx, query.trim()) }
    }
}

/** Letzte Suchen am leeren Suchfeld: antippen sucht wieder, lange drücken entfernt eine. */
@Composable
internal fun RecentChips(list: List<String>, text: Color, modifier: Modifier, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val pill = RoundedCornerShape(99.dp)
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (q in list) Row(
            Modifier.heightIn(min = 40.dp).clip(pill).background(c.surfaceVariant.copy(alpha = 0.7f)).border(1.dp, c.outlineVariant, pill)
                .combinedClickable(onLongClickLabel = t("Entfernen", "Remove"), onLongClick = { Recent.remove(q) }) { onPick(q) }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Ic.History, null, tint = text.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
            Text(q, color = text, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
        RowButton(Ic.Trash, t("Letzte Suchen löschen", "Clear recent searches")) { Recent.clear() }
    }
}
