package com.ryu.lightsout

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ryu.lightsout.ui.AppTheme
import com.ryu.lightsout.ui.Brand
import kotlinx.coroutines.delay
import java.util.Calendar

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF1C2552), Color(0xFF0B1022), Color(0xFF060812))
                            )
                        )
                ) {
                    LightsOutScreen()
                }
            }
        }
    }
}

// ---------- Persistence (SharedPreferences mirroring localStorage "lightsout_v1") ----------
private const val PREF = "lightsout_v1"

private class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun bestFor(n: Int): Int = sp.getInt("best_$n", 0)
    fun setBestFor(n: Int, v: Int) = sp.edit().putInt("best_$n", v).apply()

    fun levelFor(n: Int): Int = sp.getInt("lv_$n", 1).coerceAtLeast(1)
    fun setLevelFor(n: Int, v: Int) = sp.edit().putInt("lv_$n", v).apply()

    fun dailyDate(): String = sp.getString("daily_date", "") ?: ""
    fun dailyStreak(): Int = sp.getInt("daily_streak", 0)
    fun dailyDone(): Boolean = sp.getBoolean("daily_done", false)
    fun dailyBestClicks(): Int = sp.getInt("daily_best", 0)
    fun saveDaily(date: String, streak: Int, done: Boolean, best: Int) {
        sp.edit()
            .putString("daily_date", date)
            .putInt("daily_streak", streak)
            .putBoolean("daily_done", done)
            .putInt("daily_best", best)
            .apply()
    }
}

// ---------- Date helpers (mirror todayStr / isYesterday) ----------
private fun pad(n: Int): String = if (n < 10) "0$n" else "$n"

private fun todayStr(): String {
    val d = Calendar.getInstance()
    return "${d.get(Calendar.YEAR)}-${pad(d.get(Calendar.MONTH) + 1)}-${pad(d.get(Calendar.DAY_OF_MONTH))}"
}

private fun yesterdayStr(): String {
    val d = Calendar.getInstance()
    d.add(Calendar.DAY_OF_MONTH, -1)
    return "${d.get(Calendar.YEAR)}-${pad(d.get(Calendar.MONTH) + 1)}-${pad(d.get(Calendar.DAY_OF_MONTH))}"
}

private fun isYesterday(s: String): Boolean = s.isNotEmpty() && s == yesterdayStr()

