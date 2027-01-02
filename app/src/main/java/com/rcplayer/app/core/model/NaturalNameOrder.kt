package com.rcplayer.app.core.model

/**
 * Orders file and folder names ignoring case, reading runs of digits as numbers,
 * so "Episode 2" comes before "Episode 10".
 */
object NaturalNameOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        // Decides between names that differ only in leading zeros, such as "7" and "007".
        var zeroTie = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val endA = a.digitsEnd(i)
                val endB = b.digitsEnd(j)
                var startA = i
                var startB = j
                while (startA < endA - 1 && a[startA] == '0') startA++
                while (startB < endB - 1 && b[startB] == '0') startB++
                var result = (endA - startA).compareTo(endB - startB)
                var offset = 0
                while (result == 0 && offset < endA - startA) {
                    result = a[startA + offset].compareTo(b[startB + offset])
                    offset++
                }
                if (result != 0) return result
                if (zeroTie == 0) zeroTie = (startA - i).compareTo(startB - j)
                i = endA
                j = endB
            } else {
                val result = a[i].uppercaseChar().lowercaseChar()
                    .compareTo(b[j].uppercaseChar().lowercaseChar())
                if (result != 0) return result
                i++
                j++
            }
        }
        val remaining = (a.length - i).compareTo(b.length - j)
        return if (remaining != 0) remaining else zeroTie
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun String.digitsEnd(from: Int): Int {
        var end = from
        while (end < length && this[end].isAsciiDigit()) end++
        return end
    }
}
