package pk.cinejoy.app;

import android.app.*;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.*;

final class NetworkUi {
    static Dialog create(Activity a,AppNetwork network,Runnable reload){
        Dialog d=GlassUi.sheet(a,"DNS & connection","Network settings for this app");LinearLayout c=GlassUi.content(d);
        TextView status=GlassUi.label(a,network.status(),13,GlassUi.WHITE,true);c.addView(status);GlassUi.gap(c,12);
        RadioGroup group=new RadioGroup(a);String[] values=AppDnsResolver.options();String[] selected={network.mode()};
        TextView description=GlassUi.label(a,AppDnsResolver.description(selected[0]),13,GlassUi.MUTED,false);
        for(int i=0;i<values.length;i++){String value=values[i];RadioButton b=new RadioButton(a);b.setId(View.generateViewId());b.setText(AppDnsResolver.label(value));b.setTextSize(15);b.setTextColor(GlassUi.WHITE);GlassUi.styleChoice(b);b.setMinHeight(GlassUi.dp(a,50));group.addView(b,new RadioGroup.LayoutParams(-1,-2));if(value.equals(selected[0]))group.check(b.getId());b.setOnCheckedChangeListener((v,on)->{if(on){selected[0]=value;description.setText(AppDnsResolver.description(value));}});}
        c.addView(group);GlassUi.gap(c,12);
        c.addView(description);GlassUi.gap(c,12);
        c.addView(GlassUi.label(a,"AdGuard and Control D filter ad and tracking domains. Filtering may also block a player host; select another resolver if needed. Popup protection remains active with every DNS choice.",12,GlassUi.MUTED,false));GlassUi.gap(c,10);
        c.addView(GlassUi.label(a,"Secure DNS bypasses your device’s DNS filters for app HTTPS pages, embedded players and native requests. Use System DNS to keep your device’s NextDNS configuration. Android-managed downloads and external browsers use their own network settings.",12,GlassUi.MUTED,false));GlassUi.gap(c,10);
        c.addView(GlassUi.label(a,"Switching reloads this page and stops current playback. DNS cannot repair missing domains, a server outage, HTTP 403/404/503, or an expired media link. Secure modes do not silently fall back to system DNS.",12,GlassUi.MUTED,false));GlassUi.gap(c,15);
        View apply=GlassUi.action(a,"check","Apply DNS & reload",true,()->{
            status.setText(R.string.dns_applying);network.apply(selected[0],error->{if(a.isDestroyed())return;if(error==null){d.dismiss();reload.run();}else status.setText(error);});
        });c.addView(apply,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,9);
        TextView results=GlassUi.label(a,"Test a resolver without changing the current setting.",12,GlassUi.MUTED,false);results.setTextIsSelectable(true);
        View test=GlassUi.action(a,"activity","Test selected DNS",false,()->{});
        // A test may run for up to six bounded lookups; prevent overlapping test batches.
        test.setOnClickListener(v->{test.setEnabled(false);test.setAlpha(.5f);results.setText(R.string.dns_testing);network.test(selected[0],text->{if(!a.isDestroyed()&&d.isShowing()){results.setText(text);if(text.contains("Test complete.")){test.setEnabled(true);test.setAlpha(1);}}});});
        c.addView(test,new LinearLayout.LayoutParams(-1,-2));GlassUi.gap(c,12);c.addView(results,new LinearLayout.LayoutParams(-1,-2));return d;
    }
}
