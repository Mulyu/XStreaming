package com.xstreaming.stream.xcloud

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.stream.StreamPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XcloudChannelsTest {
    private val sent = ArrayList<JsonObject>()
    private var ids = 0
    private val received = ArrayList<XcloudIncomingMessage>()
    private var ready = 0

    private val listener = object : XcloudMessageChannel.Listener {
        override fun onReady() { ready++ }
        override fun onSystemUi(message: XcloudIncomingMessage): Boolean { received.add(message); return true }
        override fun onMessage(message: XcloudIncomingMessage): Boolean = false
    }

    private fun channel() = XcloudMessageChannel(
        send = { sent.add(JsonParser.parseString(it).asJsonObject); true },
        config = XcloudMessageChannel.Config(supportedSystemUis = listOf(10, 19, 42), clientInstallId = "install"),
        listener = listener,
        newId = { "id${ids++}" },
    )

    private fun JsonObject.str(key: String) = get(key).asString

    @Test
    fun handshakeThenQueuedMessagesFlush() {
        val ch = channel()
        ch.onOpen()
        assertEquals("Handshake", sent[0].str("type"))
        assertEquals("messageV1", sent[0].str("version"))

        ch.sendMessage("/queued", null)
        assertEquals(1, sent.size)

        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1","id":"x"}""")
        assertEquals(1, ready)
        val targets = sent.drop(1).map { it.str("target") }
        assertEquals("/streaming/systemUi/configuration", targets.first())
        assertEquals("/queued", targets.last())
        assertEquals("{}", sent.last().str("content"))
        val config = JsonParser.parseString(sent[1].str("content")).asJsonObject
        assertEquals("[10,19,42]", config.get("systemUis").toString())
    }

    @Test
    fun unknownFireAndForgetIsAnsweredUnhandled() {
        val ch = channel()
        ch.onOpen()
        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1"}""")
        sent.clear()
        ch.onMessage("""{"type":"Message","id":"m1","target":"/streaming/other","content":"{}","cv":"abc.4"}""")
        assertEquals("Unhandled", sent.single().str("type"))
        assertEquals("abc.5", sent.single().str("cv"))
    }

    @Test
    fun incomingTransactionCompletesOnce() {
        val ch = channel()
        ch.onOpen()
        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1"}""")
        sent.clear()
        ch.onMessage(
            """{"type":"TransactionStart","id":"t1","target":"/streaming/systemUi/messages/ShowMessageDialog",
               "content":"{\"TitleText\":\"Quit?\"}","cv":"c.1"}""",
        )
        val msg = received.single()
        assertTrue(msg.isTransaction)
        assertEquals("Quit?", msg.payload!!.asJsonObject.str("TitleText"))
        msg.completion!!.complete("""{"Result":0}""")
        msg.completion!!.complete("""{"Result":1}""")
        assertEquals(1, sent.size)
        assertEquals("TransactionComplete", sent[0].str("type"))
        // Message.ts bumps the cv on receipt and again on completion.
        assertEquals("c.3", sent[0].str("cv"))
    }

    @Test
    fun outgoingTransactionResolvesAndFailsBeforeHandshake() {
        val ch = channel()
        var early: Result<String>? = null
        ch.sendTransaction("/t", null) { early = it }
        assertTrue(early!!.isFailure)

        ch.onOpen()
        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1"}""")
        var result: Result<String>? = null
        ch.sendTransaction("/t", JsonObject()) { result = it }
        val id = sent.last().str("id")
        ch.onMessage("""{"type":"TransactionComplete","id":"$id","content":"done"}""")
        assertEquals("done", result!!.getOrThrow())
    }

    @Test
    fun closeCancelsOpenTransactions() {
        val ch = channel()
        ch.onOpen()
        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1"}""")
        var result: Result<String>? = null
        ch.sendTransaction("/t", null) { result = it }
        ch.onClose()
        assertTrue(result!!.isFailure)
        assertEquals("SenderCancel", sent.last().str("type"))
        assertFalse(ch.isReady)
    }

    @Test
    fun controlChannelAuthorizesAndReAddsPads() {
        val control = ArrayList<JsonObject>()
        var scheduled: (() -> Unit)? = null
        val ch = XcloudControlChannel(
            send = { control.add(JsonParser.parseString(it).asJsonObject); true },
            schedule = { delay, task -> assertEquals(500L, delay); scheduled = task; { scheduled = null } },
            coop = true,
        )
        ch.start()
        assertEquals("authorizationRequest", control[0].str("message"))
        assertEquals(XcloudControlChannel.ACCESS_KEY, control[0].str("accessKey"))
        assertEquals(listOf(false, false, false, false), control.drop(1).map { it.get("wasAdded").asBoolean })
        scheduled!!.invoke()
        assertEquals(listOf(true, true, true, true), control.drop(5).map { it.get("wasAdded").asBoolean })
        assertEquals(listOf(0, 1, 2, 3), control.drop(5).map { it.get("gamepadIndex").asInt })
    }

    @Test
    fun systemUiTurnsDialogsIntoPromptsAndAnswersOnce() {
        val prompts = ArrayList<StreamPrompt>()
        val completed = ArrayList<String>()
        var cancelled = 0
        val completion = object : XcloudTransactionCompletion {
            override fun complete(content: String) { completed.add(content) }
            override fun cancel(reason: String?) { cancelled++ }
            override fun setOnRemoteCancellation(callback: () -> Unit) = Unit
        }
        val ui = XcloudSystemUi(emit = { prompts.add(it) })
        val payload = JsonParser.parseString(
            """{"TitleText":"Quit","ContentText":"Leave?","CommandLabel1":"Yes","CommandLabel2":"No","DefaultIndex":1,"CancelIndex":1}""",
        )
        assertTrue(
            ui.onSystemUi(
                XcloudIncomingMessage("t", XcloudSystemUi.SHOW_MESSAGE_DIALOG, payload.toString(), payload, true, completion),
            ),
        )
        val dialog = prompts.single() as StreamPrompt.MessageDialog
        assertEquals(listOf("Yes", "No"), dialog.buttons.map { it.label })
        assertEquals(1, dialog.cancelIndex)
        dialog.respond(0)
        dialog.respond(1)
        assertEquals(listOf("""{"Result":0}"""), completed)

        val time = JsonParser.parseString("""{"SecondsLeft":1800,"IsTimerActive":true}""")
        ui.onSystemUi(XcloudIncomingMessage("g", XcloudSystemUi.SHOW_GAME_TIME, time.toString(), time, true, completion))
        assertEquals(StreamPrompt.GameTime(1800, true), prompts.last())
        assertEquals(1, cancelled)
    }

    @Test
    fun dialogCancelledByTheServiceDoesNotAnswerLater() {
        val prompts = ArrayList<StreamPrompt>()
        val ui = XcloudSystemUi(emit = { prompts.add(it) })
        val ch = XcloudMessageChannel(
            send = { sent.add(JsonParser.parseString(it).asJsonObject); true },
            config = XcloudMessageChannel.Config(clientInstallId = "install"),
            listener = object : XcloudMessageChannel.Listener {
                override fun onReady() = Unit
                override fun onSystemUi(message: XcloudIncomingMessage) = ui.onSystemUi(message)
                override fun onMessage(message: XcloudIncomingMessage) = false
            },
            newId = { "id${ids++}" },
        )
        ch.onOpen()
        ch.onMessage("""{"type":"HandshakeAck","version":"messageV1"}""")
        ch.onMessage(
            """{"type":"TransactionStart","id":"t1","target":"${XcloudSystemUi.SHOW_MESSAGE_DIALOG}",
               "content":"{\"CommandLabel1\":\"OK\"}","cv":"c.1"}""",
        )
        ch.onMessage("""{"type":"SenderCancel","id":"t1"}""")
        sent.clear()
        (prompts.single() as StreamPrompt.MessageDialog).respond(0)
        assertTrue(sent.isEmpty())
    }
}