@Composable
fun LightsOutScreen() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }

    var n by remember { mutableStateOf(5) }
    var mode by remember { mutableStateOf(Mode.FREE) }
    var level by remember { mutableStateOf(store.levelFor(5)) }
    var clicks by remember { mutableStateOf(0) }
    var hintsUsed by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    // The board is held in a Board instance; we mirror its grid into a snapshot list for recomposition.
    val board = remember { Board(n) }
    val cells = remember { mutableStateListOf<Boolean>() }
    val moveHist = remember { mutableStateListOf<Int>() }
    var hintCell by remember { mutableStateOf(-1) }
    var justCell by remember { mutableStateOf(-1) }
    var showWin by remember { mutableStateOf(false) }
    var winTitle by remember { mutableStateOf("") }
    var winText by remember { mutableStateOf("") }
    var winBtnLabel by remember { mutableStateOf("다음 레벨 ▶") }
    var remainingCount by remember { mutableStateOf(0) }

    fun syncCells() {
        cells.clear()
        for (b in board.grid) cells.add(b)
        remainingCount = board.remaining()
    }

    fun bestLabel(): String {
        return if (mode == Mode.DAILY) {
            if (store.dailyBestClicks() > 0) "${store.dailyBestClicks()}클릭" else "—"
        } else {
            if (store.bestFor(n) > 0) "${store.bestFor(n)}클릭" else "—"
        }
    }

    fun newPuzzle() {
        if (mode == Mode.DAILY) {
            n = 5
            board.n = 5
            val seed = hashStr("lightsout|" + todayStr())
            board.genWith(mulberry32(seed), 14)
        } else {
            board.n = n
            val shuffles = minOf(n * n, 3 + level * 2)
            board.genWith(systemRng(), shuffles)
        }
        clicks = 0
        busy = false
        moveHist.clear()
        hintsUsed = 0
        hintCell = -1
        justCell = -1
        syncCells()
    }

    fun doWin() {
        busy = true
        var rec = ""
        var title = "모든 불을 껐다!"
        var streakNote = ""
        if (mode == Mode.DAILY) {
            title = "오늘의 도전 클리어!"
            // handleDailyWin
            val t = todayStr()
            if (!(store.dailyDate() == t && store.dailyDone())) {
                var streak = store.dailyStreak()
                streak = if (store.dailyDate() == yesterdayStr()) {
                    (if (streak <= 0) 0 else streak) + 1
                } else if (store.dailyDate() != t) {
                    1
                } else streak
                var best = store.dailyBestClicks()
                if (hintsUsed == 0 && (best == 0 || clicks < best)) {
                    best = clicks
                    rec = "\n🏆 오늘 최소 클릭 신기록!"
                }
                store.saveDaily(t, streak, true, best)
                streakNote = "\n🔥 연속 ${streak}일"
            } else {
                streakNote = "\n🔥 연속 ${store.dailyStreak()}일"
            }
            winBtnLabel = "확인"
        } else {
            if (hintsUsed == 0 && (store.bestFor(n) == 0 || clicks < store.bestFor(n))) {
                store.setBestFor(n, clicks)
                rec = "\n🏆 최소 클릭 신기록!"
            }
            level += 1
            store.setLevelFor(n, level)
            winBtnLabel = "다음 레벨 ▶"
        }
        val hnote = if (hintsUsed > 0) "\n(힌트 ${hintsUsed}회 — 기록 미집계)" else ""
        val levelNote = if (mode == Mode.FREE) " · 레벨 ${level - 1} 클리어" else ""
        winTitle = title
        winText = "클릭 ${clicks}번$levelNote$rec$streakNote$hnote"
        showWin = true
    }

    fun pressCell(i: Int) {
        if (busy) return
        moveHist.add(i)
        board.flip(i / board.n, i % board.n)
        clicks += 1
        hintCell = -1
        justCell = i
        syncCells()
        if (board.allOff()) {
            doWin()
        }
    }

    fun doUndo() {
        if (busy || moveHist.isEmpty()) return
        val last = moveHist.removeAt(moveHist.size - 1)
        board.flip(last / board.n, last % board.n)
        clicks = (clicks - 1).coerceAtLeast(0)
        hintCell = -1
        syncCells()
    }

    fun doHint() {
        if (busy) return
        hintCell = -1
        if (board.allOff()) return
        val presses = board.solvePresses()
        if (presses.isEmpty()) return
        hintsUsed += 1
        hintCell = presses[0]
    }

    // Initial puzzle + clear the "just" highlight after a moment.
    LaunchedEffect(Unit) {
        level = store.levelFor(5)
        newPuzzle()
    }
    LaunchedEffect(justCell, clicks) {
        if (justCell >= 0) {
            delay(280)
            justCell = -1
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 20.dp)
            .widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text("💡 Lights Out", color = Brand.Accent, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            Text("Aurora Labs", color = Color(0xFF5D668F), fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))

        // Mode tabs
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModeButton("🎲 자유 모드", mode == Mode.FREE, Modifier.weight(1f)) {
                if (mode != Mode.FREE) {
                    mode = Mode.FREE
                    level = store.levelFor(n)
                    newPuzzle()
                }
            }
            ModeButton("📅 오늘의 도전", mode == Mode.DAILY, Modifier.weight(1f)) {
                if (mode != Mode.DAILY) {
                    mode = Mode.DAILY
                    newPuzzle()
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Size segments (dim/disabled in daily)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (mode == Mode.DAILY) 0.4f else 1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SegButton("3×3 쉬움", n == 3, Modifier.weight(1f)) {
                if (mode != Mode.DAILY) {
                    n = 3; board.n = 3; level = store.levelFor(3); newPuzzle()
                }
            }
            SegButton("5×5 보통", n == 5, Modifier.weight(1f)) {
                if (mode != Mode.DAILY) {
                    n = 5; board.n = 5; level = store.levelFor(5); newPuzzle()
                }
            }
            SegButton("7×7 어려움", n == 7, Modifier.weight(1f)) {
                if (mode != Mode.DAILY) {
                    n = 7; board.n = 7; level = store.levelFor(7); newPuzzle()
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Daily info line
        if (mode == Mode.DAILY) {
            val t = todayStr()
            val doneTxt = if (store.dailyDate() == t && store.dailyDone()) " · ✅ 오늘 완료" else ""
            val shownStreak = if (store.dailyDate() == t || isYesterday(store.dailyDate())) store.dailyStreak() else 0
            Text(
                "📅 $t · 🔥 연속 ${shownStreak}일$doneTxt",
                color = Brand.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
        }

        // Stats row
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("레벨", "$level")
            Stat("클릭", "$clicks")
            Stat("남은", "$remainingCount")
            Stat("최소", bestLabel())
        }
        Spacer(Modifier.height(10.dp))

        // Board
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            BoardGrid(
                n = board.n,
                cells = cells,
                hintCell = hintCell,
                justCell = justCell,
                enabled = !busy
            ) { i -> pressCell(i) }
        }
        Spacer(Modifier.height(12.dp))

        // Action bar
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BarButton("↶ 되돌리기", Modifier.weight(1f), ghost = true, enabled = moveHist.isNotEmpty() && !busy) { doUndo() }
            BarButton("💡 힌트", Modifier.weight(1f), ghost = true, enabled = !busy) { doHint() }
            BarButton("⟳ 새 퍼즐", Modifier.weight(1f), ghost = false, enabled = true) { newPuzzle() }
        }
        Spacer(Modifier.height(12.dp))

        Text(
            "칸을 누르면 그 칸과 상하좌우가 같이 반전돼요 · 모든 불을 끄면 클리어!\n💡 힌트는 최적 해법의 다음 한 수 · 기록은 기기에만 저장",
            color = Color(0xFF5D668F),
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp
        )
    }

    // Win overlay
    AnimatedVisibility(visible = showWin, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xD9050712)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF1B2348), Color(0xFF101630))))
                    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(18.dp))
                    .padding(horizontal = 30.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🌙", fontSize = 42.sp)
                Spacer(Modifier.height(6.dp))
                Text(winTitle, color = Brand.Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(
                    winText,
                    color = Color(0xFF8B94BD),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
                Spacer(Modifier.height(16.dp))
                BarButton(winBtnLabel, Modifier, ghost = false, enabled = true) {
                    showWin = false
                    if (mode == Mode.DAILY) {
                        // daily is once a day — keep board, just unbusy
                        busy = false
                    } else {
                        newPuzzle()
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ", color = Color(0xFF8B94BD), fontSize = 12.sp)
        Text(value, color = Color(0xFFE8ECFF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ModeButton(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (on) Color(0xFF3FAE74) else Color(0x0DFFFFFF))
            .border(1.dp, if (on) Color.Transparent else Color(0x21FFFFFF), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (on) Color(0xFF06210F) else Color(0xFFCDD4F2),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun SegButton(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (on) Brand.Accent else Color(0x0DFFFFFF))
            .border(1.dp, if (on) Color.Transparent else Color(0x21FFFFFF), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (on) Color(0xFF231A08) else Color(0xFFCDD4F2),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun BarButton(
    label: String,
    modifier: Modifier,
    ghost: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val bg = if (ghost) Color(0x12FFFFFF) else Color(0xFF3FAE74)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .let { if (ghost) it.border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(12.dp)) else it }
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 11.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (ghost) Color(0xFFCDD4F2) else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun BoardGrid(
    n: Int,
    cells: List<Boolean>,
    hintCell: Int,
    justCell: Int,
    enabled: Boolean,
    onPress: (Int) -> Unit
) {
    // Guard: cells may briefly lag behind n during recomposition.
    val total = n * n
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (r in 0 until n) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (c in 0 until n) {
                    val i = r * n + c
                    val on = if (i < cells.size) cells[i] else false
                    LightCell(
                        on = on,
                        hint = i == hintCell,
                        just = i == justCell,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        enabled = enabled
                    ) { if (i < total) onPress(i) }
                }
            }
        }
    }
}

@Composable
private fun LightCell(
    on: Boolean,
    hint: Boolean,
    just: Boolean,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(targetValue = if (just) 1.06f else 1f, label = "cellScale")
    val bg: Brush = if (on) {
        Brush.radialGradient(listOf(Color(0xFFFFF7D6), Color(0xFFFFD166), Color(0xFFFF9E5E)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF171D3B), Color(0xFF10152C)))
    }
    val borderColor = when {
        hint -> Color(0xFF7BE3A8)
        on -> Color(0xFFFFE39A)
        else -> Color(0x1AFFFFFF)
    }
    Box(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(if (hint) 3.dp else 2.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled) { onClick() }
    )
}
