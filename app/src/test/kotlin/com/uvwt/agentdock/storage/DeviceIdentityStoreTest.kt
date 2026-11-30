package com.uvwt.agentdock.storage

import android.content.SharedPreferences
import com.uvwt.agentdock.bridge.OFFICIAL_NEXUS_ENDPOINT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceIdentityStoreTest {
    @Test
    fun endpointDefaultsToOfficialAndPersistsCustomSelfHostedOrigin() {
        val prefs = InMemorySharedPreferences()
        val store = DeviceIdentityStore(
            preferences = prefs,
            defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
            allowInsecureHttp = false,
        )

        assertEquals(OFFICIAL_NEXUS_ENDPOINT, store.nexusEndpoint)
        assertNull(store.customNexusEndpoint)

        store.nexusEndpoint = "https://SELFHOSTED.NEXUSDOCK.CO/"
        assertEquals("https://selfhosted.nexusdock.co", store.nexusEndpoint)
        assertEquals("https://selfhosted.nexusdock.co", store.customNexusEndpoint)

        val reloaded = DeviceIdentityStore(
            preferences = prefs,
            defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
            allowInsecureHttp = false,
        )
        assertEquals("https://selfhosted.nexusdock.co", reloaded.nexusEndpoint)
        assertEquals("https://selfhosted.nexusdock.co", reloaded.customNexusEndpoint)

        // 写回官方默认地址时清除自定义覆盖，回到默认状态。
        reloaded.nexusEndpoint = "https://mcp.nexusdock.co/"
        assertEquals(OFFICIAL_NEXUS_ENDPOINT, reloaded.nexusEndpoint)
        assertNull(reloaded.customNexusEndpoint)
    }

    @Test
    fun clearPairingClearsNodeIdAndPreservesEndpointByDefault() {
        val prefs = InMemorySharedPreferences()
        val store = DeviceIdentityStore(
            preferences = prefs,
            defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
            allowInsecureHttp = false,
        )

        store.nodeId = "node_selfhosted_1"
        store.nexusEndpoint = "https://selfhosted.nexusdock.co"

        store.clearPairing()
        assertNull(store.nodeId)
        assertEquals("https://selfhosted.nexusdock.co", store.nexusEndpoint)

        store.nodeId = "node_selfhosted_2"
        store.clearPairing(resetEndpoint = true)
        assertNull(store.nodeId)
        assertEquals(OFFICIAL_NEXUS_ENDPOINT, store.nexusEndpoint)
        assertNull(store.customNexusEndpoint)
    }

    @Test
    fun resetAndReleaseValidationRejectInsecureEndpoint() {
        val prefs = InMemorySharedPreferences()
        val debugStore = DeviceIdentityStore(
            preferences = prefs,
            defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
            allowInsecureHttp = true,
        )
        debugStore.nexusEndpoint = "http://192.168.1.50:8787"
        assertEquals("http://192.168.1.50:8787", debugStore.nexusEndpoint)

        // 模拟同一持久化数据在 Release 规则下读取时，不合法的明文地址安全回退官方默认。
        val releaseStore = DeviceIdentityStore(
            preferences = prefs,
            defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
            allowInsecureHttp = false,
        )
        assertEquals(OFFICIAL_NEXUS_ENDPOINT, releaseStore.nexusEndpoint)
        assertNull(releaseStore.customNexusEndpoint)

        assertThrows(IllegalArgumentException::class.java) {
            releaseStore.nexusEndpoint = "http://192.168.1.50:8787"
        }

        debugStore.resetNexusEndpoint()
        assertEquals(OFFICIAL_NEXUS_ENDPOINT, debugStore.nexusEndpoint)
        assertNull(debugStore.customNexusEndpoint)
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val values = linkedMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(key: String?, defValue: String?): String? =
        (values[key] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (values[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = linkedMapOf<String, Any?>()
        private val removed = linkedSetOf<String>()
        private var clearAll = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = value
            }
        }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = values?.toSet()
            }
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = value
            }
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = value
            }
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = value
            }
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                pending[key] = value
            }
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                pending.remove(key)
                removed.add(key)
            }
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearAll = true
            pending.clear()
            removed.clear()
        }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            if (clearAll) {
                values.clear()
            }
            removed.forEach(values::remove)
            pending.forEach { (k, v) ->
                if (v == null) values.remove(k) else values[k] = v
            }
        }
    }

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit
}
