package com.apk.radio.core

import java.util.Locale

object SupplementalCatalog {
    const val SERVER = "Nguồn bổ sung"

    data class Row(
        val id: String,
        val name: String,
        val epgId: String,
        val group: String,
        val aliases: List<String>,
        val urls: List<String>
    ) {
        val radio: Boolean = group == "VOV" || group == "VOH" || group.startsWith("Radio ")
        val key: String = if (radio) "radio:" + RadioStreams.stationId(name)
            else "tv:" + ChannelListPolicy.identity(name)
    }

    private val snapshot = """
vtv1	VTV1	vtv1hd.VN	VTV		
vtv2	VTV2	vtv2hd.VN	VTV		
vtv3	VTV3	vtv3hd.VN	VTV		
vtv4	VTV4	vtv4hd.VN	VTV		
vtv5	VTV5	vtv5hd.VN	VTV		
vtv6	VTV6	vtv6hd.VN	Thể thao		
vtv7	VTV7	vtv7hd.VN	VTV		
vtv8	VTV8	vtv8hd.VN	VTV		
vtv9	VTV9	vtv9hd.VN	VTV		
vtv-can-tho	VTV10	vtvcantho.VN	VTV	VTV Cần Thơ;VTV10 HD;vtv10hd	
vtv5-tay-nam-bo	VTV5 Tây Nam Bộ	vtv5hdtnb.VN	VTV		
vtv5-tay-nguyen	VTV5 Tây Nguyên	vtv5hdtn.VN	VTV		
vietnam_today	Vietnam Today	vietnamtoday.VN	VTV	Việt Nam Today;VietNam Today	
on-vie-giai-tri	VTVcab 1 - ON Vie Giải Trí	onviegiaitri.VN	VTVcab	ON Vie Giải Trí;ON Vie	
on-phim-viet	VTVcab 2 - ON Phim Việt	onphimviet.VN	VTVcab	ON Phim Việt	
on-movies	VTVcab 4 - ON Movies	onmovies.VN	VTVcab	ON Movies;ON Movies - You TV	
on-e-channel	VTVcab 5 - ON E Channel	onechannel.VN	VTVcab	ON E Channel	
on-o2tv	VTVcab 7 - ON O2TV	ono2tv.VN	VTVcab	ON O2TV	
on-bibi	VTVcab 8 - ON BiBi	onbibi.VN	VTVcab	ON BiBi	
on-info-tv	VTVcab 9 - ON Info TV	oninfotv.VN	VTVcab	ON Info TV	
on-cine	VTVcab 10 - ON Cine	oncine.VN	VTVcab	ON Cine	
on-style-tv	VTVcab 12 - ON Style TV	onstyle.VN	VTVcab	ON Style TV;ON Style;ON Style HD	
vtvcab13hd-vtv-cab	VTVcab 13 - ON Homeshopping	onhomeshopping.VN	VTVcab	ON Homeshopping;ON Home Shopping	
on-music	VTVcab 15 - ON Music	onmusic.VN	VTVcab	ON Music	
on-trending-tv	VTVcab 17 - ON Trending TV	ontrending.VN	VTVcab	ON Trending TV	
on-vie-dramas	VTVcab 19 - ON Vie Dramas	onviedramas.VN	VTVcab	ON Vie Dramas;Vie Dramas	
on-vfamily	VTVcab 20 - ON VFamily	onvfamily.VN	VTVcab	ON VFamily	
vtvcab21hd-vtv-cab	VTVcab 21 - ON Kids	onkids.VN	VTVcab	ON Kids	
vtvcab22hd-vtv-cab	VTVcab 22 - Life TV	onlife.VN	VTVcab	ON Life;Life TV	
onsports	VTVcab 3 - ON Sports	onsports.VN	Thể thao	ON Sports	
onsportsplus	VTVcab 6 - ON Sports+	onsportsplus.VN	Thể thao	ON Sports+;ON Sport+	
onfootball	VTVcab 16 - ON Football	onfootball.VN	Thể thao	ON Football	
onsportsnews	VTVcab 18 - ON Sports News	onsportsnews.VN	Thể thao	ON Sports News;ON Sport News	
vtvcab23hd-vtv-cab	VTVcab 23 - Golf Channel	ongolf.VN	Thể thao	ON Golf;Golf Channel	
htv-the-thao	HTV Thể Thao	htvthethaohd.VN	Thể thao	HTV Sports	
spotv-1	SPOTV 1 - Tiếng Anh		Thể thao	SPOTV 1	
spotv-2	SPOTV 2 - Tiếng Anh		Thể thao	SPOTV 2	
htv1	HTV1	htv1.VN	HTV		
htv2	HTV2	htv2hd.VN	HTV		
htv3	HTV3	htv3.VN	HTV		
htv-key	HTV4	htvkey.VN	HTV	HTV Key	
htv5-bchannel	HTV5 - BChannel	anvienhd.VN	HTV	HTV5;HTV5 - B Channel	
htv7	HTV7	htv7hd.VN	HTV		
htv9	HTV9	htv9hd.VN	HTV		
htvc-ca-nhac	HTVC Ca Nhạc	htvccanhachd.VN	HTV		
htvc-du-lich-va-cuoc-song	HTVC Du Lịch và Cuộc Sống	htvcdulichhd.VN	HTV	HTVC Du lịch Cuộc sống	
htvc-gia-dinh	HTVC Gia Đình	htvcgiadinhhd.VN	HTV		
htvc-phim	HTVC Phim	htvcphimhd.VN	HTV		
htvc-phu-nu	HTVC Phụ Nữ	htvcphunuhd.VN	HTV		
htvc-thuan-viet	HTVC Thuần Việt	htvcthuanviethd.VN	HTV		
htvc-plus	HTVC+	htvcplushd.VN	HTV	HTVC Plus	
sctv1	SCTV1	sctv1hd.VN	SCTV		
sctv2	SCTV2	sctv2hd.VN	SCTV	SCTV2 - TodayTV	
sctv3	SCTV3	sctv3hd.VN	SCTV		
sctv4	SCTV4	sctv4hd.VN	SCTV		
sctv5	SCTV5	sctv5hd.VN	SCTV		
sctv6	SCTV6	sctv6hd.VN	SCTV		
sctv7	SCTV7	sctv7hd.VN	SCTV		
sctv8	SCTV8	sctv8hd.VN	SCTV		
sctv9	SCTV9	sctv9hd.VN	SCTV		
sctv10	SCTV10	sctv10hd	SCTV		
sctv11	SCTV11	sctv11hd.VN	SCTV		
sctv12	SCTV12	sctv12hd.VN	SCTV		
sctv13	SCTV13	sctv13hd.VN	SCTV		
sctv14	SCTV14	sctv14hd.VN	SCTV		
sctv15	SCTV15	sctv15hd.VN	Thể thao	SSport2;SCTV15 - SSport2	
sctv16	SCTV16	sctv16hd.VN	SCTV		
sctv17	SCTV17	sctv17hd.VN	Thể thao	SSport;SCTV17 - SSport	
sctv18	SCTV18	sctv18hd.VN	SCTV		
sctv19	SCTV19	sctv19hd.VN	SCTV		
sctv20	SCTV20	sctv20hd.VN	SCTV		
sctv21	SCTV21	sctv21hd.VN	SCTV	SCTV21 - Việt Nam Ký Ức	
sctv22	SCTV22	sctv22hd.VN	Thể thao	SSport1;SCTV22 - SSport1	
sctvphimtonghop	SCTV Phim Tổng Hợp	sctvhdpth.VN	SCTV		
sctv4k	SCTV 4K	sctv4k	SCTV		
antv-hd	ANTV	antvhd.VN	Thiết yếu	An Ninh TV;An ninh	
qpvn-hd	QPVN	qpvnhd.VN	Thiết yếu	Quốc phòng Việt Nam	
thvl1-th-vinh-long	THVL1	thvl1hd.VN	Địa phương	THVL1 | TH Vĩnh Long;THVL1 - Báo và PTTH Vĩnh Long;Vĩnh Long 1;TH Vĩnh Long 1;vinhlong1hd	
thvl2-th-vinh-long	THVL2	thvl2hd.VN	Địa phương	THVL2 | TH Vĩnh Long;THVL2 - Báo và PTTH Vĩnh Long;Vĩnh Long 2;TH Vĩnh Long 2;vinhlong2hd	
thvl3-th-vinh-long	THVL3	thvl3hd.VN	Địa phương	THVL3 | TH Vĩnh Long;THVL3 - Báo và PTTH Vĩnh Long;Vĩnh Long 3;TH Vĩnh Long 3;vinhlong3hd	
thvl4-th-vinh-long	THVL4	thvl4hd.VN	Địa phương	THVL4 | TH Vĩnh Long;THVL4 - Báo và PTTH Vĩnh Long;Vĩnh Long 4;TH Vĩnh Long 4;vinhlong4hd	
thvl5-th-vinh-long	THVL5	thvl5hd.VN	Địa phương	THVL5 | TH Vĩnh Long;THVL5 - Báo và PTTH Vĩnh Long;Vĩnh Long 5;TH Vĩnh Long 5;vinhlong5hd	
thvli_phim-th-vinh-long	THVL Phim	thvli_phim.VN	Địa phương	THVL Phim | TH Vĩnh Long	
thvli_giai_tri-th-vinh-long	THVL Giải Trí	thvli_giai_tri.VN	Địa phương	THVL Giải Trí | TH Vĩnh Long	
thvli_thieunhi-th-vinh-long	THVL Thiếu Nhi	thvli_thieu_nhi.VN	Địa phương	THVL Thiếu Nhi | TH Vĩnh Long	
thvli_chuyen_de-th-vinh-long	THVL Chuyên Đề	thvli_chuyen_de.VN	Địa phương	THVL Chuyên Đề | TH Vĩnh Long	
tayninhtv	Tây Ninh TV	tayninh1.VN	Địa phương	TN HD | TH Tây Ninh;Tây Ninh TV - Báo và PTTH Tây Ninh	
atv1-th-an-giang	ATV1 An Giang	angiang1.VN	Địa phương	ATV1;ATV1 HD | TH An Giang;ATV1 - Báo và PTTH An Giang	https://tv.angiangtv.vn/live/kgtv/kgtv.m3u8
atv-hd-th-an-giang	ATV2 An Giang	angiang2.VN	Địa phương	ATV2;ATV2 HD | TH An Giang;ATV2 | Báo và PTTH An Giang	https://tv.angiangtv.vn/live/kgtv2/kgtv2.m3u8
ktg1-hd-th-kien-giang	ATV3 An Giang	angiang3.VN	Địa phương	ATV3;ATV3 HD | TH An Giang;ATV3 - Báo và PTTH An Giang	https://tv.angiangtv.vn/live/kgtv1/kgtv1.m3u8
ltv-th-lam-dong	LTV1 Lâm Đồng	lamdong1.VN	Địa phương	LTV1;LTV1 HD | TH Lâm Đồng;LTV1 - Báo và PTTH Lâm Đồng	
btv-hd-th-binh-thuan	LTV2 Lâm Đồng	lamdong2.VN	Địa phương	LTV2;LTV2 HD | TH Lâm Đồng - KV Bình Thuận;LTV2 - Báo và PTTH Lâm Đồng	
btv6	BTV6 - Shopping 24H		Địa phương	BTV6	
ctv-hd-th-ca-mau	CTV Cà Mau	camau.VN	Địa phương	CTV;CTV HD | TH Cà Mau;CTV - Báo và PTTH Cà Mau	
thtpc-hd-th-can-tho	Cần Thơ TV 1	cantho1.VN	Địa phương	Cần Thơ 1;Cần Thơ TV 1 | TH Cần Thơ	https://live.canthotv.vn/live/tv/playlist.m3u8
hgtv-hd-th-hau-giang	Cần Thơ TV 2	cantho2.VN	Địa phương	Cần Thơ 2;Cần Thơ TV 2 | TH Cần Thơ	https://live.canthotv.vn/cs2/live.stream/playlist.m3u8
stv-th-soc-trang-2	Cần Thơ TV 3	cantho3.VN	Địa phương	Cần Thơ 3;Cần Thơ TV 3 | TH Cần Thơ	https://live.canthotv.vn/cs3/tv/playlist.m3u8
dnrtv1-hd-th-dong-nai	ĐNRTV1 Đồng Nai	dongnai1.VN	Địa phương	ĐNRTV1;ĐNNRTV1;ĐNRTV1 HD | TH Đồng Nai	
dnrtv2-hd-th-dong-nai	ĐNRTV2 Đồng Nai	dongnai2.VN	Địa phương	ĐNRTV2;ĐNNRTV2;ĐNRTV2 HD | TH Đồng Nai	
dnrtv3-hd-th-dong-nai	ĐNRTV3 Đồng Nai		Địa phương	ĐNRTV3;ĐNNRTV3;ĐNRTV3 HD | TH Đồng Nai;ĐNNRTV3 - Báo và PTTH Đồng Nai	
thdt1-hd-th-dong-thap	THĐT1 Đồng Tháp	dongthap.VN	Địa phương	THĐT1;THĐT1 HD | TH Đồng Tháp;dongthap1	
thdt2-hd-th-dong-thap	THĐT2 Đồng Tháp	dongthap2.VN	Địa phương	THĐT2;THĐT2 HD | TH Đồng Tháp	
da-nangtv1-hd	Đà Nẵng TV1	danang1.VN	Địa phương	DaNangTV1;ĐNRT1	https://live.mediatech.vn/live/285b59a111d76974225a8e3004bfc31a509/playlist.m3u8
da-nangtv2-hd	Đà Nẵng TV2	danang2.VN	Địa phương	DaNangTV2;ĐNRT2	https://live.mediatech.vn/live/2859145290d0d7947ef88b6240123b62474/chunklist.m3u8
drt-hd-dak-lak	DRT Đắk Lắk	daklak.VN	Địa phương	DRT;DRT HD | TH Đắk Lắk	https://cdn.drt.vn/live/285a27750861b964c27af22091662a74f2f/playlist.m3u8
thgl-hd-gia-lai	GTV Gia Lai	gialai.VN	Địa phương	GTV;GTV | TH Gia Lai	https://tv.gialaitv.vn/tv.m3u8
trt-hd-thua-thien-hue	Huế TV	hue.VN	Địa phương	HueTV | TH Thừa Thiên Huế;TRT	https://live.huetv.com.vn/TRT-Online/playlist.m3u8
ktv-hd-khanh-hoa	KTV Khánh Hòa	khanhhoa.VN	Địa phương	KTV;KTV HD | TH Khánh Hòa	https://cdnbaokhanhhoa.com/live/1332e3a79e27_std.m3u8
ntv-hd-ninh-thuan	KTV1 Khánh Hòa	khanhhoa1.VN	Địa phương	KTV1;KTV1 HD | TH Khánh Hòa	https://cdnbaokhanhhoa.com/live/90405a889081_std.m3u8
ptq-hd-quang-ngai	Quảng Ngãi TV1	quangngai.VN	Địa phương	QNgTV1;QuangNgaiTV1 | TH Quảng Ngãi	https://live.mediatech.vn/live/285aaa79b4b265a457d81bb72bc32e2c114/playlist.m3u8
quang-ngai-tv2	Quảng Ngãi TV2		Địa phương	QNgTV2;QuangNgaiTV2 | TH Quảng Ngãi;quangngai2	
qrtv-hd-quang-tri	QRTV Quảng Trị	quangtri.VN	Địa phương	QTTV;QRTV;QRTV HD | TH Quảng Trị	https://tructuyen.baoquangtri.vn:5443/LiveApp/streams/20VcR6dL2B9Krwob13486956694488871.m3u8
hanoi-tv1-hd	HanoiTV1	hanoi1.VN	Địa phương	Hà Nội 1;Hà Nội TV1	https://cloudstreamhntv.tek4tv.vn/capture/smil:HN1.smil/playlist.m3u8
hanoi-tv2-hd	HanoiTV2	hanoi2.VN	Địa phương	Hà Nội 2;Hà Nội TV2	https://cloudstreamhntv.tek4tv.vn/live/smil:HN2.smil/playlist.m3u8
btv-hd-bac-ninh	Bắc Ninh TV	bacninh.VN	Địa phương	BTN HD | TH Bắc Ninh;BTV - Báo và PTTH Thành Phố Bắc Ninh	https://live.mediatech.vn/live/285f5f227e988ab4445a2138091d3d62e8d/chunklist.m3u8
crtv-hd-cao-bang	CRTV Cao Bằng	caobang.VN	Địa phương	CRTV;CRTV HD | TH Cao Bằng	https://stream.thingnet.vn/live/smil:CRTV.smil/playlist.m3u8
dtv-dien-bien	ĐTV Điện Biên	dienbien.VN	Địa phương	ĐTV;ĐTV | TH Điện Biên;ĐTV HD - Báo Điện Biên Phủ	https://live.mediatech.vn/live/2855dfeccb7f49a41a2b0441b3bfeda413c/playlist.m3u8
httv-hd-ha-tinh	BHTTV Hà Tĩnh	hatinh.VN	Địa phương	BHTTV;BHTTV HD | TH Hà Tĩnh	https://cohauw9bgpvod.vcdn.cloud/httv1/index.m3u8
thp-hd-hai-phong	THP Hải Phòng	haiphong.VN	Địa phương	THP;THP HD | TH Hải Phòng	https://cdn.thhp.vn/live/285a4c99665fdf84e94956c66bc7dc7eb5d/playlist.m3u8
thp-plus-hd-hai-phong	THP3 Hải Phòng	haiphongplus.VN	Địa phương	THP3;THP3 HD | TH Hải Phòng;haiphong3;THP Plus	https://cdn.thhp.vn/live/28548ca35823d41426d8b3da7ed82bdab13/playlist.m3u8
hy-hd-hung-yen	HY Hưng Yên	hungyen.VN	Địa phương	HY;HY HD | TH Hưng Yên	https://live.mediatech.vn/live/285f5449d7d7d2946e0bd2d54b7e60f25a4/chunklist.m3u8
ltv-hd-lai-chau	LTV Lai Châu	laichau.VN	Địa phương	LTV - Báo Lai Châu;LTV HD | TH Lai Châu	
lstv-hd-lang-son	LSTV Lạng Sơn	langson.VN	Địa phương	LSTV;LSTV HD | TH Lạng Sơn	https://stream.langsontv.vn/live/285c78da0c246524c90917842f8de03bd21/playlist.m3u8
thlc-hd-lao-cai	THLC Lào Cai	laocai.VN	Địa phương	THLC;THLC HD | TH Lào Cai	https://live.baolaocai.vn/channel2/stream.m3u8
ntv-hd-nghe-an	NTV Nghệ An	nghean.VN	Địa phương	NTV;NTV HD | TH Nghệ An	https://live.mediatech.vn/live/2859591eef2e92249b682db021f4247c364/playlist.m3u8
ntv-hd-ninh-binh	NBTV Ninh Bình	ninhbinh.VN	Địa phương	NBTV;NTV HD | TH Ninh Bình	https://live.mediatech.vn/live/28597f8fd7ea5064d0f84ab00b3699dfd86/chunklist.m3u8
ptv-hd-phu-tho	PTV Phú Thọ	phutho.VN	Địa phương	PTV;PTV HD | TH Phú Thọ	https://cdn.3ssoft.vn/live/phuthotv/phuthotv/index.m3u8
qtv1-hd-quang-ninh	QTV1 Quảng Ninh	quangninh1.VN	Địa phương	QTV1;QTV1 HD | TH Quảng Ninh	https://cdn.baoquangninh.vn/live/285f5e4256ea38d48eebdc6175909c847fe/playlist.m3u8
qtv3-hd-quang-ninh	QTV3 Quảng Ninh	quangninh3.VN	Địa phương	QTV3;QTV3 HD | TH Quảng Ninh	https://live.baoquangninh.vn/qtvlive/tv3live.m3u8
stv-hd-son-la	STV Sơn La	sonla.VN	Địa phương	STV;SNews - TH Sơn La HD;STV HD | TH Sơn La	https://live.mediatech.vn/live/28595222e707a364251b8724717894baa46/playlist.m3u8
tn1-hd-thai-nguyen	TN1 Thái Nguyên	thainguyen.VN	Địa phương	TN;TN1;TN1 HD | TH Thái Nguyên	https://streaming.thainguyentv.vn/hls/livestream.m3u8
ttv-hd-thanh-hoa	TTV Thanh Hóa	thanhhoa.VN	Địa phương	TTV HD | TH Thanh Hóa;TTV HD - Báo và PTTH Thanh Hóa	
ttv-hd-tuyen-quang	TTV Tuyên Quang	tuyenquang.VN	Địa phương	TTV HD | TH Tuyên Quang;TTV HD - Báo và PTTH Tuyên Quang	https://streaming.tuyenquangtv.vn/channel/tuyenquang/playlist.m3u8
HiTV	HiTV	hitv.VN	Địa phương		
YouTV	YouTV	youtv.VN	Địa phương		
tv360.sk1	TV360+ 1	tv360Plus1.VN	Sự kiện trực tiếp	TV360+1	
tv360.sk2	TV360+ 2	tv360Plus2.VN	Sự kiện trực tiếp	TV360+2	
tv360.sk3	TV360+ 3	tv360Plus3.VN	Sự kiện trực tiếp	TV360+3	
tv360.sk4	TV360+ 4	tv360Plus4.VN	Sự kiện trực tiếp	TV360+4	
tv360.sk5	TV360+ 5	tv360Plus5.VN	Sự kiện trực tiếp	TV360+5	
tv360.sk6	TV360+ 6	tv360Plus6.VN	Sự kiện trực tiếp	TV360+6	
tv360.sk7	TV360+ 7	tv360Plus7.VN	Sự kiện trực tiếp	TV360+7	
tv360.sk8	TV360+ 8	tv360Plus8.VN	Sự kiện trực tiếp	TV360+8	
tv360.sk9	TV360+ 9	tv360Plus9.VN	Sự kiện trực tiếp	TV360+9	
giong-ca-de-doi	Giọng Ca Để Đời		Phim & giải trí		
tv360.Mekong	Mekong	tv360.mekong	Phim & giải trí		
tv360.PhimAuMy	Phim Âu Mỹ	tv360.phimaumy	Phim & giải trí		
tvb-vietnam	TVB Việt Nam		Quốc tế	TVB VN;tvbvn	
warnertv	Warner TV	warnertvhd.VN	Quốc tế		
hbo	HBO	hbohd.VN	Quốc tế		
cinemaworld	CinemaWorld	cinemaworldhd.VN	Quốc tế	Cinema World	
axn	AXN	axnhd.VN	Quốc tế		
cinemax	Cinemax	cinemaxhd.VN	Quốc tế		
cartoonnetwork	Cartoon Network	cartoonhd.VN	Quốc tế		
cartoonito	Cartoonito	boomerang.VN	Quốc tế	Boomerang	
bbc-cbeebies	BBC CBeebies	bbc.cbeebies.VN	Quốc tế	CBeebies;cbeebies	
dmax	DMAX	dmax.VN	Quốc tế		
dreamworks	DreamWorks	dreamworks.VN	Quốc tế		
davinci	DaVinci	davinci.VN	Quốc tế	Da Vinci	
hollywoodclassic	Hollywood Classic	hollywoodclassics.VN	Quốc tế	Hollywood Classics	
kix	KIX	kix.VN	Quốc tế		
happykidshd	Happy Kids	happykids.VN	Quốc tế		
womanhd	Woman HD	woman.VN	Quốc tế		
animal-planet-vn	Animal Planet	animalhd.VN	Quốc tế		
boxmusic	Box Music	boxmusic.VN	Quốc tế		
outdoorhd	Outdoor HD	outdoorhd.VN	Quốc tế		
channelnewsasia	CNA	cna.VN	Quốc tế	Channel News Asia	
tv5	TV5Monde	tv5monde.VN	Quốc tế	TV5	
discovery	Discovery	discoveryhd.VN	Quốc tế		
tlc	TLC	tlchd.VN	Quốc tế	Travel Living Channel;Travel Living Channel - TLC	
discoveryasia	Discovery Asia	discoveryasiahd.VN	Quốc tế		
fashiontv	Fashion TV	fashionhd.VN	Quốc tế	Fashion	
afnhd	Asia Food Network	afnhd.VN	Quốc tế	AFN;Asia Food Network HD (AFN HD)	
hgtv	HGTV	hgtv.VN	Quốc tế		
kbsworld	KBS World	kbsworld.VN	Quốc tế		
nhk	NHK World Japan	nhkworld.VN	Quốc tế	NHK World	
france24	France 24	france24eng.VN	Quốc tế	France 24 English	
cnbcsd	CNBC	369813	Quốc tế		
historyhd	History HD	historyhd.VN	Quốc tế	History	
dw	DW	dw.VN	Quốc tế	DW - Deutsche Welle;Deutsche Welle	https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/master.m3u8
cnn	CNN - Việt Nam	cnn.VN	Quốc tế	CNN	
arirang	Arirang	arirang.VN	Quốc tế		
boxmovie	Box Movie	boxmovie1.VN	Quốc tế	Box Movie 1	
boxhits	Box Hits	boxhits.VN	Quốc tế		
bloomberg	Bloomberg - Việt Nam	bloomberg.VN	Quốc tế	Lloomberg - Việt Nam;Bloomberg	
bbclifestyle	BBC Lifestyle	bbc.lifestyle.VN	Quốc tế		
bbcnews	BBC World News	bbc.news.VN	Quốc tế	BBC News;bbcworldnews	
bbcearth	BBC Earth	bbc.earth.VN	Quốc tế		
abcaustralia	ABC Australia	abc.australia.VN	Quốc tế		
cnn-tieng-anh	CNN - Tiếng Anh	cnn	Quốc tế	CNN English	
abc-news	ABC News - Tiếng Anh		Quốc tế	ABC News	
ack_tv_main	AKC TV - Tiếng Anh		Quốc tế	ACK TV - Tiếng Anh;ACK TV;AKC TV	https://install.akctvcontrol.com/speed/broadcast/138/desktop-playlist.m3u8
ack_tv_meethb	AKC TV - Meet the Breeds		Quốc tế	ACK TV - Meet the Breeds	https://install.akctvcontrol.com/speed/broadcast/139/desktop-playlist.m3u8
ack_tv_puppies	AKC TV - Puppies 24/7		Quốc tế	ACK TV - Puppies 24/7 - Tiếng Anh;AKC TV - Puppies 24/7 - Tiếng Anh	https://install.akctvcontrol.com/speed/broadcast/140/desktop-playlist.m3u8
bloomberg-tieng-anh	Bloomberg - Tiếng Anh		Quốc tế	Bloomberg English	
abc-kids-tieng-anh	ABC Kids - Tiếng Anh		Quốc tế	ABC Kids	
cgtn	CGTN		Quốc tế	CGTN - China Global Television Network	https://english-livebkali.cgtn.com/live/encgtn_0.m3u8
cgtn-english	CGTN Documentary		Quốc tế	CGTN Documentary - China Global Television Network	https://english-livebkali.cgtn.com/live/doccgtn_0.m3u8
cgtn-france	CGTN Français		Quốc tế	CGTN Francais - China Global Television Network	https://francais-livews.cgtn.com/hls/LSvev95OuFZtKLc6CeKEFYXj220802LSTeV6PO0Ut9r71Uq3k5goCA220802cd/playlist.m3u8
cgtn-rusian	CGTN Русский		Quốc tế	CGTN Русский - China Global Television Network;CGTN tiếng Nga	https://russian-livews.cgtn.com/hls/LSvexABhNipibK5KRuUkvHZ7220802LSTeze9o8tdFXMHsb1VosgoT220802cd/playlist.m3u8
vov1	VOV1	vov1.VN	VOV		https://audio-lss.vov.vn/live/vov1.m3u8;https://stream.vovlive.vn/vovlive/vov1vov5Vietnamese.sdp_aac/playlist.m3u8
vov2	VOV2		VOV		https://audio-lss.vov.vn/live/vov2.m3u8
vov3	VOV3	vov3.VN	VOV		https://audio-lss.vov.vn/live/vov3.m3u8;https://stream.vovlive.vn/vovlive/vov3.sdp_aac/playlist.m3u8
vov4	VOV4		VOV		https://audio-lss.vov.vn/live/vov4.m3u8
VOV_Sonata_FM89	VOV Sonata FM 89		VOV	VOV Sonata FM89;VOV Sonata	https://audio-lss.vov.vn/live/sonata.m3u8
vov_world_service	VOV5		VOV	VOV5 WORLD	https://audio-lss.vov.vn/live/vov5.m3u8
vov_english_service	VOV5 English 24/7		VOV	VOV English 24/7;VOV 24/7;VOV5 English	https://audio-lss.vov.vn/live/vov24_7.m3u8;https://stream.vovlive.vn/vovlive/vov247vov5English.sdp_aac/playlist.m3u8
vovgt_hanoi	VOV Giao thông Hà Nội	vovgtHN.VN	VOV	VOVGT HANOI;VOV GTHN	https://play.vovgiaothong.vn/live/gthn/playlist.m3u8;https://stream.vovlive.vn/vovlive/vovGTHN.sdp_aac/playlist.m3u8
vovgt_tphcm	VOV Giao thông Hồ Chí Minh	vovgtHCM.VN	VOV	VOVGT TPHCM;VOV GTHCM	https://play.vovgiaothong.vn/live/gthcm/playlist.m3u8;https://stream.vovlive.vn/vovlive/vovGTHCM.sdp_aac/playlist.m3u8
vov_mekongfm	VOV Mê Công (Mekong)	vovgtMeKong.VN	VOV	VOVGT MEKONG;VOV Mê Kông;VOV Mekong	https://play.vovgiaothong.vn/live/mekong/playlist.m3u8
vov_radio3260	VOV Giao thông Duyên Hải		VOV	VOVGT DUYEN HAI;VOV Giao thông Duyên Hải FM 91.5;VOVGT Duyên Hải	
voh-fm-999mhz	VOH FM 99.9 MHz	voh.FM99_9.VN	VOH	voh999	https://strm.voh.com.vn/radio/channel3/playlist.m3u8
voh-fm-956mhz	VOH FM 95.6 MHz	voh.FM95_6.VN	VOH	voh956	https://strm.voh.com.vn/radio/channel1/playlist.m3u8
voh-fm-877mhz	VOH FM 87.7 MHz	voh.FM87_7.VN	VOH	voh877	https://strm.voh.com.vn/radio/channel5/playlist.m3u8
voh-am-610khz	VOH AM 610 kHz	voh.AM610.VN	VOH		https://strm.voh.com.vn/radio/channel2/playlist.m3u8
voh-m-fm92-5mhz	VOH FM 92.5 MHz		VOH	VOH-M (FM 92-92.5MHz);VOH FM 92 - 92.5 MHz;voh925	https://strm.voh.com.vn/radio/channel6/playlist.m3u8
khanhhoa-fm106mhz	Khánh Hòa Radio FM 106.5 MHz		Radio địa phương	KHANH HOA (FM106MHz);Khánh Hòa FM 106;Khánh Hòa FM 106.5	
khanhhoa-fm95mhz	Khánh Hòa Radio - Cơ sở Ninh Thuận		Radio địa phương	KHANH HOA (FM95MHz);Khánh Hòa FM 95;Khánh Hòa FM 95 MHz	
phu-tho-fm96mhz	Phú Thọ Radio		Radio địa phương	PHU THO (FM105MHz - FM106MHz);Phú Thọ	https://cdn.3ssoft.vn/audio/phuthotv/phuthotv/index.m3u8
son-la-fm96mhz	Sơn La Radio FM 96 MHz	sonla.FM96.VN	Radio địa phương	SON LA (FM96MHz);Sơn La;sonlaradio	https://cdn.sonlatv.vn/live/285bfb76d0d7a3c4615b853fe7a698e150c/chunklist.m3u8
thanh-hoa-fm	Thanh Hóa Radio		Radio địa phương	THANH HOA RADIO (FM92.3MHz)	
tuyen-quang-radio-fm956mhz	Tuyên Quang Radio		Radio địa phương	TUYEN QUANG RADIO (FM95.6MHz)	https://streaming.tuyenquangtv.vn/channel/tuyenquang_radio/chunks.m3u8
thai-nguyen-fm1065mhz	Thái Nguyên Radio FM 106.5 MHz		Radio địa phương	THAI NGUYEN (FM106.5MHz);Thái Nguyên;thainguyenradio	https://live.mediatech.vn/live/28528cfdcd6bc7c44359b22e7a3a69c5857/playlist.m3u8
lang-son-fm886mhz	Lạng Sơn Radio FM 88.6 MHz		Radio địa phương	LANG SON (FM88.6MHz);Lạng Sơn;langsonradio	https://live-hq.evgcdn.net/live/285dabcfc94f52b458688fe7f601524816e/playlist.m3u8
qnr1-fm978mhz	QNR1 - Quảng Ninh FM 97.8 MHz	quangninh.FM97_8.VN	Radio địa phương	QNR1 (FM97.8MHz);QNR1 - Quảng Ninh;quangninhradio1	https://live.baoquangninh.vn/qtvlive/qnr1.m3u8
qnr2-fm947mhz	QNR2 - Quảng Ninh	quangninh.FM91_7.VN	Radio địa phương	QNR2 (FM94.7MHz);QNR2 - Quảng Ninh;quangninhradio2	https://live.baoquangninh.vn/qtvlive/qnr2.m3u8
hanoi90	Hà Nội FM 90	hanoi.FM90.VN	Radio địa phương	HANOI FM90;hanoi90	https://cloudcdnfm90.tek4tv.vn/HANOIFM90/stream.m3u8
hanoi96	Hà Nội FM 96	hanoi.FM96.VN	Radio địa phương	HANOI FM96;hanoi96	https://cloudcdnfm90.tek4tv.vn/HANOI96/stream.m3u8
hai-phong-fm937	Hải Phòng FM 93.7 MHz	haiphong.FM93_7.VN	Radio địa phương	HAI PHONG FM93.7	https://live.mediatech.vn/live/2853ef29ebf29c64155acb32d102dd69a4a/playlist.m3u8
hai-phong-fm1022	Hải Phòng FM 102.2 MHz	haiphong.FM102_2.VN	Radio địa phương	HAI PHONG FM102.2	https://live-hq.evgcdn.net/live/285c1421f29d05045909836b37313898e2f/playlist.m3u8
hung-yen-radio-fm927mhz	Hưng Yên Radio FM 92.7 MHz	hungyen.FM92_7.VN	Radio địa phương	HUNG YEN RADIO (FM92.7MHz);Hưng Yên;hungyenradio	https://live.mediatech.vn/live/285b6e443bc30734725a940da8b0629655b/playlist.m3u8
bac-ninh-fm92-1mhz	Bắc Ninh Radio		Radio địa phương	BAC NINH FM92.1MHz - FM98.4MHz;Bắc Ninh;bacninhradio	https://live.mediatech.vn/live/285acd5e43b501e4c21b0af4e55810625c8/playlist.m3u8
lao-cai-fm	Lào Cai Radio		Radio địa phương	LAO CAI (FM97MHz - FM98.3 MHz - FM 91 MHz)	
ninh-binh-fm-fm98-1mhz	Ninh Bình Radio FM 98.1 MHz	ninhbinh.FM98_1.VN	Radio địa phương	NINH BINH FM (FM98.1MHz);Ninh Bình;ninhbinhradio	https://live.mediatech.vn/live/285391a08f01f83458793b293c5e9517265/playlist.m3u8
nghe-an-fm99-6mhz	Nghệ An VON FM 99.6 MHz	nghean.FM99_6.VN	Radio địa phương	NGHE AN (FM99.6MHz);Nghệ An FM 99.6	https://live.mediatech.vn/live/285bfb777e354ec43038aa68950adbac3a4/chunklist.m3u8
ha-tinh-fm97-8mhz	Hà Tĩnh Radio FM 97.8 MHz	hatinh.FM97_8.VN	Radio địa phương	HA TINH (FM97.8MHz);Hà Tĩnh;hatinhradio	https://wse.hatinhtv.net/radio/voht/playlist.m3u8
danang-radio-fm98-5mhz	Đà Nẵng Radio FM 98.5 MHz		Radio địa phương	DANANG RADIO (FM98.5MHz);Đà Nẵng	https://live.mediatech.vn/live/2858a998b1c7fbf4522accd5554588ceae3/chunklist.m3u8
hue-radio-fm93mhz	Huế Radio		Radio địa phương	HUE RADIO (FM93.0MHz)	https://live.huetv.com.vn/Radio-online/playlist.m3u8
ptq-radio-quang-ngai-fm102-9mhz	Quảng Ngãi Radio FM 102.9 MHz	quangngai.FM102_9.VN	Radio địa phương	QUANG NGAI FM 102.9MHz	https://live.mediatech.vn/live/2853bb18b89d074498c81d7a0deb32a3755/playlist.m3u8
quang-tri-fm	Quảng Trị Radio	quangtri.FM96_1.VN	Radio địa phương	QUANG TRI FM 96.1MHz - 92.5MHz	https://tructuyen.baoquangtri.vn:5443/WebRTCAppEE/streams/9GwZb90MRel72veq246724788395010.m3u8
gia-lai-fm102mhz	Gia Lai Radio		Radio địa phương	GIA LAI (FM102MHz)	https://tv.gialaitv.vn/radio.m3u8
dak-lak-fm-fm92-4mhz-fm94-7mhz	Đắk Lắk Radio	daklak.FM92_4.VN	Radio địa phương	DAK LAK FM (FM92.4MHz & FM94.7MHz);Đắk Lắk;daklakradio	https://cdn.drt.vn/live/285054c4567dea54b3fb14bfd60d61230b5/chunklist.m3u8
lam-dong-fm97mhz	Lâm Đồng Radio FM 97 MHz	lamdong.FM97.VN	Radio địa phương	LAM DONG (FM97MHz);Lâm Đồng;lamdongradio1	https://cloudstreamthdn.tek4tv.vn/audio/daknong_radio/chunklist.m3u8
dong-nai-radio-fm97-5mhz	Đồng Nai Radio FM 97.5 MHz		Radio địa phương	DONG NAI RADIO (FM97.5MHz);Đồng Nai	http://118.107.85.5:1935/radio/dongnai_aac/playlist.m3u8
vinh-long-fm90-2mhz	Vĩnh Long Radio FM 90.2 MHz (tại Việt Nam)	vinhlong.FM90_2.VN	Radio địa phương	VINH LONG (FM90.2MHz);Vĩnh Long Radio FM 90.2 MHz	
dong-thap-fm98-4mhz	Đồng Tháp Radio FM 98.4 MHz	dongthap.FM98_4.VN	Radio địa phương	DONG THAP (FM98.4MHz);Đồng Tháp;dongthapradio	https://618b88f69e53b.streamlock.net/THDTR/thdtradio/playlist.m3u8
can-tho-fm97-3mhz	Cần Thơ Radio 1		Radio địa phương	CAN THO (FM97.3MHz);canthoradio1	https://live.canthotv.vn/live/radio/playlist.m3u8
an-giang-fm99-4mhz	An Giang FM 99.4 MHz	angiang.FM99_4.VN	Radio địa phương		https://tv.angiangtv.vn/live/kgaudio/kgaudio.m3u8
an-giang-fm93-1mhz	An Giang FM 93.1 MHz	angiang.FM93_1.VN	Radio địa phương	angiangradio2	https://tv.angiangtv.vn/live/kgtv3/kgtv3.m3u8
ca-mau-fm94-6mhz	Cà Mau Radio FM 94.6 MHz	camau.FM94_6.VN	Radio địa phương	CA MAU FM (FM94.6MHz)	http://tv.ctvcamau.vn/live/radio/radio.m3u8
""".trim('\n')

