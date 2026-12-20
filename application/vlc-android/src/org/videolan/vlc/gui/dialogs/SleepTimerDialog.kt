/*
 * *************************************************************************
 *  SleepTimerDialog.java
 * **************************************************************************
 *  Copyright © 2015 VLC authors and VideoLAN
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 2 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program; if not, write to the Free Software
 *  Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston MA 02110-1301, USA.
 *  ***************************************************************************
 */

package org.videolan.vlc.gui.dialogs

import android.content.DialogInterface
import android.content.SharedPreferences
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import org.videolan.tools.SLEEP_TIMER_DEFAULT_INTERVAL
import org.videolan.tools.SLEEP_TIMER_DEFAULT_RESET_INTERACTION
import org.videolan.tools.SLEEP_TIMER_DEFAULT_WAIT
import org.videolan.tools.SLEEP_TIMER_RESET_INTERACTION
import org.videolan.tools.SLEEP_TIMER_WAIT
import org.videolan.tools.Settings
import org.videolan.tools.putSingle
import org.videolan.vlc.PlaybackService
import org.videolan.vlc.R
import org.videolan.vlc.viewmodels.PlaylistModel
import java.util.Calendar


private const val FOR_DEFAULT = "for_default"
class SleepTimerDialog : PickTimeFragment() {

    private var defaultSleepTimer: Boolean = false
    private lateinit var settings: SharedPreferences
    private val playlistModel by lazy { PlaylistModel.get(this) }

    override fun showTimeOnly() = false
    override val dismissOnServiceEnded: Boolean
        get() = !defaultSleepTimer

    override val dismissOnPlaybackEnded: Boolean
        get() = !defaultSleepTimer


    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View? {
        val view = super.onCreateView(inflater, container, savedInstanceState)
        maxTimeSize = 4
        settings = Settings.getInstance(requireActivity())
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        defaultSleepTimer = arguments?.getBoolean(FOR_DEFAULT, false) == true
        binding.timPicWaitCheckbox.isChecked = settings.getBoolean(if (defaultSleepTimer) SLEEP_TIMER_DEFAULT_WAIT else SLEEP_TIMER_WAIT, false)
        binding.timPicResetCheckbox.isChecked = settings.getBoolean(if (defaultSleepTimer) SLEEP_TIMER_DEFAULT_RESET_INTERACTION else SLEEP_TIMER_RESET_INTERACTION, false)
        if (defaultSleepTimer) {
            val interval = settings.getLong(CUSTOM_INTERVAL, settings.getLong(SLEEP_TIMER_DEFAULT_INTERVAL, -1L))
            if (interval > 0) {
                val hours = (interval / (HOURS_IN_MICROS / 1000)).toString()
                val minutes = (interval % (HOURS_IN_MICROS / 1000) / (MINUTES_IN_MICROS / 1000)).toString().padStart(2, '0')
                updateValue("$hours$minutes")
            }
        }
        if (defaultSleepTimer) return
        binding.timPicWaitCheckbox.isChecked = playlistModel.service?.waitForMediaEnd == true
        binding.timPicResetCheckbox.isChecked = playlistModel.service?.resetOnInteraction == true

    }

