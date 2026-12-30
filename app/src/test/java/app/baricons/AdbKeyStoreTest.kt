package app.baricons

import app.baricons.adb.AdbKeyStore
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.KeyPairGenerator
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class AdbKeyStoreTest {
    @Test fun `self-signed X509 certificate parses and verifies with its own public key`() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val kp = kpg.generateKeyPair()
        val der = AdbKeyStore.buildSelfSignedX509(kp.public, kp.private, "BarIcons")
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        cert.verify(kp.public)
        assertEquals("CN=BarIcons", cert.subjectX500Principal.name)
    }
}
