package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID

private val Context.windrigoDataStore by preferencesDataStore(name = "windrigo_prefs")

data class SavedSettings(
    val lastHost: String = "",
    val protocolMode: ProtocolMode = ProtocolMode.AUTO,
    val authInputMode: AuthInputMode = AuthInputMode.CUSTOM_KEY,
    val sensitivity: Float = 1.8f,
    val autoType: Boolean = false,
    val autoReconnect: Boolean = true,
    val rememberPinDefault: Boolean = true,
    val savedProfiles: List<SavedPcProfile> = emptyList()
)

class PreferencesStore(private val context: Context) {

    private val keyHost = stringPreferencesKey("last_host")
    private val keyProtocolMode = stringPreferencesKey("protocol_mode")
    private val keyAuthInputMode = stringPreferencesKey("auth_input_mode")
    private val keySensitivity = floatPreferencesKey("sensitivity")
    private val keyAutoType = booleanPreferencesKey("auto_type")
    private val keyAutoReconnect = booleanPreferencesKey("auto_reconnect")
    private val keyRememberPinDefault = booleanPreferencesKey("remember_pin_default")
    private val keyProfilesJson = stringPreferencesKey("saved_profiles_json")
    private val keyDeviceId = stringPreferencesKey("device_id")
    private val keyDeviceSecret = stringPreferencesKey("device_secret")

    val settingsFlow: Flow<SavedSettings> = context.windrigoDataStore.data.map { prefs ->
        val modeName = prefs[keyProtocolMode]
        val mode = ProtocolMode.entries.firstOrNull { it.name == modeName } ?: ProtocolMode.AUTO
        val authModeName = prefs[keyAuthInputMode]
        val authMode = AuthInputMode.entries.firstOrNull { it.name == authModeName } ?: AuthInputMode.CUSTOM_KEY
        val profiles = parseProfiles(prefs[keyProfilesJson].orEmpty())
        SavedSettings(
            lastHost = prefs[keyHost] ?: profiles.firstOrNull()?.host.orEmpty(),
            protocolMode = mode,
            authInputMode = authMode,
            sensitivity = prefs[keySensitivity] ?: 1.8f,
            autoType = prefs[keyAutoType] ?: false,
            autoReconnect = prefs[keyAutoReconnect] ?: true,
            rememberPinDefault = prefs[keyRememberPinDefault] ?: true,
            savedProfiles = profiles
        )
    }

    /**
     * Returns or generates a cryptographically strong persistent identity for this Android phone,
     * used for first-time PC approval and returning trusted-device authentication.
     */
    suspend fun getOrCreateDeviceIdentity(): DeviceIdentity {
        val current = context.windrigoDataStore.data.first()
        val existingId = current[keyDeviceId]
        val existingSecret = current[keyDeviceSecret]
        val friendlyName = buildDeviceDisplayName()

        if (!existingId.isNullOrBlank() && !existingSecret.isNullOrBlank()) {
            return DeviceIdentity(
                deviceId = existingId,
                deviceSecret = existingSecret,
                deviceName = friendlyName
            )
        }

        val newId = UUID.randomUUID().toString()
        val randomBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val newSecret = randomBytes.joinToString("") { "%02x".format(it) }

        context.windrigoDataStore.edit { prefs ->
            prefs[keyDeviceId] = newId
            prefs[keyDeviceSecret] = newSecret
        }

        return DeviceIdentity(
            deviceId = newId,
            deviceSecret = newSecret,
            deviceName = friendlyName
        )
    }

