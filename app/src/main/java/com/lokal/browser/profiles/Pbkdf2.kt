package com.lokal.browser.profiles

import java.nio.CharBuffer
import java.security.MessageDigest

/**
 * PBKDF2-HMAC-SHA256 for a key of 32 bytes: the same result as Android's own `PBKDF2WithHmacSHA256`, only faster. Two calls of the
 * compression function for each iteration and nothing else: no copies, no objects, no `Mac`. Checked against the standard one in ProfileVaultTest
 * and on a phone by TestProfilesActivity.
 */
internal object Pbkdf2 {
    fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(iterations > 0) { "No iterations" }
        val utf = Charsets.UTF_8.encode(CharBuffer.wrap(password))
        var key = ByteArray(utf.remaining()).also(utf::get)
        utf.array().fill(0)
        if (key.size > 64) key = MessageDigest.getInstance("SHA-256").digest(key).also { key.fill(0) }
        val inner = IntArray(8)
        val outer = IntArray(8)
        val w = IntArray(16)
        val u = IntArray(8)
        val sum = IntArray(8)
        try {
            // Both halves of HMAC begin with a block made of the key alone: it is counted once.
            block(w, key, 0x36); START.copyInto(inner); compress(inner, w)
            block(w, key, 0x5c); START.copyInto(outer); compress(outer, w)

            // The first iteration is over the salt and the number of the block (1, big-endian).
            val first = padded(salt + byteArrayOf(0, 0, 0, 1))
            inner.copyInto(u)
            for (at in first.indices step 64) { for (i in 0 until 16) w[i] = int(first, at + i * 4); compress(u, w) }
            finish(w, u, outer)
            u.copyInto(sum)

            repeat(iterations - 1) {
                finish(w, u, inner)
                finish(w, u, outer)
                for (i in 0 until 8) sum[i] = sum[i] xor u[i]
            }
            return ByteArray(32) { (sum[it shr 2] ushr (24 - (it and 3) * 8)).toByte() }
        } finally {
            key.fill(0)
            for (a in arrayOf(inner, outer, w, u, sum)) a.fill(0)
        }
    }

    /** [u] = the hash of [u] after a block already counted in [from]. */
    private fun finish(w: IntArray, u: IntArray, from: IntArray) {
        for (i in 0 until 8) { w[i] = u[i]; u[i] = from[i] }
        w[8] = Int.MIN_VALUE
        for (i in 9 until 15) w[i] = 0
        w[15] = (64 + 32) * 8
        compress(u, w)
    }

    private fun block(w: IntArray, key: ByteArray, pad: Int) {
        for (i in 0 until 16) {
            var x = 0
            for (j in 0 until 4) x = (x shl 8) or ((key.getOrElse(i * 4 + j) { 0 }.toInt() and 0xFF) xor pad)
            w[i] = x
        }
    }

    /** The end of a message that goes after one block. */
    private fun padded(data: ByteArray): ByteArray {
        val out = data.copyOf((data.size + 9 + 63) / 64 * 64)
        out[data.size] = 0x80.toByte()
        val bits = (64L + data.size) * 8
        for (i in 0 until 8) out[out.size - 1 - i] = (bits ushr (i * 8)).toByte()
        return out
    }

    private fun int(b: ByteArray, at: Int) =
        (b[at].toInt() shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    /** SHA-256 (FIPS 180-4) of one block; [w] is spoiled. */
    private fun compress(state: IntArray, w: IntArray) {
        val k = K
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        for (t in 0 until 64) {
            val i = t and 15
            var x = w[i]
            if (t >= 16) {
                val p = w[(t + 1) and 15]
                val q = w[(t + 14) and 15]
                x += w[(t + 9) and 15] + (((p ushr 7) or (p shl 25)) xor ((p ushr 18) or (p shl 14)) xor (p ushr 3)) +
                    (((q ushr 17) or (q shl 15)) xor ((q ushr 19) or (q shl 13)) xor (q ushr 10))
                w[i] = x
            }
            val one = h + (((e ushr 6) or (e shl 26)) xor ((e ushr 11) or (e shl 21)) xor ((e ushr 25) or (e shl 7))) + (g xor (e and (f xor g))) + k[t] + x
            val two = (((a ushr 2) or (a shl 30)) xor ((a ushr 13) or (a shl 19)) xor ((a ushr 22) or (a shl 10))) + ((a and b) or (c and (a or b)))
            h = g; g = f; f = e; e = d + one
            d = c; c = b; b = a; a = one + two
        }
        state[0] += a; state[1] += b; state[2] += c; state[3] += d
        state[4] += e; state[5] += f; state[6] += g; state[7] += h
    }

    private val START = intArrayOf(0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(), 0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19)
    /** Fractional parts of the cube roots of the first 64 primes. */
    private val K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )
}
