package com.iyiki.dogdun;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private Account account;
    private String greet = "";
    private boolean dark;

    @Override
    protected void onCreate(Bundle state) {
        // Tema, pencere çizilmeden önce seçilir (tarih seçici de buna uyar).
        String theme = getSharedPreferences("dg", MODE_PRIVATE).getString("theme", "auto");
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = theme.equals("dark") || theme.equals("auto") && night == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        account = new Account(this, web);
        takeGreeting(getIntent());
        web.addJavascriptInterface(new Bridge(), "App");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        Reminder.schedule(this);
        Reminder.check(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeGreeting(intent);
        web.evaluateJavascript("window.greet && greet()", null);
    }

    /** Bildirimden gelen kişiyi bir kez alır; son uygulamalardan açınca tekrarlanmaz. */
    private void takeGreeting(Intent intent) {
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String value = intent.getStringExtra("greet");
        if (value != null) greet = value;
        intent.removeExtra("greet");
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.render && render()", null);
        Reminder.check(this);
        account.sync();
        Update.check(this, () -> runOnUiThread(
                () -> web.evaluateJavascript("window.updates && updates()", null)));
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (code == 3) {
            loadPhoto(data.getData());
            return;
        }
        if (code != 2) return;
        String[] columns = {Phone.DISPLAY_NAME, Phone.NUMBER};
        try (Cursor c = getContentResolver().query(data.getData(), columns, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                web.evaluateJavascript("picked(" + JSONObject.quote(c.getString(0)) + ","
                        + JSONObject.quote(c.getString(1)) + ")", null);
            }
        }
    }

    /** Seçilen fotoğrafı küçük bir kare JPEG'e çevirip forma verir. */
    private void loadPhoto(Uri uri) {
        new Thread(() -> {
            try {
                String url = Photo.square(getContentResolver(), uri, 240);
                runOnUiThread(() -> web.evaluateJavascript(
                        "photoPicked(" + JSONObject.quote(url) + ")", null));
            } catch (Exception e) {
                android.util.Log.e("dg", "photo", e);
                runOnUiThread(() -> Toast.makeText(this, "Fotoğraf açılamadı",
                        Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void readContacts() {
        new Thread(() -> {
            try {
                String list = Contacts.birthdays(getContentResolver()).toString();
                runOnUiThread(() -> web.evaluateJavascript("imported(" + list + ")", null));
            } catch (Exception e) {
                android.util.Log.e("dg", "contacts", e);
                runOnUiThread(() -> Toast.makeText(this, "Rehber okunamadı",
                        Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private boolean filming;

    private void film(String name, String message, String photo) {
        if (filming) return;
        filming = true;
        Toast.makeText(this, "Video hazırlanıyor, biraz bekle 🎬", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            File file = new File(getCacheDir(), "kutlama.mp4");
            try {
                Video.make(file, name, message, photo);
                runOnUiThread(() -> share(file, "video/mp4", "Videoyu gönder"));
            } catch (Exception e) {
                android.util.Log.e("dg", "video", e);
                runOnUiThread(() -> Toast.makeText(this, "Video oluşturulamadı: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
            runOnUiThread(() -> {
                filming = false;
                web.evaluateJavascript("window.filmed && filmed()", null);
            });
        }).start();
    }

    private void share(File file, String type, String title) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", file);
            Intent send = new Intent(Intent.ACTION_SEND).setType(type)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("kutlama", uri));
            startActivity(Intent.createChooser(send, title));
        } catch (Exception e) {
            android.util.Log.e("dg", "share", e);
            Toast.makeText(this, "Paylaşılamadı", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == 4) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                readContacts();
            } else {
                Toast.makeText(this, "Rehber izni verilmedi", Toast.LENGTH_LONG).show();
            }
            return;
        }
        Reminder.check(this);
    }

    class Bridge {
        @JavascriptInterface
        public void importContacts() {
            runOnUiThread(() -> {
                if (checkSelfPermission("android.permission.READ_CONTACTS")
                        == PackageManager.PERMISSION_GRANTED) {
                    readContacts();
                } else {
                    requestPermissions(new String[]{"android.permission.READ_CONTACTS"}, 4);
                }
            });
        }

        @JavascriptInterface
        public void video(String name, String message, String photo) {
            runOnUiThread(() -> film(name, message, photo));
        }

        @JavascriptInterface
        public void pick() {
            try {
                startActivityForResult(new Intent(Intent.ACTION_PICK, Phone.CONTENT_URI), 2);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "Rehber açılamadı", Toast.LENGTH_SHORT).show());
            }
        }

        @JavascriptInterface
        public String load() {
            return getSharedPreferences("dg", MODE_PRIVATE).getString("people", "[]");
        }

        @JavascriptInterface
        public void save(String json) {
            getSharedPreferences("dg", MODE_PRIVATE).edit().putString("people", json).apply();
            Reminder.check(MainActivity.this);
            Account.push(MainActivity.this);
        }

        @JavascriptInterface
        public String greeting() {
            String value = greet;
            greet = "";
            return value;
        }

        @JavascriptInterface
        public String email() {
            return account.email();
        }

        @JavascriptInterface
        public void signIn() {
            runOnUiThread(account::signIn);
        }

        @JavascriptInterface
        public void signOut() {
            runOnUiThread(account::signOut);
        }

        @JavascriptInterface
        public void deleteAccount() {
            runOnUiThread(account::delete);
        }

        @JavascriptInterface
        public String days() {
            return getSharedPreferences("dg", MODE_PRIVATE).getString("days", "7,3,1");
        }

        @JavascriptInterface
        public int hour() {
            return getSharedPreferences("dg", MODE_PRIVATE).getInt("hour", 10);
        }

        @JavascriptInterface
        public void settings(String days, int hour) {
            getSharedPreferences("dg", MODE_PRIVATE).edit()
                    .putString("days", days).putInt("hour", hour).apply();
            Reminder.schedule(MainActivity.this);
            Reminder.check(MainActivity.this);
        }

        @JavascriptInterface
        public String inviteLink() {
            return account.inviteLink();
        }

        @JavascriptInterface
        public void dropInvite(String id) {
            runOnUiThread(() -> account.dropInvite(id));
        }

        @JavascriptInterface
        public void photo() {
            try {
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
                startActivityForResult(Intent.createChooser(pick, "Fotoğraf seç"), 3);
            } catch (Exception e) {
                android.util.Log.e("dg", "photo", e);
            }
        }

        @JavascriptInterface
        public void shareImage(String dataUrl) {
            try {
                File file = new File(getCacheDir(), "kart.png");
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT));
                }
                Uri uri = FileProvider.getUriForFile(MainActivity.this,
                        getPackageName() + ".files", file);
                Intent send = new Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("kart", uri));
                startActivity(Intent.createChooser(send, "Kartı gönder"));
            } catch (Exception e) {
                android.util.Log.e("dg", "card", e);
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Kart oluşturulamadı",
                        Toast.LENGTH_SHORT).show());
            }
        }

        @JavascriptInterface
        public boolean dark() {
            return dark;
        }

        @JavascriptInterface
        public String theme() {
            return getSharedPreferences("dg", MODE_PRIVATE).getString("theme", "auto");
        }

        @JavascriptInterface
        public void setTheme(String theme) {
            getSharedPreferences("dg", MODE_PRIVATE).edit().putString("theme", theme).apply();
            runOnUiThread(MainActivity.this::recreate);
        }

        @JavascriptInterface
        public boolean hasUpdate() {
            return Update.available(MainActivity.this);
        }

        @JavascriptInterface
        public void download() {
            try {
                startActivity(Update.download());
            } catch (Exception e) {
                android.util.Log.e("dg", "download", e);
            }
        }

        @JavascriptInterface
        public void shop(String query) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.trendyol.com/sr?q=" + Uri.encode(query))));
            } catch (Exception e) {
                android.util.Log.e("dg", "shop", e);
            }
        }

        @JavascriptInterface
        public void send(String phone, String text) {
            if (!phone.isEmpty()) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://wa.me/" + phone + "?text=" + Uri.encode(text))));
                    return;
                } catch (Exception e) {
                    android.util.Log.e("dg", "wa", e);
                }
            }
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, "Mesajı gönder"));
        }
    }
}
