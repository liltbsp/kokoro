package com.themerchdept.kokoro

/**
 * A game system. [folders] are the ROM sub-folder names we recognise (ES-DE / Cocoon naming works),
 * [emus] are emulator profile ids in preference order, [core] is the RetroArch core used by the "ra" profile.
 */
data class GameSystem(
    val id: String,
    val name: String,
    val code: String,
    val maker: String,
    val year: String,
    val folders: List<String>,
    val exts: Set<String>,
    val emus: List<String>,
    val core: String? = null,
)

object Systems {
    private val zip = arrayOf("zip", "7z")

    val all: List<GameSystem> = listOf(
        GameSystem("nes", "NINTENDO ENTERTAINMENT SYSTEM", "NES", "NINTENDO", "1985", listOf("nes", "famicom", "fc"), setOf("nes", "fds", "unf", "unif", *zip), listOf("ra"), "fceumm"),
        GameSystem("snes", "SUPER NINTENDO", "SNES", "NINTENDO", "1991", listOf("snes", "sfc", "superfamicom", "snesna"), setOf("sfc", "smc", "fig", "swc", "bs", *zip), listOf("ra"), "snes9x"),
        GameSystem("n64", "NINTENDO 64", "N64", "NINTENDO", "1996", listOf("n64", "nintendo64"), setOf("n64", "z64", "v64", *zip), listOf("ra", "m64plus"), "mupen64plus_next_gles3"),
        GameSystem("gb", "GAME BOY", "GB", "NINTENDO", "1989", listOf("gb", "gameboy"), setOf("gb", *zip), listOf("ra", "gbaduo", "pokedaisy"), "gambatte"),
        GameSystem("gbc", "GAME BOY COLOR", "GBC", "NINTENDO", "1998", listOf("gbc", "gameboycolor"), setOf("gbc", "gb", *zip), listOf("ra", "gbaduo", "pokedaisy"), "gambatte"),
        GameSystem("gba", "GAME BOY ADVANCE", "GBA", "NINTENDO", "2001", listOf("gba", "gameboyadvance"), setOf("gba", *zip), listOf("gbaduo", "ra", "pokedaisy"), "mgba"),
        GameSystem("nds", "NINTENDO DS", "NDS", "NINTENDO", "2004", listOf("nds", "ds"), setOf("nds", "dsi", *zip), listOf("melonds", "drastic", "ra", "pokedaisy"), "melondsds"),
        GameSystem("n3ds", "NINTENDO 3DS", "3DS", "NINTENDO", "2011", listOf("n3ds", "3ds"), setOf("3ds", "cci", "cxi", "cia", "3dsx", "app", "zcci", "zcxi", "z3dsx"), listOf("azaharplus", "azahar", "citra")),
        GameSystem("gc", "GAMECUBE", "GCN", "NINTENDO", "2001", listOf("gc", "gamecube", "ngc"), setOf("iso", "gcm", "gcz", "rvz", "ciso", "wbfs", "dol", "elf", "m3u"), listOf("dolphin")),
        GameSystem("wii", "WII", "WII", "NINTENDO", "2006", listOf("wii"), setOf("iso", "wbfs", "rvz", "gcz", "wad", "ciso", "dol", "elf"), listOf("dolphin")),
        GameSystem("wiiu", "WII U", "WIIU", "NINTENDO", "2012", listOf("wiiu"), setOf("wua", "wud", "wux", "rpx", "iso"), listOf("cemu")),
        GameSystem("pokemon", "POKEMON & ROM HACKS", "PKMN", "NINTENDO", "1996", listOf("pokemon", "romhacks", "pokemonhacks", "pokehacks"), setOf("gba", "gb", "gbc", "nds", *zip), listOf("pokedaisy", "gbaduo", "ra"), "mgba"),
        GameSystem("switch", "NINTENDO SWITCH", "NSW", "NINTENDO", "2017", listOf("switch", "nsw"), setOf("nsp", "xci", "nca", "nro"), listOf("edenduo", "eden", "nyushu")),
        GameSystem("virtualboy", "VIRTUAL BOY", "VB", "NINTENDO", "1995", listOf("virtualboy", "vb"), setOf("vb", *zip), listOf("ra"), "mednafen_vb"),
        GameSystem("psx", "PLAYSTATION", "PS1", "SONY", "1994", listOf("psx", "ps1", "playstation"), setOf("cue", "chd", "pbp", "m3u", "iso", "img", "ecm", "mds", "ccd"), listOf("duckstation", "ra"), "swanstation"),
        GameSystem("ps2", "PLAYSTATION 2", "PS2", "SONY", "2000", listOf("ps2", "playstation2"), setOf("iso", "chd", "cso", "zso", "cue", "gz", "elf", "m3u", "bin"), listOf("armsx2", "nethersx2")),
        GameSystem("ps3", "PLAYSTATION 3", "PS3", "SONY", "2006", listOf("ps3", "playstation3"), setOf("iso", "pkg", "ps3"), listOf("armsx3", "rpcsx")),
        GameSystem("psp", "PLAYSTATION PORTABLE", "PSP", "SONY", "2004", listOf("psp"), setOf("iso", "cso", "pbp", "chd", "elf"), listOf("ppssppduo", "ppsspp", "ra"), "ppsspp"),
        GameSystem("genesis", "MEGA DRIVE / GENESIS", "MD", "SEGA", "1988", listOf("genesis", "megadrive", "md"), setOf("md", "gen", "smd", "bin", "68k", "sgd", *zip), listOf("ra"), "genesis_plus_gx"),
        GameSystem("segacd", "MEGA-CD / SEGA CD", "MCD", "SEGA", "1991", listOf("segacd", "megacd"), setOf("cue", "chd", "iso", "m3u"), listOf("ra"), "genesis_plus_gx"),
        GameSystem("sega32x", "SEGA 32X", "32X", "SEGA", "1994", listOf("sega32x", "32x"), setOf("32x", *zip), listOf("ra"), "picodrive"),
        GameSystem("mastersystem", "MASTER SYSTEM", "SMS", "SEGA", "1986", listOf("mastersystem", "sms"), setOf("sms", *zip), listOf("ra"), "genesis_plus_gx"),
        GameSystem("gamegear", "GAME GEAR", "GG", "SEGA", "1990", listOf("gamegear", "gg"), setOf("gg", *zip), listOf("ra"), "genesis_plus_gx"),
        GameSystem("saturn", "SATURN", "SAT", "SEGA", "1994", listOf("saturn"), setOf("cue", "chd", "iso", "m3u", "ccd", "mds"), listOf("ra"), "yabasanshiro"),
        GameSystem("dreamcast", "DREAMCAST", "DC", "SEGA", "1998", listOf("dreamcast", "dc"), setOf("cdi", "gdi", "chd", "cue", "m3u"), listOf("flycast", "ra"), "flycast"),
        GameSystem("pcengine", "PC ENGINE / TURBOGRAFX-16", "PCE", "NEC", "1987", listOf("pcengine", "tg16", "pce", "turbografx16"), setOf("pce", "cue", "chd", "sgx", *zip), listOf("ra"), "mednafen_pce_fast"),
        GameSystem("neogeo", "NEO GEO", "NEO", "SNK", "1990", listOf("neogeo"), setOf(*zip), listOf("ra"), "fbneo"),
        GameSystem("ngp", "NEO GEO POCKET", "NGP", "SNK", "1998", listOf("ngp", "ngpc"), setOf("ngp", "ngc", *zip), listOf("ra"), "mednafen_ngp"),
        GameSystem("arcade", "ARCADE", "ARC", "VARIOUS", "1978", listOf("arcade", "fbneo", "mame", "cps1", "cps2", "cps3"), setOf(*zip), listOf("ra"), "fbneo"),
        GameSystem("atari2600", "ATARI 2600", "2600", "ATARI", "1977", listOf("atari2600", "a2600"), setOf("a26", "bin", *zip), listOf("ra"), "stella"),
        GameSystem("atari7800", "ATARI 7800", "7800", "ATARI", "1986", listOf("atari7800", "a7800"), setOf("a78", "bin", *zip), listOf("ra"), "prosystem"),
        GameSystem("lynx", "ATARI LYNX", "LNX", "ATARI", "1989", listOf("atarilynx", "lynx"), setOf("lnx", *zip), listOf("ra"), "handy"),
        GameSystem("xbox", "XBOX", "XBOX", "MICROSOFT", "2001", listOf("xbox"), setOf("iso", "xiso"), listOf("hakux")),
        GameSystem("xbox360", "XBOX 360", "X360", "MICROSOFT", "2005", listOf("xbox360", "x360"), setOf("iso", "xex", "zar", "god"), listOf("xendroid")),
        GameSystem("steam", "STEAM / PC", "PC", "VALVE", "2003", listOf("steam", "windows", "pc"), setOf("exe", "desktop", "lnk", "bat", "steam", "url"), listOf("droiddeck")),
        GameSystem("android", "ANDROID GAMES", "APP", "GOOGLE", "2008", emptyList(), emptySet(), emptyList()),
        GameSystem("wonderswan", "WONDERSWAN", "WS", "BANDAI", "1999", listOf("wonderswan", "wonderswancolor", "ws", "wsc"), setOf("ws", "wsc", *zip), listOf("ra"), "mednafen_wswan"),
    )

    private val byFolder: Map<String, GameSystem> = buildMap {
        all.forEach { s -> s.folders.forEach { put(it.lowercase(), s) } }
    }

    fun forFolder(name: String): GameSystem? = byFolder[name.lowercase()]
    fun byId(id: String): GameSystem? = all.firstOrNull { it.id == id }
    fun order(id: String): Int = all.indexOfFirst { it.id == id }.let { if (it < 0) 999 else it }
}
