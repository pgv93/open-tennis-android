package ru.opentennisclub.crm

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import java.util.concurrent.Executors

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        if (WidgetStore.isDynamicTheme(this)) {
            DynamicColors.applyToActivityIfAvailable(this)
        }
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        setContentView(R.layout.activity_widget_config)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val etToken = findViewById<TextInputEditText>(R.id.etToken)
        val rgThemeMode = findViewById<RadioGroup>(R.id.rgThemeMode)
        val rbDynamic = findViewById<MaterialRadioButton>(R.id.rbThemeDynamic)
        val rbBrand = findViewById<MaterialRadioButton>(R.id.rbThemeBrand)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)
        val btnSave = findViewById<MaterialButton>(R.id.btnSave)
        val btnOpenCrm = findViewById<MaterialButton>(R.id.btnOpenCrm)

        val saved = WidgetStore.getToken(this)
        if (saved.isNotBlank()) etToken.setText(saved)

        if (WidgetStore.isDynamicTheme(this)) {
            rbDynamic.isChecked = true
        } else {
            rbBrand.isChecked = true
        }

        // Apply theme switch live to widgets immediately when user toggles if token is already saved
        rgThemeMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = if (checkedId == R.id.rbThemeBrand) {
                WidgetStore.THEME_BRAND
            } else {
                WidgetStore.THEME_DYNAMIC
            }
            WidgetStore.saveThemeMode(this, mode)
            if (WidgetStore.getToken(this).isNotBlank()) {
                WidgetRenderer.updateAllWidgets(this)
            }
        }

        btnOpenCrm.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }

        btnSave.setOnClickListener {
            val selectedMode = if (rbBrand.isChecked) {
                WidgetStore.THEME_BRAND
            } else {
                WidgetStore.THEME_DYNAMIC
            }
            WidgetStore.saveThemeMode(this, selectedMode)

            val token = WidgetStore.extractToken(etToken.text?.toString().orEmpty())
            if (token.length < 16) {
                tvStatus.visibility = View.VISIBLE
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.otc_red))
                tvStatus.text = "Введите корректный токен (32 символа) или полную ссылку API"
                return@setOnClickListener
            }

            btnSave.isEnabled = false
            tvStatus.visibility = View.VISIBLE
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.widget_muted))
            tvStatus.text = "Проверяем подключение к opentennis-club.ru..."

            executor.execute {
                val res = WidgetApiClient.fetchRawJson(token)
                runOnUiThread {
                    btnSave.isEnabled = true
                    res.onSuccess { raw ->
                        WidgetStore.saveToken(this, token)
                        WidgetStore.saveCachedJson(this, raw, offline = false)
                        WidgetSyncWorker.schedulePeriodic(this)
                        val parsedForTimer = WidgetApiClient.parsePayload(raw)
                        if (parsedForTimer != null) WidgetSyncWorker.scheduleNextExpiryTrigger(this, parsedForTimer)
                        WidgetRenderer.updateAllWidgets(this)

                        val parsed = WidgetApiClient.parsePayload(raw)
                        val roleRu = when (parsed?.userRole) {
                            "admin" -> "Админ"
                            "manager" -> "Менеджер"
                            else -> "Тренер"
                        }
                        val themeRu = if (selectedMode == WidgetStore.THEME_DYNAMIC) "Material You" else "Фирменный синий"
                        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.otc_green))
                        tvStatus.text = "Подключено: ${parsed?.userFullName ?: "OK"} ($roleRu) · $themeRu"

                        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                            setResult(Activity.RESULT_OK, resultValue)
                            finish()
                        }
                    }.onFailure { err ->
                        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.otc_red))
                        tvStatus.text = err.message ?: "Не удалось подключиться к серверу"
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }
}
