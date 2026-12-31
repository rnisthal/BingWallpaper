package me.liaoheng.wallpaper.data.db;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import me.liaoheng.wallpaper.BaseTest;
import me.liaoheng.wallpaper.TestApplication;
import me.liaoheng.wallpaper.util.SettingTrayPreferences;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = TestApplication.class)
public class DBHelperTest extends BaseTest {

    @Test
    public void failedSettingsInitializationKeepsLegacyDatabase() {
        Context context = RuntimeEnvironment.getApplication();
        try (SQLiteDatabase database = context.openOrCreateDatabase(
                DBHelper.TrayDBHelper.DATABASE_NAME, Context.MODE_PRIVATE, null, null)) {
            database.execSQL("create table TrayPreferences (KEY text, VALUE text)");
        }
        SettingTrayPreferences.init(null);

        assertThrows(IllegalStateException.class, () -> DBHelper.toChangeDataStore(context));

        assertTrue(context.getDatabasePath(DBHelper.TrayDBHelper.DATABASE_NAME).exists());
    }
}
