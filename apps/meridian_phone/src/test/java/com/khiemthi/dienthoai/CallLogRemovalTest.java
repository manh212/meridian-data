package com.khiemthi.dienthoai;
import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.Looper;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Real menu, TalkBack actions, confirmation and reload. Providers and calls are in-memory only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE, shadows={CallLogRemovalTest.Speech.class})
public class CallLogRemovalTest {
    @Implements(value=PhoneHost.class, isInAndroidSdk=false)
    public static class Speech {
        static String last="";
        @Implementation public static void speak(Context c, View v, String msg, boolean interrupt) { last=msg; }
    }
    private final LinkedHashMap<Long,String> rows=new LinkedHashMap<>();
    private final ArrayList<Long> tries=new ArrayList<>();
    private String mode="allow";
    private int reads, verifies, snapshots;
    private MainActivity activity;
    private ListView calls;
    private final class Fake extends ContentProvider {
        @Override public boolean onCreate(){ return true; }
        @Override public Cursor query(Uri u, String[] cols,String s,String[] args,String o) {
            MatrixCursor m=new MatrixCursor(cols);
            if (u.equals(CallLog.Calls.CONTENT_URI) && cols.length==1) {
                assertEquals("_id",cols[0]);
                if (s == null) {
                    snapshots++;
                    for (long id : rows.keySet()) m.addRow(new Object[]{id});
                } else {
                    verifies++;
                    if(mode.equals("noVerification")) { m.close(); return null; }
                    assertTrue(s.startsWith("_id IN (") && args.length>0 && args.length<=100);
                    for(String arg:args) if(rows.containsKey(Long.parseLong(arg))) m.addRow(new Object[]{Long.parseLong(arg)});
                }
            } else if (u.equals(CallLog.Calls.CONTENT_URI) && cols.length==7) {
                reads++;
                rows.forEach((id,num)->m.addRow(new Object[]{id,num,null,id%2==0?2:1,id*1000,0,1}));
            } return m;
        }
        @Override public String getType(Uri u){return null;}
        @Override public int update(Uri u,ContentValues c,String s,String[] args){return 0;}
        @Override public Uri insert(Uri u,ContentValues v){throw new AssertionError();}
        @Override public int delete(Uri u,String s,String[] args) {
            assertEquals(CallLog.Calls.CONTENT_URI,u);
            assertEquals("_id=?",s);
            assertEquals(1,args.length);
            long id=Long.parseLong(args[0]);
            assertTrue(id>0);
            tries.add(id);
            if(mode.equals("unexpected"))throw new IllegalStateException("fake");
            if(mode.equals("unsupported"))throw new UnsupportedOperationException("fake");
            if(mode.equals("denied"))throw new SecurityException("fake");
            if(mode.equals("zero") || mode.equals("partial") && id%2==1) return 0;
            if(mode.equals("unchanged"))return 1;
            return rows.remove(id)==null?0:1;
        }
    }

