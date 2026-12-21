package com.orion.browser.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.orion.browser.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * ORION PULSE — A unique dual-rail gravity-flip arcade game built for Orion's homepage.
 *
 * Tap anywhere to invert gravity between the ceiling and floor energy rails,
 * weave past plasma gates & prism cores, and chain star shards for combo multipliers.
 * Zero per-frame allocations and auto-pauses when hidden or backgrounded.
 */
class OrionPulseGameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private enum class GameState { READY, RUNNING, GAME_OVER }
    private enum class HazardKind { TOP_GATE, BOTTOM_GATE, CENTER_PRISM }

    private data class Hazard(
        var x: Float = 0f,
        var y: Float = 0f,
        var width: Float = 0f,
        var height: Float = 0f,
        var kind: HazardKind = HazardKind.BOTTOM_GATE,
        var active: Boolean = false
    )

    private data class StarShard(
        var x: Float = 0f,
        var y: Float = 0f,
        var active: Boolean = false
    )

    private data class BgStar(
        var x: Float,
        var yRatio: Float,
        var radius: Float,
        var speedFactor: Float
    )

    private data class BurstRing(
        var x: Float = 0f,
        var y: Float = 0f,
        var radius: Float = 0f,
        var alpha: Float = 0f,
        var active: Boolean = false
    )

    var onHighScoreChanged: ((Int) -> Unit)? = null
    var onGameStarted: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private var primaryColor = ContextCompat.getColor(context, R.color.orion_text_primary)
    private var secondaryColor = ContextCompat.getColor(context, R.color.orion_text_secondary)
    private var tertiaryColor = ContextCompat.getColor(context, R.color.orion_text_tertiary)
    private var accentColor = ContextCompat.getColor(context, R.color.orion_accent)
    private val dangerColor = Color.parseColor("#FF453A")
    private val shardColor = Color.parseColor("#FFB800")

    // Pre-allocated paints & geometry
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val orbCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val orbGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hazardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val hazardGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12.5f)
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }
    private val comboPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15.5f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }
    private val tmpRect = RectF()
    private val diamondPath = Path()

    // Loop & state
    private var state = GameState.READY
    private var isLoopRunning = false
    private var lastFrameMs = 0L

    // Track geometry
    private var topRailY = dp(34f)
    private var bottomRailY = dp(170f)
    private val orbX = dp(56f)
    private val orbRadius = dp(9.5f)

    // Orb physics
    private var orbY = 0f
    private var orbVelY = 0f
    private var gravityDir = 1f // +1 = down (floor), -1 = up (ceiling)
    private val gravityAccel = dp(2400f)
    private val flipImpulse = dp(230f)

    // Speed & scoring
    private val baseSpeed = dp(235f)
    private val maxSpeed = dp(490f)
    private var speed = baseSpeed
    private var distanceAccum = 0f
    private var bonusScore = 0
    private var score = 0
    private var highScore = 0
    private var combo = 1
    private var spawnTimer = 0f
    private var pulsePhase = 0f

    // Fixed object pools
    private val trailCount = 12
    private val trailY = FloatArray(trailCount)
    private var trailTimer = 0f

    private val hazards = Array(6) { Hazard() }
    private val shards = Array(4) { StarShard() }
    private val burst = BurstRing()
    private val bgStars = Array(18) { i ->
        BgStar(
            x = dp((i * 29f) % 360f),
            yRatio = 0.14f + ((i * 37) % 72) / 100f,
            radius = dp(1.0f + (i % 3) * 0.55f),
            speedFactor = 0.12f + (i % 4) * 0.07f
        )
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isLoopRunning) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs).coerceIn(1L, 38L)) / 1000f
            lastFrameMs = now
            updatePhysics(dt)
            invalidate()
            if (isLoopRunning) {
                postOnAnimation(this)
            }
        }
    }

    init {
        isClickable = true
        isFocusable = true
        applyThemeColors()
    }

    fun setHighScore(saved: Int) {
        if (saved > highScore) {
            highScore = saved
            invalidate()
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        applyThemeColors()
        invalidate()
    }

    private fun applyThemeColors() {
        primaryColor = ContextCompat.getColor(context, R.color.orion_text_primary)
        secondaryColor = ContextCompat.getColor(context, R.color.orion_text_secondary)
        tertiaryColor = ContextCompat.getColor(context, R.color.orion_text_tertiary)

        railPaint.color = accentColor
        railPaint.alpha = 95
        orbCorePaint.color = primaryColor
        orbGlowPaint.color = accentColor
        orbGlowPaint.alpha = 72
        trailPaint.color = accentColor
        hazardPaint.color = dangerColor
        hazardGlowPaint.color = dangerColor
        hazardGlowPaint.alpha = 52
        shardPaint.color = shardColor
        starPaint.color = tertiaryColor
        starPaint.alpha = 85
        ringPaint.color = shardColor
        scorePaint.color = secondaryColor
        comboPaint.color = shardColor
        titlePaint.color = primaryColor
        subtitlePaint.color = secondaryColor
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        topRailY = dp(32f)
        bottomRailY = h - dp(22f)
        if (state == GameState.READY || orbY == 0f) {
            orbY = bottomRailY - orbRadius
            trailY.fill(orbY)
        } else {
            orbY = orbY.coerceIn(topRailY + orbRadius, bottomRailY - orbRadius)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            handleTap()
            performClick()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun handleTap() {
        when (state) {
            GameState.READY, GameState.GAME_OVER -> {
                startNewRun()
                flipGravity()
            }
            GameState.RUNNING -> {
                flipGravity()
            }
        }
    }

    private fun flipGravity() {
        gravityDir = -gravityDir
        orbVelY = gravityDir * flipImpulse
    }

    private fun startNewRun() {
        state = GameState.RUNNING
        speed = baseSpeed
        distanceAccum = 0f
        bonusScore = 0
        score = 0
        combo = 1
        gravityDir = 1f
        orbY = bottomRailY - orbRadius
        orbVelY = 0f
        trailY.fill(orbY)
        spawnTimer = 0.65f
        burst.active = false
        for (h in hazards) h.active = false
        for (s in shards) s.active = false
        onGameStarted?.invoke()
        startLoop()
    }

    fun pauseGame() {
        stopLoop()
    }

    fun resumeIfNeeded() {
        if (state == GameState.RUNNING && isAttachedToWindow && visibility == VISIBLE) {
            startLoop()
        }
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            stopLoop()
        } else if (state == GameState.RUNNING) {
            startLoop()
        }
    }

    private fun startLoop() {
        if (isLoopRunning) return
        isLoopRunning = true
        lastFrameMs = SystemClock.uptimeMillis()
        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
    }

    private fun stopLoop() {
        isLoopRunning = false
        removeCallbacks(frameRunnable)
    }

    private fun updatePhysics(dt: Float) {
        if (state != GameState.RUNNING) {
            stopLoop()
            return
        }

        pulsePhase += dt * 5f
        speed = min(maxSpeed, baseSpeed + score * dp(0.28f))

        // Gravity-flip orb motion
        orbVelY += gravityDir * gravityAccel * dt
        orbY += orbVelY * dt

        val minY = topRailY + orbRadius
        val maxY = bottomRailY - orbRadius
        if (orbY < minY) {
            orbY = minY
            orbVelY = 0f
        } else if (orbY > maxY) {
            orbY = maxY
            orbVelY = 0f
        }

        // Shift luminous ribbon trail
        trailTimer += dt
        if (trailTimer >= 0.016f) {
            trailTimer = 0f
            for (i in trailCount - 1 downTo 1) {
                trailY[i] = trailY[i - 1]
            }
            trailY[0] = orbY
        }

        // Score update
        distanceAccum += speed * dt
        val newScore = (distanceAccum / dp(24f)).toInt() + bonusScore
        if (newScore != score) {
            score = newScore
            if (score > highScore) {
                highScore = score
            }
        }

        val viewW = width.toFloat().coerceAtLeast(dp(300f))

        // Background stars parallax
        for (star in bgStars) {
            star.x -= speed * star.speedFactor * dt
            if (star.x < 0f) {
                star.x = viewW + Random.nextFloat() * dp(24f)
                star.yRatio = 0.16f + Random.nextFloat() * 0.68f
            }
        }

        // Burst shockwave ring
        if (burst.active) {
            burst.radius += dp(115f) * dt
            burst.alpha -= 2.6f * dt
            if (burst.alpha <= 0f) burst.active = false
        }

        // Spawn hazards & optional star shard
        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            spawnWave(viewW)
            val ratio = (speed - baseSpeed) / (maxSpeed - baseSpeed).coerceAtLeast(1f)
            val minGap = (0.95f - ratio * 0.34f).coerceAtLeast(0.56f)
            val maxGap = (1.42f - ratio * 0.42f).coerceAtLeast(0.88f)
            spawnTimer = minGap + Random.nextFloat() * (maxGap - minGap)
        }

        // Move & check shards
        for (shard in shards) {
            if (!shard.active) continue
            shard.x -= speed * dt
            if (shard.x < -dp(16f)) {
                shard.active = false
                combo = 1 // Missed shard resets combo multiplier
                continue
            }
            val dx = shard.x - orbX
            val dy = shard.y - orbY
            val catchDist = orbRadius + dp(11f)
            if (dx * dx + dy * dy <= catchDist * catchDist) {
                shard.active = false
                bonusScore += 10 * combo
                combo = (combo + 1).coerceAtMost(5)
                burst.x = shard.x
                burst.y = shard.y
                burst.radius = dp(6f)
                burst.alpha = 1f
                burst.active = true
            }
        }

        // Move & collide hazards (forgiving hitbox)
        val hitR = orbRadius * 0.72f
        for (hz in hazards) {
            if (!hz.active) continue
            hz.x -= speed * dt
            if (hz.x + hz.width < -dp(16f)) {
                hz.active = false
                continue
            }

            val hit = if (hz.kind == HazardKind.CENTER_PRISM) {
                val cx = hz.x + hz.width * 0.5f
                val cy = hz.y + hz.height * 0.5f
                abs(orbX - cx) < (hz.width * 0.36f + hitR) &&
                    abs(orbY - cy) < (hz.height * 0.36f + hitR)
            } else {
                orbX + hitR > hz.x + dp(2f) &&
                    orbX - hitR < hz.x + hz.width - dp(2f) &&
                    orbY + hitR > hz.y + dp(2f) &&
                    orbY - hitR < hz.y + hz.height - dp(2f)
            }

            if (hit) {
                state = GameState.GAME_OVER
                stopLoop()
                if (score >= highScore && highScore > 0) {
                    onHighScoreChanged?.invoke(highScore)
                }
                return
            }
        }
    }

    private fun spawnWave(viewW: Float) {
        val slot = hazards.firstOrNull { !it.active } ?: return
        val trackH = (bottomRailY - topRailY).coerceAtLeast(dp(80f))
        val roll = Random.nextInt(10)
        val kind = when {
            roll < 4 -> HazardKind.BOTTOM_GATE
            roll < 8 -> HazardKind.TOP_GATE
            else -> HazardKind.CENTER_PRISM
        }

        slot.kind = kind
        slot.x = viewW + dp(18f)
        when (kind) {
            HazardKind.BOTTOM_GATE -> {
                slot.width = dp(12f)
                slot.height = trackH * (0.36f + Random.nextFloat() * 0.16f)
                slot.y = bottomRailY - slot.height
            }
            HazardKind.TOP_GATE -> {
                slot.width = dp(12f)
                slot.height = trackH * (0.36f + Random.nextFloat() * 0.16f)
                slot.y = topRailY
            }
            HazardKind.CENTER_PRISM -> {
                val size = (trackH * 0.30f).coerceIn(dp(26f), dp(42f))
                slot.width = size
                slot.height = size
                slot.y = topRailY + (trackH - size) * 0.5f
            }
        }
        slot.active = true

        // 55% chance to place a collectible star shard on the safe lane
        if (Random.nextFloat() < 0.55f) {
            val shard = shards.firstOrNull { !it.active }
            if (shard != null) {
                shard.x = slot.x + slot.width * 0.5f
                shard.y = when (kind) {
                    HazardKind.BOTTOM_GATE -> topRailY + orbRadius + dp(8f)
                    HazardKind.TOP_GATE -> bottomRailY - orbRadius - dp(8f)
                    HazardKind.CENTER_PRISM -> if (Random.nextBoolean()) {
                        topRailY + orbRadius + dp(6f)
                    } else {
                        bottomRailY - orbRadius - dp(6f)
                    }
                }
                shard.active = true
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Ambient drifting starfield
        for (star in bgStars) {
            val sy = topRailY + (bottomRailY - topRailY) * star.yRatio
            canvas.drawCircle(star.x, sy, star.radius, starPaint)
        }

        // 2. Top & Bottom Energy Rails
        canvas.drawLine(dp(14f), topRailY, w - dp(14f), topRailY, railPaint)
        canvas.drawLine(dp(14f), bottomRailY, w - dp(14f), bottomRailY, railPaint)

        // 3. Collectible Star Shards
        for (shard in shards) {
            if (!shard.active) continue
            drawDiamond(canvas, shard.x, shard.y, dp(7.5f), shardPaint)
        }

        // 4. Collect burst ring
        if (burst.active) {
            ringPaint.alpha = (burst.alpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(burst.x, burst.y, burst.radius, ringPaint)
        }

        // 5. Plasma Gates & Center Prisms
        for (hz in hazards) {
            if (!hz.active) continue
            if (hz.kind == HazardKind.CENTER_PRISM) {
                val cx = hz.x + hz.width * 0.5f
                val cy = hz.y + hz.height * 0.5f
                drawDiamond(canvas, cx, cy, hz.width * 0.56f, hazardGlowPaint)
                drawDiamond(canvas, cx, cy, hz.width * 0.44f, hazardPaint)
            } else {
                tmpRect.set(hz.x - dp(3f), hz.y, hz.x + hz.width + dp(3f), hz.y + hz.height)
                canvas.drawRoundRect(tmpRect, dp(6f), dp(6f), hazardGlowPaint)
                tmpRect.set(hz.x, hz.y, hz.x + hz.width, hz.y + hz.height)
                canvas.drawRoundRect(tmpRect, dp(4f), dp(4f), hazardPaint)
            }
        }

        // 6. Luminous Trail behind Orb
        for (i in trailCount - 1 downTo 1) {
            val frac = 1f - (i.toFloat() / trailCount)
            val tx = orbX - i * dp(4.2f)
            trailPaint.alpha = (frac * frac * 125).toInt()
            canvas.drawCircle(tx, trailY[i], orbRadius * (0.28f + frac * 0.56f), trailPaint)
        }

        // 7. Player Orb (outer halo + crisp bright core)
        canvas.drawCircle(orbX, orbY, orbRadius * 1.48f, orbGlowPaint)
        canvas.drawCircle(orbX, orbY, orbRadius, orbCorePaint)

        // 8. HUD (Top-left combo, Top-right best & score)
        if (combo > 1 && state == GameState.RUNNING) {
            canvas.drawText("COMBO x$combo", dp(16f), dp(22f), comboPaint)
        }
        val hud = if (highScore > 0) {
            String.format("BEST %05d   %05d", highScore, score)
        } else {
            String.format("%05d", score)
        }
        canvas.drawText(hud, w - dp(16f), dp(22f), scorePaint)

        // 9. Ready / Game Over overlays
        val centerY = (topRailY + bottomRailY) * 0.5f
        when (state) {
            GameState.READY -> {
                canvas.drawText("ORION PULSE", w * 0.5f, centerY - dp(4f), titlePaint)
                canvas.drawText(
                    "Tap to flip gravity • Collect shards",
                    w * 0.5f,
                    centerY + dp(15f),
                    subtitlePaint
                )
            }
            GameState.GAME_OVER -> {
                canvas.drawText("SIGNAL LOST", w * 0.5f, centerY - dp(4f), titlePaint)
                canvas.drawText(
                    "Tap anywhere to play again",
                    w * 0.5f,
                    centerY + dp(15f),
                    subtitlePaint
                )
            }
            GameState.RUNNING -> Unit
        }
    }

    private fun drawDiamond(canvas: Canvas, cx: Float, cy: Float, radius: Float, paint: Paint) {
        diamondPath.rewind()
        diamondPath.moveTo(cx, cy - radius)
        diamondPath.lineTo(cx + radius, cy)
        diamondPath.lineTo(cx, cy + radius)
        diamondPath.lineTo(cx - radius, cy)
        diamondPath.close()
        canvas.drawPath(diamondPath, paint)
    }
}
