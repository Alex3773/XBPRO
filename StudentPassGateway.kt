package com.example.data.pass

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.compose.runtime.Immutable
import com.example.data.model.PassIntegrationChannel
import com.example.data.model.StudentPassRecord
import com.example.data.model.StudentPassStatus
import com.example.data.model.UNCONNECTED_TURNSTILE_PROVIDER_ID

@Immutable
data class ScannedNfcPassTag(
    val cardUidDisplay: String,
    val cardUidKey: String,
    val techLabel: String
)

@Immutable
data class DevicePassCapabilities(
    val hasNfcHardware: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val hasHostCardEmulation: Boolean = false
) {
    val summaryLabel: String
        get() = when {
            !hasNfcHardware -> "NFC отсутствует на устройстве — бесконтактное считывание карты недоступно"
            !isNfcEnabled -> "NFC поддерживается, но отключён в настройках телефона"
            hasHostCardEmulation -> "NFC включён, HCE поддерживается (аппаратная готовность)"
            else -> "NFC включён, считывание карт доступно"
        }

    companion object {
        fun inspect(context: Context): DevicePassCapabilities {
            val pm = context.packageManager
            val hasNfc = runCatching { pm.hasSystemFeature(PackageManager.FEATURE_NFC) }.getOrDefault(false)
            val hasHce = runCatching { pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION) }.getOrDefault(false)
            val nfcEnabled = if (hasNfc) {
                runCatching { NfcAdapter.getDefaultAdapter(context)?.isEnabled == true }.getOrDefault(false)
            } else {
                false
            }
            return DevicePassCapabilities(
                hasNfcHardware = hasNfc,
                isNfcEnabled = nfcEnabled,
                hasHostCardEmulation = hasHce
            )
        }

        /**
         * Reads ONLY public tag hardware ID (UID) and supported technology names broadcast by the NFC chip.
         * Never attempts key cracking, brute-force authentication, or sector extraction.
         */
        fun parsePublicTagMetadata(tag: Tag?): ScannedNfcPassTag? {
            if (tag == null) return null
            val rawId = tag.id
            if (rawId == null || rawId.isEmpty()) return null
            val hexParts = rawId.map { byte -> "%02X".format(byte) }
            val displayUid = hexParts.joinToString(":")
            val uidKey = hexParts.joinToString("")
            val readableTechs = tag.techList.mapNotNull { fullName ->
                when (fullName.substringAfterLast('.')) {
                    "IsoDep" -> "ISO-DEP"
                    "MifareClassic" -> "MIFARE Classic"
                    "MifareUltralight" -> "MIFARE Ultralight"
                    "NfcA" -> "NFC-A"
                    "NfcB" -> "NFC-B"
                    "NfcF" -> "NFC-F"
                    "NfcV" -> "NFC-V"
                    "Ndef" -> "NDEF"
                    else -> null
                }
            }.distinct()
            val techLabel = if (readableTechs.isNotEmpty()) {
                readableTechs.joinToString(" / ")
            } else {
                "NFC Tag"
            }
            return ScannedNfcPassTag(
                cardUidDisplay = displayUid,
                cardUidKey = uidKey,
                techLabel = techLabel
            )
        }
    }
}

sealed interface PassProvisioningResult {
    @Immutable
    data class IntegrationRequired(
        val title: String,
        val explanation: String,
        val requiredSteps: List<String>
    ) : PassProvisioningResult

    @Immutable
    data class ReadyForTurnstile(
        val providerName: String,
        val credentialRefId: String
    ) : PassProvisioningResult

    @Immutable
    data class Error(val message: String) : PassProvisioningResult
}

/**
 * Contract for an official college turnstile / SCUD or digital wallet pass provider.
 * Implementations must only issue tokens/sessions provided by an authorized backend or vendor SDK.
 * Never bypass card security, extract secret card keys, or emulate unverified UIDs.
 */
interface TurnstilePassProvider {
    val providerId: String
    val displayName: String
    val isConnectedToCollegeSystem: Boolean
    val supportedChannels: List<PassIntegrationChannel>
    val requiredApprovals: List<String>

    fun checkEligibility(
        passRecord: StudentPassRecord?,
        deviceCapabilities: DevicePassCapabilities
    ): PassProvisioningResult

    fun prepareTurnstileSession(passRecord: StudentPassRecord): PassProvisioningResult
}

object UnconnectedCollegeTurnstileProvider : TurnstilePassProvider {
    override val providerId: String = UNCONNECTED_TURNSTILE_PROVIDER_ID
    override val displayName: String = "Официальная интеграция СКУД не подключена"
    override val isConnectedToCollegeSystem: Boolean = false
    override val supportedChannels: List<PassIntegrationChannel> = PassIntegrationChannel.entries

    override val requiredApprovals: List<String> = listOf(
        "Обычное Android-приложение не имеет аппаратного доступа к Secure Element (в отличие от системного Honor Wallet) и не может эмулировать аппаратный UID или ключи пластиковой карты.",
        "Для прохода по телефону необходимо согласие администрации колледжа и подключение официального SDK/API производителя турникетов (или эмитента кошелька).",
        "После подключения серверной СКУД ваш уже привязанный пропуск получит криптографический профиль доступа."
    )

    override fun checkEligibility(
        passRecord: StudentPassRecord?,
        deviceCapabilities: DevicePassCapabilities
    ): PassProvisioningResult {
        val status = passRecord?.resolvedStatusForDisplay() ?: StudentPassStatus.NOT_LINKED
        return when {
            status == StudentPassStatus.REVOKED -> PassProvisioningResult.Error(
                "Пропуск отозван администрацией колледжа. Обратитесь в деканат или администрацию."
            )
            passRecord != null && passRecord.isOfficiallyActiveForTurnstile -> PassProvisioningResult.ReadyForTurnstile(
                providerName = displayName,
                credentialRefId = passRecord.credentialRefId
            )
            else -> PassProvisioningResult.IntegrationRequired(
                title = if (passRecord != null && passRecord.cardUid.isNotBlank()) {
                    "Карта NFC привязана, но проход через турникеты не подключён к СКУД"
                } else {
                    "Цифровой проход через турникеты ещё не подключён к системе колледжа"
                },
                explanation = "Считывание карты по NFC сохраняет публичный серийный номер (UID) в вашем профиле, однако физический турникет требует официального серверного API/SDK СКУД или системного Secure Element.",
                requiredSteps = requiredApprovals
            )
        }
    }

    override fun prepareTurnstileSession(passRecord: StudentPassRecord): PassProvisioningResult {
        if (passRecord.statusEnum == StudentPassStatus.REVOKED) {
            return PassProvisioningResult.Error("Пропуск отозван администрацией и заблокирован для использования.")
        }
        return PassProvisioningResult.IntegrationRequired(
            title = "Пропуск открыт как цифровая карта профиля",
            explanation = "Интеграция с турникетами колледжа (СКУД) ещё не подключена. Приложение честно не имитирует защищённую пластиковую карту, но хранит привязанную карту и готово к подключению СКУД.",
            requiredSteps = requiredApprovals
        )
    }
}
