package com.khiemthi.dienthoai;

/**
 * Hằng số ID dùng nội bộ cho các hành động trợ năng và view tag.
 * Không phụ thuộc R.id để gói plugin .mpk chạy thuần DEX trong Meridian.
 */
final class PhoneIds {
    private PhoneIds() {}

    static final int KEY_LAST_LIFT        = 0x7f610001;
    static final int ACTION_CALL_SIM1     = 0x7f610002;
    static final int ACTION_CALL_SIM2     = 0x7f610003;
    static final int ACTION_CALL          = 0x7f610004;
    static final int ACTION_SMS           = 0x7f610005;
    static final int ACTION_COPY          = 0x7f610006;
    static final int ACTION_BLOCK         = 0x7f610007;
    static final int ACTION_ADD_CONTACT   = 0x7f610008;
    static final int ACTION_HISTORY       = 0x7f610009;
    static final int ACTION_DELETE        = 0x7f61000a;
    static final int ACTION_EDIT_CONTACT  = 0x7f61000b;
    static final int ACTION_ZALO_FIND     = 0x7f61000c;
    static final int ACTION_TELEGRAM_FIND = 0x7f61000d;
    static final int ACTION_LINK_0        = 0x7f61000e;
    static final int ACTION_LINK_1        = 0x7f61000f;
    static final int ACTION_LINK_2        = 0x7f610010;
    static final int ACTION_LINK_3        = 0x7f610011;
    static final int ACTION_LINK_4        = 0x7f610012;
    static final int ACTION_LINK_5        = 0x7f610013;
    static final int ACTION_PLAY_RECORDING = 0x7f610014;
    static final int ACTION_CALLER_NOTE    = 0x7f610015;
    static final int ACTION_CUSTOM_ALERT   = 0x7f610016;
    static final int ACTION_EDIT_BEFORE_CALL = 0x7f610017;
    static final int ACTION_SHARE            = 0x7f610018;
    static final int ACTION_DELETE_ALL_NUM   = 0x7f610019;
    static final int ACTION_SPEED_DIAL       = 0x7f61001a;
    static final int ACTION_MULTI_SELECT     = 0x7f61001b;
    static final int ACTION_TOGGLE_SELECT    = 0x7f61001c;
    static final int ACTION_SELECT_ALL       = 0x7f61001d;
    static final int ACTION_CLEAR_SELECT     = 0x7f61001e;
    static final int ACTION_BULK_ACTIONS     = 0x7f61001f;
}
