package me.liaoheng.wallpaper.service;

import android.app.NotificationManager;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.Looper;
import android.service.wallpaper.WallpaperService;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.joda.time.LocalDate;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import io.reactivex.rxjava3.observers.ResourceObserver;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.schedulers.TestScheduler;
import me.liaoheng.wallpaper.BaseTest;
import me.liaoheng.wallpaper.TestApplication;
import me.liaoheng.wallpaper.model.Wallpaper;
import me.liaoheng.wallpaper.model.WallpaperImage;
import me.liaoheng.wallpaper.util.BingWallpaperUtils;
import me.liaoheng.wallpaper.util.BitmapCache;
import me.liaoheng.wallpaper.util.NotificationUtils;
import me.liaoheng.wallpaper.util.Settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = TestApplication.class)
public class LiveWallpaperServiceTest extends BaseTest {
    private Context mContext;
    private ServiceController<LiveWallpaperService> mController;
    private LiveWallpaperService mService;
    private WallpaperService.Engine mEngine;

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
    public void automaticUpdateIsRecordedOnlyWhilePollingAndEligible() throws Exception {
        startLiveService();
        LiveWallpaperService.DownloadBitmap update = image("new", true);

        setPolling(false);
        assertFalse(mService.commitAutomatic(update));
        setPolling(true);
        Settings.setAutomaticUpdateTime("23:59:59.999").blockingAwait();
        assertFalse(mService.commitAutomatic(update));
        assertEquals("old", Settings.getLastWallpaperBaseUrl(mContext));
        assertEquals("old", Settings.getLiveWallpaperBaseUrl());

        Settings.setAutomaticUpdateTime("00:00").blockingAwait();
        assertTrue(mService.commitAutomatic(update));
        // The second display commits after the day is complete.
        assertTrue(mService.commitAutomatic(update));
        assertEquals("new", Settings.getLastWallpaperBaseUrl(mContext));
        assertEquals("new", Settings.getLiveWallpaperBaseUrl());
        assertTrue(Settings.wasWallpaperApplied("new", LocalDate.now().toString()));
    }

    @Test
    public void destroyingTheEngineClosesAutomaticProgress() throws Exception {
        startLiveService();
        createEngine();
        dispatch(image("new", true));
        assertTrue(isProgressShown());

        destroyEngine();

        assertFalse(isProgressShown());
        assertEquals("old", Settings.getLastWallpaperBaseUrl(mContext));
    }

    @Test
    public void manualImageClosesReplacedAutomaticProgress() throws Exception {
        startLiveService();
        createEngine();
        dispatch(image("new", true));
        dispatch(image("manual", false));

        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);

