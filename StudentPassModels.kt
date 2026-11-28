package com.example.data.model

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.firebase.firestore.IgnoreExtraProperties

const val OFFICIAL_COLLEGE_NAME = "УО «Калинковичский государственный колледж хлебопродуктов»"
const val UNCONNECTED_TURNSTILE_PROVIDER_ID = "unconnected"

enum class PassCardDesign(
    val code: String,
    val title: String,
    val subtitle: String,
    val gradientHexes: List<Long>,
    val glassTintHex: Long,
    val accentHex: Long,
    val secondaryAccentHex: Long,
    val isLightCard: Boolean = false,
    val isSeasonalNewYear: Boolean = false
) {
    CYBER_NEON(
        code = "CYBER_NEON",
        title = "Кибер-неон",
        subtitle = "Тёмный сапфир • Неон-голубой",
        gradientHexes = listOf(0xFF071126L, 0xFF0E1F3DL, 0xFF0B2F4AL),
        glassTintHex = 0xFF38BDF8L,
        accentHex = 0xFF38BDF8L,
        secondaryAccentHex = 0xFF2DD4BFL
    ),
    AURORA_NEON(
        code = "AURORA_NEON",
        title = "Северное сияние",
        subtitle = "Глубокий тил • Бирюзовый неон",
        gradientHexes = listOf(0xFF041D22L, 0xFF08333BL, 0xFF0B4F54L),
        glassTintHex = 0xFF2DD4BFL,
        accentHex = 0xFF2DD4BFL,
        secondaryAccentHex = 0xFF67E8F9L
    ),
    COBALT_PRISM(
        code = "COBALT_PRISM",
        title = "Кобальтовая призма",
        subtitle = "Сапфировое стекло • Электрик",
        gradientHexes = listOf(0xFF0D1538L, 0xFF17275CL, 0xFF1E3A8AL),
        glassTintHex = 0xFF60A5FAL,
        accentHex = 0xFF60A5FAL,
        secondaryAccentHex = 0xFF818CF8L
    ),
    GRAPHITE_GLASS(
        code = "GRAPHITE_GLASS",
        title = "Графитовое стекло",
        subtitle = "Дымчатый графит • Ледяной контур",
        gradientHexes = listOf(0xFF0F131AL, 0xFF1A212DL, 0xFF242E3EL),
        glassTintHex = 0xFF94A3B8L,
        accentHex = 0xFF7DD3FCL,
        secondaryAccentHex = 0xFFE2E8F0L
    ),
    ULTRAVIOLET(
        code = "ULTRAVIOLET",
        title = "Ультрафиолет",
        subtitle = "Космический аметист • Неон",
        gradientHexes = listOf(0xFF160E2EL, 0xFF25164DL, 0xFF1A2552L),
        glassTintHex = 0xFFA78BFAL,
        accentHex = 0xFFC084FCL,
        secondaryAccentHex = 0xFF38BDF8L
    ),
    EMERALD_SYNTH(
        code = "EMERALD_SYNTH",
        title = "Изумрудный синтез",
        subtitle = "Ночной малахит • Лайм-неон",
        gradientHexes = listOf(0xFF042118L, 0xFF063D2BL, 0xFF0D3138L),
        glassTintHex = 0xFF34D399L,
        accentHex = 0xFF34D399L,
        secondaryAccentHex = 0xFF5EEAD4L
    ),
    SOLAR_TITAN(
        code = "SOLAR_TITAN",
        title = "Закатный титан",
        subtitle = "Тёмный титан • Янтарный неон",
        gradientHexes = listOf(0xFF16131EL, 0xFF2A1D29L, 0xFF3B2420L),
        glassTintHex = 0xFFFBBF24L,
        accentHex = 0xFFF59E0BL,
        secondaryAccentHex = 0xFFFB7185L
    ),
    FROST_PLATINUM(
        code = "FROST_PLATINUM",
        title = "Ледяная платина",
        subtitle = "Матовое стекло • Холодный хром",
        gradientHexes = listOf(0xFFE0ECFFL, 0xFFF1F7FFL, 0xFFCCDFEDL),
        glassTintHex = 0xFFFFFFFFL,
        accentHex = 0xFF0284C7L,
        secondaryAccentHex = 0xFF0D9488L,
        isLightCard = true
    ),
    NEW_YEAR_FROST(
        code = "NEW_YEAR_FROST",
        title = "Морозный кристалл",
        subtitle = "Зимнее стекло • Серебряный иней",
        gradientHexes = listOf(0xFF061529L, 0xFF0D2B4EL, 0xFF153E6BL),
        glassTintHex = 0xFFBAE6FDL,
        accentHex = 0xFF7DD3FCL,
        secondaryAccentHex = 0xFFFDE68AL,
        isSeasonalNewYear = true
    ),
    NEW_YEAR_GOLD(
        code = "NEW_YEAR_GOLD",
        title = "Полночь и золото",
        subtitle = "Хвойный изумруд • Шампань-золото",
        gradientHexes = listOf(0xFF051A14L, 0xFF0B2F24L, 0xFF1B2418L),
        glassTintHex = 0xFFFBBF24L,
        accentHex = 0xFFFCD34DL,
        secondaryAccentHex = 0xFF34D399L,
        isSeasonalNewYear = true
    );

    companion object {
        fun fromCode(raw: String?): PassCardDesign {
            return when (val normalized = raw?.trim()?.uppercase().orEmpty()) {
                "NAVY_CYBER" -> CYBER_NEON
                "GRAPHITE_CARBON" -> GRAPHITE_GLASS
                "AURORA_TEAL" -> AURORA_NEON
                "ROYAL_CHROME" -> COBALT_PRISM
                "EMERALD_GLASS" -> EMERALD_SYNTH
                "PLATINUM_LIGHT" -> FROST_PLATINUM
                else -> entries.firstOrNull { it.code == normalized } ?: CYBER_NEON
            }
        }
    }
}

