package io.github.engmohamedhosny.routerpage.signin

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.assertTrue

const val HOST = "192.168.1.250"
const val HTTPS = "https://$HOST"
const val HTTP = "http://$HOST"
const val PASSWORD = "s3cret \"p\\w</script>"

/** unit tests run in the module directory */
fun modelRegistry(): ModelRegistry = File("src/main/assets/signin/models.json").inputStream().use(ModelRegistry::load)

fun tempDir(): File = Files.createTempDirectory("signin").toFile().apply { deleteOnExit() }

class FakeKeys : KeyProvider {
    private var key: SecretKey? = null
    var broken = false
    var resets = 0

    override fun key(): SecretKey {
        check(!broken) { "keystore unavailable" }
        return key ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
    }

    override fun reset() {
        resets++
        key = null
        broken = false
    }
}

class FakePort : CredentialPort {
    val inbox = Channel<String>(Channel.UNLIMITED)
    val sent = ArrayList<String>()
    var closed = false
    var onSend: (String) -> Unit = {}

    override suspend fun receive(): String? = inbox.receiveCatching().getOrNull()

    override fun send(message: String) {
        sent.add(message)
        onSend(message)
    }

    override fun close() {
        closed = true
        inbox.close()
    }
}

/** A router page whose answers a test sets; scripts are recognised by their exact text. */
class FakePage(private val models: ModelRegistry, private val clock: VirtualDispatcher) : PageDriver {
    var origin: String? = HTTPS
    var loaded = true

    /** model id -> the probe's raw JSON answer */
    val probes = HashMap<String, () -> String?>()
    var verifyState: () -> String? = { "\"pending\"" }
    var loginFormShown: () -> String? = { "false" }
    var look: () -> String? = { null }
    var passwordBox: () -> String? = { "false" }
    var pageMark: () -> String? = { """{"title":"Login","boxes":["txt_Password|"]}""" }

    /** every script that was evaluated, and when */
    val scripts = ArrayList<String>()
    val probeTimes = ArrayList<Long>()

    var channelAvailable = true

    /** null = the page never answers `ready` */
    var ready: String? = """{"type":"ready"}"""

    /** the helper's answer to the payload; null = none */
    var verdict: String? = "ok"

    /** runs after the payload arrived, for the navigation a submit causes */
    var onSubmit: () -> Unit = {}
    val ports = ArrayList<FakePort>()
    val portOrigins = ArrayList<String>()
    val payloads: List<String> get() = ports.flatMap { it.sent }

    override fun currentOrigin(): String? = origin

    override fun isMainFrameLoaded(): Boolean = loaded

    override suspend fun evaluate(script: String): String? {
        scripts.add(script)
        for (model in models.forOrigin(Origin.of(origin).toString())) {
            when (script) {
                model.probeScript -> {
                    if (model.id == "huawei-hg531") probeTimes.add(clock.now)
                    return probes[model.id]?.invoke() ?: if (model.generic) """{"verdict":"dom"}""" else "\"dom\""
                }
                model.verifyStateScript -> return verifyState()
                model.observeScript -> return look()
                model.loginFormShownScript -> return loginFormShown()
            }
        }
        if ("getClientRects().length > 0" in script) return passwordBox()
        if ("boxes:" in script) return pageMark()
        error("unknown script")
    }

    override fun openCredentialPort(origin: String): CredentialPort? {
        if (!channelAvailable) return null
        portOrigins.add(origin)
        val port = FakePort()
        ports.add(port)
        ready?.let { port.inbox.trySend(it) }
        port.onSend = {
            verdict?.let { port.inbox.trySend("""{"type":"verdict","verdict":"$it"}""") }
            onSubmit()
        }
        return port
    }
}

class FakePin : PinControl {
    val log = ArrayList<String>()
    val armed = HashSet<String>()

    override fun arm(ip: String, port: Int, certSha256: ByteArray) {
        log.add("arm $ip:$port ${certSha256.toHex().take(4)}")
        armed.add("$ip:$port")
    }

    override fun disarm(ip: String, port: Int) {
        log.add("disarm $ip:$port")
        armed.remove("$ip:$port")
    }
}

/** One saved router, its page and everything around the orchestrator. */
class Harness(
    address: String = HOST,
    user: String = "admin",
    password: String? = PASSWORD,
) {
    val clock = VirtualDispatcher()
    val models = modelRegistry()
    val dir = tempDir()
    val keys = FakeKeys()
    val vault = Vault(File(dir, "vault.json"), keys)
    val routers = RouterRepository(File(dir, "routers.json"), vault)
    val id = (routers.add("Home", address, user, password?.toCharArray()) as SaveResult.Saved).router.id
    val page = FakePage(models, clock)
    val certs = UpstreamCertStore().apply { record(HOST, HOST, 443, CERT) }
    val pin = FakePin()
    val events = ArrayList<SignInEvent>()
    val eventTimes = ArrayList<Long>()
    val log = ArrayList<String>()
    val searchEnds = ArrayList<SearchEnd>()
    var bssid: String? = null
    var askBefore = false

    /** how confirmations are answered; null = left open */
    var answer: ((ConfirmRequest) -> ConfirmAnswer?) = { ConfirmAnswer.ALLOW }
    val questions = ArrayList<SignInEvent.AskConfirmation>()
    var onEvent: (SignInEvent) -> Unit = {}
    val scope = CoroutineScope(clock + SupervisorJob())

    fun open(): SignInOrchestrator = SignInOrchestrator(
        id,
        SignInDeps(
            routers = routers,
            vault = vault,
            models = models,
            page = page,
            certs = certs,
            pin = pin,
            events = { event ->
                events.add(event)
                eventTimes.add(clock.now)
                if (event is SignInEvent.AskConfirmation) {
                    questions.add(event)
                    answer(event.request)?.let(event::answer)
                }
                onEvent(event)
            },
            clock = { clock.now },
            bssid = { bssid },
            askBeforeSavedSignIn = { askBefore },
            log = { log.add(it) },
            searchEnded = { searchEnds.add(it) },
        ),
        scope,
    )

    /** A main-frame load that has just finished. */
    fun load(orchestrator: SignInOrchestrator, url: String = "${page.origin}/") {
        orchestrator.onPageEvent(PageEvent.Started(url))
        orchestrator.onPageEvent(PageEvent.Finished(url))
    }

    /** A navigation [inMs] from now. */
    fun navigate(orchestrator: SignInOrchestrator, url: String, inMs: Long = 100, status: Int = 200) {
        clock.after(inMs) {
            page.loaded = false
            orchestrator.onPageEvent(PageEvent.Started(url))
            if (status >= 400) orchestrator.onPageEvent(PageEvent.HttpError(url, status))
        }
        clock.after(inMs + 50) {
            page.loaded = true
            orchestrator.onPageEvent(PageEvent.Finished(url))
        }
    }

    val outcome: SignInOutcome?
        get() = events.filterIsInstance<SignInEvent.Finished>().singleOrNull()?.outcome

    val router: SavedRouter get() = routers.get(id)!!

    inline fun <reified T : SignInEvent> count(): Int = events.count { it is T }

    fun assertPinReleased() {
        assertTrue("pin still armed: ${pin.log}", pin.armed.isEmpty())
    }

    companion object {
        val CERT = ByteArray(32) { 1 }
        val OTHER_CERT = ByteArray(32) { 2 }
    }
}
