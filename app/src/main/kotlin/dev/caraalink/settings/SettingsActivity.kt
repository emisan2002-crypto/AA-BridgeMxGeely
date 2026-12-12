package dev.caraalink.settings

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .replace(android.R.id.content, RootPreferenceFragment())
                .commit()
        }
    }

    class RootPreferenceFragment : PreferenceFragmentCompat() {

        // AA has no mid-session resolution/DPI renegotiation (confirmed --
        // see claude/roadmap.md): the only way a changed setting here takes
        // effect on an already-running AA session is a full reconnect,
        // which CarSession arms dev.caraalink.aa.AaReconnectBus to do.
        private val videoSettingKeys = setOf(
            "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
            "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
            "aa_auto_crop", "video_downscale_720p", "ui_size", "aa_fill_mode",
        )
        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
        private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in videoSettingKeys) {
                updateDpiSummary()
                val reconnect = dev.caraalink.aa.AaReconnectBus.onVideoSettingsChanged
                if (reconnect != null) {
                    Toast.makeText(requireContext(), "Reconectando Android Auto con el nuevo ajuste…", Toast.LENGTH_SHORT).show()
                    // A preset changes several keys at once; reconnect only once, after the last one.
                    handler.removeCallbacksAndMessages(null)
                    handler.postDelayed({ reconnect() }, 800)
                }
            }
        }

        override fun onResume() {
            super.onResume()
            preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(prefsListener)
        }

        override fun onPause() {
            preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            super.onPause()
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(dev.caraalink.R.xml.root_preferences, rootKey)
            updateDpiSummary()
            setUpImageModes()

            findPreference<Preference>("developer_tools")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), dev.caraalink.diagnostics.DeveloperToolsActivity::class.java))
                true
            }
            findPreference<Preference>("car_profiles")?.setOnPreferenceClickListener {
                showCarProfilesDialog()
                true
            }
            findPreference<Preference>("check_for_updates_now")?.setOnPreferenceClickListener {
                dev.caraalink.update.UpdateChecker.checkNow(requireContext(), manual = true)
                true
            }
        }

        /** Image mode presets over the existing resolution and frame rate settings. */
        private fun setUpImageModes() {
            val mode = findPreference<androidx.preference.ListPreference>("image_mode") ?: return
            val downscale = findPreference<androidx.preference.SwitchPreferenceCompat>("video_downscale_720p") ?: return
            val fps = findPreference<androidx.preference.ListPreference>("video_frame_rate") ?: return
            val resolution = findPreference<androidx.preference.ListPreference>("video_resolution_mode") ?: return
            mode.setOnPreferenceChangeListener { _, value ->
                resolution.value = "auto" // a custom resolution would override the preset
                downscale.isChecked = value != "sharp"
                fps.value = if (value == "smooth") "60" else "30"
                true
            }
            // Touching any of them by hand leaves the presets.
            listOf(downscale, fps, resolution).forEach {
                it.setOnPreferenceChangeListener { _, _ -> mode.value = "custom"; true }
            }
            findPreference<androidx.preference.ListPreference>("ui_size")?.setOnPreferenceChangeListener { _, _ ->
                findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.isChecked = true
                true
            }
            findPreference<Preference>("cal_reset")?.setOnPreferenceClickListener {
                AppSettings.CALIBRATION_KEYS.forEach { key ->
                    findPreference<androidx.preference.SeekBarPreference>(key)?.value = 0
                }
                true
            }
        }

        private fun showCarProfilesDialog() {
            val context = requireContext()
            val profiles = CarProfiles.listProfiles(context)
            val items = (profiles + "+ Guardar los ajustes actuales como…").toTypedArray()
            android.app.AlertDialog.Builder(context)
                .setTitle("Perfiles de auto")
                .setItems(items) { _, index ->
                    if (index == profiles.size) {
                        promptSaveProfile()
                    } else {
                        showProfileActionsDialog(profiles[index])
                    }
                }
                .setNegativeButton("Cerrar", null)
                .show()
        }

        private fun promptSaveProfile() {
            val context = requireContext()
            val input = android.widget.EditText(context).apply { hint = "Ejemplo: Mi auto" }
            android.app.AlertDialog.Builder(context)
                .setTitle("Guardar los ajustes como")
                .setView(input)
                .setPositiveButton("Guardar") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        CarProfiles.saveProfile(context, name)
                        Toast.makeText(context, "Se guardó \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        private fun showProfileActionsDialog(name: String) {
            val context = requireContext()
            android.app.AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(arrayOf("Cargar", "Eliminar")) { _, which ->
                    if (which == 0) {
                        CarProfiles.loadProfile(context, name)
                        Toast.makeText(context, "Se cargó \"$name\"; se reconectará si Android Auto está activo", Toast.LENGTH_SHORT).show()
                    } else {
                        CarProfiles.deleteProfile(context, name)
                        Toast.makeText(context, "Se eliminó \"$name\"", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        /**
         * Shows the actual computed density value so the owner can see what's
         * really being sent while calibrating manually -- empirically (not
         * the simple dp=px*density/160 model originally assumed), a HIGHER
         * declared density makes AA's UI look SMALLER on a real car screen,
         * confirmed from live testing. No confirmed correct target value
         * yet, so this doesn't change the formula, just makes the current
         * number visible instead of hidden.
         */
        private fun updateDpiSummary() {
            val context = requireContext()
            val config = dev.caraalink.aa.AaServiceDiscovery.configFromSettings(context)
            findPreference<androidx.preference.SwitchPreferenceCompat>("video_dpi_auto")?.summary =
                "Calcular según la resolución (densidad actual: ${config.density})"
            findPreference<Preference>("video_dpi_manual")?.summary =
                "Solo si la detección automática está desactivada (densidad actual: ${config.density})"
        }
    }
}