enum class StudentPassStatus(
    val code: String,
    val title: String,
    val shortBadge: String,
    val summary: String
) {
    NOT_LINKED(
        code = "NOT_LINKED",
        title = "Не добавлен",
        shortBadge = "Не привязан",
        summary = "Нажмите «Добавить пропуск» и поднесите ваш пластиковый студенческий пропуск к задней стороне телефона."
    ),
    SCANNED_NFC_CARD(
        code = "SCANNED_NFC_CARD",
        title = "Карта считана по NFC",
        shortBadge = "Карта NFC",
        summary = "Физический пропуск считан и привязан к вашему аккаунту (серийный UID сохранён). Для открытия турникета без пластиковой карты требуется официальная интеграция с СКУД колледжа или системный Secure Element кошелька."
    ),
    PENDING_VERIFICATION(
        code = "PENDING_VERIFICATION",
        title = "Ожидает подтверждения",
        shortBadge = "На проверке",
        summary = "Заявка привязана к вашему аккаунту и ожидает проверки администрацией колледжа."
    ),
    VERIFIED_AWAITING_INTEGRATION(
        code = "VERIFIED_AWAITING_INTEGRATION",
        title = "Подтверждён (СКУД не подключена)",
        shortBadge = "Ожидает СКУД",
        summary = "Личность подтверждена администрацией, но проход через турникеты колледжа ещё не подключён к серверному API/SDK СКУД."
    ),
    ACTIVE(
        code = "ACTIVE",
        title = "Пропуск активен",
        shortBadge = "Активен",
        summary = "Официальный мобильный идентификатор подключён к системе контроля доступа колледжа."
    ),
    REVOKED(
        code = "REVOKED",
        title = "Пропуск отозван",
        shortBadge = "Отозван",
        summary = "Действие цифрового пропуска остановлено администрацией колледжа."
    ),
    REJECTED(
        code = "REJECTED",
        title = "Заявка отклонена",
        shortBadge = "Отклонён",
        summary = "Запрос не прошёл проверку. Ознакомьтесь с комментарием администрации."
    );

    companion object {
        fun fromCode(raw: String?): StudentPassStatus {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.code == normalized } ?: NOT_LINKED
        }
    }
}

enum class PassIntegrationChannel(
    val code: String,
    val title: String,
    val subtitle: String,
    val requirementsNote: String
) {
    COLLEGE_SYSTEM(
        code = "COLLEGE_SYSTEM",
        title = "Через официальную систему колледжа",
        subtitle = "Привязка учётной записи студента к реестру пропусков колледжа",
        requirementsNote = "Требует интеграции приложения с базой данных студентов и системой СКУД колледжа."
    ),
    DIGITAL_WALLET(
        code = "DIGITAL_WALLET",
        title = "Интеграция с цифровым кошельком",
        subtitle = "Honor Wallet / Google Wallet через официальный провайдер карт",
        requirementsNote = "Пластиковая карта с защищённым чипом не клонируется сканированием; эмуляция защищённых карт возможна только через системный Secure Element или официальное соглашение с колледжем."
    ),
    TURNSTILE_SDK(
        code = "TURNSTILE_SDK",
        title = "Официальный SDK / API турникетов",
        subtitle = "Мобильный проход через разрешённый провайдер СКУД (BLE / QR / HCE)",
        requirementsNote = "Требует официального SDK производителя турникетов и выпущенного криптографического токена доступа на сервере."
    ),
    ADMIN_VERIFICATION(
        code = "ADMIN_VERIFICATION",
        title = "Подтверждение личности администрацией",
        subtitle = "Подтверждение статуса студента в деканате/админ-панели",
        requirementsNote = "Администратор колледжа проверяет личность студента и при наличии реестра назначает официальный номер пропуска."
    );

    companion object {
        fun fromCode(raw: String?): PassIntegrationChannel {
            val normalized = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.code == normalized } ?: COLLEGE_SYSTEM
        }
    }
}

