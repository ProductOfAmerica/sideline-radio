package app.sideline.radio

import app.sideline.radio.updates.UpdateReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

private const val ANDROID = "http://schemas.android.com/apk/res/android"
private const val DUMP = "android.permission.DUMP"
private val COMPONENTS = listOf("activity", "activity-alias", "service", "receiver", "provider")

/**
 * What other apps can reach of this one, by the merged manifest of the debug build: the app's, the libraries' and what only a
 * debug build has. A component opened by a later edit, or that comes with a library, fails here.
 */
class ManifestTest {
    private val manifest: Element = mergedManifest()
    private val components: List<Element> = COMPONENTS.flatMap(manifest::all)
    private val permissions: List<String> = manifest.all("uses-permission").mapNotNull { permission -> permission.android("name") }

    @Test
    fun `no other app can send the updater a word`() {
        val receiver = components.single { component -> component.android("name") == UpdateReceiver::class.java.name }

        assertEquals("false", receiver.android("exported"))
        assertEquals("a filter would open it to whoever names its action, were it ever exported", 0, receiver.all("intent-filter").size)
    }

    @Test
    fun `other apps reach only these, each by the permission beside it or by none`() {
        val open = components.filter { component -> component.android("exported") == "true" }.associate { component -> component.android("name") to component.android("permission") }

        assertEquals(
            mapOf(
                "app.sideline.radio.MainActivity" to null,
                "app.sideline.radio.playback.PlaybackService" to null,
                "app.sideline.radio.playback.ResumeReceiver" to null,
                "app.sideline.radio.playback.ArtworkProvider" to null,
                // For adb, in debug builds alone.
                "app.sideline.radio.DebugPlayReceiver" to DUMP,
                "app.sideline.radio.DebugBrowseReceiver" to DUMP,
                "app.sideline.radio.DebugScoresReceiver" to DUMP,
                "app.sideline.radio.DebugReminderReceiver" to DUMP,
                // The libraries'.
                "androidx.media3.session.BluetoothValidationActivity" to "android.permission.BLUETOOTH_PRIVILEGED",
                "androidx.glance.appwidget.GlanceRemoteViewsService" to "android.permission.BIND_REMOTEVIEWS",
                "androidx.work.impl.background.systemjob.SystemJobService" to "android.permission.BIND_JOB_SERVICE",
                "androidx.work.impl.diagnostics.DiagnosticsReceiver" to DUMP,
                "androidx.profileinstaller.ProfileInstallReceiver" to DUMP,
            ),
            open,
        )
    }

    @Test
    fun `the app sees whichever installer Android has confirm an update, a phone maker's own too`() {
        val asked = manifest.all("queries").single().all("action").map { action -> action.android("name") }

        assertTrue("$asked", "android.content.pm.action.CONFIRM_INSTALL" in asked)
    }

    @Test
    fun `the app may have Android install its update, and from Android 12 with no question`() {
        listOf("android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION").forEach { needed -> assertTrue(needed, needed in permissions) }
    }

    @Test
    fun `no provider can lend another app its files, and the app asks for no shared storage`() {
        val lending = manifest.all("provider").filter { provider -> provider.android("grantUriPermissions") == "true" || provider.all("grant-uri-permission").isNotEmpty() }
        assertEquals(emptyList<String?>(), lending.map { provider -> provider.android("name") })

        assertTrue("the manifest was read", permissions.isNotEmpty())
        assertEquals(emptyList<String>(), permissions.filter { permission -> "STORAGE" in permission })
    }

    private fun mergedManifest(): Element {
        val config = Properties().apply { checkNotNull(ManifestTest::class.java.getResourceAsStream("/com/android/tools/test_config.properties")).use(::load) }
        val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
        return parser.parse(File(config.getProperty("android_merged_manifest"))).documentElement
    }
}

private fun Element.all(tag: String): List<Element> = getElementsByTagName(tag).let { found -> List(found.length) { index -> found.item(index) as Element } }

/** The value of the attribute android:[name], or null without one. */
private fun Element.android(name: String): String? = getAttributeNS(ANDROID, name).ifEmpty { null }
