package app.baricons.adb

import android.content.Context
import androidx.core.content.edit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec

/**
 * Generates and persists the RSA-2048 keypair and self-signed X.509 certificate used for local
 * Wireless Debugging (ADB over TLS). Stored in app-private files so it survives updates and reboots.
 */
class AdbKeyStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("adb", Context.MODE_PRIVATE)
    private val keyFile = File(context.filesDir, "adb_key.pkcs8")
    private val certFile = File(context.filesDir, "adb_cert.der")

    var isPaired: Boolean
        get() = prefs.getBoolean(KEY_PAIRED, false) && keyFile.isFile && certFile.isFile
        set(value) = prefs.edit { putBoolean(KEY_PAIRED, value) }

    @Synchronized
    fun loadOrCreate(): Pair<PrivateKey, Certificate> {
        if (keyFile.isFile && certFile.isFile) {
            runCatching {
                val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certFile.readBytes()))
                return key to cert
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val pair = kpg.generateKeyPair()
        val certDer = buildSelfSignedX509(pair.public, pair.private, "BarIcons")
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer))
        keyFile.writeBytes(pair.private.encoded)
        certFile.writeBytes(certDer)
        return pair.private to cert
    }

    companion object {
        private const val KEY_PAIRED = "paired"

        /**
         * Minimal ASN.1 DER X.509 v3 self-signed certificate (SHA256withRSA), valid 2025-2055.
         * Avoids pulling in extra JCE/BouncyCastle PKIX jars.
         */
        internal fun buildSelfSignedX509(publicKey: PublicKey, privateKey: PrivateKey, cn: String): ByteArray {
            val sha256WithRsa = derSeq(
                derOid(1, 2, 840, 113549, 1, 1, 11), // sha256WithRSAEncryption
                byteArrayOf(0x05, 0x00), // NULL
            )
            val serial = BigInteger(62, SecureRandom()).abs().add(BigInteger.ONE)
            val name = derSeq(
                derSet(
                    derSeq(
                        derOid(2, 5, 4, 3), // commonName
                        derTag(0x0C, cn.toByteArray(Charsets.UTF_8)), // UTF8String
                    ),
                ),
            )
            val validity = derSeq(
                derTag(0x17, "250101000000Z".toByteArray(Charsets.US_ASCII)), // UTCTime
                derTag(0x18, "20550101000000Z".toByteArray(Charsets.US_ASCII)), // GeneralizedTime
            )
            val tbs = derSeq(
                derTag(0xA0, derInt(BigInteger.valueOf(2))), // [0] EXPLICIT v3
                derInt(serial),
                sha256WithRsa,
                name,
                validity,
                name,
                publicKey.encoded, // SubjectPublicKeyInfo is already DER SEQUENCE
            )
            val sig = Signature.getInstance("SHA256withRSA").run {
                initSign(privateKey)
                update(tbs)
                sign()
            }
            return derSeq(tbs, sha256WithRsa, derBitString(sig))
        }

        private fun derTag(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val len = content.size
            when {
                len < 0x80 -> out.write(len)
                len < 0x100 -> {
                    out.write(0x81)
                    out.write(len)
                }
                else -> {
                    out.write(0x82)
                    out.write((len shr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
            }
            out.write(content)
            return out.toByteArray()
        }

        private fun derSeq(vararg parts: ByteArray): ByteArray = derTag(0x30, concat(*parts))
        private fun derSet(vararg parts: ByteArray): ByteArray = derTag(0x31, concat(*parts))
        private fun derInt(v: BigInteger): ByteArray = derTag(0x02, v.toByteArray())
        private fun derBitString(bytes: ByteArray): ByteArray = derTag(0x03, byteArrayOf(0x00) + bytes)

        private fun derOid(vararg arcs: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(arcs[0] * 40 + arcs[1])
            for (i in 2 until arcs.size) {
                var v = arcs[i]
                val buf = ByteArray(5)
                var pos = 5
                buf[--pos] = (v and 0x7F).toByte()
                v = v ushr 7
                while (v > 0) {
                    buf[--pos] = ((v and 0x7F) or 0x80).toByte()
                    v = v ushr 7
                }
                out.write(buf, pos, 5 - pos)
            }
            return derTag(0x06, out.toByteArray())
        }

        private fun concat(vararg parts: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            parts.forEach(out::write)
            return out.toByteArray()
        }
    }
}
