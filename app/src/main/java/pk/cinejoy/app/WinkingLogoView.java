package pk.cinejoy.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

/** CineJoy's original SVG paths and loading animation, rendered as a native vector. */
final class WinkingLogoView extends ImageView {
    WinkingLogoView(Context context){
        this(context, R.drawable.splash_winking_logo);
    }
    WinkingLogoView(Context context, int animationResource){
        super(context);
        setImageResource(animationResource);
        setScaleType(ScaleType.FIT_CENTER);
        setContentDescription("CineJoy");
    }
    private AnimatedVectorDrawable animation(){
        Drawable drawable=getDrawable();
        return drawable instanceof AnimatedVectorDrawable?(AnimatedVectorDrawable)drawable:null;
    }
    void syncAnimation(){
        AnimatedVectorDrawable drawable=animation();
        if(drawable==null)return;
        if(isAttachedToWindow()&&isShown()&&getWindowVisibility()==View.VISIBLE&&ValueAnimator.areAnimatorsEnabled()){
            if(!drawable.isRunning())drawable.start();
        }else{
            drawable.stop();
            drawable.reset();
        }
    }
    void stopAnimation(){
        AnimatedVectorDrawable drawable=animation();
        if(drawable!=null){drawable.stop();drawable.reset();}
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();syncAnimation();}
    @Override protected void onDetachedFromWindow(){stopAnimation();super.onDetachedFromWindow();}
    @Override protected void onVisibilityChanged(View changedView,int visibility){super.onVisibilityChanged(changedView,visibility);syncAnimation();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);syncAnimation();}
}
