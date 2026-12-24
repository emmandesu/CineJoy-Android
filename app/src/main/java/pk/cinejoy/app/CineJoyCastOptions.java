package pk.cinejoy.app;

import android.content.Context;
import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.framework.*;
import java.util.List;

/** The default receiver plays a media item independently of the phone's display. */
public final class CineJoyCastOptions implements OptionsProvider {
    @Override public CastOptions getCastOptions(Context context) {
        return new CastOptions.Builder()
                .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
                .setResumeSavedSession(false)
                .setEnableReconnectionService(false)
                .setStopReceiverApplicationWhenEndingSession(true)
                .setCastMediaOptions(null)
                .build();
    }

    @Override public List<SessionProvider> getAdditionalSessionProviders(Context context) {
        return null;
    }
}
