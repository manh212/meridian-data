package com.khiemthi.dienthoai;

/** Vietnamese emergency and public help lines, and common customer service lines, by group. */
final class Emergency {
    private Emergency() {}

    /** The first group: emergency numbers, free from any phone. */
    static final String[][] NUMBERS = {
            {"113", "Công an: báo tin tội phạm, an ninh trật tự"},
            {"114", "Cứu hỏa, cứu nạn cứu hộ"},
            {"115", "Cấp cứu y tế"},
            {"112", "Tìm kiếm cứu nạn, yêu cầu trợ giúp khẩn cấp"},
            {"111", "Tổng đài quốc gia bảo vệ trẻ em"},
    };

    static final String[] GROUPS = {"Khẩn cấp", "Hỗ trợ công cộng", "Nhà mạng", "Điện lực", "Ngân hàng", "Mua sắm, bán lẻ", "Hàng không"};

    static final String[][][] LINES = {
            NUMBERS,
            {
                    {"19009095", "Đường dây nóng Bộ Y tế"},
                    {"19009068", "Tổng đài Bảo hiểm xã hội Việt Nam"},
                    {"156", "Phản ánh cuộc gọi rác, lừa đảo qua điện thoại"},
                    {"1900969680", "Ngôi nhà Bình yên: hỗ trợ nạn nhân bạo lực gia đình, mua bán người"},
            },
            {
                    {"18008098", "Viettel, chăm sóc khách hàng (miễn phí)"},
                    {"18001091", "VinaPhone, chăm sóc khách hàng (miễn phí)"},
                    {"18001090", "MobiFone, chăm sóc khách hàng (miễn phí)"},
                    {"789", "Vietnamobile, chăm sóc khách hàng"},
            },
            {
                    {"1558", "Tổng đài chăm sóc khách hàng ngành điện EVN (toàn quốc)"},
                    {"19001288", "Điện lực Hà Nội (EVNHANOI)"},
                    {"19001909", "Điện lực miền Trung (EVNCPC)"},
                    {"1900545454", "Điện lực TP Hồ Chí Minh (EVNHCMC)"},
                    {"19006769", "Điện lực miền Bắc (EVNNPC)"},
                    {"19001006", "Điện lực miền Nam (EVNSPC)"},
            },
            {
                    {"1900545413", "Vietcombank"},
                    {"19009247", "BIDV"},
                    {"1900558868", "VietinBank"},
                    {"1900558818", "Agribank"},
                    {"1800588822", "Techcombank (miễn phí)"},
                    {"1900545426", "MB Bank"},
                    {"1900545486", "ACB"},
            },
            {
                    {"18001060", "Thế Giới Di Động: gọi mua hàng (miễn phí)"},
                    {"18001062", "Thế Giới Di Động, Điện Máy Xanh: khiếu nại (miễn phí)"},
                    {"18001061", "Điện Máy Xanh: gọi mua hàng (miễn phí)"},
                    {"18006601", "FPT Shop: mua hàng (miễn phí)"},
                    {"18002097", "CellphoneS: mua hàng (miễn phí)"},
                    {"19001221", "Shopee"},
                    {"19001007", "Lazada"},
                    {"19006035", "Tiki"},
            },
            {
                    {"19001100", "Vietnam Airlines"},
                    {"19001886", "Vietjet Air"},
                    {"19001166", "Bamboo Airways"},
            },
    };
}
