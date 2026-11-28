package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.firebase.firestore.IgnoreExtraProperties
import java.time.LocalDate
import java.time.Month

enum class NewYearGlobalMode(
    val code: String,
    val title: String,
    val subtitle: String
) {
    AUTO(
        code = "AUTO",
        title = "Авто (1 дек – 15 янв)",
        subtitle = "Включается автоматически для всех студентов с 1 декабря по 15 января"
    ),
    FORCE_ON(
        code = "FORCE_ON",
        title = "Включить для всех сейчас",
        subtitle = "Досрочный запуск новогоднего обновления для всех пользователей"
    ),
    FORCE_OFF(
        code = "FORCE_OFF",
        title = "Отключить у всех",
        subtitle = "Принудительно скрывает новогоднее обновление у всех студентов"
    );

    companion object {
        fun fromCode(raw: String?): NewYearGlobalMode {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.code == normalized } ?: AUTO
        }
    }
}

@Keep
@IgnoreExtraProperties
@Immutable
data class NewYearConfigData(
    val mode: String = NewYearGlobalMode.AUTO.code,
    val updatedByUid: String = "",
    val updatedByName: String = "",
    val updatedAtEpochMs: Long = 0L
) {
    val modeEnum: NewYearGlobalMode
        get() = NewYearGlobalMode.fromCode(mode)
}

@Immutable
data class NewYearSeasonState(
    val globalMode: NewYearGlobalMode = NewYearGlobalMode.AUTO,
    val isPersonalPreviewEnabled: Boolean = false,
    val canUsePersonalPreview: Boolean = false,
    val canManageGlobalMode: Boolean = false,
    val isSnowEffectsUserEnabled: Boolean = true,
    val isWithinCalendarWindow: Boolean = false,
    val updatedByName: String = "",
    val updatedAtEpochMs: Long = 0L
) {
    val isGloballyActive: Boolean
        get() = when (globalMode) {
            NewYearGlobalMode.FORCE_ON -> true
            NewYearGlobalMode.FORCE_OFF -> false
            NewYearGlobalMode.AUTO -> isWithinCalendarWindow
        }

    val isActiveForCurrentUser: Boolean
        get() = (canUsePersonalPreview && isPersonalPreviewEnabled) || isGloballyActive

    val shouldShowAtmosphericOverlay: Boolean
        get() = isActiveForCurrentUser && isSnowEffectsUserEnabled

    val effectiveStatusLabel: String
        get() = when {
            canUsePersonalPreview && isPersonalPreviewEnabled && !isGloballyActive -> "ПРЕДПРОСМОТР"
            globalMode == NewYearGlobalMode.FORCE_ON -> "ВКЛ ДЛЯ ВСЕХ"
            globalMode == NewYearGlobalMode.FORCE_OFF -> "ОТКЛ ВРУЧНУЮ"
            isWithinCalendarWindow -> "АКТИВНО • ЗИМА"
            else -> "С 1 ДЕК ПО 15 ЯНВ"
        }
}

object NewYearSeasonHelper {
    fun isWithinCalendarWindow(date: LocalDate = LocalDate.now()): Boolean {
        return (date.month == Month.DECEMBER && date.dayOfMonth >= 1) ||
            (date.month == Month.JANUARY && date.dayOfMonth <= 15)
    }

    fun getSplashGreeting(date: LocalDate = LocalDate.now()): Pair<String, String> {
        return if (date.month == Month.JANUARY && date.dayOfMonth <= 15) {
            "С Новым годом!" to "Успехов и ярких открытий в новом семестре"
        } else {
            "С наступающим Новым годом!" to "Волшебного настроения в ХБ Калинковичи"
        }
    }
}
