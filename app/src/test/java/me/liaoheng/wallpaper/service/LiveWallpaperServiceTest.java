package me.liaoheng.wallpaper.service;

import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.joda.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import me.liaoheng.wallpaper.BaseTest;
import me.liaoheng.wallpaper.TestApplication;
import me.liaoheng.wallpaper.model.Wallpaper;
import me.liaoheng.wallpaper.util.BingWallpaperUtils;
import me.liaoheng.wallpaper.util.Settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = TestApplication.class)
public class LiveWallpaperServiceTest extends BaseTest {

    @Test
    public void downloadBitmapEqualityUsesBothImages() {
        Wallpaper first = new Wallpaper("", "", "first", "", "", "", "");
        Wallpaper second = new Wallpaper("", "", "second", "", "", "", "");
        first.setImageUrl("image");
        second.setImageUrl("image");
        me.liaoheng.wallpaper.model.Config config =
                new me.liaoheng.wallpaper.model.Config.Builder().build();
        LiveWallpaperService.DownloadBitmap a = new LiveWallpaperService.DownloadBitmap(first, config);
        LiveWallpaperService.DownloadBitmap b = new LiveWallpaperService.DownloadBitmap(second, config);
        a.width = b.width = 1080;
        a.height = b.height = 1920;

        assertFalse(a.eq(b));
    }

    @Test
    public void automaticUpdateIsRecordedOnlyWhileLivePollingIsEnabled() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        initSettings(context);
        shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions("android.permission.SET_WALLPAPER_COMPONENT");
        ReflectionHelpers.callInstanceMethod(WallpaperManager.getInstance(context), "setWallpaperComponent",
                ClassParameter.from(ComponentName.class, new ComponentName(context, LiveWallpaperService.class)));
        Settings.setAutomaticUpdateEnabled(true).blockingAwait();
        Settings.setJobType(context, Settings.LIVE_WALLPAPER);
        Settings.setWallpaperSuccessAsync("", "old", "").blockingAwait();
        Settings.setLiveWallpaperBaseUrlAsync("old").blockingAwait();
        LiveWallpaperService service = Robolectric.setupService(LiveWallpaperService.class);
        Wallpaper image = new Wallpaper("", "", "new", "", "", "", "");
        image.setImageUrl("new_1080x1920.jpg");
        LiveWallpaperService.DownloadBitmap update = new LiveWallpaperService.DownloadBitmap(image,
                new me.liaoheng.wallpaper.model.Config.Builder().setBackground(true).build());
        String today = LocalDate.now().toString();

        setPolling(context, true);
        setPolling(context, false);
        assertFalse(service.commitAutomatic(update));
        assertEquals("old", Settings.getLastWallpaperBaseUrl(context));
        assertEquals("old", Settings.getLiveWallpaperBaseUrl());

        setPolling(context, true);
        assertTrue(service.commitAutomatic(update));
        assertEquals("new", Settings.getLastWallpaperBaseUrl(context));
        assertEquals("new", Settings.getLiveWallpaperBaseUrl());
        assertTrue(Settings.wasWallpaperApplied("new", today));

        assertTrue(service.commitAutomatic(update));
        assertTrue(Settings.wasWallpaperApplied("new", today));
        setPolling(context, false);
    }

    private static void setPolling(Context context, boolean enabled) {
        LocalBroadcastManager.getInstance(context).sendBroadcastSync(
                new Intent(LiveWallpaperService.ENABLE_LIVE_WALLPAPER)
                        .putExtra(LiveWallpaperService.EXTRA_ENABLE_LIVE_WALLPAPER, enabled)
                        .putExtra(LiveWallpaperService.EXTRA_CONFIRMED_LIVE_STATE, enabled));
    }

    @Test
    public void portraitDetectionFallsBackWhenSurfaceHasNoSize() {
        Context context = RuntimeEnvironment.getApplication();

        assertTrue(LiveWallpaperService.DownloadBitmap.isPortrait(context, 1080, 1920));
        assertFalse(LiveWallpaperService.DownloadBitmap.isPortrait(context, 1920, 1080));
        assertEquals(BingWallpaperUtils.isPortrait(context),
                LiveWallpaperService.DownloadBitmap.isPortrait(context, 0, 0));
    }
}