    val rows: List<Row> by lazy {
        snapshot.lineSequence().filter { it.isNotBlank() }.map { line ->
            val parts = line.split('\t')
            Row(parts[0], parts[1], parts[2], parts[3],
                parts[4].split(';').filter { it.isNotBlank() },
                parts.getOrElse(5) { "" }.split(';').filter { it.isNotBlank() })
        }.toList()
    }

    private fun nameToken(name: String, radio: Boolean): String {
        val text = if (radio) RadioStreams.normalizedName(name) else ChannelListPolicy.baseName(name)
            .replace("+", " plus ")
            .replace(Regex("\\b\\d+\\s*fps\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\b(hd|sd|fhd|1080p|720p|480p|360p)\\b", RegexOption.IGNORE_CASE), "")
        return ChannelListPolicy.fold(text).replace(" ", "")
    }

    private fun epgToken(value: String): String = value.lowercase(Locale.ROOT)
        .substringBefore('@').removeSuffix(".vn").replace(Regex("[^a-z0-9]"), "")
        .removeSuffix("hd").removeSuffix("sd")

    private fun <K> uniqueIndex(pairs: List<Pair<K, Row>>): Map<K, Row> =
        pairs.groupBy({ it.first }, { it.second }).mapValues { (_, candidates) -> candidates.distinctBy { it.id } }
            .filterValues { it.size == 1 }.mapValues { it.value.single() }

