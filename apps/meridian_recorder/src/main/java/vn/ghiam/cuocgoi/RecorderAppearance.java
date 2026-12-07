package vn.ghiam.cuocgoi;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

final class RecorderAppearance {
    final Context context;
    final int background,surface,ink,secondary,green,onGreen,soft,line,danger;

    RecorderAppearance(Context context){
        this.context=context;
        boolean dark=(context.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        background=Color.parseColor(dark?"#101B18":"#F6FAF8");
        surface=Color.parseColor(dark?"#192620":"#FFFFFF");
        ink=Color.parseColor(dark?"#E6EEE8":"#172C25");
        secondary=Color.parseColor(dark?"#B0C2B7":"#52665D");
        green=Color.parseColor(dark?"#A2D8BA":"#12684D");
        onGreen=Color.parseColor(dark?"#113A28":"#FFFFFF");
        soft=Color.parseColor(dark?"#263D30":"#E3F1E9");
        line=Color.parseColor(dark?"#34483D":"#DCE7DF");
        danger=Color.parseColor(dark?"#FFB3B6":"#A92D32");
    }

    int dp(int value){return (int)(value*context.getResources().getDisplayMetrics().density+.5f);}

    GradientDrawable shape(int color,int radius){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    void button(Button button,boolean primary){
        button.setTextSize(16);
        button.setTextColor(primary?onGreen:ink);
        button.setAllCaps(false);
        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(16),dp(12),dp(16),dp(12));
        button.setBackgroundTintList(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf((green&0x00ffffff)|0x22000000),shape(primary?green:surface,18),null));
    }

    void heading(TextView view){
        view.setTextColor(ink);
        view.setTextSize(26);
        view.setTypeface(null,android.graphics.Typeface.BOLD);
        view.setPadding(0,dp(12),0,dp(20));
        if(android.os.Build.VERSION.SDK_INT>=28)view.setAccessibilityHeading(true);
    }

    void decorative(View view){
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setFocusable(false);
    }
}