        assertFalse(isProgressShown());
        assertEquals("old", Settings.getLastWallpaperBaseUrl(mContext));
    }

    @Test
    public void resizeDoesNotCancelAutomaticUpdate() throws Exception {
        startLiveService();
        createEngine();
        ReflectionHelpers.setField(mEngine, "mLastFile", image("old", false));
        dispatch(image("new", true));
        shadowOf(Looper.getMainLooper()).idle();

        mEngine.onSurfaceChanged(mEngine.getSurfaceHolder(), 0, 1920, 1080);
        // The resize is chosen on the main thread, where newer images are also applied.
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS);
        assertTrue(ReflectionHelpers.<Handler>getField(mEngine, "mActionHandler").hasMessages(
                ReflectionHelpers.<Integer>getStaticField(mEngine.getClass(), "RESIZE")));
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);

        assertTrue(isProgressShown());
    }

    @Test
    public void rotationWhileLoadingDrawsTheNewOrientation() throws Exception {
        startLiveService();
        createEngine();
        Rect frame = mEngine.getSurfaceHolder().getSurfaceFrame();
        frame.set(0, 0, 1080, 1920);
        dispatch(image("new", false));
        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);

        frame.set(0, 0, 1920, 1080);
        assertEquals("portrait", finishDownloadAndDraw("portrait", 1080, 1920));
        shadowOf(Looper.getMainLooper()).idleFor(450, TimeUnit.MILLISECONDS);
        assertEquals("landscape", finishDownloadAndDraw("landscape", 1920, 1080));
    }

    /** Delivers a prepared file to the pending download and returns the name of the file drawn. */
    private String finishDownloadAndDraw(String name, int width, int height) throws Exception {
        File file = new File(mContext.getCacheDir(), name);
        assertTrue(file.createNewFile());
        LiveWallpaperService.DownloadBitmap download = image("new", false);
        download.wallpaper = new WallpaperImage("", file, file);
        download.width = width;
        download.height = height;
        ReflectionHelpers.<ResourceObserver<LiveWallpaperService.DownloadBitmap>>getField(
                mEngine, "mDisplayDisposable").onNext(download);
        ReflectionHelpers.callInstanceMethod(mEngine, "drawWallpaper");
        Bitmap bitmap = ReflectionHelpers.<BitmapCache>getField(mEngine, "mBitmapCache")
                .get(ReflectionHelpers.<String>callInstanceMethod(download, "key"));
        return new File(shadowOf(bitmap).getCreatedFromPath()).getName();
    }

    @Test
    public void queuedResizeKeepsNewerCommittedImage() throws Exception {
        startLiveService();
        createEngine();
        ReflectionHelpers.setField(mEngine, "mLastFile", image("old", false));
        ReflectionHelpers.callInstanceMethod(mEngine, "selectWallpaper");
        LiveWallpaperService.DownloadBitmap update = image("new", true);
        assertTrue(mService.commitAutomatic(update));
        ReflectionHelpers.setField(mEngine, "mLastFile", update);

        shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS);

        assertEquals("new", Settings.getLiveWallpaperBaseUrl());
    }

    private void startLiveService() throws Exception {
        mContext = RuntimeEnvironment.getApplication();
        initSettings(mContext);
        // Hold downloads so requests stay in progress and never reach the network.
        RxJavaPlugins.setIoSchedulerHandler(scheduler -> new TestScheduler());
        shadowOf(mContext.getSystemService(ConnectivityManager.class)).setActiveNetworkInfo(null);
        shadowOf(RuntimeEnvironment.getApplication())
                .grantPermissions("android.permission.SET_WALLPAPER_COMPONENT");
        ReflectionHelpers.callInstanceMethod(WallpaperManager.getInstance(mContext), "setWallpaperComponent",
                ClassParameter.from(ComponentName.class, new ComponentName(mContext, LiveWallpaperService.class)));
        mController = Robolectric.buildService(LiveWallpaperService.class).create();
        mService = mController.get();
        // Let the service finish its own startup before enabling updates.
        ReflectionHelpers.<ExecutorService>getField(mService, "mPoolExecutor").submit(() -> { }).get();
        Settings.setAutomaticUpdateTime("00:00").blockingAwait();
        Settings.setAutomaticUpdateEnabled(true).blockingAwait();
        Settings.setJobType(mContext, Settings.LIVE_WALLPAPER);
        Settings.setWallpaperSuccessAsync("", "old", "").blockingAwait();
        Settings.setLiveWallpaperBaseUrlAsync("old").blockingAwait();
        setPolling(true);
    }

    @After
    public void stopLiveService() {
        // A leaked engine would keep receiving broadcasts from later tests.
        destroyEngine();
        if (mController != null) {
            mController.destroy();
        }
        RxJavaPlugins.reset();
    }

    private void createEngine() throws Exception {
        mEngine = mService.onCreateEngine();
        ReflectionHelpers.setField(mEngine, "mIWallpaperEngine", Shadow.newInstanceOf(
                Class.forName("android.service.wallpaper.WallpaperService$IWallpaperEngineWrapper")));
        ReflectionHelpers.setField(mEngine, "mDisplayContext", mContext);
        mEngine.onCreate(mEngine.getSurfaceHolder());
        NotificationUtils.showStartNotification(mContext);
    }

    private void destroyEngine() {
        if (mEngine != null) {
            mEngine.onDestroy();
            mEngine = null;
        }
    }

    private void dispatch(LiveWallpaperService.DownloadBitmap image) {
        assertTrue(ReflectionHelpers.<Boolean>callInstanceMethod(mService, "setWallpaper",
                ClassParameter.from(me.liaoheng.wallpaper.model.Config.class, image.config),
                ClassParameter.from(LiveWallpaperService.DownloadBitmap.class, image)));
    }

    private boolean isProgressShown() {
        return shadowOf(mContext.getSystemService(NotificationManager.class)).getNotification(0x222) != null;
    }

    private static LiveWallpaperService.DownloadBitmap image(String base, boolean automatic) {
        Wallpaper image = new Wallpaper("", "", base, "", "", "", "");
        image.setImageUrl(base + "_1080x1920.jpg");
        return new LiveWallpaperService.DownloadBitmap(image,
                new me.liaoheng.wallpaper.model.Config.Builder().setBackground(automatic).build());
    }

    private void setPolling(boolean enabled) {
        LocalBroadcastManager.getInstance(mContext).sendBroadcastSync(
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
