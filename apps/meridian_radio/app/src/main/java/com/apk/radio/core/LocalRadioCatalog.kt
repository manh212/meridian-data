package com.apk.radio.core
import org.json.JSONObject
import java.net.URL
object LocalRadioCatalog {
    data class Channel(val id: String,val name: String,val url: String,val page: String,val backupUrls: List<String> = emptyList())
    val channels=listOf(
        Channel("hue","Huế Radio","https://live.huetv.com.vn/Radio-online/playlist.m3u8","https://huetv.com.vn/huetv-online"),
        Channel("laichau","Lai Châu Radio","https://cloudstreamhntv.tek4tv.vn/events/laichau_radio/playlist.m3u8","http://laichautv.vn/"),
        Channel("gialai","Gia Lai Radio","https://tv.gialaitv.vn/radio.m3u8","https://gialaitv.vn/truyen-hinh-truc-tuyen/"),
        Channel("dienbien","Điện Biên Radio FM 98 MHz","https://live.mediatech.vn/live/28535437e79046746c1bf9787970a876038/playlist.m3u8","https://dienbientv.vn/phat-thanh"),
        Channel("thanhhoa","Thanh Hóa Radio","https://baothanhhoa.vn/ptth/radio-m3u8","https://baothanhhoa.vn/ptth/truc-tuyen?kenh=radio"),
        Channel("vinhlong","Vĩnh Long Radio FM 90.2 MHz (tại Việt Nam)",ThvlRadioResolver.page,ThvlRadioResolver.page),
        Channel("khanhhoa106","Khánh Hòa Radio FM 106.5 MHz","https://cdnbaokhanhhoa.com/live/feb79f5c374d.m3u8","https://baokhanhhoa.vn/"),
        Channel("khanhhoa95","Khánh Hòa Radio – Cơ sở Ninh Thuận","https://cdnbaokhanhhoa.com/live/fdb4128cecf1.m3u8","https://baokhanhhoa.vn/"),
        Channel("tuyenquang","Tuyên Quang Radio","https://radio.tuyenquangtv.vn/live/playlist.m3u8","https://baotuyenquang.com.vn/",listOf("https://luuchieu.truyenhinhso.vn/media/live/EDBFCBB8687FE7589B3CDFEB/index.m3u8")),
        Channel("laocai","Lào Cai Radio","https://luuchieu.truyenhinhso.vn/media/live/0183E110869F11DED7E12F49/index.m3u8","https://baolaocai.vn/"),
        Channel("haiphong937","Hải Phòng FM 93.7 MHz","https://cdn.thhp.vn/live/2853ef29ebf29c64155acb32d102dd69a4a/playlist.m3u8","https://thhp.vn/"),
        Channel("haiphong1022","Hải Phòng FM 102.2 MHz","https://cdn.thhp.vn/live/285c1421f29d05045909836b37313898e2f/playlist.m3u8","https://thhp.vn/"),
        Channel("quangngai","Quảng Ngãi Radio FM 102.9 MHz","https://live.mediatech.vn/live/2853bb18b89d074498c81d7a0deb32a3755/playlist.m3u8","https://quangngaitv.vn/"),
        Channel("phutho","Phú Thọ Radio","https://cdn.3ssoft.vn/audio/phuthotv/phuthotv/index.m3u8","https://phuthotv.vn/"),
        Channel("quangtri","Quảng Trị Radio","https://tructuyen.baoquangtri.vn:5443/WebRTCAppEE/streams/9GwZb90MRel72veq246724788395010.m3u8","https://baoquangtri.vn/"),
        Channel("nghean","Nghệ An VON FM 99.6 MHz","https://live.mediatech.vn/live/285bfb777e354ec43038aa68950adbac3a4/playlist.m3u8","https://truyenhinhnghean.vn/")
    )
    const val ngheAnApi="https://truyenhinhnghean.vn/sc_service/api/tvshow/listallchannel?scUnitMapId=4028eaa46735a26101673a4df345003c&callback=callback"
    fun radioFromJson(raw: String): String? {
        val text=raw.trim().let { if(it.startsWith("{")) it else it.substringAfter('(').substringBeforeLast(')') }
        val list=JSONObject(text).optJSONArray("response") ?: return null
        for(i in 0 until list.length()) {
            val row=list.optJSONObject(i) ?: continue
            if(row.optString("code")!="radio") continue
            val url=row.optString("source")
            if(runCatching { URL(url).protocol in listOf("https","http") && URL(url).path.endsWith(".m3u8") }.getOrDefault(false)) return url
        }
        return null
    }
    fun resolve(id: String): String? {
        val entry=channels.firstOrNull { it.id==id } ?: return null
        if (id == "vinhlong") return ThvlRadioResolver.resolve()
        return if(id=="nghean") runCatching { radioFromJson(PublicHttp.text(ngheAnApi,entry.page)) }.getOrNull() ?: entry.url else entry.url
    }
}
