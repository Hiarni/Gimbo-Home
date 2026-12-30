package dev.hiarni.gimbo.home

/** Welche App welches Zeichen bekommt: „Zeichen/Farbe: Pakete“, „#…“ = Buchstaben auf einer Fläche. Unbekannte Pakete schaden nicht. */
internal const val GIMBO_APPS = """
whatsapp: com.whatsapp
whatsapp/sand: com.whatsapp.w4b
youtube: com.google.android.youtube app.revanced.android.youtube app.rvx.android.youtube org.schabi.newpipe free.rm.skytube.oss com.github.libretube
youtube/violet: com.google.android.apps.youtube.creator com.google.android.apps.youtube.producer
youtube/sand: com.google.android.apps.youtube.kids
ytmusic: com.google.android.apps.youtube.music app.revanced.android.apps.youtube.music
instagram: com.instagram.android com.instagram.lite
cut/rose: com.instagram.basel
spotify: com.spotify.music com.spotify.lite
netflix: com.netflix.mediaclient
telegram: org.telegram.messenger org.telegram.messenger.web org.telegram.plus org.thunderdog.challegram
facebook: com.facebook.katana com.facebook.lite
messenger: com.facebook.orca com.facebook.mlite
group/blue: com.facebook.groups com.meetup com.mi.global.pocobbs
chart/blue: com.facebook.pages.app com.facebook.adsmanager
tiktok: com.zhiliaoapp.musically com.ss.android.ugc.trill com.zhiliaoapp.musically.go
xcom: com.twitter.android com.twitter.android.lite
snapchat: com.snapchat.android
discord: com.discord
reddit: com.reddit.frontpage com.laurencedawson.reddit_sync me.ccrama.redditslide free.reddit.news
pinterest: com.pinterest
linkedin: com.linkedin.android
twitch: tv.twitch.android.app
threads: com.instagram.barcelona
signal: org.thoughtcrime.securesms
threema: ch.threema.app ch.threema.app.work
skype: com.skype.raider com.skype.m2
zoom: us.zoom.videomeetings
teams: com.microsoft.teams
chat/violet: com.viber.voip im.vector.app io.element.android.x
chat/mint: jp.naver.line.android com.tencent.mm com.imo.android.imoim
chat/sand: com.kakao.talk com.tellm.android.app
phone/violet: com.truecaller
burst/blue: xyz.blueskyweb.app
#M/violet: org.joinmastodon.android
#t/blue: com.tumblr
#Q/rose: com.quora.android
#B/blue: com.bereal.ft
google: com.google.android.googlequicksearchbox com.google.android.apps.searchlite
chrome: com.android.chrome com.chrome.beta com.chrome.dev com.chrome.canary org.chromium.chrome
firefox: org.mozilla.firefox org.mozilla.firefox_beta org.mozilla.fenix org.mozilla.focus org.mozilla.klar org.ironfoxoss.ironfox
edge: com.microsoft.emmx
opera: com.opera.browser com.opera.mini.native com.opera.gx com.opera.touch
brave: com.brave.browser com.brave.browser_beta
duck: com.duckduckgo.mobile.android
#V/rose: com.vivaldi.browser
browser/violet: com.sec.android.app.sbrowser com.ecosia.android com.kiwibrowser.browser mark.via.gp org.torproject.torbrowser com.UCMobile.intl
play: com.android.vending
store/blue: com.sec.android.app.samsungapps com.huawei.appmarket org.fdroid.fdroid com.aurora.store com.amazon.venezia com.looker.droidify com.machiav3lli.fdroid com.xiaomi.mipicks
mail/rose: com.google.android.gm.lite de.web.mobile.android.mail
gmail: com.google.android.gm
drive: com.google.android.apps.docs
gphotos: com.google.android.apps.photos com.google.android.apps.photosgo
maps: com.google.android.apps.maps com.google.android.apps.mapslite com.here.app.maps net.osmand net.osmand.plus app.organicmaps com.sygic.aura cz.seznam.mapy
gemini: com.google.android.apps.bard
calendar: com.google.android.calendar
phone: com.google.android.dialer
sms: com.google.android.apps.messaging
notes: com.google.android.keep com.evernote org.joplin.mobile md.obsidian com.automattic.simplenote com.socialnmobile.dictapps.notepad.color.note
tasks: com.google.android.apps.tasks com.todoist com.ticktick.task com.microsoft.todos com.anydo org.tasks
translate: com.google.android.apps.translate com.deepl.mobiletranslator com.microsoft.translator
scan/blue: com.google.ar.lens com.adobe.scan.android com.microsoft.office.officelens com.intsig.camscanner com.google.zxing.client.android de.markusfisch.android.binaryeye
video/blue: com.google.android.apps.tachyon com.google.android.apps.meetings
house: com.google.android.apps.chromecast.app com.samsung.android.oneconnect com.xiaomi.smarthome com.amazon.dee.app com.tuya.smart com.tuya.smartlife io.homeassistant.companion.android de.avm.android.smarthome com.bosch.sh.ui.android com.lgeha.nuts de.is24.android at.is24.android de.immowelt.android.immobiliensuche com.tado com.loxone.kerberos
bulb: com.philips.lighting.hue2 com.ikea.tradfri.lighting com.govee.home com.ikea.inter.homesmart.system2 me.nanoleaf.nanoleaf
wallet: com.google.android.apps.walletnfcrel com.google.android.apps.nbu.paisa.user com.samsung.android.spay com.samsung.android.spaylite
doc: com.google.android.apps.docs.editors.docs org.documentfoundation.libreoffice com.infraware.office.link cn.wps.moffice_eng
sheet: com.google.android.apps.docs.editors.sheets
slides: com.google.android.apps.docs.editors.slides
files: com.google.android.apps.nbu.files com.mi.android.globalFileexplorer pl.solidexplorer2 com.lonelycatgames.Xplore com.ghisler.android.TotalCommander me.zhanghai.android.files com.sec.android.app.myfiles
news: com.google.android.apps.magazines flipboard.app de.spiegel.android.app.spon de.tagesschau at.orf.news de.cellular.focus com.netbiscuits.bild.android de.zeit.online de.sde.mobile de.axelspringer.yana com.guardian com.nytimes.android bbc.mobile.news.ww com.cnn.mobile.android.phone derstandard.at.istandardx at.apa.pdfwlclient.derstandard at.krone at.krone.epaper at.apa.pdfwlclient.kurier at.kurier.kedition at.heute.android de.cellular.n24hybrid de.cellular.stern de.lineas.lit.ntv.android de.heise.android.heiseonlineapp ch.nzz.mobile
book: com.google.android.apps.books com.amazon.kindle org.readera de.tolino.reader com.kobobooks.android com.flyersoft.moonreader com.overdrive.mobile.android.libby com.wattpad.wp com.mytolino.app de.divibib.onleihe eu.thalia.app
fitness: com.google.android.apps.fitness com.freeletics.lite com.fitbod.fitbod com.hevy com.nike.ntc
watch: com.google.android.apps.wear.companion com.samsung.android.app.watchmanager com.huami.watch.hmwatchmanager com.fitbit.FitbitMobile com.xiaomi.wearable com.fossil.wearables.fossil com.withings.wiscale2
clock: com.google.android.deskclock com.urbandroid.sleep com.alarmclock.xtreme.free
moon: com.calm.android com.northcube.sleepcycle com.getsomeheadspace.android
key: com.google.android.apps.authenticator2 com.azure.authenticator com.authy.authy com.beemdevelopment.aegis com.x8bit.bitwarden com.agilebits.onepassword com.onepassword.android com.lastpass.lpandroidapp keepass2android.keepass2android com.kunzisoft.keepass.free proton.android.pass com.dashlane com.twofasapp com.okta.android.auth at.bank99.meine.okay com.entersekt.authapp.sparkasse at.volksbank.smartid de.postbank.bestsign de.fiduciagad.securego.vr com.db.pbc.phototan.nb io.enpass.app
shield: ch.protonvpn.android com.nordvpn.android com.expressvpn.vpn com.surfshark.vpnclient.android com.cloudflare.onedotonedotonedotone com.wireguard.android net.mullvad.mullvadvpn com.avast.android.mobilesecurity com.kms.free com.bitdefender.security org.adguard.android com.adguard.android de.blinkt.openvpn net.openvpn.openvpn com.tailscale.ipn com.windscribe.vpn com.antivirus com.malwarebytes.antimalware com.adguard.android.contentblocker com.adguard.vpn
lock: com.samsung.knox.securefolder
mail: com.microsoft.office.outlook com.yahoo.mobile.client.android.mail ch.protonmail.android de.gmx.mobile.android.mail com.fsck.k9 net.thunderbird.android me.bluemail.mail com.readdle.spark eu.faircode.email com.samsung.android.email.provider de.telekom.mail de.freenet.mail de.eue.mobile.android.mail com.ninefolders.hd3
burst: com.openai.chatgpt
knot: com.deepseek.chat ai.perplexity.app.android
spark: com.microsoft.copilot com.google.android.apps.labs.language.tailwind ai.x.grok ai.mistral.chat ai.character.app com.poe.android ai.replika.app ai.perplexity.comet
#W/blue: com.microsoft.office.word
#X/mint: com.microsoft.office.excel
#P/sand: com.microsoft.office.powerpoint
#N/violet: com.microsoft.office.onenote
#365/blue: com.microsoft.office.officehubrow
#N/slate: notion.id
cloud: com.microsoft.skydrive com.nextcloud.client com.owncloud.android com.pcloud.pcloud com.synology.dsdrive me.proton.android.drive com.google.android.apps.subscriptions.red com.strato.hidrive com.ionos.hidrive
#M/rose: mega.privacy.android.app
box: com.dropbox.android
trello: com.trello
slack: com.Slack
work: com.asana.app com.monday.monday com.atlassian.android.jira.core com.indeed.android.jobsearch com.xing.android com.glassdoor.app com.stepstone.borowf01 at.karriere
github: com.github.android
code: com.termux com.gitlab.android com.foxdebug.acode com.server.auditor.ssh.client
remote/blue: com.teamviewer.teamviewer.market.mobile com.anydesk.anydeskandroid com.microsoft.rdc.androidx com.google.chromeremotedesktop com.valvesoftware.steamlink com.limelight
pdf: com.adobe.reader com.foxit.mobile.pdf.lite com.xodo.pdf.reader
photoedit: com.adobe.lrmobile com.niksoftware.snapseed com.picsart.studio com.vsco.cam com.photoroom.app com.lightricks.facetune.free com.adobe.psmobile com.bigwinepot.nwdn.international
brush: com.canva.editor com.backdrops.wallpapers org.krita com.android.thememanager
draw: jp.ne.ibis.ibispaintx.app com.adsk.sketchbook
cut: com.lemon.lvoverseas com.camerasideas.instashot com.nexstreaming.app.kinemasterfree com.google.android.apps.videoeditor
amazon: com.amazon.mShop.android.shopping
primevideo: com.amazon.avod.thirdpartyclient
bars: com.amazon.mp3 deezer.android.app com.zeoxy
disney: com.disney.disneyplus
film: com.imdb.mobile com.letterboxd.letterboxd com.moviebase com.justwatch.justwatch tv.trakt.trakt com.tozelabs.tvshowtime com.fandango at.cineplexx.app de.cinemaxx.CinemaxXApp
#max/blue: com.hbo.hbonow com.wbd.stream
#tv/slate: com.apple.atve.androidtv.appletv
#sky/blue: de.sky.bw com.bskyb.skygo
#WOW/violet: de.sky.online
#P+/blue: com.cbs.app
#RTL/rose: de.rtli.tvnow
#JOYN/violet: de.prosiebensat1digital.seventv at.zappn
#DAZN/slate: com.dazn
#ARD/blue: de.swr.avp.ard
#ZDF/sand: com.zdf.android.mediathek
#ORF/rose: com.nousguide.android.orftvthek at.orf.sound
#arte/rose: tv.arte.plus7
tv: com.sony.tvsideview.phone com.zattoo.player de.exaring.waipu tv.pluto.android com.samsung.android.tvplus de.telekom.magentatv.mobile de.telekom.magentatv.tv at.tmobile.android.magentatv com.mautilus.servus
star: com.crunchyroll.crunchyroid de.eventim.mobile.app.Android com.oeticket.mobile.app.Android com.ticketmaster.mobile.android.na
cone: org.videolan.vlc
play/rose: com.mxtech.videoplayer.ad com.mxtech.videoplayer.pro is.xyz.mpv dev.anilbeesetti.nextplayer
plex: com.plexapp.android
jelly: dev.hiarni.ephyro org.jellyfin.mobile org.jellyfin.androidtv dev.jdtech.jellyfin com.mb.android
diamonds: org.xbmc.kodi
soundcloud: com.soundcloud.android
shazam: com.shazam.android
music: com.apple.android.music com.aspiro.tidal com.bandcamp.android com.maxmpz.audioplayer com.miui.player com.qobuz.music in.krosbits.musicolet code.name.monkey.retromusic com.neutroncode.mp com.google.android.music musicplayer.musicapps.music.mp3player
audible: com.audible.application
podcast: com.google.android.apps.podcasts au.com.shiftyjelly.pocketcasts de.danoeh.antennapod com.bambuna.podcastaddict fm.castbox.audiobook.radio.podcast com.podimo
radio: tunein.player radiotime.player de.radio.android at.radio.android at.orf.android.oe3 de.ard.audiothek com.radio.fmradio net.programmierecke.radiodroid2 com.wunderweiss.kronehit.wrapper
paypal: com.paypal.android.p2pmobile
card: com.myklarnamobile at.joeclub.app.joecard com.americanexpress.android.acctsvcs.de
#R/violet: com.revolut.revolut
#N26/mint: de.number26.android
#ING/sand: de.ing.banking com.ing.mobile de.ingdiba.bankingapp
#DKB/blue: de.dkb.portalapp com.dkbcodefactory.banking
#S/rose: com.starfinanz.smob.android.sfinanzstatus com.starfinanz.mobile.android.pushtan de.sparkasse.pushtan
#VR/blue: de.fiducia.smartphone.android.banking.vr de.fiducia.smartphone.android.securego.vr de.fiduciagad.banking.vr
#C/sand: de.commerzbanking.mobil
#DB/blue: com.db.pwcc.dbmobile com.db.pbc.mibanco
#C24/blue: de.c24.bankapp
#bunq/mint: com.bunq.android
#wise/mint: com.transferwise.android
#G/blue: at.erstebank.george
bank: com.easybank.easybank at.rsg.pfp com.bankaustria.android.olb at.oberbank.mbanking at.volksbank.volksbankmobile de.comdirect.app de.postbank.finanzassistent de.consorsbank com.targo_prod.bad de.santander.presentation com.chase.sig.android com.wf.wellsfargomobile com.infonow.bofa com.santander.app at.bank99.meine.meine com.bawagpsk.bawagpsk de.postbank.banking com.db.mm.norisbank com.barclays.android.barclaysmobilebanking
chart: de.traderepublic.app capital.scalable.droid com.etoro.openbook com.tradingview.tradingviewapp com.yahoo.mobile.client.android.finance com.robinhood.android com.trading212 com.degiro.trader com.google.android.apps.adwords com.google.android.apps.giant de.xcom.flatexde de.xcom.flatexat nl.degiro.trader de.finanzen.net de.gratisbroker.android.mobileapp
coin: com.coinbase.android com.binance.dev com.bitpanda.bitpanda com.kraken.trade com.kraken.invest.app io.metamask com.wallet.crypto.trustapp com.ledger.live com.crypto.exchange co.mona.android com.bybit.app com.okinc.okex.gp piuk.blockchain.android com.bitcoin.mwallet exodusmovement.exodus de.schildbach.wallet com.bitvavo.android
shop: com.ebay.mobile com.ebay.gumtree.au de.idealo.android com.etsy.android com.alibaba.aliexpresshd com.contextlogic.wish com.einnovation.temu com.zzkko de.zalando.mobile com.inditex.zara com.amazon.sellermobile.android de.cellular.ottohybrid com.media.markt com.media.saturn com.ingka.ikea.app de.aboutyou.mobile.app com.hm.goe de.obi.app info.bauhaus.bauhaus de.hornbach at.geizhals.pv de.guenstiger.android com.adidas.app com.adidas.confirmed.app de.hagebau.shop de.check24.check24
#e/sand: com.ebay.kleinanzeigen
#wh/blue: at.willhaben
#V/mint: fr.vinted
cart: com.lidl.eci.lidlplus de.rewe.app.mobile de.penny.app at.spar.app ch.publisheria.bring de.dm.meindm.android de.rossmann.app.android com.instacart.client com.walmart.android com.target.ui at.billa.service de.apptiv.business.android.aldi_at de.apptiv.business.android.aldi_de de.apptiv.business.android.aldi_de_ecom de.aldiNord.android com.kaufland.Kaufland de.edeka.genuss com.valuephone.vpnetto com.l com.bonial.kaufda com.marktguru.android com.marktguru.mg2.de com.pickery.app at.bipa.bipaapp2 at.helloagain.muellerde de.zooplus
parcel: de.dhl.paket com.dhl.exp.dhlmobile at.post.app com.ups.mobile.android com.fedex.ida.android com.aftership.AfterShip de.orrs.deliveries de.myhermes.app de.dpd.mobile com.gls.glsappde.consumer net.pkge.pkge
food: com.ubercab.eats com.yopeso.lieferando com.takeaway.android at.mjam com.wolt.android com.deliveroo.orderapp com.dd.doordash com.mcdonalds.app com.mcdonalds.mobileapp com.mcdo.mcdonalds de.burgerking.kingfinder com.kfc.mobile com.starbucks.mobilecard com.opentable com.yelp.android com.app.tgtg com.dominospizza nl.burgerking.app de.dominos.android de.pixelhouse se.onlinepizza at.lieferservice.android com.olioex.android com.ajnsnewmedia.kitchenstories
taxi: com.ubercab ee.mtakso.client taxi.android.client me.lyft.android at.austrosoft.t4me.MB_BerlinTZBEU at.austrosoft.t4me.MB_Wien40100
car: com.waze de.mobile.android.app com.autoscout24 de.autodoc.gmbh com.google.android.projection.gearhead com.sixt.reservation com.tomtom.gplay.navapp com.teslamotors.tesla com.volkswagen.weconnect cz.skodaauto.myskoda com.daimler.ris.mercedesme.ece.android com.ford.fordpass net.easypark.android de.adac.mobile.pannenhilfe com.ptvag.android.adacgasprices at.oeamtc.android at.apptimal.arboe.arboe com.driveby.app com.car2go de.bmw.connected.mobile20.row de.myaudi.mobile.assistant com.paybyphone se.parkster.client.android de.mobilesoftwareag.clevertanken at.mobilkom.android.handyparken car.pace.drive
#DB/rose: de.hafas.android.db
train: at.oebb.ts de.hafas.android.oebb ch.sbb.mobile.android.b2c com.thetrainline at.westbahn.app com.goeuro.rosie ch.swift.willi
bus: de.flixbus.app at.wienerlinien.wienmobillab com.citymapper.app.release de.hafas.android.vbb com.tranzmate de.mvg.more com.mdv.companion de.eos.uptrade.android.fahrinfo.berlin de.bvg.ticket com.trafi.whitelabel.bvg de.hafas.android.vao de.hafas.android.stv com.cubic.rmvgo at.vvt.shop de.hafas.android.vvt de.hochbahn.hvvswitch de.eos.uptrade.android.fahrinfo.hamburg com.thetransitapp.droid
plane: com.lufthansa.android.lufthansa com.flightradar24free com.ryanair.cheapflights com.mttnow.droid.easyjet com.wizzair.WizzAirApp com.emirates.ek.android net.skyscanner.android.main com.kayak.android com.turkishairlines.mobile com.austrian.connector.android com.germanwings.android com.yoc.swiss.swiss
bed: com.booking com.trivago com.agoda.mobile.consumer com.expedia.bookings com.hcom.android com.tripadvisor.tripadvisor com.hilton.android.hhonors com.marriott.mrt com.hrs.b2c.android com.holidaycheck
airbnb: com.airbnb.android
mountain: de.komoot.android com.bergfex.tour com.bergfex.mobile.android com.alltrails.alltrails com.groundspeak.geocaching.intro com.outdooractive.Outdooractive
strava: com.strava
garmin: com.garmin.android.apps.connectmobile
run: com.runtastic.android com.nike.plusgps com.mapmyrun.android2 com.fitnesskeeper.runkeeper.pro
flame: com.tinder
heart: com.bumble.app co.hinge.app com.okcupid.okcupid com.badoo.mobile com.sec.android.app.shealth com.huawei.health com.mi.health com.google.android.apps.healthdata org.iggymedia.periodtracker com.clue.android com.xiaomi.hm.health com.popularapp.periodcalendar com.parship.android de.elitepartner.android
heart/mint: com.myfitnesspal.android com.yazio.android com.fddb com.weightwatchers.mobile com.sillens.shapeupclub
medical: de.rki.coronawarnapp de.tk.tkapp fr.doctolib.www com.ada.app at.elga.mobile.eip at.itsv.mobile.meinesvstatus at.itsv.mobile.meineoegk at.itsv.mobile.meinebvaeb at.svagw.mobile.svaapp de.aoksystems.amg de.barmergek.serviceapp de.dak.dak_app de.jameda
pill: eu.smartpatient.mytherapy com.medisafe.android.client shop.shop_apotheke.com.shopapotheke de.docmorris.pharmacyapp de.comventure.medpex
ball: com.sofascore.results com.livescore eu.livesport.FlashScore_com de.motain.iliga com.espn.score_center com.mobilefootie.wc2010 com.netbiscuits.kicker com.tickaroo.kicker.tv at.laola1 tipico.sports bwin.de.sports de.dfbmedien.FussballDE com.decathlon.app
owl: com.duolingo
school: com.babbel.mobile.android.en com.memrise.android.memrisecompanion com.busuu.android.enc com.ichi2.anki com.quizlet.quizletandroid com.google.android.apps.classroom com.instructure.candroid com.moodle.moodlemobile com.udemy.android org.coursera.android org.khanacademy.android com.simpleclub.android com.microblink.photomath org.edx.mobile no.mobitroll.kahoot.android com.grupet.web.app co.brainly com.solocode.anton com.foxeducation.school com.sdui.sdui de.knowunity.app com.classdojo.android
steam: com.valvesoftware.android.steam.community
xbox: com.microsoft.xboxone.smartglass com.gamepass com.microsoft.xcloud com.microsoft.xboxone.smartglass.beta
games: com.playstation.mobile2ndscreen com.playstation.mobilemessenger com.scee.psxandroid com.playstation.remoteplay com.nintendo.znca com.google.android.play.games com.epicgames.fortnite com.roblox.client com.samsung.android.game.gamehome com.nvidia.geforcenow org.ppsspp.ppsspp org.dolphinemu.dolphinemu com.retroarch com.epicgames.ega
weather: com.google.android.apps.weather com.wetter.androidclient com.accuweather.android de.dwd.warnapp de.wetteronline.wetterapp de.wetteronline.regenradar com.windyty.android com.wunderground.android.weather co.windyapp.android com.weather.Weather org.breezyweather com.bergfex.mobile.weather com.lucky_apps.RainViewer com.kachelmann.meteosafe ch.srf.meteo
bell: de.materna.bbk.mobile.app com.pushbullet.android de.combirisk.katwarn net.superblock.pushover com.ringapp
bank/slate: at.gv.oe.app at.gv.bmf.bmf2go com.governikus.ausweisapp2 at.gv.oe.awp.eausweise de.elster.elsterapp.release de.elster.elstersecure.app
wifi: de.avm.android.fritzapp de.avm.android.wlanapp com.ubnt.usurvey com.vrem.wifianalyzer com.overlook.android.fing de.avm.android.myfritz2 com.ubnt.easyunifi com.tplink.tether com.tplink.omada org.zwanoo.android.speedtest
sim: de.telekom.android.customercenter canvasm.myo2 at.mobilkom.android.meina1 com.appseleration.android.selfcare com.austrianapps.ventocom.hofer de.eplus.mappecc.client.android.alditalk de.congstar.meincongstar de.congstar.fraenk com.oneandone.controlcenter at.tmobile.android.myt com.hutchison3g.at.android.selfcare at.a1telekom.android.yesss com.massresponse.spusu
measure: com.google.tango.measure com.grymala.aruler
calc: com.google.android.calculator com.miui.calculator com.sec.android.app.popupcalculator org.solovyev.android.calculator
printer: com.hp.printercontrol jp.co.canon.bsd.ad.pixmaprint epson.print com.brother.mfc.brprint bbl.intl.bambulab.com de.crysxd.octoapp com.prusa3d.connect com.cxsw.sdprinter
sound: com.sonos.acr2 com.sonos.acr com.sony.songpal.mdr com.bose.bosemusic com.harman.ble.jbllink com.bose.monet com.sennheiser.control com.oceanwing.soundcore com.samsung.accessory.popcornmgr jbl.stc.com com.jbl.partybox
broom: com.piriform.ccleaner com.roborock.smart com.irobot.home eu.thedarken.sdm eu.darken.sdmse com.dreame.smartlife com.eco.global.app
backup: dev.hiarni.gimbo.air com.sec.android.easyMover com.google.android.apps.restore com.github.catfriend1.syncthingandroid com.keramidas.TitaniumBackup org.swiftapps.swiftbackup
leaf: org.plantnet com.gardena.smartgarden plant.identification.flower.tree.leaf.identifier.identify.cat.dog.breed.nature cn.danatech.xingseus com.scaleup.plantid
paw: com.tractive.android.gps com.fressnapf.mobileapp
gift: com.groupon de.payback.client.android com.shpock.android com.tippingcanoe.mydealz de.shoop.app
photos/violet: com.sec.android.gallery3d com.miui.gallery com.simplemobiletools.gallery.pro org.fossify.gallery deckers.thibault.aves
bolt: com.tibber cloud.shelly.smartcontrol com.enbw.ev com.chargemap_beta.android com.tibber.android
star/violet: com.goodreads
files/violet: com.rarlab.rar ru.zdevs.zarchiver
remote: com.duokan.phone.remotecontroller
download: idm.internet.download.manager com.dv.adm org.proninyaroslav.libretorrent
camera: com.sonymobile.photopro com.immediasemi.android.blink com.mcu.reolink
"""