    @Before public void prep(){
        ShadowContentResolver.registerProviderInternal(CallLog.Calls.CONTENT_URI.getAuthority(),new Fake());
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY,new Fake());
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALL_LOG,Manifest.permission.WRITE_CALL_LOG,Manifest.permission.READ_CONTACTS);
        rows.put(4L,"0912345678");rows.put(3L,"+84912345678");rows.put(2L,"0311111111");rows.put(1L,"+44912345678");
        Speech.last="";
    }
    private void pump() throws Exception {
        ExecutorService w=getField(activity,"background");
        w.submit(()->{}).get(12,TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }
    private void start() throws Exception {
            activity=Robolectric.buildActivity(MainActivity.class).setup().get();
            assertEquals(0,activity.checkSelfPermission(Manifest.permission.WRITE_CALL_LOG));
            calls=getField(activity,"callsList");
            pump();
            ((Button[])getField(activity,"tabButtons"))[1].performClick();
    }
    private View row(int i){ return ((ViewGroup)calls.getAdapter().getView(i,null,calls)).getChildAt(0); }
    private void pick(String label){
        ListView menu=ShadowAlertDialog.getLatestAlertDialog().getListView();
        for(int i=0;i<menu.getCount();i++)if(label.equals(menu.getItemAtPosition(i).toString())) {
            assertTrue(menu.performItemClick(menu.getAdapter().getView(i,null,menu),i,i));return;
        }
        fail("no menu: "+label);
    }
    private void more(){((Button)getField(activity,"moreButton")).performClick();}
    private void confirm() throws Exception {
        assertTrue(tries.isEmpty());
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        pump();pump();pump();pump();
        assertTrue(reads>=2);
    }
    private void deleteAll() throws Exception { more();pick("Xóa toàn bộ nhật ký cuộc gọi");confirm(); }
    private String outcome() { return shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getMessage().toString(); }
    private void large() throws Exception {
        rows.clear();for(long i=3001;i>0;i--)rows.put(i,"0311111111");
        start();assertEquals(1,calls.getAdapter().getCount());
    }

    @Test public void moreHasOneShortNameAndClosingItsMenuLeavesTheLogAlone() throws Exception {
        start();
        Button more = getField(activity, "moreButton");
        ViewGroup bar = (ViewGroup) more.getParent();
        assertSame(more, bar.getChildAt(bar.getChildCount() - 1));
        assertSame(getField(activity, "search"), bar.getChildAt(bar.getChildCount() - 2));
        android.view.accessibility.AccessibilityNodeInfo node = more.createAccessibilityNodeInfo();
        assertEquals("Tùy chọn khác", node.getContentDescription().toString());
        assertEquals("⋮", node.getText().toString());
        assertTrue(node.isClickable() && node.isFocusable());
        assertNull(node.getHintText());
        assertNull(node.getTooltipText());
        assertNull(node.getStateDescription());

        assertTrue(more.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(menu.isShowing());
        assertEquals("Chọn nhiều", menu.getListView().getItemAtPosition(0).toString());
        Button close = menu.getButton(AlertDialog.BUTTON_NEGATIVE);
        assertEquals("Đóng", close.getText().toString());
        assertNull(close.getContentDescription());
        assertTrue(close.performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(menu.isShowing());
        assertEquals(View.VISIBLE, more.getVisibility());
        assertEquals(4, rows.size());
        assertTrue(tries.isEmpty());
    }

    @Test public void compactSwipeActionsStillOfferTheFullLogMenuWithoutActing() throws Exception {
        start();
        View entry=row(0);
        Map<Integer,CharSequence> options=new HashMap<>();
        for (android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction option:
                entry.createAccessibilityNodeInfo().getActionList()) options.put(option.getId(),option.getLabel());
        assertEquals("Nhắn tin",options.get(PhoneIds.ACTION_SMS));
        assertEquals("Sao chép số",options.get(PhoneIds.ACTION_COPY));
        assertEquals("Xóa khỏi nhật ký",options.get(PhoneIds.ACTION_DELETE));
        assertEquals("Tất cả thao tác",options.get(android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK));
        assertFalse(options.containsKey(PhoneIds.ACTION_DELETE_ALL_NUM));
        assertFalse(options.containsKey(PhoneIds.ACTION_MULTI_SELECT));
        assertTrue(entry.performLongClick());
        ListView menu=ShadowAlertDialog.getLatestAlertDialog().getListView();
        List<String> all=new ArrayList<>();
        for(int i=0;i<menu.getCount();i++) all.add(menu.getItemAtPosition(i).toString());
        assertTrue(all.contains("Chọn nhiều, bắt đầu từ mục này"));
        assertTrue(all.contains("Xóa các cuộc gọi đã tải của số này"));
        assertTrue(tries.isEmpty());
        assertEquals(4,rows.size());
    }

    @Test public void tableOnlyProviderAcceptsAGroupAndRestartKeepsResult() throws Exception {
        start();assertEquals(3,calls.getAdapter().getCount());
        assertTrue(row(0).performLongClick());pick("Xóa khỏi nhật ký");confirm();
        assertEquals(Arrays.asList(4L,3L),tries);assertEquals(2,rows.size());
        assertEquals(1,verifies);assertEquals("Đã xóa 2 cuộc gọi",Speech.last);
        activity.finish();
        start();assertEquals(2,calls.getAdapter().getCount());
    }

    @Test public void partial() throws Exception {
        mode="partial";start();row(0).performAccessibilityAction(PhoneIds.ACTION_DELETE,null);confirm();
        assertEquals(Arrays.asList(4L,3L),tries);assertEquals(3,rows.size());
        assertTrue(outcome().contains("1 trong 2") && outcome().contains("Còn 1"));
    }

    @Test public void deniedWithGrant() throws Exception {
        mode="denied";start();row(0).performAccessibilityAction(PhoneIds.ACTION_DELETE_ALL_NUM,null);confirm();
        assertEquals(1,tries.size());assertEquals(4,rows.size());assertTrue(outcome().contains("từ chối"));
    }

    @Test public void unsupportedIsReportedWithoutTryingBroaderDeletes() throws Exception {
        mode="unsupported";start();deleteAll();
        assertEquals(1,tries.size());assertEquals(4,rows.size());assertTrue(outcome().contains("không hỗ trợ"));
    }

    @Test public void suffixCollisionAndInvalidNumbers() throws Exception {
        assertEquals("",CallLogRemoval.identity("-2"));
        assertEquals("",CallLogRemoval.identity("user0123@example.test"));
        assertEquals("",CallLogRemoval.identity("0123,44"));
        assertEquals("0912345678",CallLogRemoval.identity("0084 912-345-678"));
        assertNotEquals(CallLogRemoval.identity("+44912345678"),CallLogRemoval.identity("+84912345678"));
        rows.put(5L,"+44912345678");
        start();
        assertEquals(3, calls.getAdapter().getCount());
        assertEquals(5L, ((MainActivity.CallEntry) calls.getAdapter().getItem(0)).id);
        MainActivity.CallEntry domestic = (MainActivity.CallEntry) calls.getAdapter().getItem(1);
        assertEquals("0912345678", domestic.number);
        assertEquals(Arrays.asList(4L, 3L), domestic.groupIds);
        assertTrue(row(1).performLongClick());
        pick("Xóa các cuộc gọi đã tải của số này");
        confirm();
        assertEquals(Arrays.asList(4L, 3L), tries);
        assertEquals(3, rows.size());
        assertTrue(rows.containsKey(1L) && rows.containsKey(5L));
    }

    @Test public void zeroMultiple() throws Exception {
        mode="zero";start();row(0).performAccessibilityAction(PhoneIds.ACTION_MULTI_SELECT,null);row(1).performClick();
        more();pick("Xóa 2 mục đã chọn");confirm();
        assertEquals(Arrays.asList(4L,3L,2L),tries);assertEquals(4,rows.size());
        assertTrue(outcome().contains("không thay đổi") && outcome().contains("Còn 3"));
    }

    @Test public void singleSearchHitDoesNotExpandToItsGroup() throws Exception {
        start();((EditText)getField(activity,"search")).setText("091234");assertEquals(2,calls.getAdapter().getCount());
        row(0).performClick();pick("Chọn nhiều, bắt đầu từ mục này");more();pick("Xóa 1 mục đã chọn");confirm();
        assertEquals(Arrays.asList(4L),tries); assertTrue(rows.containsKey(3L));
    }

    @Test public void searchFiltered() throws Exception {
        start();((EditText)getField(activity,"search")).setText("031111");assertEquals(1,calls.getAdapter().getCount());
        more();pick("Xóa các cuộc gọi đang hiển thị");assertTrue(outcome().contains("tìm kiếm"));confirm();
        assertEquals(Arrays.asList(2L),tries);assertEquals(3,rows.size());assertEquals(0,snapshots);
    }

    @Test public void incomingFilterNeverDeletesOutgoing() throws Exception {
        start();((Button)getField(activity,"callFilterButton")).performClick();pick("Cuộc gọi đến");
        more();pick("Xóa các cuộc gọi đang hiển thị");confirm();
        assertEquals(Arrays.asList(3L,1L),tries);assertEquals(0,snapshots);
    }

    @Test public void visible3000() throws Exception {
        large();more();pick("Xóa các cuộc gọi đang hiển thị");assertTrue(outcome().contains("3.000"));confirm();
        assertEquals(3000,tries.size());assertEquals(1,rows.size());assertTrue(rows.containsKey(1L));
        assertEquals(1,calls.getAdapter().getCount());assertEquals(0,snapshots);assertEquals(30,verifies);
    }

    @Test public void explicitEntireSnapshotExcludesLateCalls() throws Exception {
        large();more();pick("Xóa toàn bộ nhật ký, kể cả cuộc gọi cũ chưa hiển thị");pump();pump();
        assertTrue(outcome().contains("kể cả cuộc gọi cũ"));assertEquals(1,snapshots);
        assertTrue(shadowOf(ShadowAlertDialog.getLatestAlertDialog()).getTitle().toString().contains("3001"));
        rows.put(3002L,"0322222222");confirm();
        assertEquals(3001,tries.size());assertEquals(1,rows.size());assertTrue(rows.containsKey(3002L));
        assertEquals(31,verifies);
    }

    @Test public void positiveButUnchanged() throws Exception {
        mode="unchanged";start();deleteAll();
        assertEquals(4,tries.size());assertEquals(4,rows.size());assertTrue(outcome().contains("Còn 4"));
        assertFalse(outcome().contains("Đã xóa"));assertEquals(3,calls.getAdapter().getCount());
    }

    @Test public void unknownVerificationIsNotSuccess() throws Exception {
        mode="noVerification";start();deleteAll();
        assertTrue(rows.isEmpty());assertTrue(outcome().contains("Chưa xác minh"));assertFalse(outcome().contains("Đã xóa"));
    }

    @Test public void sameSuffixDifferentCountryNeverInTheSameGroup() throws Exception {
        rows.remove(2L);
        start(); assertEquals(2,calls.getAdapter().getCount());
        assertTrue(row(0).performLongClick()); pick("Xóa khỏi nhật ký"); confirm();
        assertEquals(Arrays.asList(4L,3L),tries);
        assertTrue(rows.containsKey(1L));
    }

    @Test public void selectionDoesNotGrowAfterRegrouping() throws Exception {
        start();
        EditText search=getField(activity,"search");
        search.setText("091234");
        row(0).performAccessibilityAction(PhoneIds.ACTION_MULTI_SELECT,null);
        search.setText("");
        more(); pick("Xóa 1 mục đã chọn"); pump();
        assertTrue(tries.isEmpty());
        assertTrue(Speech.last.contains("chọn lại"));
    }

    @Test public void exceptionNeverSilentlySucceeds() throws Exception {
        mode="unexpected"; start(); deleteAll();
        assertEquals(4,rows.size());
        assertTrue(outcome().contains("gặp lỗi") && outcome().contains("Còn 4"));
    }

    @Test public void cancelInvalidAndDuplicateIds() throws Exception {
        start();assertTrue(row(0).performLongClick());pick("Xóa khỏi nhật ký");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();pump();
        assertTrue(tries.isEmpty());
        CallLogRemoval.remove(activity.getContentResolver(),Arrays.asList(1L,0L));
        assertTrue(tries.isEmpty());
        assertTrue(CallLogRemoval.remove(activity.getContentResolver(),Arrays.asList(1L,1L)).complete());
        assertEquals(Arrays.asList(1L),tries);
    }
}
