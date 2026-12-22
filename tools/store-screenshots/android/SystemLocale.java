import android.content.res.Configuration;
import android.os.LocaleList;

/** Sets the system language like the settings app: app_process / SystemLocale fr-FR. */
public final class SystemLocale {
    public static void main(String[] args) throws Exception {
        Object manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        Class<?> type = Class.forName("android.app.IActivityManager");
        Configuration configuration = (Configuration) type.getMethod("getConfiguration").invoke(manager);
        configuration.setLocales(LocaleList.forLanguageTags(args[0]));
        Configuration.class.getField("userSetLocale").setBoolean(configuration, true);
        type.getMethod("updatePersistentConfigurationWithAttribution", Configuration.class, String.class, String.class)
            .invoke(manager, configuration, "com.android.shell", null);
    }
}