    private val names by lazy {
        uniqueIndex(rows.flatMap { row ->
            val labels = listOf(row.name, row.id) + row.aliases
            val expanded = if (row.group == "Quốc tế" && !row.name.contains("Việt Nam") &&
                !row.name.contains("Tiếng Anh")) labels + labels.map { "$it - Việt Nam" } else labels
            expanded.map { (row.radio to nameToken(it, row.radio)) to row }
        }.filter { it.first.second.isNotBlank() })
    }

    private val epg by lazy {
        uniqueIndex(rows.filter { it.epgId.isNotBlank() }.map { (it.radio to epgToken(it.epgId)) to it })
    }

    fun match(name: String, epgId: String, radio: Boolean): Row? {
        val token = nameToken(name, radio)
        val exact = names[radio to token] ?: if (!radio) names[radio to token.removeSuffix("hd").removeSuffix("sd")] else null
        val fromEpg = epg[radio to epgToken(epgId)]
        if (!radio && token in setOf("ttv", "ntv", "ltv", "tn", "btv") && fromEpg != null) return fromEpg
        if (exact != null) return exact
        if (fromEpg != null) return fromEpg
        val key = if (radio) "radio:" + RadioStreams.stationId(name) else "tv:" + ChannelListPolicy.identity(name)
        return keys[key]
    }

