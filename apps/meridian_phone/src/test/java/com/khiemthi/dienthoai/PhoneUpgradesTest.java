package com.khiemthi.dienthoai;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** Kiểm thử các nâng cấp gọn nhẹ của Điện thoại Meridian: gợi ý T9, tách số dán, lịch sử theo liên hệ và bảng sau cuộc gọi. */
public final class PhoneUpgradesTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void reminderTicketOnlyAuthorizesTheExactNumberOnceEvenInFreshActivity() throws IOException {
        File directory = temporary.newFolder();
        String number = "0900000000";
        String sameIdDifferentNumber = "+1900000000";
        String ticket = "eb868175-4848-49d7-846e-83374cb13946";
        int id = CallbackAlarm.idFor(number);
        assertEquals(id, CallbackAlarm.idFor(sameIdDifferentNumber));
        assertTrue(CallbackAlarm.authorizeTicket(directory, id, number, ticket));
        assertFalse(CallbackAlarm.consumeTicket(directory, id, number, null));
        assertFalse(CallbackAlarm.consumeTicket(directory, id, number, "098dbe28-ee4a-4b81-9bab-98af4f95d5a6"));
        assertFalse(CallbackAlarm.consumeTicket(directory, id + 1, number, ticket));
        assertFalse(CallbackAlarm.consumeTicket(directory, id, sameIdDifferentNumber, ticket));
        assertTrue(CallbackAlarm.consumeTicket(directory, id, number, ticket));
        assertFalse(CallbackAlarm.consumeTicket(directory, id, number, ticket));
    }


    private static MainActivity.Contact contact(long id, String name, String... numbers) {
        MainActivity.Contact c = new MainActivity.Contact();
        c.id = id;
        c.name = name;
        c.numbers.addAll(Arrays.asList(numbers));
        return c;
    }

    private static MainActivity.CallEntry call(long id, String number, String name, int type, long date, long duration) {
        MainActivity.CallEntry e = new MainActivity.CallEntry();
        e.id = id;
        e.number = number;
        e.name = name;
        e.type = type;
        e.date = date;
        e.duration = duration;
        return e;
    }

    @Test
    public void dialSuggestionsMatchesPrefixSubstringAndVietnameseT9() {
        DialSuggestions s = new DialSuggestions();
        s.addContact(contact(1, "Nguyễn Văn An", "0912345678"));
        s.addContact(contact(2, "Trần Bình", "+84987654321"));
        s.addCall(call(10, "0905111222", "Shipper", 2, 5000L, 30L));

        List<DialSuggestions.Entry> byPrefix = s.find("0912", 5);
        assertEquals(1, byPrefix.size());
        assertEquals("Nguyễn Văn An", byPrefix.get(0).name);

        // "an" -> 26 trên bàn phím T9
        List<DialSuggestions.Entry> byT9 = s.find("26", 5);
        assertFalse(byT9.isEmpty());
        assertEquals("Nguyễn Văn An", byT9.get(0).name);

        // Số quốc tế +84 khớp với 0987
        List<DialSuggestions.Entry> byIntl = s.find("0987", 5);
        assertEquals(1, byIntl.size());
        assertEquals("Trần Bình", byIntl.get(0).name);

        // Nhập 1 chữ số "9" phải hiện ngay số 900 đã lưu
        s.addContact(contact(3, "Tổng đài", "900"));
        List<DialSuggestions.Entry> singleDigit = s.find("9", 5);
        assertFalse(singleDigit.isEmpty());
        assertEquals("900", singleDigit.get(0).number);
        assertEquals("Tổng đài", singleDigit.get(0).name);
    }

    @Test
    public void pastedNumbersExtractsAndDeduplicatesFromMessages() {
        String sms = "Gọi anh Minh số 0912.345.678 hoặc +84 912 345 678 nhé. Dự phòng: 0988-111-222.";
        List<PastedNumbers.Candidate> found = PastedNumbers.find(sms);
        assertEquals(2, found.size());
        assertEquals("0912345678", found.get(0).number);
        assertEquals("0988111222", found.get(1).number);
        assertTrue(found.get(0).context.contains("Minh"));
    }

    @Test
    public void contactCallHistoryCombinesAllNumbersNewestFirst() {
        MainActivity.Contact c = contact(1, "Chị Hoa", "0912345678", "0988000111");
        List<MainActivity.CallEntry> all = Arrays.asList(
                call(1, "0912345678", "Chị Hoa", 1, 1000L, 45L),
                call(2, "0900000000", "Người lạ", 2, 2000L, 10L),
                call(3, "+84988000111", "Chị Hoa", 3, 3000L, 0L)
        );
        List<MainActivity.CallEntry> history = ContactCallHistory.forContact(all, c);
        assertEquals(2, history.size());
        assertEquals(3L, history.get(0).id);
        assertEquals(1L, history.get(1).id);
    }

    @Test
    public void afterCallRecordsAndConsumesOnceAndRespectsTimeout() {
        AfterCall.record("0912345678", "Nguyễn Văn An", true, 95L, 10_000L);
        AfterCall.Summary s = AfterCall.consumePending(15_000L);
        assertNotNull(s);
        assertEquals("0912345678", s.number);
        assertTrue(s.title().contains("Nguyễn Văn An"));
        assertNull(AfterCall.consumePending(16_000L));

        // Quá hạn 2 phút -> tự bỏ qua
        AfterCall.record("0912345678", "", false, 0L, 10_000L);
        assertNull(AfterCall.consumePending(200_000L));
    }

    @Test
    public void callLogGroupsToSingleRowPerPersonOrNumberWithNewestOnTop() {
        MainActivity.Contact an = contact(1, "Nguyễn Văn An", "0912345678", "0988000111");
        java.util.Map<String, MainActivity.Contact> map = new java.util.HashMap<>();
        map.put(PhoneNumbers.key("0912345678"), an);
        map.put(PhoneNumbers.key("0988000111"), an);

        // An gọi nhỡ chưa đọc lúc 6h & 9h (2 số khác nhau), người khác gọi 8h, mình gọi lại An lúc 12h
        MainActivity.CallEntry missed1 = call(1, "0912345678", "Nguyễn Văn An", 3, 6_000L, 0L);
        missed1.isRead = false;
        MainActivity.CallEntry missed2 = call(3, "0988000111", "Nguyễn Văn An", 3, 10_000L, 0L);
        missed2.isRead = false;
        List<MainActivity.CallEntry> filtered = Arrays.asList(
                call(4, "0912345678", "Nguyễn Văn An", 2, 12_000L, 60L),
                missed2,
                call(2, "0905111222", "Shipper", 1, 8_000L, 15L),
                missed1
        );
        List<MainActivity.CallEntry> grouped = ContactCallHistory.groupByPerson(filtered, map, true);
        assertEquals(2, grouped.size());
        assertEquals("Nguyễn Văn An", grouped.get(0).name);
        assertEquals(12_000L, grouped.get(0).date);
        assertEquals(3, grouped.get(0).groupCount);
        assertEquals(2, grouped.get(0).unreadMissedCount);
        assertFalse(grouped.get(0).groupSameType);
        assertEquals(3, grouped.get(0).groupEntries.size());
        assertEquals(4L, grouped.get(0).groupEntries.get(0).id);
        assertEquals(3L, grouped.get(0).groupEntries.get(1).id);
        assertEquals(1L, grouped.get(0).groupEntries.get(2).id);
        assertTrue(ContactCallHistory.hasMultipleNumbers(grouped.get(0).groupEntries));

        assertEquals("Shipper", grouped.get(1).name);
        assertEquals(1, grouped.get(1).groupCount);
    }

    @Test
    public void prefsDefaultsKeepAfterCallOffAndDialSuggestionsOn() {
        assertFalse(Prefs.defaultBool(Prefs.AFTER_CALL));
        assertFalse(Prefs.defaultBool(Prefs.CONFIRM_DIAL));
        assertFalse(Prefs.defaultBool(Prefs.KEEP_DIAL_NUMBER));
        assertTrue(Prefs.defaultBool(Prefs.DIAL_SUGGESTIONS));
    }
}
