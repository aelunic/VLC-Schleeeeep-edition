package org.videolan.vlc.gui.preferences

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.AtomicFile
import android.util.AttributeSet
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.tools.Settings
import org.videolan.vlc.R
import org.videolan.vlc.gui.helpers.UiTools
import java.io.File

private const val VERSION = "library_wallpaper_version"
private const val OPACITY = "library_wallpaper_opacity"
private const val BLUR = "library_wallpaper_blur"
private const val ZOOM = "wallpaper_zoom"
private const val OFFSET_X = "wallpaper_x"
private const val OFFSET_Y = "wallpaper_y"

private fun android.content.SharedPreferences.placement() =
    Placement(getFloat(ZOOM, 1f), getFloat(OFFSET_X, 0f), getFloat(OFFSET_Y, 0f))

private const val MAX_SIZE = 2560

private fun picture(context: Context) = AtomicFile(File(context.noBackupFilesDir, "library-background.png"))

private fun loadPicture(context: Context): Bitmap? =
    if (picture(context).baseFile.exists()) picture(context).openRead().use { BitmapFactory.decodeStream(it) }
    else null

// Decode at tablet resolution, even when the original is a full-size camera photo.
private fun decode(context: Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = MAX_SIZE.toDouble() / maxOf(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1))
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > MAX_SIZE)
        options.inSampleSize *= 2
    return requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
}

private fun blurred(source: Bitmap): Bitmap {
    val scale = minOf(1f, 640f / maxOf(source.width, source.height))
    val small = Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
        (source.height * scale).toInt().coerceAtLeast(1), true)
    return UiTools.blurBitmap(small, 8f) ?: small
}

// Follow the library as the toolbar collapses. The scrolling content can extend
// below the screen, so use the visible bottom edge, not the full fragment height.
class WallpaperBehavior(context: Context, attrs: AttributeSet) :
    CoordinatorLayout.Behavior<ImageView>(context, attrs) {
    override fun layoutDependsOn(parent: CoordinatorLayout, child: ImageView, dependency: View) =
        dependency.id == R.id.fragment_placeholder || dependency.id == R.id.navigation

    override fun onLayoutChild(parent: CoordinatorLayout, child: ImageView, layoutDirection: Int): Boolean {
        fitLibrary(parent, child)
        return true
    }

    override fun onDependentViewChanged(parent: CoordinatorLayout, child: ImageView, dependency: View): Boolean =
        fitLibrary(parent, child)

    private fun fitLibrary(parent: CoordinatorLayout, child: ImageView): Boolean {
        val library = parent.findViewById<View>(R.id.fragment_placeholder)
        val navigation = parent.findViewById<View>(R.id.navigation)
        // MainActivity already excludes the tablet gesture bar from the parent.
        val bottom = minOf(parent.height, library.bottom,
            if (navigation.isVisible) navigation.y.toInt() else parent.height)
        if (bottom <= library.top || library.width <= 0) return false
        if (!child.isLayoutRequested && child.left == library.left && child.top == library.top &&
            child.right == library.right && child.bottom == bottom) return false
        child.layout(library.left, library.top, library.right, bottom)
        return true
    }
}

internal class LibraryWallpaper(private val view: WallpaperImage) {
    companion object {
        private var libraryRatio = 0f
        private var windowSize = 0L
        private var measuredTabs = false

        // Settings opens from More, which hides the Videos/Playlists tab row.
        // Keep the last measurement with tabs until the window is resized.
        fun rememberBounds(library: View, tabs: View, navigation: View) {
            val parent = library.parent as View
            val size = (parent.width.toLong() shl 32) + parent.height
            if (windowSize != size) {
                windowSize = size
                measuredTabs = false
            }
            val hasTabs = tabs.isVisible && tabs.height > 0
            if (measuredTabs && !hasTabs) return
            val bottom = minOf(parent.height, library.bottom,
                if (navigation.isVisible && navigation.top > 0) navigation.top else parent.height)
            val height = bottom - library.top
            if (library.width > 0 && height > 0) {
                libraryRatio = library.width.toFloat() / height
                measuredTabs = hasTabs
            }
        }

        fun previewRatio(width: Int, height: Int): Float {
            val fallback = width.toFloat() / height.coerceAtLeast(1)
            return if (libraryRatio > 0 && (libraryRatio > 1) == (width > height)) libraryRatio else fallback
        }

        fun isEnabled(context: Context) = Settings.getInstance(context).getLong(VERSION, 0L) != 0L &&
            Settings.getInstance(context).getInt(OPACITY, 55) > 0
    }

    private var version = 0L
    private var loading: Job? = null

    fun refresh(scope: CoroutineScope) {
        val context = view.context.applicationContext
        val settings = Settings.getInstance(context)
        val current = settings.getLong(VERSION, 0L)
        if (current == version) return
        version = current
        loading?.cancel()
        if (!isEnabled(context)) {
            view.isVisible = false
            view.setImageDrawable(null)
            return
        }
        loading = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    loadPicture(context)?.let { if (settings.getBoolean(BLUR, false)) blurred(it) else it }
                }.getOrNull()
            }
            view.setImageBitmap(bitmap)
            view.placement = settings.placement()
            view.alpha = settings.getInt(OPACITY, 55) / 100f
            view.isVisible = bitmap != null
        }
    }
}