    private val keys by lazy { uniqueIndex(rows.map { it.key to it }) }

    fun byKey(key: String): Row? = keys[key]

    private val legacyKeys by lazy {
        uniqueIndex(rows.flatMap { row ->
            (listOf(row.name) + row.aliases).flatMap { alias ->
                listOf(alias, ChannelCatalog.displayName(alias)).map { label ->
                    val key = if (row.radio) "radio:" + RadioStreams.stationId(label)
                        else "tv:" + ChannelListPolicy.identity(label)
                    key to row
                }
            }
        })
    }

    fun migrateKey(oldKey: String): String = keys[oldKey]?.key ?: legacyKeys[oldKey]?.key ?: oldKey

    fun acceptsSource(row: Row, url: String): Boolean {
        val path = runCatching { java.net.URI(url).path.orEmpty().lowercase(Locale.ROOT) }.getOrDefault("")
        return when (row.id) {
            "vov_radio3260" -> !path.contains("/gthn/") && !path.contains("giaothong_ha_noi") &&
                !path.contains("giao_thong_ha_noi") && !path.contains("vovgthn")
            "cgtn-english" -> !path.contains("encgtn_0")
            "abc-news" -> !path.endsWith("/abc-nsw.m3u8")
            "quang-ngai-tv2" -> !path.contains("/bentretv/")
            else -> true
        }
    }

    @JvmStatic fun entries(): List<ChannelCatalog.Entry> = rows.map { row ->
        ChannelCatalog.Entry(row.name, row.urls.firstOrNull().orEmpty(), row.radio, row.group, SERVER,
            epgId = row.epgId, backups = row.urls.drop(1))
    }
}
