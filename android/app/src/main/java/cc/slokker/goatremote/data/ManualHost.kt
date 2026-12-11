package cc.slokker.goatremote.data

/**
 * O "Ou pelo endereço IP": o endereço com que se emparelha, ou null se o texto não é um (o botão fica desligado). O
 * mesmo que o iPhone (RemoteCore ManualHost), conferido dos dois lados por contracts/manual-host.json.
 */
object ManualHost {
    fun parse(text: String): String? {
        var s = text.trim()
        s.indexOf("://").takeIf { it >= 0 }?.let { s = s.substring(it + 3) }
        s.indexOf('/').takeIf { it >= 0 }?.let { s = s.substring(0, it) }
        val close = s.indexOf(']')
        if (s.startsWith("[") && close > 0) {
            s = s.substring(1, close)
        } else if (s.count { it == ':' } == 1) {
            // Um IPv4 ou um nome com a porta (a porta não conta: o emparelhamento tem a sua).
            s = s.substringBefore(':')
        }
        if (s.isEmpty() || s.toByteArray().size > 253) return null
        if (':' in s) return s.takeIf { ipv6(it) }
        if (s.all { it in '0'..'9' || it == '.' }) return s.takeIf { ipv4(it) }
        return s.takeIf { hostname(it) }
    }

    private fun ipv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { it.isNotEmpty() && it.length <= 3 && it.toInt() <= 255 }
    }

    private fun ipv6(s: String): Boolean {
        val parts = s.split('%', limit = 2)
        val address = parts[0]
        if (address.count { it == ':' } < 2 || !address.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) return false
        if (parts.size == 1) return true
        return parts[1].isNotEmpty() && parts[1].all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
    }

    private fun hostname(s: String): Boolean = s.split('.').all { label ->
        label.isNotEmpty() && label.length <= 63 && !label.startsWith("-") && !label.endsWith("-") &&
            label.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
    }
}
