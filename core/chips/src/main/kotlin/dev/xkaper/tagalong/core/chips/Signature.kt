package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import java.math.BigInteger

/**
 * Checks the NXP originality signature: ECDSA on curve secp128r1 over the 7 byte serial number, unhashed
 * (NXP NTAG213/215/216 data sheet section 8.9, details in NXP application note AN11350).
 *
 * This only verifies public data with a public key, so it needs no secret handling and no crypto library.
 * Android's own providers do not include this curve.
 */
object OriginalityCheck {
    /** SEC 2 v1.0, section 2.8.1, "secp128r1". */
    private val p = BigInteger("FFFFFFFDFFFFFFFFFFFFFFFFFFFFFFFF", 16)
    private val a = BigInteger("FFFFFFFDFFFFFFFFFFFFFFFFFFFFFFFC", 16)
    private val b = BigInteger("E87579C11079F43DD824993C2CEE5ED3", 16)
    private val n = BigInteger("FFFFFFFE0000000075A30D1B9038A115", 16)
    private val g = Point(BigInteger("161FF7528B899B2D0C28607CA52C5B86", 16), BigInteger("CF5AC8395BAFEB13C02DA292DDED7A83", 16))

    /**
     * NXP's NTAG21x public key, published in AN11350. NXP serves that note only to signed-in users, so the value
     * here was taken from the open source Proxmark3 project (tools/recover_pk.py, "NTAG21x, NTAG 5 link, NTAG 5 boost").
     * It is confirmed by [SignatureTest], where it verifies signatures read from two genuine NXP chips.
     */
    const val NTAG21X_KEY = "494E1A386D3D3CFE3DC10E5DE68A499B1C202DB5B132393E89ED19FE5BE8BC61"

    /** NXP's MIFARE Ultralight EV1 key. Same source and same test as above. */
    const val ULTRALIGHT_EV1_KEY = "90933BDCD6E99B4E255E3DA55389A827564E11718E017292FAF23226A96614B8"

    enum class Result { Genuine, NoMatch, NotSupported }

    fun verify(chip: ChipModel, uid: ByteArray, signature: ByteArray): Result {
        val key = when (chip) {
            ChipModel.Ntag210, ChipModel.Ntag212, ChipModel.Ntag213, ChipModel.Ntag215, ChipModel.Ntag216 -> NTAG21X_KEY
            ChipModel.UltralightEv1Small, ChipModel.UltralightEv1Large -> ULTRALIGHT_EV1_KEY
            else -> return Result.NotSupported
        }
        return if (verify(key, uid, signature)) Result.Genuine else Result.NoMatch
    }

    fun verify(keyHex: String, message: ByteArray, signature: ByteArray): Boolean {
        if (signature.size != 32 || message.size > 16) return false
        val key = keyHex.hexToBytesOrNull()!!
        val q = Point(BigInteger(1, key.copyOf(16)), BigInteger(1, key.copyOfRange(16, 32)))
        if (!onCurve(q)) return false
        val r = BigInteger(1, signature.copyOf(16))
        val s = BigInteger(1, signature.copyOfRange(16, 32))
        if (r.signum() == 0 || s.signum() == 0 || r >= n || s >= n) return false
        val e = BigInteger(1, message)
        val w = s.modInverse(n)
        val sum = add(multiply(g, e * w % n), multiply(q, r * w % n)) ?: return false
        return sum.x.mod(n) == r
    }

    private data class Point(val x: BigInteger, val y: BigInteger)

    private fun onCurve(q: Point) = (q.y * q.y).mod(p) == (q.x * q.x * q.x + a * q.x + b).mod(p)

    private fun add(u: Point?, v: Point?): Point? {
        if (u == null) return v
        if (v == null) return u
        val slope = if (u.x == v.x) {
            if ((u.y + v.y).mod(p).signum() == 0) return null
            (BigInteger.valueOf(3) * u.x * u.x + a) * (u.y + u.y).modInverse(p)
        } else (v.y - u.y) * (v.x - u.x).mod(p).modInverse(p)
        val x = (slope * slope - u.x - v.x).mod(p)
        return Point(x, (slope * (u.x - x) - u.y).mod(p))
    }

    private fun multiply(point: Point, times: BigInteger): Point? {
        var result: Point? = null
        for (i in times.bitLength() - 1 downTo 0) {
            result = add(result, result)
            if (times.testBit(i)) result = add(result, point)
        }
        return result
    }
}
