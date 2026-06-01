package com.ideas.rps

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.ideas.rps.BuildConfig
import com.uoniiee.blechineseapi.启动结果
import com.uoniiee.blechineseapi.发送结果
import com.uoniiee.blechineseapi.消息编解码器
import com.uoniiee.blechineseapi.蓝牙通信器
import com.uoniiee.blechineseapi.蓝牙通信配置
import com.uoniiee.blechineseapi.邻机状态
import com.uoniiee.blechineseapi.连接状态
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    private var myChoice: String? = null
    private var opponentChoice: String? = null
    private var roundOver = false
    private var connectionOperationInProgress = false
    private var localDisconnectInProgress = false
    private var waitingForPeerReconnect = false
    private var onlineNoticeSent = false
    private var peerSessionActive = false
    private var peerLostAtMillis = 0L
    private var choiceSendInProgress = false
    private var newRoundSendInProgress = false
    private var moveSequence = 0
    private val lastPeerConnected = mutableMapOf<String, Boolean>()
    private val lastPeerWritable = mutableMapOf<String, Boolean>()

    private lateinit var 通信器: 蓝牙通信器<JSONObject>
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var hintText: TextView
    private lateinit var opponentStatusLayout: LinearLayout
    private lateinit var opponentStatus: TextView
    private lateinit var myChoiceLayout: LinearLayout
    private lateinit var myChoiceEmoji: TextView
    private lateinit var myChoiceText: TextView
    private lateinit var gameButtonsArea: LinearLayout
    private lateinit var resultArea: LinearLayout
    private lateinit var resultText: TextView
    private lateinit var resultMyMoveEmoji: TextView
    private lateinit var resultMyMove: TextView
    private lateinit var resultOpponentMoveEmoji: TextView
    private lateinit var resultOpponentMove: TextView
    private lateinit var chooseLabel: TextView
    private lateinit var buttonRow: LinearLayout
    private lateinit var btnRock: Button
    private lateinit var btnScissors: Button
    private lateinit var btnPaper: Button
    private lateinit var btnNewRound: Button
    private lateinit var btnConnect: Button

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) {
            checkBluetoothAndLocation()
            toast("权限就绪，点击右上角「开始连接」")
        } else {
            toast("缺少蓝牙权限，无法使用")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        initViews()
        setupCommunicator()
        requestPermissions()
    }

    private fun initViews() {
        statusDot = findViewById(R.id.status_dot)
        statusText = findViewById(R.id.status_text)
        hintText = findViewById(R.id.hint_text)
        opponentStatusLayout = findViewById(R.id.opponent_status_layout)
        opponentStatus = findViewById(R.id.opponent_status)
        myChoiceLayout = findViewById(R.id.my_choice_layout)
        myChoiceEmoji = findViewById(R.id.my_choice_emoji)
        myChoiceText = findViewById(R.id.my_choice_text)
        gameButtonsArea = findViewById(R.id.game_buttons_area)
        resultArea = findViewById(R.id.result_area)
        resultText = findViewById(R.id.result_text)
        resultMyMoveEmoji = findViewById(R.id.result_my_move_emoji)
        resultMyMove = findViewById(R.id.result_my_move)
        resultOpponentMoveEmoji = findViewById(R.id.result_opponent_move_emoji)
        resultOpponentMove = findViewById(R.id.result_opponent_move)
        chooseLabel = findViewById(R.id.choose_label)
        buttonRow = findViewById(R.id.button_row)
        btnRock = findViewById(R.id.btn_rock)
        btnScissors = findViewById(R.id.btn_scissors)
        btnPaper = findViewById(R.id.btn_paper)
        btnNewRound = findViewById(R.id.btn_new_round)
        btnConnect = findViewById(R.id.btn_connect)

        findViewById<TextView>(R.id.version_text).text = "v${BuildConfig.VERSION_NAME}"

        btnRock.setOnClickListener { makeChoice("r") }
        btnScissors.setOnClickListener { makeChoice("s") }
        btnPaper.setOnClickListener { makeChoice("p") }
        btnNewRound.setOnClickListener { newRound() }
        btnConnect.setOnClickListener { toggleConnection() }

        renderConnectionState(连接状态.未启动)
    }

    private fun setupCommunicator() {
        val config = 蓝牙通信配置(
            服务UUID = "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
            写入UUID = "a1b2c3d4-e5f6-7890-abcd-ef1234567891",
            厂商编号 = 0x5678,
            应用标记 = "RPS",
            启用中继转发 = false,
        )

        val codec = object : 消息编解码器<JSONObject> {
            override fun 编码(消息: JSONObject): ByteArray =
                消息.toString().toByteArray(Charsets.UTF_8)

            override fun 解码(数据: ByteArray): Result<JSONObject> =
                runCatching { JSONObject(String(数据, Charsets.UTF_8)) }
        }

        通信器 = 蓝牙通信器(
            context = applicationContext,
            配置 = config,
            编解码器 = codec,
        )

        scope.launch {
            通信器.连接状态流.collect { state ->
                renderConnectionState(state)
            }
        }

        scope.launch {
            通信器.收到消息流.collect { msg ->
                handleMessage(msg)
            }
        }

        scope.launch {
            通信器.调试事件流.collect { event ->
                handleBleEvent(event)
            }
        }

        scope.launch {
            通信器.邻机状态流.collect { peers ->
                handlePeerStates(peers)
            }
        }
    }

    private fun renderConnectionState(state: 连接状态) {
        if (localDisconnectInProgress && state !is 连接状态.未启动 && state !is 连接状态.出错) {
            renderLocalDisconnectingState()
            return
        }

        when (state) {
            连接状态.未启动 -> {
                localDisconnectInProgress = false
                peerSessionActive = false
                waitingForPeerReconnect = false
                onlineNoticeSent = false
                btnConnect.text = "开始连接"
                btnConnect.isEnabled = !connectionOperationInProgress
                updateConnectionUI("未连接", R.drawable.status_dot_gray)
                hintText.text = "点击右上角「开始连接」"
                resetRoundData()
                hideGameUi()
            }
            连接状态.启动中,
            连接状态.扫描广播中 -> {
                peerSessionActive = false
                onlineNoticeSent = false
                btnConnect.text = "连接中"
                btnConnect.isEnabled = false
                updateConnectionUI("寻找对手...", R.drawable.status_dot_blue)
                hintText.text = "正在寻找对手..."
                hideGameUi()
            }
            is 连接状态.已连接 -> {
                btnConnect.text = "断开"
                btnConnect.isEnabled = !connectionOperationInProgress
                if (waitingForPeerReconnect) {
                    peerSessionActive = false
                    sendOnlineNoticeOnce()
                    updateConnectionUI("寻找对手...", R.drawable.status_dot_blue)
                    hintText.text = "对手已断开，正在寻找对手..."
                    hideGameUi()
                } else {
                    sendOnlineNoticeOnce()
                    updateConnectionUI("已连接 (${state.连接通道数量} 通道)", R.drawable.status_dot_green)
                    peerSessionActive = true
                    renderRoundUi()
                }
            }
            is 连接状态.出错 -> {
                localDisconnectInProgress = false
                peerSessionActive = false
                waitingForPeerReconnect = false
                onlineNoticeSent = false
                btnConnect.text = "开始连接"
                btnConnect.isEnabled = !connectionOperationInProgress
                updateConnectionUI("错误: ${state.原因}", R.drawable.status_dot_gray)
                hintText.text = "启动失败：${state.原因}"
                hideGameUi()
            }
        }
    }

    private fun renderRoundUi() {
        gameButtonsArea.visibility = if (roundOver) View.GONE else View.VISIBLE
        resultArea.visibility = if (roundOver) View.VISIBLE else View.GONE
        btnNewRound.visibility = if (roundOver) View.VISIBLE else View.GONE

        if (choiceSendInProgress) {
            gameButtonsArea.visibility = View.VISIBLE
            resultArea.visibility = View.GONE
            btnNewRound.visibility = View.GONE
            chooseLabel.visibility = View.GONE
            buttonRow.visibility = View.GONE
            myChoiceLayout.visibility = View.GONE
            opponentStatusLayout.visibility = if (opponentChoice == null) View.GONE else View.VISIBLE
            hintText.text = "正在确认连接，请稍等"
            return
        }

        if (roundOver) {
            hintText.text = if (newRoundSendInProgress) "正在确认连接，请稍等" else "点击右上角「再来一局」继续"
            btnNewRound.isEnabled = !newRoundSendInProgress
            chooseLabel.visibility = View.GONE
            buttonRow.visibility = View.GONE
            opponentStatusLayout.visibility = View.GONE
            return
        }

        gameButtonsArea.visibility = View.VISIBLE
        chooseLabel.visibility = if (myChoice == null) View.VISIBLE else View.GONE
        buttonRow.visibility = if (myChoice == null) View.VISIBLE else View.GONE
        myChoiceLayout.visibility = if (myChoice == null) View.GONE else View.VISIBLE
        opponentStatusLayout.visibility = if (opponentChoice == null) View.GONE else View.VISIBLE
        hintText.text = if (myChoice == null) "已连接！请出拳" else "已选择，等待对手..."
    }

    private fun hideGameUi() {
        gameButtonsArea.visibility = View.GONE
        resultArea.visibility = View.GONE
        btnNewRound.visibility = View.GONE
        opponentStatusLayout.visibility = View.GONE
        myChoiceLayout.visibility = View.GONE
        chooseLabel.visibility = View.GONE
        buttonRow.visibility = View.GONE
    }

    private fun updateConnectionUI(text: String, dotResId: Int) {
        statusText.text = text
        statusDot.setBackgroundResource(dotResId)
    }

    private fun makeChoice(move: String) {
        if (myChoice != null || roundOver || choiceSendInProgress) return
        val state = 通信器.连接状态流.value
        if (waitingForPeerReconnect || state !is 连接状态.已连接 || state.连接通道数量 <= 0) {
            toast("连接中，请稍等")
            return
        }

        val ackToken = nextMoveAckToken()
        choiceSendInProgress = true
        renderRoundUi()

        scope.launch {
            val result = 通信器.发送(JSONObject().put("m", move + ackToken))
            if (result is 发送结果.失败) {
                choiceSendInProgress = false
                enterPeerSearchingState()
                toast("对手已断开，正在寻找对手")
                return@launch
            }

            if (waitingForPeerReconnect) {
                choiceSendInProgress = false
                renderConnectionState(通信器.连接状态流.value)
                return@launch
            }

            myChoice = move
            myChoiceEmoji.text = moveEmoji(move)
            myChoiceText.text = "你选了：${moveName(move)}"
            choiceSendInProgress = false
            renderRoundUi()
            checkResult()
        }
    }

    private fun newRound() {
        if (!roundOver || newRoundSendInProgress) return
        newRoundSendInProgress = true
        renderRoundUi()
        scope.launch {
            val sent = sendShortMessageRepeated(
                message = JSONObject().put("t", "n"),
                repeats = 3,
                gapMillis = 80L,
                timeoutMillis = NOTICE_SEND_TIMEOUT_MS,
            )
            if (!sent) {
                newRoundSendInProgress = false
                enterPeerSearchingState()
                toast("对手已断开，正在寻找对手")
                return@launch
            }

            newRoundSendInProgress = false

            if (!waitingForPeerReconnect) {
                resetRound()
            } else {
                renderConnectionState(通信器.连接状态流.value)
            }
        }
    }

    private fun resetRound() {
        resetRoundData()
        renderRoundUi()
    }

    private fun resetRoundData() {
        myChoice = null
        opponentChoice = null
        roundOver = false
        choiceSendInProgress = false
        newRoundSendInProgress = false
    }

    private fun toggleConnection() {
        scope.launch {
            if (connectionOperationInProgress) return@launch
            connectionOperationInProgress = true
            btnConnect.isEnabled = false
            val state = 通信器.连接状态流.value
            try {
                if (state is 连接状态.已连接 || state is 连接状态.扫描广播中 || state is 连接状态.启动中) {
                    localDisconnectInProgress = true
                    peerSessionActive = false
                    waitingForPeerReconnect = false
                    onlineNoticeSent = false
                    resetRoundData()
                    hideGameUi()
                    btnConnect.text = "断开中"
                    updateConnectionUI("未连接", R.drawable.status_dot_gray)
                    hintText.text = "已断开，点击「开始连接」重新连接"
                    sendPeerStopNotice()
                    delay(200L)
                    通信器.停止()
                    peerSessionActive = false
                    waitingForPeerReconnect = false
                    onlineNoticeSent = false
                    resetRoundData()
                    hideGameUi()
                    updateConnectionUI("未连接", R.drawable.status_dot_gray)
                    hintText.text = "已断开，点击「开始连接」重新连接"
                    delay(500L)
                } else {
                    localDisconnectInProgress = false
                    peerSessionActive = false
                    waitingForPeerReconnect = false
                    onlineNoticeSent = false
                    resetRoundData()
                    hideGameUi()
                    btnConnect.text = "连接中"
                    updateConnectionUI("寻找对手...", R.drawable.status_dot_blue)
                    hintText.text = "正在寻找对手..."
                    val result = 通信器.启动()
                    if (result is 启动结果.失败) {
                        hintText.text = "启动失败: ${result.原因}"
                        toast("启动失败: ${result.原因}")
                    }
                    delay(1_500L)
                }
            } finally {
                connectionOperationInProgress = false
                renderConnectionState(通信器.连接状态流.value)
            }
        }
    }

    private fun renderLocalDisconnectingState() {
        peerSessionActive = false
        waitingForPeerReconnect = false
        onlineNoticeSent = false
        resetRoundData()
        hideGameUi()
        btnConnect.text = "断开中"
        btnConnect.isEnabled = false
        updateConnectionUI("未连接", R.drawable.status_dot_gray)
        hintText.text = "已断开，点击「开始连接」重新连接"
    }

    private suspend fun sendPeerStopNotice() {
        sendShortMessageRepeated(
            message = JSONObject().put("t", "d"),
            repeats = 3,
            gapMillis = 80L,
            timeoutMillis = DISCONNECT_NOTICE_TIMEOUT_MS,
        )
    }

    private fun sendOnlineNoticeOnce() {
        if (onlineNoticeSent) return
        onlineNoticeSent = true
        scope.launch {
            sendShortMessageRepeated(
                message = JSONObject().put("t", "o"),
                repeats = 3,
                gapMillis = 120L,
                timeoutMillis = NOTICE_SEND_TIMEOUT_MS,
            )
        }
    }

    private fun handleMessage(msg: JSONObject) {
        when {
            msg.has("m") -> {
                if (waitingForPeerReconnect) return
                val payload = msg.getString("m")
                val move = payload.take(1)
                if (move !in listOf("r", "s", "p")) return
                val ackToken = payload.drop(1).take(1)
                if (ackToken.isNotBlank()) {
                    scope.launch {
                        sendShortMessageRepeated(
                            message = JSONObject().put("a", ackToken),
                            repeats = 3,
                            gapMillis = 80L,
                            timeoutMillis = NOTICE_SEND_TIMEOUT_MS,
                        )
                    }
                }
                waitingForPeerReconnect = false
                opponentChoice = move
                opponentStatus.text = "对手已选择"
                renderRoundUi()
                checkResult()
            }
            msg.optString("t") == "n" -> {
                if (waitingForPeerReconnect) return
                scope.launch {
                    sendShortMessageRepeated(
                        message = JSONObject().put("a", "n"),
                        repeats = 3,
                        gapMillis = 80L,
                        timeoutMillis = NOTICE_SEND_TIMEOUT_MS,
                    )
                }
                if (roundOver) resetRound()
            }
            msg.optString("t") == "d" || msg.optString("t") == "peer_stop" -> {
                enterPeerSearchingState()
            }
            msg.optString("t") == "o" || msg.optString("t") == "peer_online" -> {
                scope.launch {
                    sendShortMessageRepeated(
                        message = JSONObject().put("a", "o"),
                        repeats = 3,
                        gapMillis = 80L,
                        timeoutMillis = NOTICE_SEND_TIMEOUT_MS,
                    )
                }
                restorePeerSessionFromOnlineNotice()
            }
            msg.optString("a") == "o" -> {
                restorePeerSessionFromOnlineNotice()
            }
        }
    }

    private fun handleBleEvent(event: String) {
        if (connectionOperationInProgress) return
        if (event.contains("已断开")) {
            scope.launch {
                delay(250L)
                if (!connectionOperationInProgress && (peerSessionActive || isRoundUiVisible()) && !hasWritableConnection()) {
                    enterPeerSearchingState()
                }
            }
            return
        }
        if (waitingForPeerReconnect && (
                event.contains("服务端侧邻机已连接")
                    || event.contains("已连接邻机")
                    || event.contains("邻机已订阅通知")
                    || event.contains("通知订阅写入成功")
                )
        ) {
            sendOnlineNoticeOnce()
        }
    }

    private fun handlePeerStates(peers: List<邻机状态>) {
        val hasWritablePeer = peers.any { it.可写入 }
        if (!connectionOperationInProgress && waitingForPeerReconnect && hasWritablePeer) {
            sendOnlineNoticeOnce()
        }

        if (!connectionOperationInProgress && peerSessionActive) {
            val hadWritablePeer = lastPeerWritable.values.any { it }
            if (hadWritablePeer && !hasWritablePeer) {
                enterPeerSearchingState()
            }
        }

        lastPeerConnected.clear()
        lastPeerWritable.clear()
        peers.forEach { peer ->
            lastPeerConnected[peer.设备编号] = peer.已连接
            lastPeerWritable[peer.设备编号] = peer.可写入
        }
    }

    private fun enterPeerSearchingState() {
        peerSessionActive = false
        waitingForPeerReconnect = true
        onlineNoticeSent = false
        peerLostAtMillis = System.currentTimeMillis()
        resetRoundData()
        updateConnectionUI("寻找对手...", R.drawable.status_dot_blue)
        hintText.text = "对手已断开，正在寻找对手..."
        hideGameUi()
    }

    private fun restorePeerSessionFromOnlineNotice() {
        if (waitingForPeerReconnect) {
            val elapsed = System.currentTimeMillis() - peerLostAtMillis
            if (elapsed < ONLINE_NOTICE_ACCEPT_DELAY_MS) return
            waitingForPeerReconnect = false
            peerSessionActive = true
            onlineNoticeSent = true
            resetRoundData()
            renderConnectionState(通信器.连接状态流.value)
            return
        }

        if (myChoice != null || opponentChoice != null || roundOver || choiceSendInProgress || newRoundSendInProgress) {
            return
        }
        resetRoundData()
        renderConnectionState(通信器.连接状态流.value)
    }

    private fun isRoundUiVisible(): Boolean =
        gameButtonsArea.visibility == View.VISIBLE
            || resultArea.visibility == View.VISIBLE
            || btnNewRound.visibility == View.VISIBLE

    private fun hasWritableConnection(): Boolean {
        val state = 通信器.连接状态流.value
        return state is 连接状态.已连接 && state.连接通道数量 > 0
    }

    private fun nextMoveAckToken(): String {
        val token = (moveSequence % 10).toString()
        moveSequence += 1
        return token
    }

    private suspend fun sendShortMessageRepeated(
        message: JSONObject,
        repeats: Int,
        gapMillis: Long,
        timeoutMillis: Long,
    ): Boolean {
        var sent = false
        repeat(repeats) { index ->
            val result = withTimeoutOrNull(timeoutMillis) {
                通信器.发送(message)
            }
            if (result == 发送结果.已写入) {
                sent = true
            }
            if (index < repeats - 1) delay(gapMillis)
        }
        return sent
    }

    private fun checkResult() {
        val mine = myChoice ?: return
        val opp = opponentChoice ?: return

        val outcome = judge(mine, opp)
        resultText.text = when {
            outcome > 0 -> "🎉 你赢了！"
            outcome < 0 -> "😞 你输了！"
            else -> "🤝 平局！"
        }
        resultMyMoveEmoji.text = moveEmoji(mine)
        resultMyMove.text = moveName(mine)
        resultOpponentMoveEmoji.text = moveEmoji(opp)
        resultOpponentMove.text = moveName(opp)
        roundOver = true
        renderRoundUi()
    }

    private fun moveEmoji(move: String): String = when (move) {
        "r" -> "✊"
        "s" -> "✌️"
        "p" -> "🖐"
        else -> "❓"
    }

    private fun moveName(move: String): String = when (move) {
        "r" -> "石头"
        "s" -> "剪刀"
        "p" -> "布"
        else -> "未知"
    }

    private fun judge(m1: String, m2: String): Int {
        if (m1 == m2) return 0
        return when (m1) {
            "r" -> if (m2 == "s") 1 else -1
            "s" -> if (m2 == "p") 1 else -1
            "p" -> if (m2 == "r") 1 else -1
            else -> 0
        }
    }

    private companion object {
        const val ONLINE_NOTICE_ACCEPT_DELAY_MS = 500L
        const val NOTICE_SEND_TIMEOUT_MS = 500L
        const val DISCONNECT_NOTICE_TIMEOUT_MS = 180L
    }

    private fun requestPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED
            ) perms.add(Manifest.permission.BLUETOOTH_SCAN)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_ADVERTISE)
                != PackageManager.PERMISSION_GRANTED
            ) perms.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) perms.add(Manifest.permission.ACCESS_FINE_LOCATION)

        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms.toTypedArray())
        } else {
            checkBluetoothAndLocation()
        }
    }

    private fun checkBluetoothAndLocation() {
        if (!isBluetoothEnabled()) {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else if (!isLocationEnabled()) {
            toast("请打开系统位置信息，否则可能无法发现附近设备")
        }
    }

    private fun isBluetoothEnabled(): Boolean =
        BluetoothAdapter.getDefaultAdapter()?.isEnabled == true

    private fun isLocationEnabled(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        scope.launch {
            通信器.停止()
            通信器.释放()
        }
        scope.cancel()
        super.onDestroy()
    }
}
