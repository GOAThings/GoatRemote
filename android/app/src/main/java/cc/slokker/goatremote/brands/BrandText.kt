package cc.slokker.goatremote.brands

/**
 * Typing on a TV that only takes "delete one" and "add these letters" (Roku, LG): from what was sent so far to what
 * the phone's text box holds now. The same in RemoteCore (BrandText.swift).
 */
object BrandText {
    data class Edit(val deletes: Int, val insert: String)

    /** Counted in characters as people see them (code points), so an emoji is one delete. */
    fun edit(sent: String, wanted: String): Edit {
        val a = sent.codePoints().toArray()
        val b = wanted.codePoints().toArray()
        var same = 0
        while (same < a.size && same < b.size && a[same] == b[same]) same++
        val insert = String(b, same, b.size - same)
        return Edit(a.size - same, insert)
    }
}
