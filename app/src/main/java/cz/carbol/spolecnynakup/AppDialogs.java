package cz.carbol.spolecnynakup;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** Keeps the native AlertDialog behavior, while giving all app dialogs the same visual design. */
final class AppDialogs extends AlertDialog.Builder {
    static final int GREEN=Color.rgb(48,112,83), DARK=Color.rgb(28,48,39), GRAY=Color.rgb(97,112,103);
    static final int LINE=Color.rgb(205,218,210), LIGHT=Color.rgb(240,246,241), RED=Color.rgb(166,49,49);
    AppDialogs(Context context){super(context);}
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int fill,int radius,int border,int stroke){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(c,radius));if(border!=0)d.setStroke(dp(c,stroke),border);return d;
    }
    static void button(Button button,int fill,int ink,int border,boolean emphasized){
        Context c=button.getContext();
        button.setAllCaps(false);button.setTextSize(15);button.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        button.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{GRAY,ink}));
        button.setMinHeight(dp(c,46));button.setMinimumHeight(dp(c,46));button.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));
        button.setStateListAnimator(null);button.setElevation(0f);button.setBackgroundTintList(null);
        int ripple=emphasized?0x32ffffff:0x18307053;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),shape(c,fill,9,border,1),shape(c,Color.WHITE,9,0,1)));
    }
    static void input(EditText field){
        Context c=field.getContext();
        StateListDrawable backgrounds=new StateListDrawable();
        backgrounds.addState(new int[]{android.R.attr.state_focused},shape(c,Color.WHITE,9,GREEN,2));
        backgrounds.addState(new int[]{},shape(c,Color.rgb(249,251,249),9,LINE,1));
        field.setBackgroundTintList(null);field.setBackground(backgrounds);
        field.setTextColor(DARK);field.setHintTextColor(GRAY);field.setMinHeight(dp(c,50));field.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(c,4),0,dp(c,5));field.setLayoutParams(lp);
    }
    @Override public AlertDialog create(){
        AlertDialog d=super.create();onShow(d,null);return d;
    }
    @Override public AlertDialog show(){AlertDialog d=create();d.show();return d;}
    static void onShow(AlertDialog dialog,Runnable afterStyle){
        dialog.setOnShowListener(ignored->{style(dialog);if(afterStyle!=null)afterStyle.run();});
    }
    static void style(AlertDialog d){
        Context c=d.getContext();Window w=d.getWindow();
        if(w!=null){w.setBackgroundDrawable(new InsetDrawable(shape(c,Color.WHITE,18,0,1),dp(c,7)));w.setDimAmount(.43f);}
        // Title lookup is optional: keep the default title if the platform uses a different layout.
        int titleId=c.getResources().getIdentifier("alertTitle","id","android");
        if(titleId!=0){android.view.View v=d.findViewById(titleId);if(v instanceof TextView){TextView t=(TextView)v;t.setTextColor(DARK);t.setTextSize(21);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));}}
        TextView message=d.findViewById(android.R.id.message);if(message!=null){message.setTextColor(DARK);message.setTextSize(16);message.setLineSpacing(dp(c,2),1f);}
        for(int role:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
            Button b=d.getButton(role);if(b==null||b.getVisibility()!=android.view.View.VISIBLE)continue;
            String label=b.getText().toString().toLowerCase(Locale.ROOT);
            boolean destructive=role==AlertDialog.BUTTON_POSITIVE&&(label.contains("smaz")||label.contains("odstran")||label.contains("opustit"));
            boolean primary=role==AlertDialog.BUTTON_POSITIVE;
            button(b,primary?(destructive?RED:GREEN):role==AlertDialog.BUTTON_NEUTRAL?LIGHT:Color.WHITE,primary?Color.WHITE:DARK,primary?0:LINE,primary);
            b.setMinWidth(dp(c,76));b.setMinimumWidth(dp(c,76));
            ViewGroup.LayoutParams lp=b.getLayoutParams();if(lp instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams m=(ViewGroup.MarginLayoutParams)lp;m.setMargins(dp(c,4),dp(c,3),dp(c,4),dp(c,3));b.setLayoutParams(m);}
        }
    }
}
