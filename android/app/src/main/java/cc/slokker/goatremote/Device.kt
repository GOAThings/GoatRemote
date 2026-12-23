package cc.slokker.goatremote

import android.app.Activity
import android.content.pm.PackageManager
import android.util.DisplayMetrics
import androidx.core.content.ContextCompat
import cc.slokker.goatremote.data.RemoteShape
import kotlin.math.min

/** What the device is, by its own screen. The window says nothing about that: in split screen it can be a narrow one. */
object Device {
    /** The shorter side of the screen has at least 600 dp: a tablet, or a foldable while it is open. */
    fun largeScreen(activity: Activity): Boolean {
        val screen = ContextCompat.getDisplayOrDefault(activity).mode
        return min(screen.physicalWidth, screen.physicalHeight) * 160 / DisplayMetrics.DENSITY_DEVICE_STABLE >= RemoteShape.MIN_WIDTH
    }

    /** The texts say "tablet" here instead of "phone". A foldable stays a phone, open or closed. */
    fun isTablet(activity: Activity): Boolean =
        largeScreen(activity) && !activity.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
}
