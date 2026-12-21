package com.orion.browser.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.orion.browser.R
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Lightweight, 60fps interactive Dino Runner game for Orion's homepage.
 * Zero per-frame object allocations and auto-pauses when hidden or backgrounded.
 */
class DinoGameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private enum class GameState { READY, RUNNING, GAME_OVER }
    private enum class ObstacleType { CACTUS_SMALL, CACTUS_TALL, CACTUS_DOUBLE, BIRD }

    private data class Obstacle(
        var x: Float,
        var y: Float,
        var width: Float,
        var height: Float,
        var type: ObstacleType,
        var active: Boolean = false
    )

    private data class Cloud(
        var x: Float,
        var y: Float,
        var width: Float,
        var speedFactor: Float
    )

    private data class GroundDot(
        var x: Float,
        var yOffset: Float,
        var width: Float
    )

    var onHighScoreChanged: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density

    // Colors loaded from theme resources
    private var primaryColor = ContextCompat.getColor(context, R.color.orion_text_primary)
    private var secondaryColor = ContextCompat.getColor(context, R.color.orion_text_secondary)
    private var tertiaryColor = ContextCompat.getColor(context, R.color.orion_text_tertiary)
    private var accentColor = ContextCompat.getColor(context, R.color.orion_accent)
    private var surfaceColor = ContextCompat.getColor(context, R.color.orion_surface)

    // Pre-allocated paints (no allocations in onDraw)
    private val dinoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val obstaclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(13f)
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(15f)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
    }
    private val tmpRect = RectF()
    private val dinoHitbox = RectF()
    private val obstacleHitbox = RectF()

    // Game state
    private var state = GameState.READY
    private var isLoopRunning = false
    private var lastFrameMs = 0L

    // Dimensions computed on layout
    private var groundY = 0f
    private val dinoX = dp(34f)
    private val dinoW = dp(32f)
    private val dinoH = dp(36f)

    // Physics
    private var dinoY = 0f
    private var dinoVelY = 0f
    private val gravity = dp(1950f)
    private val jumpVelocity = -dp(630f)
    private var gameSpeed = dp(280f)
    private val baseSpeed = dp(280f)
    private val maxSpeed = dp(590f)
    private var distanceAccum = 0f
    private var score = 0
    private var highScore = 0
    private var legAnimTimer = 0f
    private var legToggle = false
    private var wingAnimTimer = 0f
    private var wingUp = false
    private var spawnCooldown = 0f
    private var jumpQueued = false

    // Fixed object pools (zero GC churn)
    private val obstacles = Array(5) { Obstacle(0f, 0f, 0f, 0f, ObstacleType.CACTUS_SMALL, false) }
    private val clouds = Array(3) { i ->
        Cloud(dp(70f + i * 115f), dp(28f + (i % 2) * 20f), dp(36f + (i % 2) * 12f), 0.14f + i * 0.03f)
    }
    private val groundDots = Array(14) { i ->
        GroundDot(dp(i * 34f), dp(5f + (i % 3) * 4f), dp(4f + (i % 4) * 3f))
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isLoopRunning) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs).coerceIn(1L, 40L)) / 1000f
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

    fun setHighScore(savedHighScore: Int) {
        if (savedHighScore > highScore) {
            highScore = savedHighScore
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
        surfaceColor = ContextCompat.getColor(context, R.color.orion_surface)

        dinoPaint.color = primaryColor
        eyePaint.color = surfaceColor
        obstaclePaint.color = accentColor
        groundPaint.color = tertiaryColor
        groundPaint.alpha = 140
        cloudPaint.color = tertiaryColor
        cloudPaint.alpha = 64
        scorePaint.color = secondaryColor
        titlePaint.color = primaryColor
        subtitlePaint.color = secondaryColor
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        groundY = h - dp(30f)
        if (state == GameState.READY || dinoY == 0f || dinoY > groundY - dinoH) {
            dinoY = groundY - dinoH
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
            GameState.READY -> {
                startNewRun()
                triggerJump()
            }
            GameState.RUNNING -> {
                if (isOnGround()) {
                    triggerJump()
                } else if (dinoY > groundY - dinoH - dp(26f) && dinoVelY > 0f) {
                    // Input buffer right before landing makes rapid jumps feel snappy
                    jumpQueued = true
                }
            }
            GameState.GAME_OVER -> {
                startNewRun()
                triggerJump()
            }
        }
    }

    private fun isOnGround(): Boolean = dinoY >= groundY - dinoH - 0.5f

    private fun triggerJump() {
        dinoVelY = jumpVelocity
        jumpQueued = false
    }

    private fun startNewRun() {
        state = GameState.RUNNING
        score = 0
        distanceAccum = 0f
        gameSpeed = baseSpeed
        dinoY = groundY - dinoH
        dinoVelY = 0f
        jumpQueued = false
        spawnCooldown = 0.75f
        for (obs in obstacles) obs.active = false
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

        // Smooth speed ramp as score climbs
        gameSpeed = min(maxSpeed, baseSpeed + score * dp(0.32f))

        // Dino jump physics
        dinoVelY += gravity * dt
        dinoY += dinoVelY * dt
        val floorY = groundY - dinoH
        if (dinoY >= floorY) {
            dinoY = floorY
            dinoVelY = 0f
            if (jumpQueued) {
                triggerJump()
            }
        }

        // Running leg animation & bird wing flap
        legAnimTimer += dt
        if (legAnimTimer >= 0.095f) {
            legAnimTimer = 0f
            legToggle = !legToggle
        }
        wingAnimTimer += dt
        if (wingAnimTimer >= 0.16f) {
            wingAnimTimer = 0f
            wingUp = !wingUp
        }

        // Score progression
        distanceAccum += gameSpeed * dt
        val newScore = (distanceAccum / dp(22f)).toInt()
        if (newScore != score) {
            score = newScore
            if (score > highScore) {
                highScore = score
            }
        }

        // Parallax clouds
        val viewW = width.toFloat().coerceAtLeast(dp(300f))
        for (cloud in clouds) {
            cloud.x -= gameSpeed * cloud.speedFactor * dt
            if (cloud.x + cloud.width < 0f) {
                cloud.x = viewW + Random.nextFloat() * dp(48f)
                cloud.y = dp(20f) + Random.nextFloat() * dp(44f)
            }
        }

        // Scrolling ground texture dots
        for (dot in groundDots) {
            dot.x -= gameSpeed * dt
            if (dot.x + dot.width < 0f) {
                dot.x = viewW + Random.nextFloat() * dp(28f)
            }
        }

        // Obstacle spawning
        spawnCooldown -= dt
        if (spawnCooldown <= 0f) {
            spawnObstacle(viewW)
            val speedRatio = (gameSpeed - baseSpeed) / (maxSpeed - baseSpeed).coerceAtLeast(1f)
            val minGap = (1.12f - speedRatio * 0.40f).coerceAtLeast(0.68f)
            val maxGap = (1.85f - speedRatio * 0.55f).coerceAtLeast(1.15f)
            spawnCooldown = minGap + Random.nextFloat() * (maxGap - minGap)
        }

        // Move obstacles & check forgiving hitboxes
        val padX = dp(6f)
        val padY = dp(5f)
        dinoHitbox.set(dinoX + padX, dinoY + padY, dinoX + dinoW - padX, dinoY + dinoH - dp(3f))

        for (obs in obstacles) {
            if (!obs.active) continue
            val speedMult = if (obs.type == ObstacleType.BIRD) 1.08f else 1.0f
            obs.x -= gameSpeed * speedMult * dt
            if (obs.x + obs.width < -dp(12f)) {
                obs.active = false
                continue
            }

            obstacleHitbox.set(
                obs.x + dp(3f),
                obs.y + dp(3f),
                obs.x + obs.width - dp(3f),
                obs.y + obs.height - dp(2f)
            )
            if (RectF.intersects(dinoHitbox, obstacleHitbox)) {
                state = GameState.GAME_OVER
                stopLoop()
                if (score >= highScore && highScore > 0) {
                    onHighScoreChanged?.invoke(highScore)
                }
                return
            }
        }
    }

    private fun spawnObstacle(viewW: Float) {
        val slot = obstacles.firstOrNull { !it.active } ?: return
        val allowBird = score >= 140
        val roll = Random.nextInt(if (allowBird) 10 else 8)
        val type = when {
            allowBird && roll >= 8 -> ObstacleType.BIRD
            roll <= 2 -> ObstacleType.CACTUS_SMALL
            roll <= 5 -> ObstacleType.CACTUS_TALL
            else -> ObstacleType.CACTUS_DOUBLE
        }

        slot.type = type
        slot.x = viewW + dp(16f)
        when (type) {
            ObstacleType.CACTUS_SMALL -> {
                slot.width = dp(16f)
                slot.height = dp(26f)
                slot.y = groundY - slot.height
            }
            ObstacleType.CACTUS_TALL -> {
                slot.width = dp(18f)
                slot.height = dp(36f)
                slot.y = groundY - slot.height
            }
            ObstacleType.CACTUS_DOUBLE -> {
                slot.width = dp(30f)
                slot.height = dp(28f)
                slot.y = groundY - slot.height
            }
            ObstacleType.BIRD -> {
                slot.width = dp(28f)
                slot.height = dp(18f)
                // Low-flying or mid-flying bird that can be jumped over
                val low = Random.nextBoolean()
                slot.y = groundY - if (low) dp(24f) else dp(44f)
            }
        }
        slot.active = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Draw clouds
        for (cloud in clouds) {
            drawCloud(canvas, cloud)
        }

        // 2. Draw ground horizon + pebbles
        canvas.drawLine(dp(12f), groundY, w - dp(12f), groundY, groundPaint)
        for (dot in groundDots) {
            if (dot.x > dp(12f) && dot.x + dot.width < w - dp(12f)) {
                canvas.drawLine(
                    dot.x,
                    groundY + dot.yOffset,
                    dot.x + dot.width,
                    groundY + dot.yOffset,
                    groundPaint
                )
            }
        }

        // 3. Draw obstacles
        for (obs in obstacles) {
            if (!obs.active) continue
            drawObstacle(canvas, obs)
        }

        // 4. Draw Dino
        drawDino(canvas)

        // 5. Scoreboard (top-right)
        val scoreText = if (highScore > 0) {
            String.format("HI %05d   %05d", highScore, score)
        } else {
            String.format("%05d", score)
        }
        canvas.drawText(scoreText, w - dp(16f), dp(24f), scorePaint)

        // 6. Status overlays
        when (state) {
            GameState.READY -> {
                canvas.drawText("TAP TO PLAY", w * 0.5f, h * 0.42f, titlePaint)
                canvas.drawText("Jump over obstacles", w * 0.5f, h * 0.42f + dp(18f), subtitlePaint)
            }
            GameState.GAME_OVER -> {
                canvas.drawText("GAME OVER", w * 0.5f, h * 0.40f, titlePaint)
                canvas.drawText("Tap anywhere to play again", w * 0.5f, h * 0.40f + dp(18f), subtitlePaint)
            }
            GameState.RUNNING -> Unit
        }
    }

    private fun drawCloud(canvas: Canvas, c: Cloud) {
        val r = dp(7f)
        tmpRect.set(c.x, c.y + dp(4f), c.x + c.width, c.y + dp(14f))
        canvas.drawRoundRect(tmpRect, r, r, cloudPaint)
        canvas.drawCircle(c.x + c.width * 0.36f, c.y + dp(5f), dp(7f), cloudPaint)
        canvas.drawCircle(c.x + c.width * 0.64f, c.y + dp(6f), dp(5.5f), cloudPaint)
    }

    private fun drawDino(canvas: Canvas) {
        val x = dinoX
        val y = dinoY
        val u = dinoW / 10f // clean proportional unit

        // Head
        tmpRect.set(x + u * 4.2f, y, x + u * 10f, y + u * 4.2f)
        canvas.drawRoundRect(tmpRect, u * 0.9f, u * 0.9f, dinoPaint)

        // Snout / jaw cutout
        tmpRect.set(x + u * 7.2f, y + u * 3.1f, x + u * 10.2f, y + u * 4.3f)
        canvas.drawRect(tmpRect, eyePaint)
        tmpRect.set(x + u * 6.8f, y + u * 3.5f, x + u * 9.2f, y + u * 4.4f)
        canvas.drawRoundRect(tmpRect, u * 0.3f, u * 0.3f, dinoPaint)

        // Eye
        val eyeRadius = if (state == GameState.GAME_OVER) u * 0.72f else u * 0.52f
        canvas.drawCircle(x + u * 6.2f, y + u * 1.45f, eyeRadius, eyePaint)

        // Neck + torso
        tmpRect.set(x + u * 2.4f, y + u * 3.6f, x + u * 6.9f, y + u * 8.4f)
        canvas.drawRoundRect(tmpRect, u * 1.0f, u * 1.0f, dinoPaint)

        // Tail
        tmpRect.set(x + u * 0.3f, y + u * 4.8f, x + u * 3.4f, y + u * 7.6f)
        canvas.drawRoundRect(tmpRect, u * 0.8f, u * 0.8f, dinoPaint)

        // Tiny T-Rex arm
        tmpRect.set(x + u * 6.5f, y + u * 5.2f, x + u * 8.3f, y + u * 6.2f)
        canvas.drawRoundRect(tmpRect, u * 0.4f, u * 0.4f, dinoPaint)

        // Legs (animated while running on the ground)
        val inAir = !isOnGround()
        val leftLegH = if (state == GameState.RUNNING && !inAir && legToggle) u * 2.0f else u * 3.2f
        val rightLegH = if (state == GameState.RUNNING && !inAir && !legToggle) u * 2.0f else u * 3.2f

        tmpRect.set(x + u * 2.9f, y + u * 7.8f, x + u * 4.4f, y + u * 7.8f + leftLegH)
        canvas.drawRoundRect(tmpRect, u * 0.4f, u * 0.4f, dinoPaint)

        tmpRect.set(x + u * 5.1f, y + u * 7.8f, x + u * 6.6f, y + u * 7.8f + rightLegH)
        canvas.drawRoundRect(tmpRect, u * 0.4f, u * 0.4f, dinoPaint)
    }

    private fun drawObstacle(canvas: Canvas, obs: Obstacle) {
        when (obs.type) {
            ObstacleType.CACTUS_SMALL, ObstacleType.CACTUS_TALL -> {
                drawSingleCactus(canvas, obs.x, obs.y, obs.width, obs.height)
            }
            ObstacleType.CACTUS_DOUBLE -> {
                drawSingleCactus(canvas, obs.x, obs.y + dp(4f), obs.width * 0.48f, obs.height - dp(4f))
                drawSingleCactus(canvas, obs.x + obs.width * 0.50f, obs.y, obs.width * 0.50f, obs.height)
            }
            ObstacleType.BIRD -> {
                val cx = obs.x + obs.width * 0.5f
                val cy = obs.y + obs.height * 0.5f
                // Body
                tmpRect.set(obs.x + dp(5f), cy - dp(3.5f), obs.x + obs.width - dp(3f), cy + dp(4f))
                canvas.drawRoundRect(tmpRect, dp(3f), dp(3f), obstaclePaint)
                // Beak
                tmpRect.set(obs.x, cy - dp(2.5f), obs.x + dp(7f), cy + dp(1.5f))
                canvas.drawRoundRect(tmpRect, dp(2f), dp(2f), obstaclePaint)
                // Flapping wing
                if (wingUp) {
                    tmpRect.set(cx - dp(4f), obs.y, cx + dp(5f), cy)
                } else {
                    tmpRect.set(cx - dp(4f), cy, cx + dp(5f), obs.y + obs.height)
                }
                canvas.drawRoundRect(tmpRect, dp(2.5f), dp(2.5f), obstaclePaint)
            }
        }
    }

    private fun drawSingleCactus(canvas: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val stemW = max(dp(5f), w * 0.36f)
        val stemX = x + (w - stemW) * 0.5f
        val r = dp(2.5f)

        // Main vertical trunk
        tmpRect.set(stemX, y, stemX + stemW, y + h)
        canvas.drawRoundRect(tmpRect, r, r, obstaclePaint)

        // Left arm
        val armW = max(dp(3.5f), stemW * 0.62f)
        tmpRect.set(x, y + h * 0.30f, x + armW, y + h * 0.62f)
        canvas.drawRoundRect(tmpRect, r, r, obstaclePaint)
        tmpRect.set(x, y + h * 0.52f, stemX + dp(1f), y + h * 0.62f)
        canvas.drawRoundRect(tmpRect, r, r, obstaclePaint)

        // Right arm
        tmpRect.set(x + w - armW, y + h * 0.22f, x + w, y + h * 0.54f)
        canvas.drawRoundRect(tmpRect, r, r, obstaclePaint)
        tmpRect.set(stemX + stemW - dp(1f), y + h * 0.44f, x + w, y + h * 0.54f)
        canvas.drawRoundRect(tmpRect, r, r, obstaclePaint)
    }
}
