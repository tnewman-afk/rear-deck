package app.reardeck.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * The optional four-digit code for using chosen apps on the rear while the phone is locked.
 *
 * Four digits are quick to guess with a computer, so the stored value is useless on its own: it is
 * made with a key that never leaves the phone's secure hardware. Guessing on the rear screen itself is
 * slowed down, and stops working altogether after [HARD_LIMIT] misses until the phone is unlocked.
 */
class RearPin(context: Context) {
    private val sp = context.getSharedPreferences("pin", Context.MODE_PRIVATE)

    var isSet by mutableStateOf(sp.contains(HASH))
        private set

    sealed interface Result {
        data object Right : Result
        data class Wrong(val left: Int) : Result
        data class Wait(val seconds: Int) : Result
        /** Too many misses. Only unlocking the phone helps now. */
        data object Blocked : Result
    }

    fun set(pin: String) {
        require(pin.length == LENGTH && pin.all(Char::isDigit))
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        sp.edit(commit = true) {
            putString(SALT, encode(salt)); putString(HASH, encode(mac(salt, pin)))
            remove(MISSES); remove(UNTIL)
        }
        isSet = true
    }

    fun clear() {
        sp.edit(commit = true) { clear() }
        isSet = false
    }

    /** The phone's own lock vouches for whoever is holding it, so earlier misses no longer matter. */
    fun phoneUnlocked() { if (sp.getInt(MISSES, 0) != 0) sp.edit { remove(MISSES); remove(UNTIL) } }

    /** Why a guess would be refused right now, or null if one may be made. */
    fun refusal(): Result? {
        if (sp.getInt(MISSES, 0) >= HARD_LIMIT) return Result.Blocked
        val wait = sp.getLong(UNTIL, 0) - System.currentTimeMillis()
        // A clock that was moved back must not stretch the wait beyond its longest step.
        return if (wait > 0) Result.Wait((wait.coerceAtMost(MAX_WAIT) / 1000 + 1).toInt()) else null
    }

    fun check(pin: String): Result {
        refusal()?.let { return it }
        val salt = sp.getString(SALT, null)?.let(::decode)
        val hash = sp.getString(HASH, null)?.let(::decode)
        if (salt == null || hash == null) return Result.Blocked
        val misses = sp.getInt(MISSES, 0) + 1
        // Counted before the answer is known, so killing the app mid-check never buys a free guess.
        sp.edit(commit = true) { putInt(MISSES, misses) }
        if (MessageDigest.isEqual(hash, mac(salt, pin))) {
            sp.edit(commit = true) { remove(MISSES); remove(UNTIL) }
            return Result.Right
        }
        if (misses >= HARD_LIMIT) return Result.Blocked
        if (misses < FREE_TRIES) return Result.Wrong(FREE_TRIES - misses)
        val wait = (30_000L shl (misses - FREE_TRIES)).coerceAtMost(MAX_WAIT)
        sp.edit(commit = true) { putLong(UNTIL, System.currentTimeMillis() + wait) }
        return Result.Wait((wait / 1000).toInt())
    }

    private fun mac(salt: ByteArray, pin: String): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(key()); update(salt); doFinal(pin.toByteArray()) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN).setDigests(KeyProperties.DIGEST_SHA256).build())
            generateKey()
        }
    }

    private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun decode(s: String) = Base64.decode(s, Base64.NO_WRAP)

    companion object {
        const val LENGTH = 4
        const val FREE_TRIES = 5
        const val HARD_LIMIT = 10
        private const val MAX_WAIT = 300_000L
        private const val KEY = "rear-pin"
        private const val SALT = "salt"
        private const val HASH = "hash"
        private const val MISSES = "misses"
        private const val UNTIL = "until"
    }
}
