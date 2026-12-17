package com.maqa.music;

import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
import com.getcapacitor.BridgeActivity;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLException;
import com.yausername.ffmpeg.FFmpeg;
import java.io.File;

public class MainActivity extends BridgeActivity {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            YoutubeDL.getInstance().init(this);
            FFmpeg.getInstance().init(this);
        } catch (YoutubeDLException e) {
            Log.e("MAQA", "init failed", e);
        }

        getBridge().getWebView().addJavascriptInterface(new DownloadBridge(), "AndroidDownloader");
    }

    public class DownloadBridge {
        @JavascriptInterface
        public void downloadVideo(String url) {
            new Thread(() -> {
                try {
                    File dir = new File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "MAQA"
                    );
                    if (!dir.exists()) dir.mkdirs();

                    YoutubeDLRequest request = new YoutubeDLRequest(url);
                    request.addOption("-o", dir.getAbsolutePath() + "/%(title)s.%(ext)s");
                    request.addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best");
                    request.addOption("--merge-output-format", "mp4");

                    YoutubeDL.getInstance().execute(request, (progress, eta) -> {
                        Log.d("MAQA", "İndirme: " + progress + "%");
                    });

                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "İndirme tamamlandı!", Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    Log.e("MAQA", "İndirme hatası", e);
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "Hata: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }).start();
        }
    }
}
