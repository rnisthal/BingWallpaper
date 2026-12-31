package me.liaoheng.wallpaper.util;

import android.app.AlarmManager;
import android.content.Context;
import android.os.Looper;

import androidx.datastore.preferences.rxjava3.RxPreferenceDataStoreBuilder;
import androidx.datastore.rxjava3.RxDataStore;
import androidx.work.Configuration;
import androidx.work.WorkManager;

import org.joda.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import me.liaoheng.wallpaper.BaseTest;
import me.liaoheng.wallpaper.TestApplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = TestApplication.class)
public class BingWallpaperJobManagerTest extends BaseTest {

    @Test
    public void disablingTimerWithoutLiveServiceStopsAlarmAndWork() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        // The production multi-process store needs a native library that the JVM cannot load.
        ReflectionHelpers.setStaticField(SettingTrayPreferences.class, "mPreferences",
                ReflectionHelpers.callConstructor(SettingTrayPreferences.class,
                        ClassParameter.from(RxDataStore.class,
                                new RxPreferenceDataStoreBuilder(context, "test").build())));
        WorkManager.initialize(context, new Configuration.Builder().setExecutor(command -> { }).build());
        LocalDate today = LocalDate.now();
        Settings.setJobType(context, Settings.TIMER);
        AlarmManager alarmManager = context.getSystemService(AlarmManager.class);
        assertTrue(BingWallpaperAlarmManager.scheduleNext(context));
        assertEquals(1, shadowOf(alarmManager).getScheduledAlarms().size());
        WorkerManager.enqueueTimer(context, today, false).getResult().get();
        assertTrue(WorkerManager.isTimerScheduled(context, today));
        assertFalse(WorkerManager.isTimerScheduled(context, today.plusDays(1)));

        CompletableFuture<Boolean> disabled =
                CompletableFuture.supplyAsync(() -> BingWallpaperJobManager.disabled(context));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!disabled.isDone() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }

        assertTrue(disabled.get(0, TimeUnit.SECONDS));
        assertEquals(Settings.NONE, Settings.getJobType(context));
        assertTrue(shadowOf(alarmManager).getScheduledAlarms().isEmpty());
        assertFalse(WorkerManager.isTimerScheduled(context, today));
    }
}
