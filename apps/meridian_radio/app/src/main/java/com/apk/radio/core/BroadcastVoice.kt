package com.apk.radio.core

object BroadcastVoice {
    private val identities=BoundedCache<String,String?>(12_000)
    fun channelIdentity(value: String): String? = identities.getOrPut(value) {
        val cleaned = normalizeSpokenChannel(value)
        EpgChannelName.television(cleaned) ?: RadioOfficialEpg.canonicalName(cleaned)
            ?: EpgChannelName.television(value) ?: RadioOfficialEpg.canonicalName(value)
    }

    /** Chuẩn hóa cách nói tiếng Việt tự nhiên và lỗi nhận dạng giọng nói (STT) phổ biến. */
    fun normalizeSpokenChannel(raw: String): String {
        var v = SearchText.normalize(raw)
        val replacements = listOf(
            Regex("\\bve\\s+te\\s+ve\\b") to "vtv",
            Regex("\\bve\\s+o\\s+ve\\b") to "vov",
            Regex("\\bve\\s+o\\s+hat\\b") to "voh",
            Regex("\\bhat\\s+te\\s+ve\\b") to "htv",
            Regex("\\bve\\s+te\\s+xe\\b") to "vtc",
            Regex("\\btruyen\\s+hinh\\s+vinh\\s+long\\b") to "thvl",
            Regex("\\b(?:dai\\s+)?tieng\\s+noi\\s+viet\\s+nam\\b") to "vov1",
            Regex("\\b(?:vov\\s+)?giao\\s+thong\\s+(?:tp\\s+)?(?:sai\\s+gon|ho\\s+chi\\s+minh|hcm)\\b") to "vov giao thong ho chi minh",
            Regex("\\b(?:vov\\s+)?giao\\s+thong\\s+ha\\s+noi\\b") to "vov giao thong ha noi",
            Regex("\\bvov\\s+me\\s+cong\\b") to "vov mekong",
            Regex("\\bon\\s+sport\\b") to "on sports",
            Regex("\\bk\\s+cong\\b") to "k+",
        )
        for ((pattern, target) in replacements) v = pattern.replace(v, target)
        val channelNumbers = mapOf(
            "mot" to "1", "hai" to "2", "ba" to "3", "bon" to "4",
            "tu" to "4", "nam" to "5", "sau" to "6", "bay" to "7", "tam" to "8", "chin" to "9"
        )
        v = Regex("\\b(vtvcab|vtv|htv|vov|voh|thvl|vtc|k\\+)\\s+(mot|hai|ba|bon|tu|nam|sau|bay|tam|chin)(?:\\s+hd)?\\b")
            .replace(v) { m -> m.groupValues[1] + channelNumbers.getValue(m.groupValues[2]) }
        v = Regex("\\b(vtvcab|vtv|htv|vov|voh|thvl|vtc|k\\+)\\s+([0-9]{1,2})(?:\\s+hd)?\\b")
            .replace(v) { m -> m.groupValues[1] + m.groupValues[2] }
        return v.replace(Regex("\\s+"), " ").trim()
    }

