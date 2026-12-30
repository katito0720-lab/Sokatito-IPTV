package com.streamvault.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateInstallerVerificationTest {
    private val installed = UpdatePackageIdentity("com.katito.app", "1.3.6", 30, setOf("a", "b"))
    private val hash = "0123456789abcdef".repeat(4)

    private fun allowed(
        name: String = installed.packageName,
        version: String? = "1.3.7",
        code: Long = 31,
        signers: Set<String> = setOf("b", "a")
    ) = UpdatePackageIdentity(name, version, code, signers).canUpgrade(installed, "1.3.7")

    @Test fun requiresExactVersionAndPackageWithIncreasingBuild() {
        assertTrue(allowed())
        assertFalse(allowed(name = "com.katito.app.debug"))
        assertFalse(allowed(version = null))
        assertFalse(allowed(version = "1.3.8"))
        assertFalse(allowed(code = 30))
        assertFalse(allowed(code = 29))
    }

    @Test fun requiresAllAndOnlyCurrentSigningCertificates() {
        assertTrue(allowed(signers = setOf("b", "a")))
        assertFalse(allowed(signers = setOf("a")))
        assertFalse(allowed(signers = setOf("c", "b")))
        assertFalse(allowed(signers = setOf("a", "b", "c")))
        val unsigned = UpdatePackageIdentity(installed.packageName, "1.3.6", 30, emptySet())
        val candidate = UpdatePackageIdentity(installed.packageName, "1.3.7", 31, emptySet())
        assertFalse(candidate.canUpgrade(unsigned, "1.3.7"))
    }

    @Test fun acceptsOnlyMatchingFullSha256IncludingGithubFormat() {
        assertTrue(matchesUpdateDigest(hash, hash))
        assertTrue(matchesUpdateDigest(" sha256:${hash.uppercase()} ", hash))
        assertFalse(matchesUpdateDigest("", hash))
        assertFalse(matchesUpdateDigest(hash.dropLast(1), hash))
        assertFalse(matchesUpdateDigest("sha1:$hash", hash))
        assertFalse(matchesUpdateDigest(hash, "1" + hash.drop(1)))
        assertFalse(matchesUpdateDigest("g".repeat(64), "g".repeat(64)))
    }
}
