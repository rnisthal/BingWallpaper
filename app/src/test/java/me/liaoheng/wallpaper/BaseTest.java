package me.liaoheng.wallpaper;

import android.content.Context;
import android.util.Log;

import androidx.datastore.preferences.rxjava3.RxPreferenceDataStoreBuilder;
import androidx.datastore.rxjava3.RxDataStore;

import org.junit.Before;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import io.reactivex.rxjava3.schedulers.Schedulers;
import me.liaoheng.wallpaper.util.SettingTrayPreferences;

/**
 * @author liaoheng
 * @version 2016-07-25 15:31
 */
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BaseTest {

    public final String TAG = this.getClass().getSimpleName();

    @Before
    public void setUp() {
        ShadowLog.stream = System.out;
    }

    /** The production multi-process store needs a native library that the JVM cannot load. */
    protected static void initSettings(Context context) {
        ReflectionHelpers.setStaticField(SettingTrayPreferences.class, "mPreferences",
                ReflectionHelpers.callConstructor(SettingTrayPreferences.class,
                        ClassParameter.from(RxDataStore.class,
                                new RxPreferenceDataStoreBuilder(context, "test")
                                        .setIoScheduler(Schedulers.trampoline()).build())));
    }

    public void log(String msg, Object... o) {
        Log.d(TAG, String.format(msg, o));
    }
}
