package com.khiemthi.dienthoai;

import java.util.Collections;
import java.util.List;
import java.util.Set;

public final class PhoneSearchPolicyTest {
    private static final String MOBILE = "0900000101";
    private static final String ALTERNATE = "0910000202";
    private static final String LANDLINE = "02400003030";

    public static void main(String[] args) {
        PhoneSearch.Contact<String> contact =
                new PhoneSearch.Contact<>("Nguyễn", "Nguyễn  Đăng  An", List.of(MOBILE, ALTERNATE));
        PhoneSearch name = new PhoneSearch("nguyen  dang");
        equal(true, name.contact(contact));
        equal(List.of(MOBILE, ALTERNATE), name.extraNumbers(contact, Collections.emptySet()));
        equal(List.of(ALTERNATE), name.extraNumbers(contact,
                Set.of(new PhoneSearch.Number("+84 90 000 0101").identity)));
        equal(List.of(), name.extraNumbers(contact, Set.of(MOBILE, ALTERNATE)));

        PhoneSearch alternate = new PhoneSearch("91 000");
        equal(true, alternate.contact(contact));
        equal(List.of(ALTERNATE), alternate.extraNumbers(contact, Set.of(MOBILE)));
        equal(List.of(), alternate.extraNumbers(contact, Set.of(ALTERNATE)));
        equal(true, new PhoneSearch("+849100002").number(new PhoneSearch.Number(ALTERNATE)));
        equal(false, new PhoneSearch("anh 0101").number(new PhoneSearch.Number(MOBILE)));

        PhoneSearch.Contact<String> other =
                new PhoneSearch.Contact<>("May", "May", List.of(LANDLINE, "0980000101"));
        equal(List.of(), new PhoneSearch("").extraNumbers(contact, Collections.emptySet()));
        equal(List.of(), new PhoneSearch("nguyen").extraNumbers(other, Collections.emptySet()));
        equal(List.of("0980000101"), new PhoneSearch("0101").extraNumbers(other, Set.of(MOBILE)));
        equal(LANDLINE, new PhoneSearch.Number("0084 24 0000 3030").identity);
        equal(LANDLINE, new PhoneSearch.Number("842400003030").identity);
        equal(new PhoneSearch.Number("+1 202 555 0101").identity,
                new PhoneSearch.Number("001 202 555 0101").identity);
        equal("", new PhoneSearch.Number("-1").identity);
        equal(true, new PhoneSearch("bao tri").name(PhoneSearch.nameKey("Bảo trì")));

        equal(List.of(ALTERNATE), alternate.extraNumbers(contact, Collections.emptySet()));
        equal(List.of(), new PhoneSearch("55555").extraNumbers(contact, Collections.emptySet()));
        equal(List.of(MOBILE), new PhoneSearch("0101").extraNumbers(contact, Collections.emptySet()));
        System.out.println("Phone call and contact search: 20 checks passed");
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
