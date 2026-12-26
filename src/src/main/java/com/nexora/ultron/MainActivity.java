package com.nexora.ultron;

import android.app.Activity;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class MainActivity extends Activity {
    WebView web;
    TextToSpeech tts;
    MediaPlayer player;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(this, "App");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        tts = new TextToSpeech(this, s -> { if (s == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("pt", "BR")); });
    }

    void js(String fn, String text) {
        runOnUiThread(() -> web.evaluateJavascript(fn + "(" + JSONObject.quote(text) + ")", null));
    }

    HttpURLConnection post(String url, String header, String value, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty(header, value);
        c.getOutputStream().write(body.getBytes("UTF-8"));
        if (c.getResponseCode() != 200) throw new IOException("erro " + c.getResponseCode());
        return c;
    }

    @JavascriptInterface public void ask(String key, String model, String messages) {
        new Thread(() -> {
            try {
                String body = new JSONObject().put("model", model).put("messages", new JSONArray(messages)).toString();
                HttpURLConnection c = post("https://api.groq.com/openai/v1/chat/completions", "Authorization", "Bearer " + key, body);
                String r = new String(c.getInputStream().readAllBytes(), "UTF-8");
                js("resposta", new JSONObject(r).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content"));
            } catch (Exception e) { js("falha", "Groq: " + e.getMessage()); }
        }).start();
    }

    @JavascriptInterface public void speak(String key, String voice, String text) {
        if (key.isEmpty()) { local(text); return; }
        new Thread(() -> {
            try {
                String body = new JSONObject().put("text", text).put("model_id", "eleven_flash_v2_5").toString();
                HttpURLConnection c = post("https://api.elevenlabs.io/v1/text-to-speech/" + voice, "xi-api-key", key, body);
                File f = new File(getCacheDir(), "voz.mp3");
                try (FileOutputStream o = new FileOutputStream(f)) { c.getInputStream().transferTo(o); }
                runOnUiThread(() -> play(f));
            } catch (Exception e) {
                js("aviso", "ElevenLabs: " + e.getMessage() + ". Usando a voz do celular.");
                local(text);
            }
        }).start();
    }

    void local(String text) { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u"); }

    void play(File f) {
        try {
            if (player != null) player.release();
            player = new MediaPlayer();
            player.setDataSource(f.getPath());
            player.prepare();
            player.start();
        } catch (Exception e) { js("aviso", "Não consegui tocar o áudio."); }
    }

    @JavascriptInterface public void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR");
        runOnUiThread(() -> {
            try { startActivityForResult(i, 1); }
            catch (Exception e) { js("aviso", "Reconhecimento de voz indisponível."); }
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1 && res == RESULT_OK && data != null)
            js("enviar", data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).get(0));
    }

    @Override protected void onDestroy() {
        tts.shutdown();
        if (player != null) player.release();
        super.onDestroy();
    }
}
