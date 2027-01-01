package org.hyperstarit.keepitapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The app's half of single sign-on: what it sends to the browser, and what it says when that fails. */
class SsoTest {

    @Test
    fun `the challenge is the one the standard gives for its example`() {
        // RFC 7636, appendix B.
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Sso.challengeOf("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun `a verifier is new each time and what the server accepts`() {
        val verifier = Sso.newVerifier()
        assertTrue(verifier, Regex("[A-Za-z0-9_-]{43}").matches(verifier))
        assertNotEquals(verifier, Sso.newVerifier())
    }

    @Test
    fun `the browser is given the challenge and never the verifier`() {
        val verifier = Sso.newVerifier()
        val url = Sso.startUrl("https://notes.example.com/", verifier)
        assertEquals("https://notes.example.com/api/auth/oidc/login?challenge=${Sso.challengeOf(verifier)}", url)
        assertTrue(verifier !in url)
    }

    @Test
    fun `a test build asks to be sent back by its own link`() {
        assertTrue(Sso.startUrl("https://notes.example.com/", "v", dev = true).endsWith("&app=dev"))
        assertTrue("app=" !in Sso.startUrl("https://notes.example.com/", "v", dev = false))
        // These tests are built as the release is, and it keeps the link every server knows.
        assertEquals("keepit", Sso.SCHEME)
    }

    @Test
    fun `every error the server sends has the same sentence as on the web`() {
        val web = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "web/src/auth/ssoError.ts") }.first { it.exists() }.readText()
        val sentences = Regex("""^ {2}(\w+): '(.+)',$""", RegexOption.MULTILINE).findAll(web)
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue("read: $sentences", sentences.size >= 6)
        sentences.forEach { (code, sentence) -> assertEquals(code, sentence, Sso.errorMessage(code)) }
        assertEquals(sentences["failed"], Sso.errorMessage(null))
    }
}
