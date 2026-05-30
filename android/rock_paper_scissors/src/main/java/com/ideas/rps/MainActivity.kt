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
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.ideas.rps.BuildConfig
import com.uoniiee.blechineseapi.*
import kotlinx.coroutines.*
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    // ---- 游戏状态 ----
    private var myChoice: String? = null
    private var opponentChoice: String? = null
    private var roundOver = false

    // ---- BLE 通信器 ----
    private lateinit var 通信器: 蓝牙通信器<JSONObject>
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ---- UI 组件 ----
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

    // ---- 权限请求 ----
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            // 权限就绪后检查蓝牙和位置开关
            if (!isBluetoothEnabled()) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } else if (!isLocationEnabled()) {
                toast("请打开系统位置信息（GPS），否则可能无法发现附近设备")
            }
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

        // 显示版本号
        val versionText = findViewById<TextView>(R.id.version_text)
        versionText.text = "v${BuildConfig.VERSION_NAME}"

        btnRock.setOnClickListener { makeChoice("r") }
        btnScissors.setOnClickListener { makeChoice("s") }
        btnPaper.setOnClickListener { makeChoice("p") }
        btnNewRound.setOnClickListener { newRound() }
        btnConnect.setOnClickListener { toggleConnection() }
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

        // 监听连接状态
        scope.launch {
            通信器.连接状态流.collect { state ->
                when (state) {
                    is 连接状态.未启动 -> updateConnectionUI("未连接", R.drawable.status_dot_gray)
                    is 连接状态.启动中 -> updateConnectionUI("启动中...", R.drawable.status_dot_blue)
                    is 连接状态.扫描广播中 -> updateConnectionUI("寻找对手...", R.drawable.status_dot_blue)
                    is 连接状态.已连接 -> {
                        if (state.连接通道数量 > 0) {
                            updateConnectionUI("已连接 (${state.连接通道数量} 通道)", R.drawable.status_dot_green)
                            onConnected()
                        }
                    }
                    is 连接状态.出错 -> updateConnectionUI("错误: ${state.原因}", R.drawable.status_dot_gray)
                }
            }
        }

        // 监听收到的消息
        scope.launch {
            通信器.收到消息流.collect { msg ->
                handleMessage(msg)
            }
        }
    }

    private fun updateConnectionUI(text: String, dotResId: Int) {
        statusText.text = text
        statusDot.setBackgroundResource(dotResId)
    }

    private fun onConnected() {
        btnConnect.text = "断开"
        hintText.text = "已连接！请出拳"
        chooseLabel.visibility = View.VISIBLE
        buttonRow.visibility = View.VISIBLE
    }

    // ---- 游戏操作 ----

    private fun makeChoice(move: String) {
        if (myChoice != null || roundOver) return
        // 未连接时不允许出拳
        val state = 通信器.连接状态流.value
        if (state !is 连接状态.已连接) {
            toast("尚未连接到对手")
            return
        }

        myChoice = move
        myChoiceEmoji.text = moveEmoji(move)
        myChoiceText.text = "你选了：${moveName(move)}"
        myChoiceLayout.visibility = View.VISIBLE
        chooseLabel.visibility = View.GONE
        buttonRow.visibility = View.GONE
        hintText.text = "已选择，等待对手..."

        scope.launch {
            val msg = JSONObject().apply { put("m", move) }
            通信器.发送(msg)
        }

        checkResult()
    }

    private fun newRound() {
        if (!roundOver) return

        scope.launch {
            val msg = JSONObject().apply { put("t", "n") }
            通信器.发送(msg)
        }
        resetRound()
    }

    private fun resetRound() {
        myChoice = null
        opponentChoice = null
        roundOver = false
        myChoiceLayout.visibility = View.GONE
        opponentStatusLayout.visibility = View.GONE
        resultArea.visibility = View.GONE
        gameButtonsArea.visibility = View.VISIBLE
        btnNewRound.visibility = View.GONE
        chooseLabel.visibility = View.VISIBLE
        buttonRow.visibility = View.VISIBLE
        hintText.text = "请出拳"
    }

    private fun toggleConnection() {
        scope.launch {
            if (通信器.连接状态流.value is 连接状态.已连接
                || 通信器.连接状态流.value is 连接状态.扫描广播中
            ) {
                通信器.停止()
                btnConnect.text = "开始连接"
                hintText.text = "已断开，点击「开始连接」重新连接"
                chooseLabel.visibility = View.GONE
                buttonRow.visibility = View.GONE
                btnNewRound.visibility = View.GONE
                resultArea.visibility = View.GONE
                gameButtonsArea.visibility = View.GONE
                myChoiceLayout.visibility = View.GONE
                opponentStatusLayout.visibility = View.GONE
                myChoice = null
                opponentChoice = null
                roundOver = false
                updateConnectionUI("未连接", R.drawable.status_dot_gray)
            } else {
                hintText.text = "正在启动..."
                val result = 通信器.启动()
                if (result is 启动结果.失败) {
                    hintText.text = "启动失败: ${result.原因}"
                    toast("启动失败: ${result.原因}")
                }
            }
        }
    }

    // ---- 消息处理 ----

    private fun handleMessage(msg: JSONObject) {
        when {
            msg.has("m") -> {
                // 对手出拳
                opponentChoice = msg.getString("m")
                opponentStatusLayout.visibility = View.VISIBLE
                opponentStatus.text = "对手已选择"
                checkResult()
            }
            msg.has("t") && msg.getString("t") == "n" -> {
                // 对手请求新回合
                if (roundOver) {
                    resetRound()
                }
            }
        }
    }

    private fun checkResult() {
        val mine = myChoice ?: return
        val opp = opponentChoice ?: return

        // 双方都已出拳，揭晓结果
        val outcome = judge(mine, opp)
        val resultStr = when {
            outcome > 0 -> "🎉 你赢了！"
            outcome < 0 -> "😞 你输了！"
            else -> "🤝 平局！"
        }

        resultText.text = resultStr
        resultMyMoveEmoji.text = moveEmoji(mine)
        resultMyMove.text = moveName(mine)
        resultOpponentMoveEmoji.text = moveEmoji(opp)
        resultOpponentMove.text = moveName(opp)
        // 切换底部区域：按钮区隐藏，结果区显示
        gameButtonsArea.visibility = View.GONE
        resultArea.visibility = View.VISIBLE
        opponentStatusLayout.visibility = View.GONE
        btnNewRound.visibility = View.VISIBLE
        hintText.text = "点击右上角「再来一局」继续"
        roundOver = true
    }

    // ---- 辅助 ----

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

    private fun requestPermissions() {
        // 与 v0.6.1 对齐：全版本始终请求 ACCESS_FINE_LOCATION，
        // 避免国产机型因缺少位置权限导致 BLE 扫描失败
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
        // 全版本始终请求位置权限（国产 ROM 兼容的关键）
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) perms.add(Manifest.permission.ACCESS_FINE_LOCATION)

        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms.toTypedArray())
        } else {
            // 权限都已授予，检查蓝牙和位置开关
            if (!isBluetoothEnabled()) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } else if (!isLocationEnabled()) {
                toast("请打开系统位置信息，否则可能无法发现附近设备")
            }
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
