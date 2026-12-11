package cc.slokker.goatremote

import cc.slokker.goatremote.data.TvReply
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import cc.slokker.goatremote.data.LauncherApi
import cc.slokker.goatremote.data.TvKind
import cc.slokker.goatremote.data.TvStore
import cc.slokker.goatremote.ui.companionFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "Send to TV" in the phone's share sheet: a link (YouTube, a website…) opens on the TV in use, in the TV app that
 * opens it, through GoatLauncher (port 6470, home network). No window: a short message says how it went.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = ShareLinks.find(intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            listOfNotNull(it.getStringExtra(Intent.EXTRA_TEXT), it.getStringExtra(Intent.EXTRA_SUBJECT)).joinToString(" ")
        })
        val tv = TvStore(this).current
        when {
            link == null -> toast(Strings.noLinkToSend)
            tv == null || tv.kind != TvKind.ANDROID -> toast(Strings.connectToATvToSendLinks)
            else -> {
                val app = applicationContext
                DebugLog.add("Send to TV: a link to ${tv.name}")
                scope.launch {
                    val reply = LauncherApi(tv.host).command("open_url", mapOf("url" to link))
                    val text = if (reply is TvReply.Failed) companionFailure(reply.reason) else Strings.sentToTheTv
                    if (reply is TvReply.Failed) DebugLog.add("Send to TV failed: ${reply.reason}")
                    launch(Dispatchers.Main) { Toast.makeText(app, text, Toast.LENGTH_SHORT).show() }
                }
            }
        }
        finish()
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()

    private companion object {
        /** Outlives the activity (it closes at once): the answer can take a few seconds. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** The first http(s) link in what was shared (apps share "Title https://…", or only the link). */
object ShareLinks {
    private val LINK = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    fun find(text: String?): String? = text?.let { LINK.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':') }
        ?.takeIf { it.length <= 2048 }
}
