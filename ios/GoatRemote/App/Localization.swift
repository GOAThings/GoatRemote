import Foundation
import RemoteCore

/// O texto na língua do iPhone (ver `Strings.pick`: português no código, as outras línguas das traduções).
func L(_ en: String, _ pt: String) -> String {
    Strings.pick(en, pt)
}

/// Como `L`, com valores: `{0}`, `{1}`… trocam-se por `args`, pela ordem.
func Lf(_ en: String, _ pt: String, _ args: CustomStringConvertible...) -> String {
    var text = Strings.pick(en, pt)
    for (i, value) in args.enumerated() { text = text.replacingOccurrences(of: "{\(i)}", with: value.description) }
    return text
}