    data class FootballQuery(val query: String, val provider: FootballCatalog.Provider?, val liveOnly: Boolean)
    fun schedule(raw: String): String? {
        val n = normalizeSpokenChannel(raw)
        if (n.contains("lich phat song") || n.contains("lich chuong trinh") || n.contains("lich chieu")) {
            return n.replace(Regex("^(?:(?:hay|vui long|giup toi|cho toi|mo|xem|doc|hoi|tra cuu) )*lich (?:phat song|chuong trinh|chieu)(?: hom nay| ngay mai| hom qua)?"), "")
                .replace(Regex("^(?:cua|kenh|dai|tivi|tv|truyen hinh|cho|\\s)+"), "")
                .replace(Regex("(?:\\s+(?:hom nay|ngay mai|hom qua|toi nay|sang nay|chieu nay|nhe|di|a))+$"), "")
                .trim()
        }
        val m = Regex("^(?:(?:kenh|dai|tivi|tv|truyen hinh) )?(.+?) (?:(?:toi nay|hom nay|ngay mai|hom qua|bay gio|hien tai) )?(?:dang (?:phat|chieu|noi)|phat|chieu|co)(?: chuong trinh| phim)? gi(?: the| vay| nhi| a)?$").matchEntire(n)
        if (m != null) return m.groupValues[1].trim()
        val m2 = Regex("^(?:toi nay|hom nay|ngay mai|bay gio) (?:(?:kenh|dai|tivi|tv) )?(.+?) (?:dang (?:phat|chieu)|chieu|phat|co)(?: chuong trinh| phim)? gi(?: the| vay| a)?$").matchEntire(n)
        return m2?.groupValues?.get(1)?.trim()
    }
    fun football(raw: String): FootballQuery? {
        var text = SearchText.normalize(raw).replace(Regex("^(?:(?:hay|vui long|giup toi|cho toi|ban) )+"), "")
        val providerPattern = Regex("\\b(?:bong da(?: so)?|nguon) (1|2|3|mot|hai|ba)\\b")
        val group = providerPattern.find(text)
        val prefix = Regex("^(?:(?:mo|xem|phat|tim(?: kiem)?|nghe|bat|hoi|xem lich) )?(?:(?:bong da )?truc tiep(?: (?:cac )?tran(?: dau)?)?|(?:cac |nhung )?tran(?: dau)?|bong da|binh luan(?: tran)?)(?: |$)")
        val naturalFootball = Regex("\\b(?:da may gio|may gio da|da chua|dang da khong|lich thi dau|ty so|ti so|ket qua bong da|gap)\\b")
        if (group == null && !naturalFootball.containsMatchIn(text) && (!prefix.containsMatchIn(text) || Regex("^(?:(?:mo|xem|nghe) )?bong da so(?: |$)").containsMatchIn(text)
                || text.matches(Regex("^(?:mo |xem )?bong da$")))) return null
        val provider = group?.groupValues?.get(1)?.let {
            val number = mapOf("mot" to 1, "hai" to 2, "ba" to 3)[it] ?: it.toIntOrNull()
            number?.let { n -> FootballCatalog.Provider.entries.getOrNull(n - 1) }
        }
        val live = Regex("\\b(?:truc tiep|dang dien ra|dang da)\\b").containsMatchIn(text)
        text = text.replace(providerPattern, " ").trim()
            .replace(prefix, "")
            .replace(Regex("^(?:(?:mo|xem|phat|tim|kiem|nghe|bat|binh|luan|tran|dau|cac|cua|doi|hom|nay) )+"), "")
            .replace(Regex("\\b(?:truc tiep|dang dien ra|dang da|dang da khong|da may gio|may gio da|da chua|lich thi dau|ty so|ti so|ket qua bong da|hom nay|toi nay)\\b"), " ")
            .replace(Regex(" (?:(?:tu|trong|tren|tai|o|cua|nguon|nhom|kenh|nhe|di|a) ?)+$"), "")
            .replace(Regex("\\s+"), " ").trim()
        return FootballQuery(text, provider, live)
    }
    private fun teams(value: String): String {
        var n=" "+SearchText.normalize(value)+" "
        for((alias,team) in listOf(
            "mu" to "manchester united", "mo u" to "manchester united", "man utd" to "manchester united",
            "man united" to "manchester united", "man do" to "manchester united", "quy do" to "manchester united",
            "man city" to "manchester city", "man xanh" to "manchester city",
            "psg" to "paris saint germain", "barca" to "barcelona", "bac xa" to "barcelona",
            "real" to "real madrid", "liv" to "liverpool", "ars" to "arsenal",
            "chels" to "chelsea", "bayern" to "bayern munich", "inter" to "inter milan",
            "viet nam" to "vietnam"
        )) n=n.replace(" $alias "," $team ")
        return n.trim()
    }
    fun matches(items: List<FootballCatalog.Match>, q: FootballQuery): List<FootballCatalog.Match> {
        val tokens=teams(q.query).split(' ').filter {it.isNotBlank() && it !in setOf("gap","vs","voi","va","v")}
        return FootballCatalog.sorted(items.filter { match ->
            if (q.provider != null && q.provider != match.provider) return@filter false
            if (q.liveOnly && match.phase != FootballCatalog.Phase.LIVE) return@filter false
            if (tokens.isEmpty()) return@filter true
            val teamWords = teams(match.title).split(' ').toSet()
            val leagueWords = teams(match.league).split(' ').toSet()
            tokens.all(teamWords::contains) || tokens.all(leagueWords::contains)
        })
    }
    fun channelMatches(name: String,id: String,query: String): Boolean {
        val cleaned = normalizeSpokenChannel(query)
        val canonical=channelIdentity(cleaned)
        if(canonical!=null) return listOf(name,id).any {candidate->
            val key=channelIdentity(candidate)
            key!=null && EpgGuide.normalized(key)==EpgGuide.normalized(canonical)
        }
        return EpgGuide.normalized(name)==EpgGuide.normalized(cleaned) || SearchText.matches(name,cleaned)
    }
    enum class ChannelKind { RADIO, TV }
    data class StationRequest(val query: String, val kind: ChannelKind?)
    fun stationRequest(raw: String): StationRequest {
        var value=normalizeSpokenChannel(raw).replace(Regex("\\b100\\s+radio\\b"),"hoac radio")
        val kindText=value.replace(Regex("\\b(?:100|hoac)\\s+radio\\b")," ")
        val kind=when {
            Regex("\\b(?:truyen hinh|television|tivi|tv)\\b").containsMatchIn(kindText) -> ChannelKind.TV
            Regex("\\b(?:radio|dai phat thanh|phat thanh)\\b").containsMatchIn(kindText) -> ChannelKind.RADIO
            else -> null
        }
        value=value.replace(Regex("\\bhoac\\s+radio\\b")," ")
            .replace(Regex("\\b(?:tren|tai|o)\\s+(?:kenh|dai)?\\s*(?:truyen hinh|television|tivi|tv|radio)\\b")," ")
            .replace(Regex("^(?:(?:ban|hay|vui long|giup toi|cho toi|xin hay|lam on|mo kenh|mo dai|mo chuong trinh|mo|bat kenh|bat dai|bat|phat kenh|phat dai|phat|nghe kenh|nghe dai|nghe|xem kenh|xem dai|xem|chon kenh|chon dai|chon|kenh|dai|chuong trinh|dai phat thanh|phat thanh|truyen hinh|television|tivi|tv|radio)(?:\\s+|$))+"),"")
            .replace(Regex("\\b(?:100|hoac)\\s+radio\\b")," ")
            .replace(Regex("\\s+(?:giup toi|giup minh|gium toi|gium minh|vui long|nhe|voi|nha|di|a)$")," ")
            .replace(Regex("\\s+")," ").trim()
        value = normalizeSpokenChannel(value)
        return StationRequest(value,kind)
    }
    fun number(raw: String): Int? {
        val n=SearchText.normalize(raw)
        Regex("\\b([0-9]+)\\b").find(n)?.groupValues?.get(1)?.toIntOrNull()?.let {return it.takeIf {v->v>0}}
        val units=mapOf("khong" to 0,"mot" to 1,"hai" to 2,"ba" to 3,"bon" to 4,"tu" to 4,"nam" to 5,"lam" to 5,"sau" to 6,"bay" to 7,"tam" to 8,"chin" to 9)
        val tail=n.replace(Regex("^.*?(?:chon so|lua chon so|ket qua so|chon|so)\\s+"),"")
        val words=tail.split(' ').filter {it.isNotBlank()}
        if(words.isEmpty() || words.any {it !in units && it !in setOf("muoi","tram","linh","le")})return null
        var result=0;var current=0
        for(w in words)when(w) {"tram"->{result+=current*100;current=0};"muoi"->{result+=(if(current==0)1 else current)*10;current=0};"linh","le"->Unit;else->current=units.getValue(w)}
        return (result+current).takeIf {it>0}
    }
}
