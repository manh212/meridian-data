package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Looper;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Uses only in-memory providers. Exercises the actual two tabs, edit watcher and adapters. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
public class PhoneSearchTest {
    private MainActivity activity;
    private Button[] tabs;
    private EditText search;
    private ListView calls, contacts;
    private String liveName = "Đặng Ánh";
    private int contactQueries, callQueries;
    private boolean extraContacts;

    private final class Fixture extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            MatrixCursor c = new MatrixCursor(columns);
            if (uri.equals(ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) {
                contactQueries++;
                if (extraContacts) {
                    c.addRow(new Object[]{4L, "Nhà Chung", "0084912345678", "four", 4});
                    c.addRow(new Object[]{5L, "Ngoài Nước", "+44 912345678", "five", 5});
                }
                c.addRow(new Object[]{1L, liveName, "0912 345 678", "one", 1});
                c.addRow(new Object[]{1L, liveName, "+84 932 111 222", "one", 1});
                c.addRow(new Object[]{2L, "Chỉ Danh Bạ", "0888 000 111", "two", 2});
                c.addRow(new Object[]{3L, "Nguyễn Đỗ", "+84 977 888 999", "three", 3});
            } else if (uri.equals(CallLog.Calls.CONTENT_URI) && columns.length == 7) {
                callQueries++;
                c.addRow(new Object[]{10, "+84 912-345-678", "Tên cũ", CallLog.Calls.MISSED_TYPE, 6000L, 0, 1});
                c.addRow(new Object[]{9, "0912345678", "0912345678", CallLog.Calls.OUTGOING_TYPE, 5000L, 11, 1});
                c.addRow(new Object[]{8, "0932111222", null, CallLog.Calls.INCOMING_TYPE, 4000L, 25, 1});
                c.addRow(new Object[]{7, "0987000111", "Chỉ Nhật Ký", CallLog.Calls.INCOMING_TYPE, 3000L, 16, 1});
                c.addRow(new Object[]{6, "0977888999", "  ", CallLog.Calls.OUTGOING_TYPE, 2000L, 5, 1});
                c.addRow(new Object[]{5, null, null, CallLog.Calls.MISSED_TYPE, 1000L, 0, 1});
                c.addRow(new Object[]{4, "0327555012", null, CallLog.Calls.INCOMING_TYPE, 900L, 0, 1});
            }
            return c;
        }