    suspend fun saveProfileAndConnection(
        profile: SavedPcProfile,
        protocolMode: ProtocolMode,
        rememberPinDefault: Boolean
    ) {
        context.windrigoDataStore.edit { prefs ->
            prefs[keyHost] = profile.host.trim()
            prefs[keyProtocolMode] = protocolMode.name
            prefs[keyAuthInputMode] = profile.preferredAuthMode.name
            prefs[keyRememberPinDefault] = rememberPinDefault

            val current = parseProfiles(prefs[keyProfilesJson].orEmpty()).toMutableList()
            current.removeAll { it.id == profile.id || it.host.equals(profile.host, ignoreCase = true) }
            current.add(0, profile)
            prefs[keyProfilesJson] = serializeProfiles(current.take(8))
        }
    }

    suspend fun removeProfile(profileId: String) {
        context.windrigoDataStore.edit { prefs ->
            val updated = parseProfiles(prefs[keyProfilesJson].orEmpty())
                .filterNot { it.id == profileId }
            prefs[keyProfilesJson] = serializeProfiles(updated)
        }
    }

    suspend fun clearDeviceTokenForHost(host: String) {
        context.windrigoDataStore.edit { prefs ->
            val updated = parseProfiles(prefs[keyProfilesJson].orEmpty()).map { p ->
                if (p.host.equals(host, ignoreCase = true)) {
                    p.copy(isTrustedDevice = false, deviceToken = null)
                } else {
                    p
                }
            }
            prefs[keyProfilesJson] = serializeProfiles(updated)
        }
    }

    suspend fun saveAutoReconnect(enabled: Boolean) {
        context.windrigoDataStore.edit { prefs ->
            prefs[keyAutoReconnect] = enabled
        }
    }

    suspend fun saveSensitivity(value: Float) {
        context.windrigoDataStore.edit { prefs ->
            prefs[keySensitivity] = value.coerceIn(0.5f, 5.0f)
        }
    }

    suspend fun saveAutoType(enabled: Boolean) {
        context.windrigoDataStore.edit { prefs ->
            prefs[keyAutoType] = enabled
        }
    }

    private fun buildDeviceDisplayName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        return when {
            model.isEmpty() -> "Android Phone"
            model.startsWith(manufacturer, ignoreCase = true) -> model
            manufacturer.isNotEmpty() -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            else -> model
        }.take(32)
    }

    private fun parseProfiles(raw: String): List<SavedPcProfile> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val host = obj.optString("host").trim()
                    if (host.isEmpty()) continue
                    val authModeName = obj.optString("preferredAuthMode", AuthInputMode.CUSTOM_KEY.name)
                    val parsedAuthMode = AuthInputMode.entries.firstOrNull { it.name == authModeName }
                        ?: AuthInputMode.CUSTOM_KEY
                    add(
                        SavedPcProfile(
                            id = obj.optString("id", host),
                            name = obj.optString("name", "Windows PC"),
                            host = host,
                            useHttps = obj.optBoolean("useHttps", true),
                            customPort = obj.optInt("customPort", -1).takeIf { it in 1..65535 },
                            rememberedPin = obj.optString("rememberedPin").ifBlank { null },
                            rememberedKey = obj.optString("rememberedKey").ifBlank { null },
                            preferredAuthMode = parsedAuthMode,
                            isTrustedDevice = obj.optBoolean("isTrustedDevice", false),
                            deviceToken = obj.optString("deviceToken").ifBlank { null },
                            lastConnectedAt = obj.optLong("lastConnectedAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.lastConnectedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeProfiles(profiles: List<SavedPcProfile>): String {
        val arr = JSONArray()
        profiles.forEach { p ->
            val obj = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("host", p.host)
                .put("useHttps", p.useHttps)
                .put("customPort", p.customPort ?: -1)
                .put("rememberedPin", p.rememberedPin.orEmpty())
                .put("rememberedKey", p.rememberedKey.orEmpty())
                .put("preferredAuthMode", p.preferredAuthMode.name)
                .put("isTrustedDevice", p.isTrustedDevice)
                .put("deviceToken", p.deviceToken.orEmpty())
                .put("lastConnectedAt", p.lastConnectedAt)
            arr.put(obj)
        }
        return arr.toString()
    }
}
