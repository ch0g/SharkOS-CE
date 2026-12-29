package com.sharkhome.launcher.companion

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/** Hashes and codes both ends of the phone link compute the same way (the phone app has its own copy). */
object CompanionCrypto {
    /** No 0/O, 1/I/L: the code is read off the car's screen and typed on a phone. */
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val CODE_LENGTH = 8

    private val random = SecureRandom()

    fun newCode(): String = (1..CODE_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
    fun newToken(): String = hex(ByteArray(32).also { random.nextBytes(it) })
    fun cleanCode(s: String): String = s.uppercase().filter { it in ALPHABET }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    fun sha256(b: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(b))

    /** The code is stretched first, so someone listening in can't try every code while it is still valid. */
    fun hmac(code: String, message: String): String {
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), "sharkos-pair-1".toByteArray(), 100_000, 256)).encoded
        return hex(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(message.toByteArray()))
    }

    /** Proves the phone's owner can read the car's screen, and that the phone is talking to this car's certificate. */
    fun phoneProof(code: String, certSha: String, nonce: String) = hmac(code, "phone|$certSha|$nonce")
    /** Proves the reply came from the car that showed the code. */
    fun carProof(code: String, certSha: String, token: String) = hmac(code, "car|$certSha|$token")

    fun same(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}

/** The car's own TLS key and certificate. The key never leaves the head unit's keystore; phones pin the certificate when they pair. */
class CompanionIdentity {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun ensure(): X509Certificate {
        (store.getCertificate(ALIAS) as? X509Certificate)?.let { return it }
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
                    // NONE: TLS hashes the handshake itself and asks for a raw signature.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=SharkOS-CE"))
                    .setCertificateSerialNumber(BigInteger.ONE)
                    .setCertificateNotBefore(Date(0))
                    .setCertificateNotAfter(Date(4_102_444_800_000L)) // 2100: phones pin the certificate, so its dates mean nothing
                    .build(),
            )
        }.generateKeyPair()
        return store.getCertificate(ALIAS) as X509Certificate
    }

    val certificate: X509Certificate by lazy { ensure() }
    val fingerprint: String by lazy { CompanionCrypto.sha256(certificate.encoded) }

    fun sslContext(): SSLContext {
        val cert = certificate
        val key = store.getKey(ALIAS, null) as PrivateKey
        val km = object : X509ExtendedKeyManager() {
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?): String? = if (t == "EC") ALIAS else null
            override fun chooseEngineServerAlias(t: String?, i: Array<out Principal>?, e: SSLEngine?): String? = if (t == "EC") ALIAS else null
            override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf(ALIAS)
            override fun getCertificateChain(a: String?) = arrayOf(cert)
            override fun getPrivateKey(a: String?) = key
            override fun getClientAliases(t: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?): String? = null
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(km), null, null) }
    }

    private companion object { const val ALIAS = "sharkos_companion" }
}

data class PairedPhone(val id: String, val name: String, val tokenSha: String, val pairedMs: Long)

/** Paired phones. Only a hash of each phone's token is kept. */
class PairedPhones(ctx: Context) {
    private val sp = ctx.getSharedPreferences("companion", Context.MODE_PRIVATE)
    private val _list = kotlinx.coroutines.flow.MutableStateFlow(load())
    val list: kotlinx.coroutines.flow.StateFlow<List<PairedPhone>> = _list

    private fun load(): List<PairedPhone> = runCatching {
        val a = JSONArray(sp.getString("phones", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { PairedPhone(it.getString("id"), it.getString("name"), it.getString("sha"), it.getLong("ms")) }
    }.getOrDefault(emptyList())

    @Synchronized private fun save(l: List<PairedPhone>) {
        sp.edit().putString("phones", JSONArray(l.map { JSONObject().put("id", it.id).put("name", it.name).put("sha", it.tokenSha).put("ms", it.pairedMs) }).toString()).apply()
        _list.value = l
    }

    fun add(name: String, token: String) =
        save(_list.value + PairedPhone(CompanionCrypto.newToken().take(12), name, CompanionCrypto.sha256(token.toByteArray()), System.currentTimeMillis()))

    fun remove(id: String) = save(_list.value.filter { it.id != id })

    fun find(token: String): PairedPhone? {
        if (token.isBlank()) return null
        val sha = CompanionCrypto.sha256(token.toByteArray())
        return _list.value.firstOrNull { CompanionCrypto.same(it.tokenSha, sha) }
    }
}
