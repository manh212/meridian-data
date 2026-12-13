package com.apk.radio.core

object ExcludedRadioChannels {
    private fun identity(name: String): String =
        SearchText.normalize(name)
            .replace(Regex(" (?:server|sv|nguon|backup|du phong)(?: [0-9]+)?$"), "")
            .replace(" ", "")

    private val excluded = setOf(
        "Bolsa Radio VN",
        "KALI SAIGON",
        "KC Radio Asia 80s & 90s",
        "Little Saigon Radio",
        "Quran in Vietnamese",
        "RFI Tiếng Việt",
        "REPLAY NEWS - Tiếng Việt Radio tin tức mỗi 5 phút",
        "RVA Vietnamese",
        "Saigon Houston AM900",
        "Viet Washington DC",
        "VIET RADIO 1560",
        "Vietnamese National People"
    ).map(::identity).toSet()

    @JvmStatic fun contains(name: String, radio: Boolean): Boolean =
        radio && identity(name) in excluded

    @JvmStatic fun contains(channel: ChannelCatalog.Channel): Boolean =
        contains(channel.name, channel.radio)
}