    override fun executeAction() {
        val hours = if (hours != "") java.lang.Long.parseLong(hours) * HOURS_IN_MICROS else 0L
        val minutes = if (minutes != "") java.lang.Long.parseLong(minutes) * MINUTES_IN_MICROS else 0L
        val interval = (hours + minutes) / MILLIS_IN_MICROS //Interval in ms
        val settings = Settings.getInstance(requireActivity())

        if (defaultSleepTimer) {
            settings.edit {
                putLong(CUSTOM_INTERVAL, interval)
                putLong(SLEEP_TIMER_DEFAULT_INTERVAL, interval)
                putBoolean(SLEEP_TIMER_DEFAULT_WAIT, binding.timPicWaitCheckbox.isChecked)
                putBoolean(SLEEP_TIMER_DEFAULT_RESET_INTERACTION, binding.timPicResetCheckbox.isChecked)
            }
            applyIfRequested()
            dismiss()
            return
        }

        playlistModel.service?.waitForMediaEnd = binding.timPicWaitCheckbox.isChecked
        playlistModel.service?.resetOnInteraction = binding.timPicResetCheckbox.isChecked

        settings.putSingle(SLEEP_TIMER_RESET_INTERACTION, binding.timPicResetCheckbox.isChecked)
        settings.putSingle(SLEEP_TIMER_WAIT, binding.timPicWaitCheckbox.isChecked)


        playlistModel.service?.sleepTimerInterval = interval

        val sleepTime = Calendar.getInstance()
        sleepTime.timeInMillis = sleepTime.timeInMillis + interval
        sleepTime.set(Calendar.SECOND, 0)
        playlistModel.service?.setSleepTimer(sleepTime)

        dismiss()
    }

    override fun onServiceAvailable() { }

    override fun onMediaChanged() { }

    override fun showDeleteCurrent() = true

    override fun onClick(v: View) {
        if (v.id == R.id.tim_pic_delete_current) {
            if (defaultSleepTimer) {
                settings.putSingle(SLEEP_TIMER_DEFAULT_INTERVAL, -1L)
                applyIfRequested()
                dismiss()
                return
            }
            playlistModel.service?.waitForMediaEnd = false
            playlistModel.service?.setSleepTimer(null)
            settings.putSingle(SLEEP_TIMER_WAIT, false)
            dismiss()
        } else super.onClick(v)
    }

    override fun getTitle(): Int {
        return R.string.sleep_in
    }

    private fun applyIfRequested() {
        if (arguments?.getBoolean(APPLY_NOW) == true) PlaybackService.instance?.applyAutomaticSleepTimer()
    }

    companion object {
        private const val APPLY_NOW = "apply_now"

        fun showAutomatic(activity: FragmentActivity, applyNow: Boolean = false, onChanged: () -> Unit = {}) {
            val settings = Settings.getInstance(activity)
            val options = arrayOf(R.string.disabled, R.string.auto_sleep_hour,
                R.string.auto_sleep_half_hour, R.string.custom).map { activity.getString(it) }.toTypedArray()
            val durations = listOf(-1L, 3_600_000L, 1_800_000L)
            val current = settings.getLong(SLEEP_TIMER_DEFAULT_INTERVAL, -1L)
            val selected = durations.indexOf(current).let { if (it < 0) options.lastIndex else it }
            AlertDialog.Builder(activity)
                .setTitle(R.string.automatic_sleep_timer)
                .setSingleChoiceItems(options, selected) { dialog, which ->
                    dialog.dismiss()
                    if (which == options.lastIndex) {
                        val picker = newInstance(true)
                        picker.requireArguments().putBoolean(APPLY_NOW, applyNow)
                        picker.onDismissListener = DialogInterface.OnDismissListener { onChanged() }
                        picker.show(activity.supportFragmentManager, "auto_sleep_time")
                    } else {
                        settings.edit {
                            putLong(SLEEP_TIMER_DEFAULT_INTERVAL, durations[which])
                            putBoolean(SLEEP_TIMER_DEFAULT_WAIT, false)
                            putBoolean(SLEEP_TIMER_DEFAULT_RESET_INTERACTION, false)
                        }
                        if (applyNow) PlaybackService.instance?.applyAutomaticSleepTimer()
                        onChanged()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        private const val CUSTOM_INTERVAL = "sleep_timer_last_custom_interval"

        fun newInstance(forDefault:Boolean = false): SleepTimerDialog {
            val fragment = SleepTimerDialog()
            val bundle = Bundle(1)
            bundle.putBoolean(FOR_DEFAULT, forDefault)
            fragment.arguments = bundle

            return fragment
        }
    }
}