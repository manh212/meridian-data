package com.ngocnhi.tinnhan;

import java.util.ArrayList;
import java.util.List;

public final class SmsRecipientsTest {
    public static void main(String[] args) {
        List<String> numbers = new ArrayList<>();
        SmsRecipients.addRecipient(numbers, "+84 912-345-678");
        SmsRecipients.addRecipient(numbers, "0912345678");
        SmsRecipients.addRecipient(numbers, "\u200E84912345678");
        SmsRecipients.addRecipient(numbers, "1900");
        SmsRecipients.addRecipient(numbers, "1900");
        SmsRecipients.addRecipient(numbers, "+1 (234) 555-7890");
        SmsRecipients.addRecipient(numbers, null);
        if (!numbers.equals(List.of("+84912345678", "1900", "+12345557890"))) {
            throw new AssertionError(numbers);
        }
        if (SmsRecipients.recipientIndex(numbers, "0912.345.678") != 0) {
            throw new AssertionError("Contact selection lost the local number");
        }
    }
}
