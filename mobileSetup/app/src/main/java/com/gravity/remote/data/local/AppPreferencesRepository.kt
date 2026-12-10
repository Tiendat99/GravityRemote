package com.gravity.remote.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gravity.remote.data.model.AppSettings
import com.gravity.remote.data.model.PcProfile
import com.gravity.remote.data.model.WorkspaceSessionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom

private val Context.gravityDataStore: DataStore<Preferences> by preferencesDataStore(name = "gravity_remote_store")

class AppPreferencesRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val keyProfiles = stringPreferencesKey("pc_profiles_json")
    private val keyActivePcId = stringPreferencesKey("active_pc_id")
    private val keySettings = stringPreferencesKey("app_settings_json")
    private val keyWorkspaceState = stringPreferencesKey("last_workspace_state_json")
    private val keyMobileIrohSeedHex = stringPreferencesKey("mobile_iroh_seed_hex")

    val profilesFlow: Flow<List<PcProfile>> = context.gravityDataStore.data
        .map { it[keyProfiles] }
        .distinctUntilChanged()
        .map { decodeProfiles(it) }

    val activePcIdFlow: Flow<String?> = context.gravityDataStore.data
        .map { it[keyActivePcId] }
        .distinctUntilChanged()

    val workspaceStateFlow: Flow<WorkspaceSessionState> = context.gravityDataStore.data
        .map { it[keyWorkspaceState] }
        .distinctUntilChanged()
        .map { raw ->
            if (raw.isNullOrBlank()) WorkspaceSessionState()
            else runCatching { json.decodeFromString<WorkspaceSessionState>(raw) }
                .getOrElse { WorkspaceSessionState() }
        }

    val settingsFlow: Flow<AppSettings> = context.gravityDataStore.data
        .map { it[keySettings] }
        .distinctUntilChanged()
        .map { raw ->
            if (raw.isNullOrBlank()) AppSettings()
            else runCatching { json.decodeFromString<AppSettings>(raw) }.getOrElse { AppSettings() }
        }

    suspend fun getProfilesOnce(): List<PcProfile> = profilesFlow.first()

    suspend fun getSettingsOnce(): AppSettings = settingsFlow.first()

    suspend fun getWorkspaceStateOnce(): WorkspaceSessionState = workspaceStateFlow.first()

    suspend fun updateWorkspaceState(transform: (WorkspaceSessionState) -> WorkspaceSessionState) {
        context.gravityDataStore.edit { prefs ->
            val cur = prefs[keyWorkspaceState]?.let {
                runCatching { json.decodeFromString<WorkspaceSessionState>(it) }.getOrNull()
            } ?: WorkspaceSessionState()
            val next = transform(cur)
            prefs[keyWorkspaceState] = json.encodeToString(next)
            if (next.lastActivePcId != null) {
                prefs[keyActivePcId] = next.lastActivePcId
            }
        }
    }

    suspend fun setActivePcId(pcId: String?) {
        context.gravityDataStore.edit { prefs ->
            if (pcId == null) prefs.remove(keyActivePcId)
            else prefs[keyActivePcId] = pcId
        }
    }

    suspend fun upsertProfile(profile: PcProfile) {
        context.gravityDataStore.edit { prefs ->
            val current = decodeProfiles(prefs[keyProfiles]).toMutableList()
            val idx = current.indexOfFirst {
                it.id == profile.id || (it.hostName.equals(profile.hostName, true) && it.port == profile.port)
            }
            if (idx >= 0) current[idx] = profile else current.add(0, profile)
            prefs[keyProfiles] = encodeProfiles(current)
        }
    }

    suspend fun removeProfile(pcId: String) {
        context.gravityDataStore.edit { prefs ->
            val current = decodeProfiles(prefs[keyProfiles]).filterNot { it.id == pcId }
            prefs[keyProfiles] = encodeProfiles(current)
            if (prefs[keyActivePcId] == pcId) {
                if (current.isNotEmpty()) prefs[keyActivePcId] = current.first().id
                else prefs.remove(keyActivePcId)
            }
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.gravityDataStore.edit { prefs ->
            val cur = prefs[keySettings]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            prefs[keySettings] = json.encodeToString(transform(cur))
        }
    }

    suspend fun getOrCreateMobileIrohSeed32(): ByteArray {
        val currentHex = context.gravityDataStore.data.first()[keyMobileIrohSeedHex]
            ?.let { CryptoTokenVault.decrypt(it) }
            ?.trim()
        val parsed = currentHex?.takeIf { it.length == 64 }?.let(::hexToBytesOrNull)
        if (parsed != null && parsed.size == 32) return parsed

        val generated = ByteArray(32)
        SecureRandom().nextBytes(generated)
        val hex = generated.joinToString("") { "%02x".format(it) }
        val sealed = CryptoTokenVault.encrypt(hex)
        context.gravityDataStore.edit { prefs ->
            prefs[keyMobileIrohSeedHex] = sealed
        }
        return generated
    }

    private fun hexToBytesOrNull(hex: String): ByteArray? = runCatching {
        ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }.getOrNull()

    private fun decodeProfiles(raw: String?): List<PcProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        val list = runCatching { json.decodeFromString<List<PcProfile>>(raw) }.getOrElse { emptyList() }
        return list.map {
            it.copy(
                accessToken = CryptoTokenVault.decrypt(it.accessToken),
                refreshToken = CryptoTokenVault.decrypt(it.refreshToken),
            )
        }
    }

    private fun encodeProfiles(list: List<PcProfile>): String {
        val sealed = list.map {
            it.copy(
                accessToken = CryptoTokenVault.encrypt(it.accessToken),
                refreshToken = CryptoTokenVault.encrypt(it.refreshToken),
            )
        }
        return json.encodeToString(sealed)
    }
}