        @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError(); }
        @Override public int update(Uri uri, ContentValues values, String filter, String[] args) { return 0; }
        @Override public int delete(Uri uri, String filter, String[] args) { throw new AssertionError(); }
        @Override public String getType(Uri uri) { return null; }
    }

    @Before public void setup() {
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, new Fixture());
        ShadowContentResolver.registerProviderInternal(CallLog.Calls.CONTENT_URI.getAuthority(), new Fixture());
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG);
    }

    private void start(String... permissions) throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(permissions);
        activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        tabs=getField(activity,"tabButtons");
        search=getField(activity,"search");
        calls=getField(activity,"callsList");
        contacts=getField(activity,"contactsList");
        awaitLoad();
    }

    private void awaitLoad() throws Exception {
        ExecutorService worker=getField(activity,"background");
        worker.submit(()->{}).get(6,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void expect(String query,int history,int saved) {
        tabs[1].performClick();
        search.setText(query);
        assertEquals("Recents results: "+query,history,calls.getAdapter().getCount());
        tabs[2].performClick();
        assertEquals("Contacts: "+query,saved,contacts.getAdapter().getCount());
    }

    @Test public void liveNamesOverrideStaleOrNumericCacheAcrossAllNumbers() throws Exception {
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        expect("dang anh",3,1);
        expect("ĐẶNG",3,1);
        expect("đặng ánh",3,1);
        expect("nguyen do",1,1);
        assertEquals(1,callQueries);
        assertEquals(1,contactQueries);
    }

    @Test public void countryAndNationalSearchAreSymmetricAndPartialDigitsStillWork() throws Exception {
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        for (String s : new String[]{"+84 (912) 345678","0084912345678","84912345678","0912-345-678","345678"})
            expect(s,2,1);
        expect("0932111222",1,1);
        expect("0888000111",1,1);
        expect("0987000111",1,0);
    }

    @Test public void recentsCombinesCallAndContactMatchesWithoutChangingContacts() throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("caller_notes",0).edit()
                .putString(PhoneNumbers.key("0327555012"),"Thợ điện").commit();
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        expect("chi nhat ky",1,0);
        expect("chi danh ba",1,1);
        assertFalse(calls.getAdapter().getItem(0) instanceof MainActivity.CallEntry);
        tabs[1].performClick();
        search.setText("000111");
        assertEquals(2,calls.getAdapter().getCount());
        assertTrue(calls.getAdapter().getItem(0) instanceof MainActivity.CallEntry);
        assertFalse(calls.getAdapter().getItem(1) instanceof MainActivity.CallEntry);
        expect("thợ điện",1,0);
        expect("not a name",0,0);
        expect("Chỉ Danh Bạ 1",0,0);
    }

    @Test public void groupedRowsKeepIdsAndRespectCallTypeWhenSearching() throws Exception {
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        expect("",5,3);
        MainActivity.CallEntry first=(MainActivity.CallEntry)calls.getAdapter().getItem(0);
        assertEquals(3,first.groupCount);
        assertEquals(java.util.Arrays.asList(10L,9L,8L),first.groupIds);
        assertEquals(liveName,first.name);
        setField(activity,"callFilter",3);
        expect("dang",2,1);
        assertFalse(calls.getAdapter().getItem(1) instanceof MainActivity.CallEntry);
        assertEquals(10L,((MainActivity.CallEntry)calls.getAdapter().getItem(0)).id);
    }

    @Test public void contactRefreshReindexesWhileSearchRemainsOpen() throws Exception {
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        expect("Hoàng",0,0);
        liveName="Hoàng";
        callInstanceMethod(activity,"refreshAll");
        awaitLoad();
        assertEquals(3,calls.getAdapter().getCount());
        assertEquals(1,contacts.getAdapter().getCount());
    }

    @Test public void noContactsPermissionUsesCallCacheAndDoesNotQueryContacts() throws Exception {
        start(Manifest.permission.READ_CALL_LOG);
        expect("Tên cũ",1,0);
        expect("dang",0,0);
        expect("0912345678",2,0);
        assertEquals(0,contactQueries);
    }

    @Test public void sharedNumbersMatchAliasesButNotAnUnrelatedInternationalSuffix() throws Exception {
        extraContacts=true;
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        expect("nha chung",2,1);
        expect("Đặng",3,1);
        expect("ngoai nuoc",1,1);
        expect("Đặng   Ánh",3,1);
        expect("tên cũ",0,0);
    }

    @Test public void noHistoryPermissionDoesNotInventCallsFromContacts() throws Exception {
        start(Manifest.permission.READ_CONTACTS);
        expect("Đặng",1,1);
        expect("0912345678",1,1);
        assertFalse(calls.getAdapter().getItem(0) instanceof MainActivity.CallEntry);
        assertEquals(0,callQueries);
    }

    @Test public void explicitHistoryAndBulkSelectionNeverIncludeAddressBookRows() throws Exception {
        start(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG);
        callInstanceMethod(activity,"showHistoryForNumber",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(String.class,"0888000111"));
        assertEquals(0,calls.getAdapter().getCount());
        search.setText("088800011");
        assertEquals(1,calls.getAdapter().getCount());
        callInstanceMethod(activity,"startCallSelectMode",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(MainActivity.CallEntry.class,null));
        assertEquals(0,calls.getAdapter().getCount());
        activity.onBackPressed();
        assertEquals(1,calls.getAdapter().getCount());
    }
}