@Keep
@IgnoreExtraProperties
@Immutable
data class StudentPassRecord(
    val userId: String = "",
    val fullName: String = "",
    val groupName: String = "",
    val collegeName: String = OFFICIAL_COLLEGE_NAME,
    val officialPassNumber: String = "",
    val cardUid: String = "",
    val cardUidKey: String = "",
    val cardTech: String = "",
    val cardDesignId: String = PassCardDesign.CYBER_NEON.code,
    val status: String = StudentPassStatus.NOT_LINKED.code,
    val preferredChannel: String = PassIntegrationChannel.COLLEGE_SYSTEM.code,
    val providerId: String = UNCONNECTED_TURNSTILE_PROVIDER_ID,
    val turnstileIntegrationReady: Boolean = false,
    val credentialRefId: String = "",
    val requestNote: String = "",
    val reviewComment: String = "",
    val reviewedByUid: String = "",
    val reviewedByName: String = "",
    val requestedAtEpochMs: Long = 0L,
    val reviewedAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
) {
    val statusEnum: StudentPassStatus
        get() = StudentPassStatus.fromCode(status)

    val channelEnum: PassIntegrationChannel
        get() = PassIntegrationChannel.fromCode(preferredChannel)

    val designEnum: PassCardDesign
        get() = PassCardDesign.fromCode(cardDesignId)

    val isOfficiallyActiveForTurnstile: Boolean
        get() = statusEnum == StudentPassStatus.ACTIVE &&
            turnstileIntegrationReady &&
            providerId.isNotBlank() &&
            providerId != UNCONNECTED_TURNSTILE_PROVIDER_ID &&
            credentialRefId.isNotBlank()

    fun resolvedStatusForDisplay(): StudentPassStatus {
        val raw = statusEnum
        return if (raw == StudentPassStatus.ACTIVE && !isOfficiallyActiveForTurnstile) {
            StudentPassStatus.VERIFIED_AWAITING_INTEGRATION
        } else {
            raw
        }
    }

    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "userId" to userId,
        "fullName" to fullName.take(140),
        "groupName" to groupName.take(64),
        "collegeName" to collegeName.ifBlank { OFFICIAL_COLLEGE_NAME }.take(160),
        "officialPassNumber" to officialPassNumber.take(64),
        "cardUid" to cardUid.take(64),
        "cardUidKey" to cardUidKey.take(64),
        "cardTech" to cardTech.take(120),
        "cardDesignId" to designEnum.code,
        "status" to statusEnum.code,
        "preferredChannel" to channelEnum.code,
        "providerId" to providerId.ifBlank { UNCONNECTED_TURNSTILE_PROVIDER_ID }.take(64),
        "turnstileIntegrationReady" to turnstileIntegrationReady,
        "credentialRefId" to credentialRefId.take(128),
        "requestNote" to requestNote.take(400),
        "reviewComment" to reviewComment.take(400),
        "reviewedByUid" to reviewedByUid.take(128),
        "reviewedByName" to reviewedByName.take(120),
        "requestedAtEpochMs" to requestedAtEpochMs.coerceAtLeast(0L),
        "reviewedAtEpochMs" to reviewedAtEpochMs.coerceAtLeast(0L),
        "updatedAtEpochMs" to updatedAtEpochMs.coerceAtLeast(0L)
    )

    companion object {
        fun fromMap(docId: String, data: Map<String, Any>): StudentPassRecord {
            return StudentPassRecord(
                userId = (data["userId"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
                fullName = data["fullName"] as? String ?: "",
                groupName = data["groupName"] as? String ?: "",
                collegeName = (data["collegeName"] as? String)?.takeIf { it.isNotBlank() } ?: OFFICIAL_COLLEGE_NAME,
                officialPassNumber = data["officialPassNumber"] as? String ?: "",
                cardUid = data["cardUid"] as? String ?: "",
                cardUidKey = data["cardUidKey"] as? String ?: "",
                cardTech = data["cardTech"] as? String ?: "",
                cardDesignId = PassCardDesign.fromCode(data["cardDesignId"] as? String).code,
                status = data["status"] as? String ?: StudentPassStatus.NOT_LINKED.code,
                preferredChannel = data["preferredChannel"] as? String ?: PassIntegrationChannel.COLLEGE_SYSTEM.code,
                providerId = (data["providerId"] as? String)?.takeIf { it.isNotBlank() } ?: UNCONNECTED_TURNSTILE_PROVIDER_ID,
                turnstileIntegrationReady = data["turnstileIntegrationReady"] as? Boolean ?: false,
                credentialRefId = data["credentialRefId"] as? String ?: "",
                requestNote = data["requestNote"] as? String ?: "",
                reviewComment = data["reviewComment"] as? String ?: "",
                reviewedByUid = data["reviewedByUid"] as? String ?: "",
                reviewedByName = data["reviewedByName"] as? String ?: "",
                requestedAtEpochMs = (data["requestedAtEpochMs"] as? Number)?.toLong() ?: 0L,
                reviewedAtEpochMs = (data["reviewedAtEpochMs"] as? Number)?.toLong() ?: 0L,
                updatedAtEpochMs = (data["updatedAtEpochMs"] as? Number)?.toLong() ?: 0L
            )
        }
    }
}
