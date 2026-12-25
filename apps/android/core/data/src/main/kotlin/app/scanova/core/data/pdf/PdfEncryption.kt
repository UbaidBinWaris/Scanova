package app.scanova.core.data.pdf

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for one PDF: AES-256 with the key derivation of PDF 2.0
 * (ISO 32000-2, security handler revision 6), the strongest the format has.
 * Every string and stream is encrypted with a random key of this file; the key
 * itself is stored encrypted under the password. Without the password the file
 * cannot be opened, by Scanova either.
 */
internal class PdfEncryption(password: String, private val random: SecureRandom = SecureRandom()) {
    private val fileKey = randomBytes(KEY_BYTES)

    /** The `/Encrypt` dictionary, written into the trailer. Its own strings are never encrypted. */
    val dictionary: String

    init {
        val secret = passwordBytes(password)
        // One password both opens the file and gives full rights to it.
        val userSalts = randomBytes(2 * SALT_BYTES)
        val user = hash(secret, userSalts.validation(), NOTHING) + userSalts
        val userKey = wrapFileKey(hash(secret, userSalts.key(), NOTHING))
        val ownerSalts = randomBytes(2 * SALT_BYTES)
        val owner = hash(secret, ownerSalts.validation(), user) + ownerSalts
        val ownerKey = wrapFileKey(hash(secret, ownerSalts.key(), user))
        dictionary = "<< /Filter /Standard /V 5 /R 6 /Length 256 " +
            "/CF << /StdCF << /CFM /AESV3 /AuthEvent /DocOpen /Length 32 >> >> /StmF /StdCF /StrF /StdCF " +
            "/U ${user.toPdfHex()} /UE ${userKey.toPdfHex()} /O ${owner.toPdfHex()} /OE ${ownerKey.toPdfHex()} " +
            "/P $ALL_PERMISSIONS /Perms ${permissions().toPdfHex()} /EncryptMetadata true >>"
    }

    /** One string or stream: a random IV followed by the AES-256-CBC ciphertext. */
    fun encrypt(plain: ByteArray): ByteArray {
        val iv = randomBytes(BLOCK_BYTES)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(fileKey, "AES"), IvParameterSpec(iv))
        return iv + cipher.doFinal(plain)
    }

    private fun wrapFileKey(key: ByteArray): ByteArray = cbc(key, iv = ByteArray(BLOCK_BYTES), data = fileKey)

    /** The permissions again, encrypted, so a reader notices when `/P` was changed. */
    private fun permissions(): ByteArray {
        val block = ByteArray(BLOCK_BYTES)
        for (index in 0 until 4) block[index] = (ALL_PERMISSIONS shr (8 * index)).toByte()
        for (index in 4 until 8) block[index] = 0xFF.toByte()
        "Tadb".toByteArray(Charsets.US_ASCII).copyInto(block, destinationOffset = 8)
        randomBytes(4).copyInto(block, destinationOffset = 12)
        // One single block of random-looking data: ECB is what the format prescribes here.
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(fileKey, "AES"))
        return cipher.doFinal(block)
    }

    private fun randomBytes(count: Int) = ByteArray(count).also(random::nextBytes)

    private fun ByteArray.validation() = copyOfRange(0, SALT_BYTES)

    private fun ByteArray.key() = copyOfRange(SALT_BYTES, 2 * SALT_BYTES)

    companion object {
        /** Longest password the format takes, in bytes of UTF-8. */
        const val MAX_PASSWORD_BYTES = 127
        private const val KEY_BYTES = 32
        private const val BLOCK_BYTES = 16
        private const val SALT_BYTES = 8

        /** Print, copy, change: whoever has the password may do everything. */
        private const val ALL_PERMISSIONS = -4
        private val NOTHING = ByteArray(0)

        /** The same password typed on another keyboard must give the same bytes, hence the normal form. */
        internal fun passwordBytes(password: String): ByteArray {
            val bytes = Normalizer.normalize(password, Normalizer.Form.NFKC).toByteArray(Charsets.UTF_8)
            return if (bytes.size <= MAX_PASSWORD_BYTES) bytes else bytes.copyOf(MAX_PASSWORD_BYTES)
        }

        /** Algorithm 2.B: a deliberately slow hash of the password, [salt] and, for the owner, the user entry. */
        private fun hash(password: ByteArray, salt: ByteArray, user: ByteArray): ByteArray {
            var key = digest("SHA-256", password + salt + user)
            var round = 0
            var last = 0
            while (round < 64 || last > round - 32) {
                val unit = password + key + user
                val repeated = ByteArray(unit.size * 64) { unit[it % unit.size] }
                val encrypted = cbc(key.copyOf(BLOCK_BYTES), iv = key.copyOfRange(BLOCK_BYTES, 2 * BLOCK_BYTES), data = repeated)
                // The first 16 bytes as one big number, modulo 3; 256 leaves 1, so the sum of the bytes will do.
                val remainder = (0 until BLOCK_BYTES).sumOf { encrypted[it].toInt() and 0xFF } % 3
                key = digest(arrayOf("SHA-256", "SHA-384", "SHA-512")[remainder], encrypted)
                last = encrypted.last().toInt() and 0xFF
                round++
            }
            return key.copyOf(KEY_BYTES)
        }

        private fun digest(name: String, data: ByteArray): ByteArray = MessageDigest.getInstance(name).digest(data)

        private fun cbc(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            return cipher.doFinal(data)
        }
    }
}

/** A PDF hex string, `<0AFF>`: safe for any bytes. */
internal fun ByteArray.toPdfHex(): String {
    val hex = StringBuilder(size * 2 + 2).append('<')
    for (byte in this) {
        val value = byte.toInt() and 0xFF
        hex.append(HEX_DIGITS[value shr 4]).append(HEX_DIGITS[value and 0xF])
    }
    return hex.append('>').toString()
}

private const val HEX_DIGITS = "0123456789ABCDEF"