class WallpaperDraft : ViewModel() {
    var original: Bitmap? = null
    var soft: Bitmap? = null
    var changed = false
    internal var placement = Placement()
}

class LibraryWallpaperDialog : DialogFragment() {
    private val draft by viewModels<WallpaperDraft>()
    private lateinit var preview: WallpaperImage
    private lateinit var adjust: Button
    private lateinit var opacity: SeekBar
    private lateinit var blur: SwitchCompat
    private lateinit var choose: Button
    private var loading: Job? = null
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) load(uri)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val content = layoutInflater.inflate(R.layout.dialog_library_wallpaper, null)
        val prefs = Settings.getInstance(requireContext())
        preview = content.findViewById(R.id.wallpaper_preview)
        adjust = content.findViewById(R.id.wallpaper_adjust)
        adjust.setOnClickListener { WallpaperEditor().show(childFragmentManager, "position") }
        preview.setOnClickListener { adjust.performClick() }
        preview.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val screen = resources.displayMetrics
            val ratio = LibraryWallpaper.previewRatio(screen.widthPixels, screen.heightPixels)
            val container = v.parent as View
            val target = minOf(container.width - container.paddingLeft - container.paddingRight,
                (156 * screen.density * ratio).toInt())
            if (target > 0 && v.layoutParams.width != target) {
                v.layoutParams = v.layoutParams.apply { width = target; height = (target / ratio).toInt() }
            }
        }
        opacity = content.findViewById(R.id.wallpaper_opacity)
        blur = content.findViewById(R.id.wallpaper_blur)
        choose = content.findViewById(R.id.wallpaper_choose)
        choose.setOnClickListener { picker.launch("image/*") }
        opacity.progress = prefs.getInt(OPACITY, 55)
        blur.isChecked = prefs.getBoolean(BLUR, false)
        opacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) { preview.alpha = value / 100f }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        blur.setOnCheckedChangeListener { _, _ -> render() }
        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.library_wallpaper)
            .setView(content)
            .setNeutralButton(R.string.wallpaper_restore, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val alert = requireDialog() as AlertDialog
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(false) }
        alert.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(true) }
        if (loading?.isActive != true && draft.original == null && Settings.getInstance(requireContext()).getLong(VERSION, 0L) != 0L)
            load(null)
        else render()
    }

    private fun render() {
        val available = draft.original != null
        preview.isVisible = available
        adjust.isVisible = available
        updatePreview()
        opacity.isEnabled = available
        blur.isEnabled = available
        val alert = dialog as? AlertDialog ?: return
        alert.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = available
        alert.getButton(AlertDialog.BUTTON_NEUTRAL)?.isVisible =
            Settings.getInstance(requireContext()).getLong(VERSION, 0L) != 0L
    }

    internal fun updatePreview() = displayPicture(preview)

    internal fun displayPicture(target: WallpaperImage) {
        target.alpha = opacity.progress / 100f
        target.setImageBitmap(if (blur.isChecked) draft.soft else draft.original)
        target.placement = draft.placement
    }

    private fun load(uri: Uri?) {
        val context = requireContext().applicationContext
        loading?.cancel()
        loading = lifecycleScope.launch {
            choose.isEnabled = false
            (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
            try {
                val (original, soft) = withContext(Dispatchers.IO) {
                    val image = if (uri == null) requireNotNull(loadPicture(context)) else decode(context, uri)
                    image to blurred(image)
                }
                draft.original = original
                draft.soft = soft
                draft.changed = uri != null
                draft.placement = if (uri == null) Settings.getInstance(context).placement() else Placement()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, R.string.wallpaper_error, Toast.LENGTH_SHORT).show()
            } finally {
                choose.isEnabled = true
                render()
            }
        }
    }

    private fun save(restore: Boolean) {
        val context = requireContext().applicationContext
        val prefs = Settings.getInstance(context)
        val strength = opacity.progress
        val soften = blur.isChecked
        val placement = draft.placement
        val image = draft.original
        if (!restore && image == null) return
        lifecycleScope.launch {
            val alert = requireDialog() as AlertDialog
            isCancelable = false
            choose.isEnabled = false
            alert.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            alert.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            alert.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = false
            try {
                withContext(Dispatchers.IO) {
                    val file = picture(context)
                    if (restore) {
                        file.delete()
                        prefs.edit {
                            remove(VERSION)
                            remove(OPACITY)
                            remove(BLUR)
                            remove(ZOOM)
                            remove(OFFSET_X)
                            remove(OFFSET_Y)
                        }
                    } else {
                        if (draft.changed) {
                            val stream = file.startWrite()
                            try {
                                check(requireNotNull(image).compress(Bitmap.CompressFormat.PNG, 100, stream))
                                file.finishWrite(stream)
                            } catch (e: Exception) {
                                file.failWrite(stream)
                                throw e
                            }
                        }
                        prefs.edit {
                            putLong(VERSION, prefs.getLong(VERSION, 0L) + 1)
                            putInt(OPACITY, strength)
                            putBoolean(BLUR, soften)
                            putFloat(ZOOM, placement.zoom)
                            putFloat(OFFSET_X, placement.x)
                            putFloat(OFFSET_Y, placement.y)
                        }
                    }
                }
                dismissAllowingStateLoss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, R.string.wallpaper_error, Toast.LENGTH_SHORT).show()
                isCancelable = true
                choose.isEnabled = true
                alert.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                alert.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                alert.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled = true
            }
        }
    }
}
