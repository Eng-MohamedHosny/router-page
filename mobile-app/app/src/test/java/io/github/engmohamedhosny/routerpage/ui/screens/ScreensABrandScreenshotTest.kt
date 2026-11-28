package io.github.engmohamedhosny.routerpage.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.engmohamedhosny.routerpage.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Board M1: the launcher icon and the splash, drawn from the real resources. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class ScreensABrandScreenshotTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun save(bitmap: Bitmap, name: String) {
        val dir = File(System.getProperty("roborazzi.output.dir") ?: "src/test/snapshots", "screens_a")
        dir.mkdirs()
        bitmap.captureRoboImage(
            filePath = File(dir, "$name.png").absolutePath,
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
            ),
        )
    }

    private fun Drawable.drawInto(canvas: Canvas, left: Int, top: Int, width: Int, height: Int) {
        setBounds(left, top, left + width, top + height)
        draw(canvas)
    }

    private fun window(name: String) {
        val bitmap = Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888)
        context.getDrawable(R.drawable.splash_window)!!.drawInto(Canvas(bitmap), 0, 0, 720, 1600)
        save(bitmap, name)
    }

    @Test
    fun splashWindowLight() = window("m1_splash_window_light")

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi")
    fun splashWindowDark() = window("m1_splash_window_dark")

    /** Adaptive icon (the device's mask), its layers, the themed icon and the Android 12 splash icon. */
    @Test
    fun launcherIcon() {
        val bitmap = Bitmap.createBitmap(1180, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(0xD9, 0xDB, 0xE1))
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        icon.drawInto(canvas, 20, 40, 224, 224)
        // the full 108 dp layers, unmasked
        icon.background.drawInto(canvas, 264, 40, 216, 216)
        icon.foreground.drawInto(canvas, 264, 40, 216, 216)
        // 66 dp safe zone
        canvas.drawCircle(372f, 148f, 66f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.rgb(0xE8, 0x50, 0x5B)
        })
        // themed icon (Android 13+): the monochrome layer in the system's ink on its tile
        val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xCF, 0xE5, 0xF5) }
        canvas.drawCircle(612f, 148f, 108f, tile)
        val mono = context.getDrawable(R.drawable.ic_launcher_monochrome)!!.mutate()
        mono.setTint(Color.rgb(0x0B, 0x3F, 0x5F))
        mono.drawInto(canvas, 612 - 162, 148 - 162, 324, 324)
        context.getDrawable(R.drawable.splash_icon)!!.drawInto(canvas, 740, -70, 432, 432)
        save(bitmap, "m1_launcher_icon")
    }
}
