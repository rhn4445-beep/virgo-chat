package com.virgo.chat.util

import android.content.Context
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class VirgoCrypto(context: Context) {
    private val prefs = context.getSharedPreferences("virgo_e2ee_keys", Context.MODE_PRIVATE)
    private val sharedKeys = ConcurrentHashMap<String, SecretKeySpec>()
    private val keyPair: KeyPair by lazy { loadOrCreateKeyPair() }

    private fun getP256Params(): ECParameterSpec {
        val params = AlgorithmParameters.getInstance("EC")
        params.init(ECGenParameterSpec("secp256r1"))
        return params.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun loadOrCreateKeyPair(): KeyPair {
        val pubB64 = prefs.getString("pub_x509", null)
        val privB64 = prefs.getString("priv_pkcs8", null)
        if (!pubB64.isNullOrBlank() && !privB64.isNullOrBlank()) {
            runCatching {
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)))
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)))
                return KeyPair(pub, priv)
            }
        }
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        prefs.edit()
            .putString("pub_x509", Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP))
            .putString("priv_pkcs8", Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
            .apply()
        return kp
    }

    fun exportPublicJwk(): JSONObject {
        val ecPub = keyPair.public as ECPublicKey
        val xBytes = toFixed32Bytes(ecPub.w.affineX)
        val yBytes = toFixed32Bytes(ecPub.w.affineY)
        val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        return JSONObject().apply {
            put("kty", "EC")
            put("crv", "P-256")
            put("x", Base64.encodeToString(xBytes, flags))
            put("y", Base64.encodeToString(yBytes, flags))
            put("ext", true)
        }
    }

    fun deriveSharedKey(peerId: String, peerJwk: JSONObject): Boolean {
        return try {
            val normPeer = peerId.trim().lowercase()
            val xB64 = peerJwk.optString("x", "")
            val yB64 = peerJwk.optString("y", "")
            if (xB64.isBlank() || yB64.isBlank()) return false

            val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
            val xBytes = Base64.decode(xB64, flags)
            val yBytes = Base64.decode(yB64, flags)

            val point = ECPoint(BigInteger(1, xBytes), BigInteger(1, yBytes))
            val spec = ECPublicKeySpec(point, getP256Params())
            val peerPub: PublicKey = KeyFactory.getInstance("EC").generatePublic(spec)

            val ka = KeyAgreement.getInstance("ECDH")
            ka.init(keyPair.private)
            ka.doPhase(peerPub, true)
            val rawSecret = ka.generateSecret() // 32 bytes for P-256

            val aesKey = SecretKeySpec(rawSecret, "AES")
            sharedKeys[normPeer] = aesKey
            prefs.edit().putString("peer_jwk_$normPeer", peerJwk.toString()).apply()
            true
        } catch (e: Exception) {
            Log.w("VirgoCrypto", "deriveSharedKey failed for $peerId: ${e.message}")
            false
        }
    }

    fun hasSharedKey(peerId: String): Boolean {
        val norm = peerId.trim().lowercase()
        if (sharedKeys.containsKey(norm)) return true
        val saved = prefs.getString("peer_jwk_$norm", null)
        if (!saved.isNullOrBlank()) {
            val jwk = runCatching { JSONObject(saved) }.getOrNull()
            if (jwk != null) return deriveSharedKey(norm, jwk)
        }
        return false
    }

    fun encrypt(peerId: String, plaintext: String): Pair<String, String>? {
        val norm = peerId.trim().lowercase()
        if (!hasSharedKey(norm)) return null
        val key = sharedKeys[norm] ?: return null
        return try {
            val iv = ByteArray(12)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(encrypted, Base64.NO_WRAP) to Base64.encodeToString(iv, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w("VirgoCrypto", "encrypt error: ${e.message}")
            null
        }
    }

    fun decrypt(peerId: String, ciphertextB64: String, ivB64: String): String? {
        val norm = peerId.trim().lowercase()
        if (!hasSharedKey(norm)) return null
        val key = sharedKeys[norm] ?: return null
        return try {
            val iv = Base64.decode(ivB64, Base64.DEFAULT)
            val cipherBytes = Base64.decode(ciphertextB64, Base64.DEFAULT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w("VirgoCrypto", "decrypt error: ${e.message}")
            null
        }
    }

    private fun toFixed32Bytes(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32).also { System.arraycopy(raw, 0, it, 32 - raw.size, raw.size) }
        }
    }
}
