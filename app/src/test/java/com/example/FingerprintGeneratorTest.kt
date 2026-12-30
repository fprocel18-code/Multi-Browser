package com.example

import com.example.fingerprint.FingerprintGenerator
import com.example.fingerprint.FingerprintScriptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerprintGeneratorTest {

    @Test
    fun `profiles receive distinct storage keys and fingerprint hashes`() {
        val profileA = FingerprintGenerator.createProfile(name = "Trabajo", desktopMode = false)
        val profileB = FingerprintGenerator.createProfile(name = "Personal", desktopMode = true)

        assertNotEquals(profileA.id, profileB.id)
        assertNotEquals(profileA.storageKey, profileB.storageKey)
        assertNotEquals(profileA.fingerprintSeed, profileB.fingerprintSeed)
        assertTrue(profileA.maxTouchPoints > 0)
        assertEquals(0, profileB.maxTouchPoints)
    }

    @Test
    fun `regenerating fingerprint updates hash and seed while keeping profile identity`() {
        val original = FingerprintGenerator.createProfile(name = "Pruebas", desktopMode = false)
        val regenerated = FingerprintGenerator.regenerateFingerprint(original)

        assertEquals(original.id, regenerated.id)
        assertEquals(original.storageKey, regenerated.storageKey)
        assertNotEquals(original.fingerprintSeed, regenerated.fingerprintSeed)
        assertNotEquals(original.fingerprintHash, regenerated.fingerprintHash)
    }

    @Test
    fun `script builder includes fingerprint parameters cleanly`() {
        val profile = FingerprintGenerator.createProfile(name = "Dev", desktopMode = true)
        val script = FingerprintScriptBuilder.buildInjectionScript(profile)

        assertTrue(script.contains(profile.fingerprintHash))
        assertTrue(script.contains(profile.timezoneId))
        assertTrue(script.contains(profile.webglRenderer))
        assertTrue(script.contains("HTMLCanvasElement.prototype.toDataURL"))
    }
}
