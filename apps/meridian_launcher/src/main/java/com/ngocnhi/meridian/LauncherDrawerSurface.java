package com.ngocnhi.meridian;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The unfiltered drawer must keep the next icon attached at a viewport boundary.
 * A native adapter grid recycles the focused row during page scroll. A plain ScrollView
 * lets Meridian's off-screen traversal reveal the next/previous child synchronously.
 * Do not declare a CollectionInfo on the scroller: that selects paged grid traversal.
 */
final class LauncherDrawerSurface extends ScrollView {
    private final LinearLayout rows;
    private final List<Cell> cells = new ArrayList<>();
    private int columns = 1;
    private int rowsPerScreen;
    private final int minGridHeight;
    private LinearLayout row;

    LauncherDrawerSurface(Context context) {
        super(context);
        setId(View.generateViewId());
        setFocusable(false);
        setSmoothScrollingEnabled(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setVisibility(GONE);
        minGridHeight = Math.round(68 * getResources().getDisplayMetrics().density);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(rows, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    @Override public CharSequence getAccessibilityClassName() { return ScrollView.class.getName(); }

    final class Cell extends TextView {
        Cell(Context context) {
            super(context);
            setId(View.generateViewId());
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setTextColor(0xFFFFFFFF);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId()) {
                return reveal(this);
            }
            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) reveal(this);
            return super.performAccessibilityAction(action,args);
        }
    }

    private boolean reveal(Cell cell) {
        if (!isShown() || getHeight() <= 0 || cell.getHeight() <= 0 || cell.getParent() == null) return false;
        Rect bounds = new Rect();
        cell.getDrawingRect(bounds);
        offsetDescendantRectToMyCoords(cell,bounds);
        int top = getScrollY();
        if (bounds.top < top) scrollTo(0,bounds.top);
        else if (bounds.bottom > top + getHeight()) scrollTo(0,bounds.bottom - getHeight());
        return true;
    }

    void clear() {
        rows.removeAllViews();
        row = null;
        cells.clear();
        scrollTo(0,0);
    }

    void begin(int count, int rowsVisible) {
        int y = getScrollY();
        clear();
        columns = Math.max(1,count);
        rowsPerScreen = Math.max(0,rowsVisible);
        if (y > 0) scrollTo(0,y);
    }

    Cell addItem() {
        int index = cells.size();
        boolean grid = rowsPerScreen > 0;
        if (index % columns == 0) {
            row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            row.setWeightSum(columns);
            row.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            rows.addView(row,new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
        }
        Cell cell = new Cell(getContext());
        cell.setGravity(grid ? Gravity.CENTER : Gravity.START | Gravity.CENTER_VERTICAL);
        cell.setTextSize(grid ? 14 : 16);
        cell.setMaxLines(grid ? 2 : 3);
        if (grid) cell.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cell.setMinHeight(grid ? Math.max(minGridHeight,getHeight()/rowsPerScreen) : 64);
        cell.setPadding(grid ? 6 : 16,8,grid ? 6 : 16,8);
        row.addView(cell,new LinearLayout.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f));
        cells.add(cell);
        return cell;
    }

    @Override protected void onMeasure(int width, int height) {
        if (rowsPerScreen > 0 && MeasureSpec.getMode(height) == MeasureSpec.EXACTLY) {
            int h = Math.max(minGridHeight,MeasureSpec.getSize(height)/rowsPerScreen);
            for (Cell cell : cells) if (cell.getMinHeight() != h) cell.setMinHeight(h);
        }
        super.onMeasure(width,height);
    }

    List<Cell> cells() { return cells; }

    void jumpTo(int position) {
        if (position < 0 || position >= cells.size()) return;
        Cell target = cells.get(position);
        if (!reveal(target)) return;
        scrollTo(0,((View)target.getParent()).getTop());
        target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS,null);
    }
}
