package org.videolan.vlc.gui.preferences

import android.content.Context
import android.graphics.Matrix
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import org.videolan.vlc.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Zoom is relative to fitting the complete image. Offsets are fractions of the
// viewport, so the editor, thumbnail and library can share one placement.
internal data class Placement(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

class WallpaperImage(context: Context, attrs: AttributeSet) : AppCompatImageView(context, attrs) {
    internal var placement = Placement()
        set(value) {
            field = value
            updateMatrix()
        }

    init { scaleType = ScaleType.MATRIX }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateMatrix()
    }

    private fun updateMatrix() {
        val image = drawable ?: return
        if (width == 0 || height == 0) return
        val scale = min(width.toFloat() / image.intrinsicWidth, height.toFloat() / image.intrinsicHeight) * placement.zoom
        imageMatrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(width * (0.5f + placement.x) - image.intrinsicWidth * scale / 2,
                height * (0.5f + placement.y) - image.intrinsicHeight * scale / 2)
        }
    }
}

class WallpaperEditor : DialogFragment(R.layout.wallpaper_editor) {
    private val draft by viewModels<WallpaperDraft>({ requireParentFragment() })
    private lateinit var image: WallpaperImage
    private lateinit var slider: SeekBar
    private lateinit var percent: TextView
    private var lastX = 0f
    private var lastY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_TITLE, android.R.style.Theme_Material_NoActionBar)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(-1, -1)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (draft.original == null) {
            dismissAllowingStateLoss()
            return
        }
        image = view.findViewById(R.id.wallpaper_canvas)
        slider = view.findViewById(R.id.wallpaper_zoom)
        percent = view.findViewById(R.id.zoom_value)
        val parent = requireParentFragment() as LibraryWallpaperDialog
        parent.displayPicture(image)
        val colors = requireContext().obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
        image.setBackgroundColor(colors.getColor(0, android.graphics.Color.BLACK))
        colors.recycle()
        val frame = view.findViewById<View>(R.id.wallpaper_frame)
        frame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val ratio = LibraryWallpaper.previewRatio(frame.width, frame.height)
            val params = image.layoutParams
            params.width = min(frame.width, (frame.height * ratio).roundToInt())
            params.height = min(frame.height, (frame.width / ratio).roundToInt())
            image.layoutParams = params
        }
        val initial = savedInstanceState?.let {
            Placement(it.getFloat("zoom"), it.getFloat("x"), it.getFloat("y"))
        } ?: draft.placement
        slider.max = 450
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                if (user) zoom((value + 50) / 100f, image.width / 2f, image.height / 2f)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        position(initial)
        image.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (image.width > 0 && image.height > 0) {
                slider.max = max(450, (fillZoom() * 100).roundToInt() - 50)
                position(image.placement)
            }
        }
        val detector = ScaleGestureDetector(requireContext(), object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom(image.placement.zoom * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        })
        image.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount == 1 && !detector.isInProgress) {
                val p = image.placement
                position(p.copy(x = p.x + (event.x - lastX) / image.width, y = p.y + (event.y - lastY) / image.height))
            }
            val index = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == 0) 1 else 0
            lastX = event.getX(index)
            lastY = event.getY(index)
            true
        }
        view.findViewById<Button>(R.id.wallpaper_fit).setOnClickListener { position(Placement()) }
        view.findViewById<Button>(R.id.wallpaper_fill).setOnClickListener {
            position(Placement(fillZoom()))
        }
        view.findViewById<Button>(R.id.wallpaper_done).setOnClickListener {
            draft.placement = image.placement
            parent.updatePreview()
            dismiss()
        }
        view.findViewById<Button>(R.id.wallpaper_cancel).setOnClickListener { dismiss() }
    }

    private fun fillZoom(): Float {
        val sx = image.width.toFloat() / image.drawable.intrinsicWidth
        val sy = image.height.toFloat() / image.drawable.intrinsicHeight
        return max(sx, sy) / min(sx, sy)
    }

    private fun zoom(value: Float, focusX: Float, focusY: Float) {
        val p = image.placement
        val next = value.coerceIn(0.5f, max(5f, fillZoom()))
        val factor = next / p.zoom
        position(Placement(next, p.x * factor + (focusX / image.width - 0.5f) * (1 - factor),
            p.y * factor + (focusY / image.height - 0.5f) * (1 - factor)))
    }

    private fun position(p: Placement) {
        // Permit reaching both edges even at high zoom, while keeping part of the image visible.
        val limit = max(0.5f, (p.zoom - 1f) / 2)
        image.placement = p.copy(x = p.x.coerceIn(-limit, limit), y = p.y.coerceIn(-limit, limit))
        val value = (p.zoom * 100).roundToInt()
        slider.progress = value - 50
        percent.text = getString(R.string.wallpaper_percent, value)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::image.isInitialized) return
        outState.putFloat("zoom", image.placement.zoom)
        outState.putFloat("x", image.placement.x)
        outState.putFloat("y", image.placement.y)
    }
}
