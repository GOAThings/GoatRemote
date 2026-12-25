/// As cores do visual (RRGGBB), as mesmas do Android (contracts/theme.json). O Theme da app faz delas Color.
public enum ThemeTokens {
    public static let background: UInt32 = 0x05070D
    public static let surface: UInt32 = 0x0B0D14
    public static let card: UInt32 = 0x12151D
    public static let surfaceHigh: UInt32 = 0x191D28
    public static let surfacePressed: UInt32 = 0x262C3D
    public static let accent: UInt32 = 0x5AA9FF
    public static let accent2: UInt32 = 0x8B7CFF
    public static let power: UInt32 = 0xF2777E
    public static let green: UInt32 = 0x34D399
    public static let text: UInt32 = 0xF5F5F7
    /// O dim e o faint são esta cor com transparência.
    public static let dim: UInt32 = 0xEBEBF5
    public static let dimAlpha = 0.6
    public static let faintAlpha = 0.38
    public static let lineAlpha = 0.08
    public static let heroTop: UInt32 = 0x1D2236
    public static let heroBottom: UInt32 = 0x0E1018
    /// A estrela dos canais favoritos.
    public static let favorite: UInt32 = 0xF5C04A

    /// O tema branco (contracts/theme.json "light"). O destaque, o vermelho, o verde e a estrela são os mesmos.
    public enum Light {
        public static let background: UInt32 = 0xF3F5F9
        public static let surface: UInt32 = 0xF3F5F9
        public static let card: UInt32 = 0xE3E8F1
        public static let surfaceHigh: UInt32 = 0xFFFFFF
        public static let surfacePressed: UInt32 = 0xD5DBE6
        public static let text: UInt32 = 0x10131B
        /// O dim e o faint são esta cor; o line é line com lineAlpha.
        public static let dim: UInt32 = 0x6B7488
        public static let line: UInt32 = 0x141E3C
        public static let heroTop: UInt32 = 0xDDE4F0
        public static let heroBottom: UInt32 = 0xE9EDF4
        /// O botão principal (voltar) e o que está escolhido.
        public static let primary: UInt32 = 0x1B2233
        public static let dimAlpha = 1.0
        public static let faintAlpha = 0.6
        public static let lineAlpha = 0.1
    }

    /// The corners of every Goat app, the same on iPhone and iPad (contracts/theme.json "corners"). What floats over the
    /// remote is rounder than what lies in the page; bars, buttons, chips and switches take half their height. Something
    /// inside another takes its corner minus the distance between the two. The remote's own buttons are round, the keys under More square.
    public enum Corners {
        /// A sheet that comes from below.
        public static let floating = 28.0
        /// The big ones: the pad, the panel of an iPad and the channel that is on.
        public static let area = 20.0
        public static let card = 18.0
        /// Rows that belong together, and a tile.
        public static let section = 16.0
        public static let field = 14.0
        /// The small plate behind a logo or a symbol.
        public static let plate = 10.0
    }
}
